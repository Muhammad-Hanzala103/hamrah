// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.State
import app.hamrah.prayer.ui.theme.UrduFont
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withTranslation
import app.hamrah.prayer.R
import app.hamrah.prayer.data.Ayah

private const val PAUSES = "\u0614\u0615\u0617\u06D6\u06D8-\u06DB\u08D5-\u08D7\u08DE\u08DF"

/** Signs between the words. */
private val SIGNS = Regex("[\u202F$PAUSES\u06E9\u06F5]+")

/** A verse inside a hadith. */
private val QUOTED = Regex("\uFD3F[^\uFD3E]*\uFD3E")

/** Nothing but signs of pause, with the space they stand on. */
private val LONE = Regex("[ \u202F]([$PAUSES]++)(?![\u06E9\u06F5])")

/** The end of a verse: its signs of pause and its number. */
private val ENDS = Regex("([ \u202F]?([$PAUSES]+))?[\u2009\u2060]*(\u06DD([\u06F0-\u06F9]+))")

/** As in the printed copies of our region the number stands in a circle and the sign of pause above it. */
internal class VerseEnd(val from: Int, val ring: Int, val to: Int, val sign: String, val number: String)

internal fun verseEnds(text: String): List<VerseEnd> = ENDS.findAll(text).map { match ->
    val ring = match.groups[3]!!.range.first
    VerseEnd(match.groups[1]?.range?.first ?: ring, ring, match.range.last + 1, match.groupValues[2], match.groupValues[4])
}.toList()

/**
 * A sign of pause between two words, [from] until [to] with the space it stands on. The font hangs it over the
 * last letter of the word before; so it is drawn by the app instead, in a gap that is made wide enough.
 */
internal class PauseSign(val from: Int, val to: Int, val sign: String, /** What its ink needs, in parts of the font size. */ val width: Float)

internal fun pausesIn(text: String, ends: List<VerseEnd>, ink: SignInk): List<PauseSign> = LONE.findAll(text).mapNotNull { match ->
    val signs = match.groupValues[1]
    if (ends.any { match.range.first in it.from until it.to }) null
    else PauseSign(match.range.first, match.range.last + 1, signs, ink.of(signs).second.width() / 100 + 2 * AIR)
}.toList()

/** How much wider the space after a sign becomes, in parts of the font size; the key is the place of that space. */
internal fun roomAfter(text: String, pauses: List<PauseSign>): Map<Int, Float> =
    pauses.filter { text.getOrNull(it.to) == ' ' }.associate { it.to to (it.width - SPACES).coerceAtLeast(0.08f) }

/** Free on both sides of a sign. */
private const val AIR = 0.1f

/** What the space under a sign and the one after it already give. */
private const val SPACES = 0.38f

/** Colours the signs between the words. What [ends] and [pauses] stand for keeps its place in the text, but is drawn by the app. */
internal fun AnnotatedString.Builder.dressSigns(text: String, ends: List<VerseEnd>, pauses: List<PauseSign>, color: Color) {
    for (sign in SIGNS.findAll(text)) addStyle(SpanStyle(color = color), sign.range.first, sign.range.last + 1)
    for (pause in pauses) addStyle(SpanStyle(color = Color.Transparent), pause.from, pause.to)
    for ((at, room) in roomAfter(text, pauses)) addStyle(SpanStyle(letterSpacing = room.em), at, at + 1)
    // The five that marks a verse of another count is not to be taken for a number of this one.
    for (at in text.indices) if (text[at] == '\u06F5' && ends.none { at in it.ring until it.to }) addStyle(SpanStyle(fontSize = 0.6.em), at, at + 1)
    for (end in ends) {
        if (end.sign.isNotEmpty()) addStyle(SpanStyle(fontSize = 0.1.sp, color = Color.Transparent), end.from, end.from + end.sign.length + 1)
        addStyle(SpanStyle(color = Color.Transparent), end.ring, end.to)
    }
}

/** The outlines of the signs of pause at a font size of 100, with the baseline at 0. Asked from more than one thread. */
internal class SignInk(face: Typeface?) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.typeface = face; it.textSize = 100f }
    private val known = HashMap<String, Pair<Path, RectF>>()

    @Synchronized
    fun of(sign: String): Pair<Path, RectF> = known.getOrPut(sign) {
        val shape = Path()
        paint.getTextPath("\u00A0$sign", 0, sign.length + 1, 0f, 0f, shape)
        shape to RectF().also { shape.computeBounds(it, true) }
    }
}

/** Writes by the ink itself, because the font leaves very uneven space above and below its signs. */
internal class InkPen(face: Typeface?) {
    val signs = SignInk(face)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.typeface = face }
    private val ink = Rect()

    /** As large as fits into [width] and [height], but not larger than [most]. */
    fun DrawScope.write(text: String, at: Offset, width: Float, height: Float, color: Color, most: Float = Float.MAX_VALUE) {
        paint.color = color.toArgb()
        paint.textSize = 100f
        paint.getTextBounds(text, 0, text.length, ink)
        if (ink.isEmpty) return
        paint.textSize = minOf(100f * minOf(width / ink.width(), height / ink.height()), most)
        paint.getTextBounds(text, 0, text.length, ink)
        drawContext.canvas.nativeCanvas.drawText(text, at.x - ink.exactCenterX(), at.y - ink.exactCenterY(), paint)
    }

    /** [size] is that of the text; [center] that of the circle. */
    fun DrawScope.ring(number: String, sign: String, center: Offset, size: Float, color: Color) {
        val radius = size * 0.38f
        drawCircle(color, radius, center, style = Stroke(size * 0.045f))
        drawCircle(color, radius * 0.8f, center, style = Stroke(size * 0.02f))
        write(number, center, radius * 1.12f, radius * 0.72f, color)
        if (sign.isEmpty()) return
        // On the circle, with a hair of space between them. The outline alone tells where the ink of such a sign ends.
        val (shape, bounds) = signs.of(sign)
        paint.color = color.toArgb()
        val canvas = drawContext.canvas.nativeCanvas
        val scale = size * 0.0075f
        canvas.withTranslation(center.x, center.y - radius - size * 0.07f) {
            canvas.scale(scale, scale)
            canvas.translate(-bounds.centerX(), -bounds.bottom)
            canvas.drawPath(shape, paint)
        }
    }

    /** The signs of [pauses] that stand in [layout], each in the middle of its gap. [at] is where the layout is drawn, [from] its place in the text. */
    fun DrawScope.pauses(pauses: List<PauseSign>, layout: TextLayoutResult, size: Float, color: Color, at: Offset = Offset.Zero, from: Int = 0, within: IntRange? = null) {
        val text = layout.layoutInput.text
        val canvas = drawContext.canvas.nativeCanvas
        paint.color = color.toArgb()
        for (pause in pauses) {
            val first = pause.from - from
            if (first < 0 || pause.to - from > text.length || (within != null && pause.from !in within)) continue
            val line = layout.getLineForOffset(first)
            val before = layout.getBoundingBox(first)
            val after = pause.to - from
            // At the end of a line there is no gap: the sign stands beside the word, not on it.
            val isLast = after >= layout.getLineEnd(line, visibleEnd = true)
            val (shape, bounds) = signs.of(pause.sign)
            // A stack of signs is made lower, so that it stays out of the line above.
            val scale = size / 100 * minOf(1f, HIGHEST / -bounds.top)
            val half = bounds.width() * scale / 2
            val middle = if (isLast) before.right - half - size * 0.04f
            else (before.right + (if (text[after] == ' ') layout.getBoundingBox(after).left else layout.getBoundingBox(after - 1).left)) / 2
            canvas.withTranslation(at.x + middle, at.y + layout.getLineBaseline(line)) {
                canvas.scale(scale, scale)
                canvas.translate(-bounds.centerX(), 0f)
                canvas.drawPath(shape, paint)
            }
        }
    }

    private companion object {
        /** Above the baseline, at a font size of 100. */
        const val HIGHEST = 118f
    }
}

@Composable
internal fun rememberInkPen(): InkPen {
    val context = LocalContext.current
    return remember { InkPen(ResourcesCompat.getFont(context, R.font.quran)) }
}

/** Where the circle of [end] belongs in [layout], which begins at [from] of the text: in place of the ring of the font. */
internal fun centerOf(end: VerseEnd, layout: TextLayoutResult, size: Float, from: Int = 0): Offset {
    val boxes = (end.ring - from until end.to - from).map(layout::getBoundingBox)
    return Offset((boxes.minOf { it.left } + boxes.maxOf { it.right }) / 2, layout.getLineBaseline(layout.getLineForOffset(end.ring - from)) - size * 0.26f)
}

/** Text of the Quran, or one that quotes it, with the signs and circles of a printed copy. [spot] is where a voice is in it. */
@Composable
internal fun QuranText(text: AnnotatedString, spot: State<Pair<Int, Int>?>, modifier: Modifier = Modifier, style: TextStyle = ArabicStyle, inlineContent: Map<String, InlineTextContent> = emptyMap()) {
    val color = MaterialTheme.colorScheme.primary
    val ends = remember(text.text) { verseEnds(text.text) }
    val pen = rememberInkPen()
    val pauses = remember(text.text, pen) { pausesIn(text.text, ends, pen.signs) }
    val dressed = remember(text, color, pauses, style.fontFamily) {
        buildAnnotatedString {
            append(text)
            if (style.fontFamily == UrduFont) {
                // A quoted verse, between its brackets, stands in the script of the Quran.
                val verses = QUOTED.findAll(text.text).map { it.range }.toList()
                verses.forEach { addStyle(SpanStyle(fontFamily = QuranFont), it.first, it.last + 1) }
                text.text.forEachIndexed { at, char -> if (char == ' ' && verses.none { at in it }) addStyle(SpanStyle(letterSpacing = 0.3.em), at, at + 1) }
            }
            dressSigns(text.text, ends, pauses, color)
        }
    }
    val laid = remember { mutableStateOf<TextLayoutResult?>(null) }
    var layout by laid
    Text(
        dressed,
        modifier.fillMaxWidth().following(spot, laid).drawBehind {
            val shown = layout?.takeIf { it.layoutInput.text.text == text.text } ?: return@drawBehind
            val size = style.fontSize.toPx()
            with(pen) {
                pauses(pauses, shown, size, color)
                for (end in ends) ring(end.number, end.sign, centerOf(end, shown, size), size, color)
            }
        },
        color = MaterialTheme.colorScheme.secondary, style = style, inlineContent = inlineContent, onTextLayout = { layout = it },
    )
}

/** A verse with its signs and its number. [range] is the word being recited. */
@Composable
internal fun VerseText(ayah: Ayah, range: Pair<Int, Int>? = null) = QuranText(foundIn(ayah.withNumber), rememberUpdatedState(range))

/** A text that no voice reads. */
internal val UNREAD: State<Pair<Int, Int>?> = mutableStateOf(null)

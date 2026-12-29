// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.share

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import app.hamrah.prayer.R
import java.util.Locale
import kotlin.math.roundToInt

/** Which letters a stretch of text needs. */
internal enum class Script { LATIN, ARABIC, VERSE }

internal data class Run(val from: Int, val until: Int, val script: Script)

private fun Char.isArabicLetter() = this in '\u0600'..'\u06FF' || this in '\u0750'..'\u077F' || this in '\u08A0'..'\u08FF' || this in '\uFB50'..'\uFDFF' || this in '\uFE70'..'\uFEFC'

/**
 * Splits [text] into stretches of one script. Spaces, brackets and full stops belong to what stands before them.
 * What lies between the ornate brackets of a quotation is a verse; with [verse] everything Arabic is one.
 */
internal fun runsOf(text: String, verse: Boolean = false): List<Run> {
    val found = mutableListOf<Run>()
    var quoted = false
    var from = 0
    var script: Script? = null
    text.forEachIndexed { index, char ->
        if (char == '\uFD3F') quoted = true
        val here = when {
            char.isArabicLetter() -> if (verse || quoted) Script.VERSE else Script.ARABIC
            char.isLetterOrDigit() -> Script.LATIN
            else -> null
        }
        if (here != null && here != script) {
            if (script != null) {
                found += Run(from, index, script!!)
                from = index
            }
            script = here
        }
        if (char == '\uFD3E') quoted = false
    }
    if (text.isNotEmpty()) found += Run(from, text.length, script ?: Script.LATIN)
    return found
}

/**
 * The fonts of the app for everything that is drawn outside its pages: cards, PDF files and widgets. Without them Android
 * takes its own letters, and a card then looks like nothing else in the app.
 */
internal class Faces private constructor(context: Context) {
    enum class Role { HEADING, STRONG, PLAIN }

    private val urdu = face(context, R.font.urdu)
    private val quran = face(context, R.font.quran)
    private val latin = mapOf(
        Role.HEADING to face(context, R.font.heading, "'wght' 600, 'opsz' 48, 'SOFT' 0, 'WONK' 0"),
        Role.STRONG to face(context, R.font.latin, "'wght' 600"),
        Role.PLAIN to face(context, R.font.latin, "'wght' 400"),
    )

    val plain: Typeface get() = latin.getValue(Role.PLAIN)

    private fun of(script: Script, role: Role) = when (script) {
        Script.LATIN -> latin.getValue(role)
        Script.ARABIC -> urdu
        Script.VERSE -> quran
    }

    private class FaceSpan(val face: Typeface, val scale: Float) : MetricAffectingSpan() {
        override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
        override fun updateMeasureState(paint: TextPaint) {
            paint.typeface = face
            paint.textSize *= scale
        }
    }

    /** Every line gets the same height, whatever letters are in it. */
    private class EvenLines(private val height: Int, private val above: Float) : LineHeightSpan {
        override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int, metrics: Paint.FontMetricsInt) {
            metrics.ascent = -(height * above).roundToInt()
            metrics.descent = height + metrics.ascent
            metrics.top = metrics.ascent
            metrics.bottom = metrics.descent
        }
    }

    /**
     * [size] is that of Latin letters; the bodies of the others are smaller, so they are set larger. [tall] is the height
     * of a line in sizes of its letters, for texts that need more room than usual. With [strict] a number or a foreign word
     * keeps to the side of the page too, as in the columns of a table.
     */
    fun layout(
        text: String, size: Float, color: Int, width: Float, align: Layout.Alignment, role: Role, rtl: Boolean, locale: Locale,
        verse: Boolean = false, tall: Float? = null, strict: Boolean = false,
    ): StaticLayout {
        val runs = runsOf(text, verse)
        val main = runs.groupBy { it.script }.maxByOrNull { (_, parts) -> parts.sumOf { it.until - it.from } }?.key ?: Script.LATIN
        fun sizeOf(script: Script) = if (script == Script.LATIN) size else size * LARGER
        val own = sizeOf(main)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = own
            this.color = color
            textLocale = locale
            typeface = of(main, role)
            // The hanging script has one weight; its titles are thickened, as on the pages.
            isFakeBoldText = main == Script.ARABIC && role != Role.PLAIN
        }
        val metrics = paint.fontMetrics
        val height = own * (tall ?: when (main) {
            Script.LATIN -> 1.32f
            Script.ARABIC -> if (role == Role.PLAIN) 1.95f else 1.62f
            Script.VERSE -> 2.06f
        })
        val dressed = SpannableString(text)
        runs.filter { it.script != main }.forEach {
            dressed.setSpan(FaceSpan(of(it.script, role), sizeOf(it.script) / own), it.from, it.until, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (text.isNotEmpty()) dressed.setSpan(EvenLines(height.roundToInt(), -metrics.ascent / (metrics.descent - metrics.ascent)), 0, text.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        return StaticLayout.Builder.obtain(dressed, 0, text.length, paint, width.toInt()).setAlignment(align)
            .setTextDirection(
                when {
                    strict -> if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
                    rtl -> TextDirectionHeuristics.FIRSTSTRONG_RTL
                    else -> TextDirectionHeuristics.FIRSTSTRONG_LTR
                },
            )
            .setIncludePad(true).build()
    }

    companion object {
        private const val LARGER = 1.17f

        @Volatile private var known: Faces? = null

        /** Opens the font files once. Not for the drawing thread the first time. */
        fun of(context: Context): Faces = known ?: Faces(context.applicationContext).also { known = it }

        private fun face(context: Context, @FontRes font: Int, axes: String? = null): Typeface {
            val plain = ResourcesCompat.getFont(context, font) ?: Typeface.DEFAULT
            if (axes == null) return plain
            // The paint makes the wanted weight out of the variable font and hands it back.
            return Paint().apply {
                typeface = plain
                fontVariationSettings = axes
            }.typeface ?: plain
        }
    }
}

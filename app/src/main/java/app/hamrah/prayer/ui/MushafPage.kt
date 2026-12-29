// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.Surahs
import app.hamrah.prayer.data.easternDigits

/** Lines on one page, as in the copies most people learn from. */
internal const val LINES = 15

/** Colours of the page: dark in the dark theme, light in the light one. */
internal class Paper(
    val sheet: Color, val ink: Color, val band: Color, val line: Color, val title: Color, val note: Color,
    val ring: Color, val ghunna: Color, val qalqala: Color,
) {
    companion object {
        private val Light = Paper(
            Color(0xFFFFFDF7), Color(0xFF1B1A16), Color(0xFFEDF4EC), Color(0xFFB8934A), Color(0xFF0B5A43), Color(0xFF0B6B50),
            Color(0xFF9A6A1B), Color(0xFFBE1E5E), Color(0xFF1259B0),
        )
        private val Dark = Paper(
            Color(0xFF0B1915), Color(0xFFF4EDDC), Color(0xFF13291F), Color(0xFFC9A654), Color(0xFFF0D48A), Color(0xFF8FD3BC),
            Color(0xFFE2BE68), Color(0xFFF590B4), Color(0xFF86BDF7),
        )
        fun of(dark: Boolean) = if (dark) Dark else Light
    }
}

/** The title above a surah, as a range of the running text. */
internal class Heading(val from: Int, val to: Int, val surah: Int)

/** Verses as one running text. [starts] are the places where the words of the verses begin. */
internal class RunningText(val text: String, private val starts: IntArray, private val tops: IntArray, val headings: List<Heading>, val openings: List<IntRange>) {
    val ends = verseEnds(text)

    /** The title above a surah counts to its first verse. */
    fun verseAt(place: Int): Int = tops.indexOfLast { it <= place }.coerceAtLeast(0)
    fun startOf(index: Int) = starts[index]

    /** The first verse that begins on [page], otherwise the one that fills it. */
    fun firstOn(page: IntRange): Int = starts.indexOfFirst { it in page }.takeIf { it >= 0 } ?: verseAt(page.first)
}

/** Every verse followed by its number, every surah that begins among them with its title and the Bismillah on lines of their own. */
internal fun runningText(verses: List<Ayah>): RunningText {
    val starts = IntArray(verses.size)
    val tops = IntArray(verses.size)
    val headings = mutableListOf<Heading>()
    val openings = mutableListOf<IntRange>()
    val text = buildString {
        verses.forEachIndexed { index, ayah ->
            tops[index] = length
            if (ayah.number == 1) {
                append("سُوۡرَةُ ").append(Surahs.of(ayah.surah).arabic)
                headings += Heading(tops[index], length, ayah.surah)
            }
            starts[index] = length
            val shown = ayah.withNumber
            val opening = shown.indexOf('\n')
            if (opening >= 0) openings += length..length + opening
            // A line of its own comes from the layout; the length must stay, for the word being recited is found by its place.
            append(shown.replace('\n', '\u200B'))
            if (index < verses.lastIndex) append(' ')
        }
    }
    return RunningText(text, starts, tops, headings, openings)
}

/** Noon and meem with tashdeed: always hummed. The signs of a letter stand in no fixed order. */
private val GHUNNA = Regex("[نم][\u064B-\u0650\u0656\u0657\u0670\u06E4]*\u0651[\u064B-\u0650\u0656\u0657\u0670\u06E4]*")

/** The five letters with jazm, unless they melt into the next letter. */
private val QALQALA = Regex("[قطبجد][\u06E1\u0652](?! ?[\u0621-\u064A\u0671-\u06D3][\u064B-\u0650\u0656\u0657\u0670\u06E4]*\u0651)")

internal fun ghunnaIn(text: String): List<IntRange> = GHUNNA.findAll(text).map { it.range }.toList()
internal fun qalqalaIn(text: String): List<IntRange> = QALQALA.findAll(text).map { it.range }.toList()

internal fun RunningText.coloured(paper: Paper, pauses: List<PauseSign>): AnnotatedString = buildAnnotatedString {
    append(text)
    ghunnaIn(text).forEach { addStyle(SpanStyle(color = paper.ghunna), it.first, it.last + 1) }
    qalqalaIn(text).forEach { addStyle(SpanStyle(color = paper.qalqala), it.first, it.last + 1) }
    dressSigns(text, ends, pauses, paper.ring)
    headings.forEach { addStyle(SpanStyle(color = paper.title), it.from, it.to) }
    openings.forEach { addStyle(SpanStyle(color = paper.note), it.first, it.last + 1) }
}

/**
 * A title, an opening or the verses between two titles, laid out on its own: the first line of every paragraph is
 * higher than the others, and would push all below it off their rules. [firstLine] counts through the whole text.
 */
internal class TextBlock(val from: Int, val firstLine: Int, val layout: TextLayoutResult) {
    val endLine get() = firstLine + layout.lineCount
    fun lineOf(place: Int) = firstLine + layout.getLineForOffset(place - from)
}

/** The parts of the text that are laid out by themselves, and whether they stand in the middle of the line. */
internal fun RunningText.parts(): List<Pair<IntRange, Boolean>> = buildList {
    val centred = (headings.map { it.from until it.to } + openings).sortedBy { it.first }
    var from = 0
    for (part in centred) {
        if (part.first > from) add(from until part.first to false)
        add(part to true)
        from = part.last + 1
    }
    if (from < text.length) add(from until text.length to false)
}

/** Lines [first] until [end] of the text; [text] is what they hold. */
internal class PageLines(val first: Int, val end: Int, val text: IntRange)

/** Fifteen lines each. A surah does not begin where only its title would fit. */
internal fun pagesOf(lineCount: Int, headingLines: List<Int>, textOf: (first: Int, end: Int) -> IntRange): List<PageLines> = buildList {
    var first = 0
    while (first < lineCount) {
        var end = minOf(first + LINES, lineCount)
        headingLines.firstOrNull { it > first && it < end && end - it < 3 && end < lineCount }?.let { end = it }
        add(PageLines(first, end, textOf(first, end)))
        first = end
    }
}

/** Something in the margin, beside [line] of the page. */
internal class Margin(val line: Int, val text: String, val below: String = "")

/** What stands around the text of a page. */
internal class PageNotes(
    val para: String, val page: String, val surah: String, val manzil: String,
    val rukus: List<Margin>, val same: List<Margin>,
    /** Line, number of verses and of rukus for every surah that begins here. */
    val headings: List<Triple<Int, String, String>>,
)

/** Measures of a page, all in pixels. A page that ends early is as high as its lines. */
internal class PageForm(density: Density, val width: Float, val line: Float) {
    private val dp = density.density
    val edge = 3 * dp
    val frame = 11 * dp
    val side = edge + frame + 9 * dp

    /** Para, page and surah stand above the text. */
    val head = 25 * dp
    val top = edge + frame + head
    val textWidth = width - side * 2
    fun height(lines: Int) = top + lines * line + 7 * dp + frame + edge

    companion object {
        /** Everything but the lines. */
        val AROUND = (3 + 11 + 25 + 7 + 11 + 3).dp
    }
}

/** A quiet border: two gold lines and a row of small diamonds between them. */
private fun DrawScope.drawFrame(paper: Paper, form: PageForm) {
    val dp = density
    fun box(inset: Float, radius: Float, width: Float?, color: Color) = drawRoundRect(
        color, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), CornerRadius(radius), if (width == null) Fill else Stroke(width),
    )
    val inner = form.edge + form.frame
    box(form.edge, 18 * dp, null, paper.band)
    box(inner, 9 * dp, null, paper.sheet)
    box(form.edge, 18 * dp, 1.5f * dp, paper.line)
    box(inner, 9 * dp, 0.9f * dp, paper.line)
    val middle = form.edge + form.frame / 2
    val beads = Path()
    fun bead(x: Float, y: Float, half: Float) {
        beads.moveTo(x, y - half)
        beads.lineTo(x + half, y)
        beads.lineTo(x, y + half)
        beads.lineTo(x - half, y)
        beads.close()
    }
    fun row(length: Float, place: (Float) -> Offset) {
        val from = 24 * dp
        val count = ((length - 2 * from) / (9 * dp)).toInt() / 2 * 2
        if (count > 0) for (index in 0..count) place(from + (length - 2 * from) * index / count).let { bead(it.x, it.y, if (index % 2 == 0) 2.6f * dp else 1.1f * dp) }
    }
    row(size.width) { Offset(it, middle) }
    row(size.width) { Offset(it, size.height - middle) }
    row(size.height) { Offset(middle, it) }
    row(size.height) { Offset(size.width - middle, it) }
    drawPath(beads, paper.line.copy(alpha = 0.75f))
}

/** The lowest sheet of a page: border, titles and rules. The mark of the recited word and the writing lie on it, each on a sheet of its own. */
internal fun DrawScope.drawGround(paper: Paper, form: PageForm, pen: InkPen, page: PageLines, notes: PageNotes) {
    val dp = density
    val inner = form.edge + form.frame
    fun lineTop(line: Int) = form.top + line * form.line
    drawFrame(paper, form)

    val above = inner + form.head * 0.5f
    val wide = size.width / 2 - inner - 38 * dp
    with(pen) {
        write(notes.para, Offset(size.width - inner - 8 * dp - wide / 2, above), wide, 15 * dp, paper.title, 15 * dp)
        write(notes.page, Offset(size.width / 2, above), 30 * dp, 11 * dp, paper.title, 15 * dp)
        write(notes.surah, Offset(inner + 8 * dp + wide / 2, above), wide, 15 * dp, paper.title, 15 * dp)
    }
    drawLine(paper.line.copy(alpha = 0.6f), Offset(inner + 8 * dp, inner + form.head - 2 * dp), Offset(size.width - inner - 8 * dp, inner + form.head - 2 * dp), 0.8f * dp)

    for ((line, verses, rukus) in notes.headings) {
        val corner = Offset(inner + 7 * dp, lineTop(line) + form.line * 0.08f)
        val box = Size(size.width - 2 * corner.x, form.line * 0.84f)
        val round = CornerRadius(box.height / 2)
        drawRoundRect(paper.band, corner, box, round)
        drawRoundRect(paper.line, corner, box, round, Stroke(1.1f * dp))
        val middle = corner.y + box.height / 2
        with(pen) {
            write(verses, Offset(size.width - corner.x - 40 * dp, middle), 50 * dp, 13 * dp, paper.note, 13 * dp)
            write(rukus, Offset(corner.x + 40 * dp, middle), 50 * dp, 13 * dp, paper.note, 13 * dp)
        }
    }
    for (line in 1 until page.end - page.first) if (notes.headings.none { it.first == line || it.first == line - 1 }) {
        drawLine(paper.line.copy(alpha = 0.2f), Offset(form.side, lineTop(line)), Offset(size.width - form.side, lineTop(line)), 0.7f * dp)
    }

}

/** The blocks of [page] and where each begins. Every line stands on the same height above its rule. */
private inline fun DrawScope.eachBlock(form: PageForm, blocks: List<TextBlock>, page: PageLines, draw: DrawScope.(TextBlock, Offset) -> Unit) {
    val dp = density
    for (block in blocks) {
        if (block.firstLine >= page.end || block.endLine <= page.first) continue
        val start = Offset(form.side, form.top + (block.firstLine - page.first) * form.line + form.line * 0.64f - block.layout.getLineBaseline(0))
        clipRect(form.side - 6 * dp, form.top - 2 * dp, size.width - form.side + 6 * dp, form.top + (page.end - page.first) * form.line + 2 * dp) { draw(block, start) }
    }
}

internal fun DrawScope.drawSpot(paper: Paper, form: PageForm, blocks: List<TextBlock>, page: PageLines, spot: Pair<Int, Int>) = eachBlock(form, blocks, page) { block, start ->
    val from = (spot.first - block.from).coerceAtLeast(0)
    val to = (spot.second - block.from).coerceAtMost(block.layout.layoutInput.text.length)
    if (from < to) drawPath(block.layout.getPathForRange(from, to).also { it.translate(start) }, paper.line.copy(alpha = 0.38f))
}

/** The text with its circles, and what stands in the margins. */
internal fun DrawScope.drawWriting(
    paper: Paper, form: PageForm, pen: InkPen, blocks: List<TextBlock>, page: PageLines,
    running: RunningText, pauses: List<PauseSign>, notes: PageNotes,
) {
    val dp = density
    val inner = form.edge + form.frame
    fun lineTop(line: Int) = form.top + line * form.line
    eachBlock(form, blocks, page) { block, start -> drawText(block.layout, paper.ink, start) }
    for (block in blocks) {
        if (block.firstLine >= page.end || block.endLine <= page.first) continue
        val layout = block.layout
        val letter = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toPx() }
        val start = Offset(form.side, lineTop(block.firstLine - page.first) + form.line * 0.64f - layout.getLineBaseline(0))
        with(pen) { pauses(pauses, layout, letter, paper.ring, start, block.from, page.text) }
        for (end in running.ends) {
            if (end.ring !in page.text || end.ring < block.from || end.ring >= block.from + layout.layoutInput.text.length) continue
            with(pen) { ring(end.number, end.sign, start + centerOf(end, layout, letter, block.from), letter, paper.ring) }
        }
    }

    /** Something small that sits on the inner line of the border. */
    fun badge(center: Offset, box: Size) {
        val corner = Offset(center.x - box.width / 2, center.y - box.height / 2)
        val round = CornerRadius(minOf(box.width, box.height) / 2)
        drawRoundRect(paper.sheet, corner, box, round)
        drawRoundRect(paper.line, corner, box, round, Stroke(1.1f * dp))
    }
    val foot = Offset(size.width / 2, size.height - inner)
    badge(foot, Size(66 * dp, 19 * dp))
    with(pen) { write(notes.manzil, foot, 48 * dp, 13 * dp, paper.title, 13 * dp) }
    val margin = form.edge + form.frame / 2 + dp
    for (ruku in notes.rukus) {
        val center = Offset(margin, lineTop(ruku.line) + form.line / 2)
        badge(center, Size(15 * dp, 28 * dp))
        with(pen) {
            write(ruku.text, center - Offset(0f, 5 * dp), 9.5f * dp, 10 * dp, paper.title)
            write(ruku.below, center + Offset(0f, 7.5f * dp), 9.5f * dp, 6.5f * dp, paper.title)
        }
    }
    for (same in notes.same) {
        val center = Offset(size.width - margin, lineTop(same.line) + form.line / 2)
        badge(center, Size(15 * dp, 15 * dp))
        with(pen) { write(same.text, center, 7 * dp, 7 * dp, paper.note) }
    }
}

internal fun titleOf(name: String, number: Int) = "$name ${easternDigits("$number")}"

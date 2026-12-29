// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.share

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import app.hamrah.prayer.R
import app.hamrah.prayer.cycle.CycleReport
import app.hamrah.prayer.cycle.LhResult
import app.hamrah.prayer.cycle.PageItem
import app.hamrah.prayer.cycle.ReportPart
import app.hamrah.prayer.cycle.paginate
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.ui.dateLocale
import app.hamrah.prayer.ui.formatDate
import app.hamrah.prayer.ui.formatTime
import app.hamrah.prayer.ui.lhLabel
import app.hamrah.prayer.ui.symptomLabel
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The private report for a doctor as pages of A4. It is drawn on the phone and exists as a file only
 * after an explicit "save" or "share". The preview shows the very same pages.
 */
class DoctorReport(context: Context, private val report: CycleReport, language: TextLanguage) {
    private val words: Context = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocale(localeOf(language)) },
    )
    private val rtl = language.isRtl
    private val locale: Locale = words.resources.configuration.dateLocale()

    private class Piece(val item: PageItem, val draw: (Canvas, Float) -> Unit)

    private val pieces = mutableListOf<Piece>()
    private val pages: List<List<Int>>
    val pageCount get() = pages.size

    init {
        write()
        pages = paginate(pieces.map { it.item }, PAGE_HEIGHT - 2 * MARGIN - FOOTER)
    }

    private fun say(id: Int, vararg values: Any) = words.getString(id, *values)
    private fun date(day: LocalDate) = words.formatDate(day)
    private fun days(count: Int) = say(R.string.days_value, count)

    private fun write() {
        text(say(R.string.dr_title), 20f, bold = true)
        text(date(report.from) + " – " + date(report.to), 12f)
        text(say(R.string.dr_intro), 9.5f, SOFT)

        heading(R.string.dr_observed)
        table(
            listOf(R.string.dr_start, R.string.dr_end, R.string.dr_days, R.string.dr_hours),
            report.episodes.map { episode ->
                listOf(
                    date(episode.start),
                    episode.end?.let(::date) ?: say(if (episode.ongoing) R.string.cy_ongoing else R.string.cy_end_unknown_short),
                    episode.calendarDays?.toString() ?: "–", episode.hours?.toString() ?: "–",
                )
            },
        )
        heading(R.string.cy_chart_cycles)
        table(
            listOf(R.string.dr_from_start, R.string.dr_to_start, R.string.dr_interval),
            report.intervals.map { listOf(date(it.from), date(it.to), days(it.days) + if (it.doubtful) " · " + say(R.string.dr_doubtful) else "") },
        )
        heading(R.string.dr_logs)
        text(say(R.string.dr_logged, report.answeredDays, report.totalDays, report.totalDays - report.answeredDays), 11f)
        if (report.soakedDays > 0) text(say(R.string.dr_soaked, report.soakedDays), 11f)

        val parts = report.choice.parts
        if (ReportPart.SYMPTOMS in parts) {
            heading(R.string.symptoms)
            text(say(R.string.dr_symptom_base, report.symptomDays), 9.5f, SOFT)
            table(listOf(R.string.symptoms, R.string.dr_on_days), report.symptoms.map { (symptom, count) -> listOf(say(symptomLabel(symptom)), "$count") })
        }
        if (ReportPart.PAIN in parts) {
            heading(R.string.cy_pain)
            chart(report.pain.map { (day, value) -> Mark(day, value.toDouble()) }, 0.0, 10.0)
            table(listOf(R.string.day, R.string.cy_pain), report.pain.map { (day, value) -> listOf(date(day), "$value") })
        }
        if (ReportPart.STRIPS in parts) {
            heading(R.string.dr_strips)
            table(
                listOf(R.string.day, R.string.cy_remind_at, R.string.dr_result),
                report.strips.map { (day, at, result) -> listOf(date(day), at?.let(words::formatTime) ?: "–", say(lhLabel(result))) },
            )
        }
        if (ReportPart.TEMPERATURE in parts) {
            heading(R.string.cy_temperature)
            if (report.temperatures.isNotEmpty()) text(say(R.string.dr_temperature_note), 9.5f, SOFT)
            val positive = report.strips.filter { it.third == LhResult.POSITIVE }.map { it.first }.toSet()
            chart(report.temperatures.map { (day, value, counts) -> Mark(day, value / 100.0, counts, day in positive) }, null, null)
            table(
                listOf(R.string.day, R.string.dr_celsius, R.string.note),
                report.temperatures.map { (day, value, counts) ->
                    listOf(date(day), "%.2f".format(Locale.ENGLISH, value / 100.0), if (counts) "" else say(R.string.dr_left_out))
                },
            )
        }
        if (ReportPart.NOTES in parts) {
            heading(R.string.dr_notes)
            if (report.notes.isEmpty()) text(say(R.string.dr_none), 11f)
            report.notes.forEach { (day, note) -> text(date(day) + ": " + note, 11f) }
        }
        if (ReportPart.ESTIMATE in parts) {
            heading(R.string.dr_estimated)
            val estimate = report.estimate
            if (estimate == null) text(say(R.string.cy_not_enough), 11f) else {
                text(say(R.string.cy_window, date(estimate.earliest), date(estimate.latest)), 11f)
                text(say(R.string.cy_estimate_note), 9.5f, SOFT)
            }
        }
        text(say(R.string.dr_end_note), 9.5f, SOFT, gap = 16f)
    }

    private fun heading(id: Int) = text(say(id), 14f, GREEN, bold = true, gap = 14f, withNext = true)

    private fun text(text: String, size: Float, color: Int = Color.BLACK, bold: Boolean = false, gap: Float = 4f, withNext: Boolean = false) {
        val layout = layout(text, size, color, bold, INNER)
        pieces += Piece(PageItem(layout.height + gap, withNext = withNext)) { canvas, top -> canvas.withTranslation(MARGIN, top + gap) { layout.draw(this) } }
    }

    private fun table(head: List<Int>, rows: List<List<String>>) {
        if (rows.isEmpty()) {
            text(say(R.string.dr_none), 11f)
            return
        }
        val headAt = pieces.size
        row(head.map { say(it) }, true, null)
        rows.forEach { row(it, false, headAt) }
    }

    private fun row(cells: List<String>, isHead: Boolean, head: Int?) {
        val width = INNER / cells.size
        val layouts = cells.map { layout(it, 10.5f, if (isHead) GREEN else Color.BLACK, isHead, width - 8f) }
        val tall = layouts.maxOf { it.height } + 8f
        pieces += Piece(PageItem(tall, head, withNext = isHead)) { canvas, top ->
            layouts.forEachIndexed { index, layout ->
                val column = if (rtl) cells.size - 1 - index else index
                canvas.withTranslation(MARGIN + column * width + 4f, top + 4f) { layout.draw(this) }
            }
            canvas.drawLine(MARGIN, top + tall, MARGIN + INNER, top + tall, Paint().apply { color = if (isHead) GREEN else LINE; strokeWidth = if (isHead) 1f else 0.5f })
        }
    }

    private class Mark(val day: LocalDate, val value: Double, val counts: Boolean = true, val flagged: Boolean = false)

    /** Time runs from left to right in every language, like the axis of any printed chart. */
    private fun chart(marks: List<Mark>, from: Double?, to: Double?) {
        if (marks.size < 2) return
        val low = from ?: (marks.minOf { it.value } - 0.1)
        val high = to ?: (marks.maxOf { it.value } + 0.1)
        val length = ChronoUnit.DAYS.between(report.from, report.to).coerceAtLeast(1).toFloat()
        val tall = 120f
        pieces += Piece(PageItem(tall + 24f)) { canvas, top ->
            val left = MARGIN + 34f
            val right = MARGIN + INNER
            fun x(day: LocalDate) = left + (right - left) * ChronoUnit.DAYS.between(report.from, day) / length
            fun y(value: Double) = top + 8f + tall * (1 - ((value - low) / (high - low))).toFloat()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f }
            listOf(low, (low + high) / 2, high).forEach { value ->
                paint.color = LINE
                canvas.drawLine(left, y(value), right, y(value), paint)
                paint.color = SOFT
                canvas.drawText("%.1f".format(Locale.ENGLISH, value), MARGIN, y(value) + 3f, paint)
            }
            val path = Path()
            var before: LocalDate? = null
            marks.forEach { mark ->
                // Days without a reading leave a gap instead of a line that was never measured.
                if (before == null || ChronoUnit.DAYS.between(before, mark.day) > 1) path.moveTo(x(mark.day), y(mark.value)) else path.lineTo(x(mark.day), y(mark.value))
                before = mark.day
            }
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN; style = Paint.Style.STROKE; strokeWidth = 1.2f })
            marks.forEach { mark ->
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN; if (!mark.counts) style = Paint.Style.STROKE }
                canvas.drawCircle(x(mark.day), y(mark.value), 2.2f, dot)
                if (mark.flagged) canvas.drawLine(
                    x(mark.day), top + 8f, x(mark.day), top + 8f + tall,
                    Paint().apply { color = SOFT; strokeWidth = 0.8f; pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f) },
                )
            }
            paint.color = SOFT
            canvas.drawText("${report.from}", left, top + tall + 18f, paint)
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText("${report.to}", right, top + tall + 18f, paint)
        }
    }

    private fun layout(text: String, size: Float, color: Int, bold: Boolean, width: Float): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            textLocale = locale
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR).setIncludePad(true).build()
    }

    private fun drawPage(canvas: Canvas, number: Int) {
        canvas.drawColor(Color.WHITE)
        var top = MARGIN
        pages[number].forEach { index ->
            pieces[index].draw(canvas, top)
            top += pieces[index].item.height
        }
        val foot = layout(say(R.string.dr_page, number + 1, pages.size), 8.5f, SOFT, false, INNER)
        canvas.withTranslation(MARGIN, PAGE_HEIGHT - MARGIN - foot.height + 12f) { foot.draw(this) }
    }

    fun preview(number: Int, width: Int): Bitmap = createBitmap(width, width * PAGE_HEIGHT.toInt() / PAGE_WIDTH.toInt()).also { bitmap ->
        val canvas = Canvas(bitmap)
        canvas.scale(width / PAGE_WIDTH, width / PAGE_WIDTH)
        drawPage(canvas, number)
    }

    suspend fun toPdf(): ByteArray = withContext(Dispatchers.Default) {
        val document = PdfDocument()
        pages.indices.forEach { number ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt(), number + 1).create())
            drawPage(page.canvas, number)
            document.finishPage(page)
        }
        ByteArrayOutputStream().also { document.writeTo(it); document.close() }.toByteArray()
    }

    companion object {
        /** A4 in points. */
        private const val PAGE_WIDTH = 595f
        private const val PAGE_HEIGHT = 842f
        private const val MARGIN = 42f
        private const val FOOTER = 18f
        private const val INNER = PAGE_WIDTH - 2 * MARGIN
        private const val GREEN = 0xFF0B5D44.toInt()
        private const val SOFT = 0xFF5B6B64.toInt()
        private const val LINE = 0xFFC9D3CE.toInt()

        private fun localeOf(language: TextLanguage): Locale = Locale.forLanguageTag(
            when (language) {
                TextLanguage.ENGLISH -> "en"
                TextLanguage.URDU -> "ur-u-nu-latn"
                TextLanguage.ROMAN -> "ur-Latn"
                TextLanguage.ARABIC -> "ar-u-nu-latn"
            },
        )

        private fun file(context: Context) = File(File(context.cacheDir, "share"), "report.pdf")

        /** For Android's share sheet only. [clean] removes it when the area is opened again and at every start. */
        suspend fun share(context: Context, bytes: ByteArray) {
            val file = withContext(Dispatchers.IO) { file(context).also { it.parentFile?.mkdirs(); it.writeBytes(bytes) } }
            withContext(Dispatchers.Main) { ShareCard.send(context, file) }
        }

        fun clean(context: Context) {
            file(context).delete()
        }
    }
}

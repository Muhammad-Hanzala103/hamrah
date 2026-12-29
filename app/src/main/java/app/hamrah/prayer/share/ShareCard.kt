// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.share

import app.hamrah.prayer.data.isUrdu
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import app.hamrah.prayer.R
import java.io.File
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Exactly what will be seen on the picture. Nothing else is written into the file. */
data class ShareContent(
    val title: String,
    val subtitle: String = "",
    /** A large number, like the days of a streak. */
    val figure: String = "",
    val figureLabel: String = "",
    val arabic: String = "",
    /** The letters for [arabic]; those of the phone lack some signs of pause. */
    val arabicFace: Typeface? = null,
    val translation: String = "",
    /** The letters of an Urdu [translation]. */
    val urduFace: Typeface? = null,
    /** Whether [translation] is Urdu. */
    val translationRtl: Boolean = true,
    val rows: List<Pair<String, String>> = emptyList(),
    val footer: String = "",
    /** Whether the language of the app runs from right to left. */
    val rtl: Boolean = false,
    val locale: Locale = Locale.ENGLISH,
)

/** Draws a card once, the same way for the preview, the picture and the PDF. */
class ShareCard(private val content: ShareContent) {
    private class Block(val gapBefore: Float, val height: Float, val draw: (Canvas, Float) -> Unit)

    private val blocks = buildList {
        add(ornament())
        add(text(content.title, 54f, GOLD, bold = true, gap = 34f))
        if (content.subtitle.isNotEmpty()) add(text(content.subtitle, 34f, SOFT, gap = 10f))
        if (content.figure.isNotEmpty()) add(text(content.figure, 230f, IVORY, bold = true, gap = 24f))
        if (content.figureLabel.isNotEmpty()) add(text(content.figureLabel, 42f, IVORY, gap = 0f))
        // Long verses get smaller letters, so the card stays a card.
        val shrink = when (content.arabic.length + content.translation.length) {
            in 0..700 -> 1f
            in 701..2000 -> 0.72f
            in 2001..5000 -> 0.5f
            else -> 0.38f
        }
        if (content.arabic.isNotEmpty()) {
            add(text(content.arabic, 62f * shrink, IVORY, gap = 54f, locale = Locale.forLanguageTag("ar"), rtl = true, spacing = if (content.arabicFace == null) 1.35f else 1f, face = content.arabicFace))
        }
        if (content.translation.isNotEmpty()) {
            add(
                // Its lines are close together by themselves.
                if (content.urduFace != null && isUrdu(content.translation)) text(content.translation, 44f * shrink, IVORY, gap = 40f, locale = Locale.forLanguageTag("ur"), rtl = true, spacing = 1.5f, face = content.urduFace)
                else if (content.translationRtl) text(content.translation, 40f * shrink, IVORY, gap = 40f, locale = Locale.forLanguageTag("ur"), rtl = true, spacing = 1.45f)
                else text(content.translation, 40f * shrink, IVORY, gap = 40f, locale = Locale.ENGLISH, rtl = false, spacing = 1.25f),
            )
        }
        content.rows.forEachIndexed { index, (label, value) -> add(row(label, value, if (index == 0) 50f else 0f)) }
        if (content.footer.isNotEmpty()) add(text(content.footer, 28f, SOFT, gap = 54f))
    }

    val height: Int = (2 * MARGIN + blocks.sumOf { (it.gapBefore + it.height).toDouble() }).toInt().coerceAtLeast(WIDTH)

    fun draw(canvas: Canvas) {
        val page = RectF(0f, 0f, WIDTH.toFloat(), height.toFloat())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, page.bottom, intArrayOf(0xFF0D4636.toInt(), 0xFF07231B.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(page, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = GOLD
        paint.strokeWidth = 5f
        page.inset(34f, 34f)
        canvas.drawRoundRect(page, 46f, 46f, paint)
        paint.strokeWidth = 1.6f
        page.inset(15f, 15f)
        canvas.drawRoundRect(page, 34f, 34f, paint)
        val used = blocks.sumOf { (it.gapBefore + it.height).toDouble() }.toFloat()
        var y = (height - used) / 2
        blocks.forEach {
            y += it.gapBefore
            it.draw(canvas, y)
            y += it.height
        }
    }

    /** A prayer niche with one eight-petalled flower. */
    private fun ornament() = Block(0f, 150f) { canvas, top ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = GOLD
        }
        val x = WIDTH / 2f
        val arch = Path().apply {
            moveTo(x - 62, top + 150)
            lineTo(x - 62, top + 74)
            cubicTo(x - 62, top + 34, x - 22, top + 24, x, top)
            cubicTo(x + 22, top + 24, x + 62, top + 34, x + 62, top + 74)
            lineTo(x + 62, top + 150)
        }
        canvas.drawPath(arch, paint)
        paint.strokeWidth = 2.5f
        repeat(8) { petal ->
            val angle = Math.PI / 4 * petal
            canvas.drawCircle(x + 16 * cos(angle).toFloat(), top + 92 + 16 * sin(angle).toFloat(), 14f, paint)
        }
        canvas.drawLine(x - 260, top + 148, x - 82, top + 148, paint)
        canvas.drawLine(x + 82, top + 148, x + 260, top + 148, paint)
    }

    private fun text(
        text: String, size: Float, color: Int, bold: Boolean = false, gap: Float,
        locale: Locale = content.locale, rtl: Boolean = content.rtl, spacing: Float = 1.12f, face: Typeface? = null,
    ): Block {
        val layout = layout(text, size, color, bold, INNER, Layout.Alignment.ALIGN_CENTER, locale, rtl, spacing, face)
        return Block(gap, layout.height.toFloat()) { canvas, top -> canvas.withTranslation(MARGIN, top) { layout.draw(this) } }
    }

    private fun row(label: String, value: String, gap: Float): Block {
        val start = layout(label, 38f, SOFT, false, INNER * 2 / 3, Layout.Alignment.ALIGN_NORMAL, content.locale, content.rtl, 1.1f)
        val end = layout(value, 40f, IVORY, true, INNER / 3, Layout.Alignment.ALIGN_OPPOSITE, content.locale, content.rtl, 1.1f)
        val tall = maxOf(start.height, end.height).toFloat()
        return Block(gap, tall + 26) { canvas, top ->
            canvas.withTranslation(if (content.rtl) MARGIN + INNER / 3 else MARGIN, top + 13) { start.draw(this) }
            canvas.withTranslation(if (content.rtl) MARGIN else MARGIN + INNER * 2 / 3, top + 13) { end.draw(this) }
            canvas.drawLine(MARGIN, top + tall + 25, MARGIN + INNER, top + tall + 25, Paint().apply { color = 0x33E2B84F })
        }
    }

    private fun layout(
        text: String, size: Float, color: Int, bold: Boolean, width: Float, align: Layout.Alignment, locale: Locale, rtl: Boolean, spacing: Float,
        face: Typeface? = null,
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            textLocale = locale
            typeface = face ?: if (bold) Typeface.create(Typeface.SERIF, Typeface.BOLD) else Typeface.DEFAULT
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt()).setAlignment(align)
            .setTextDirection(if (rtl) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, spacing).setIncludePad(true).build()
    }

    fun toBitmap(): Bitmap = createBitmap(WIDTH, height).also { draw(Canvas(it)) }

    companion object {
        const val WIDTH = 1080
        private const val MARGIN = 110f
        private const val INNER = WIDTH - 2 * MARGIN
        private const val GOLD = 0xFFE2B84F.toInt()
        private const val IVORY = 0xFFF7F3E6.toInt()
        private const val SOFT = 0xFFB9D2C5.toInt()

        /** A4 in points, as printers want it. */
        private const val PAGE_WIDTH = 595
        private const val PAGE_HEIGHT = 842

        /** Writes the only copy into the cache, where the next one replaces it. */
        suspend fun write(context: Context, content: ShareContent, asPdf: Boolean): File = withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "share")
            folder.deleteRecursively()
            folder.mkdirs()
            val card = ShareCard(content)
            File(folder, if (asPdf) "hamrah.pdf" else "hamrah.png").also { file ->
                file.outputStream().use { out ->
                    if (!asPdf) {
                        card.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
                        return@use
                    }
                    val document = PdfDocument()
                    val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
                    val scale = min((PAGE_WIDTH - 40f) / WIDTH, (PAGE_HEIGHT - 40f) / card.height)
                    page.canvas.translate((PAGE_WIDTH - WIDTH * scale) / 2, (PAGE_HEIGHT - card.height * scale) / 2)
                    page.canvas.scale(scale, scale)
                    card.draw(page.canvas)
                    document.finishPage(page)
                    document.writeTo(out)
                    document.close()
                }
            }
        }

        fun send(context: Context, file: File) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_SEND).setType(if (file.extension == "pdf") "application/pdf" else "image/png")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newRawUri(null, uri)
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.share)))
        }
    }
}
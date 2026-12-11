package org.skepsun.kototoro.reader.mangatranslate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import kotlin.math.min

/** Paints the Arabic text into the bubbles and hands back a finished page bitmap. */
object TranslateRenderer {

    fun render(source: Bitmap, blocks: List<TranslateBlock>, fillBackground: Boolean): Bitmap {
        val output = source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
        val canvas = Canvas(output)
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 235
        }
        for (block in blocks) {
            if (block.translated.isBlank()) continue
            val left = block.left * output.width
            val top = block.top * output.height
            val right = block.right * output.width
            val bottom = block.bottom * output.height
            val width = right - left
            val height = bottom - top
            if (width < 12f || height < 12f) continue
            if (fillBackground) {
                canvas.drawRoundRect(left, top, right, bottom, 8f, 8f, background)
            }
            drawText(canvas, block.translated, left + 3f, top + 2f, width - 6f, height - 4f)
        }
        return output
    }

    private fun drawText(canvas: Canvas, text: String, left: Float, top: Float, width: Float, height: Float) {
        if (width < 10f || height < 10f) return
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.DEFAULT
            textAlign = Paint.Align.CENTER
        }
        var size = min(height * 0.6f, 42f)
        while (size >= 7f) {
            paint.textSize = size
            val layout = buildLayout(text, paint, width.toInt().coerceAtLeast(1))
            if (layout.height <= height) {
                canvas.save()
                canvas.translate(left, top + (height - layout.height) / 2f)
                layout.draw(canvas)
                canvas.restore()
                return
            }
            size -= 1.5f
        }
    }

    private fun buildLayout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1f)
            .build()
}

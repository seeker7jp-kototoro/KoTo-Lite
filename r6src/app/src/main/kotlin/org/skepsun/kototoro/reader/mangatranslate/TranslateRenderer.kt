package org.skepsun.kototoro.reader.mangatranslate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import kotlin.math.max
import kotlin.math.min

/**
 * Paints the Arabic into the bubbles and hands back a finished page bitmap.
 *
 * Every rectangle arriving here is normalized to the page bitmap (0..1 on both axes), which is the
 * same bitmap this draws on, so the boxes and the text can never be in two different spaces.
 */
object TranslateRenderer {

    /** What was painted, so the reader can report it from the device. */
    data class Report(
        val pageWidth: Int,
        val pageHeight: Int,
        val drawn: Int,
        val total: Int,
        val lastLeft: Int,
        val lastTop: Int,
        val lastRight: Int,
        val lastBottom: Int,
        val lastTextSize: Float,
    )

    fun render(source: Bitmap, blocks: List<TranslateBlock>, fillBackground: Boolean): Pair<Bitmap, Report> {
        val output = source.copy(Bitmap.Config.ARGB_8888, true) ?: source
        val canvas = Canvas(output)
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 255
        }
        var drawn = 0
        var lastLeft = 0
        var lastTop = 0
        var lastRight = 0
        var lastBottom = 0
        var lastSize = 0f
        for (block in blocks) {
            if (block.translated.isBlank()) continue
            val left = block.left * output.width
            val top = block.top * output.height
            val right = block.right * output.width
            val bottom = block.bottom * output.height
            val width = right - left
            val height = bottom - top
            if (width < 12f || height < 12f) continue
            val pad = max(3f, min(width, height) * 0.05f)
            if (fillBackground) {
                // Opaque, and a margin wider than the text so no letter of the original shows
                // around the patch. The patch is still inside the speech bubble.
                val radius = min(width, height) * 0.18f
                canvas.drawRoundRect(
                    left - pad * 0.5f,
                    top - pad * 0.5f,
                    right + pad * 0.5f,
                    bottom + pad * 0.5f,
                    radius,
                    radius,
                    background,
                )
            }
            val size = drawText(canvas, block.translated, left, top, width, height, pad)
            if (size > 0f) {
                drawn++
                lastLeft = left.toInt()
                lastTop = top.toInt()
                lastRight = right.toInt()
                lastBottom = bottom.toInt()
                lastSize = size
            }
        }
        return output to Report(
            pageWidth = output.width,
            pageHeight = output.height,
            drawn = drawn,
            total = blocks.size,
            lastLeft = lastLeft,
            lastTop = lastTop,
            lastRight = lastRight,
            lastBottom = lastBottom,
            lastTextSize = lastSize,
        )
    }

    /**
     * Draws [text] centred inside the box, wrapped right to left, at the largest size that still
     * fits. Returns the size used, or 0 when the box is too small to hold anything.
     */
    private fun drawText(
        canvas: Canvas,
        text: String,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        pad: Float,
    ): Float {
        val innerWidth = width - 2 * pad
        val innerHeight = height - 2 * pad
        if (innerWidth < 8f || innerHeight < 8f) return 0f
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.DEFAULT
            isSubpixelText = true
        }
        val available = innerWidth.toInt().coerceAtLeast(1)
        var size = min(innerHeight * 0.8f, MAX_TEXT_SIZE)
        var fitted: StaticLayout? = null
        while (size >= MIN_TEXT_SIZE) {
            paint.textSize = size
            val candidate = buildLayout(text, paint, available)
            if (candidate.height <= innerHeight) {
                fitted = candidate
                break
            }
            size -= 1f
        }
        val clipped = fitted == null
        val layout = fitted ?: run {
            size = MIN_TEXT_SIZE
            paint.textSize = size
            buildLayout(text, paint, available)
        }
        canvas.save()
        canvas.clipRect(left + pad, top + pad, left + width - pad, top + height - pad)
        canvas.translate(
            left + pad,
            top + pad + if (clipped) 0f else (innerHeight - layout.height) / 2f,
        )
        layout.draw(canvas)
        canvas.restore()
        return size
    }

    private fun buildLayout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1f)
            .build()

    private const val MIN_TEXT_SIZE = 6f
    private const val MAX_TEXT_SIZE = 96f
}

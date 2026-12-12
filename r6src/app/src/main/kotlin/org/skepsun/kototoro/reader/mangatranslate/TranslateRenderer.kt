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
import kotlin.math.max
import kotlin.math.min

/**
 * Paints the Arabic into the bubbles and hands back a finished page bitmap.
 *
 * Every rectangle arriving here is normalized to the page bitmap (0..1 on both axes), which is the
 * same bitmap this draws on, so the boxes and the text can never be in two different spaces.
 *
 * Legibility comes first: the text never shrinks below [MIN_TEXT_SIZE], lines are only broken
 * between words, and the box grows (a little past the bubble if it has to) rather than squashing or
 * clipping the text. A block that cannot be laid out legibly is skipped and left as the original, so
 * a gap is the worst case instead of a row of dots.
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

    private class Placed(
        val layout: StaticLayout,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val size: Float,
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
            // Laid out before anything is painted: a block that cannot be read stays as it was.
            val placed = layoutBlock(block.translated, left, top, right, bottom, pad) ?: continue
            if (fillBackground) {
                val patchLeft = max(0f, placed.left - pad * 0.5f)
                val patchTop = max(0f, placed.top - pad * 0.5f)
                val patchRight = min(output.width.toFloat(), placed.right + pad * 0.5f)
                val patchBottom = min(output.height.toFloat(), placed.bottom + pad * 0.5f)
                val radius = min(patchRight - patchLeft, patchBottom - patchTop) * 0.18f
                canvas.drawRoundRect(patchLeft, patchTop, patchRight, patchBottom, radius, radius, background)
            }
            val boxHeight = placed.bottom - placed.top
            val offsetY = placed.top + pad + max(0f, (boxHeight - 2 * pad - placed.layout.height) / 2f)
            canvas.save()
            canvas.translate(placed.left + pad, offsetY)
            placed.layout.draw(canvas)
            canvas.restore()
            drawn++
            lastLeft = placed.left.toInt()
            lastTop = placed.top.toInt()
            lastRight = placed.right.toInt()
            lastBottom = placed.bottom.toInt()
            lastSize = placed.size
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
     * Fits [text] into the box at the largest size at or above [MIN_TEXT_SIZE], growing the box
     * instead of the text shrinking further. Null when even that is not readable.
     */
    private fun layoutBlock(
        text: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        pad: Float,
    ): Placed? {
        val boxWidth = right - left
        val boxHeight = bottom - top
        if (boxWidth < 8f || boxHeight < 8f) return null
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            // A font that carries Arabic: the platform sans-serif family, shaped by the platform.
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            isSubpixelText = true
        }
        val maxWidth = boxWidth * MAX_OVERFLOW_X
        val maxHeight = boxHeight * MAX_OVERFLOW_Y
        var size = min(boxHeight * 0.85f, MAX_TEXT_SIZE).coerceAtLeast(MIN_TEXT_SIZE)
        while (size >= MIN_TEXT_SIZE) {
            paint.textSize = size
            val longestWord = longestWordWidth(text, paint)
            // One word must never be broken: widen the box for it, and give up if even that is too wide.
            if (longestWord + 2 * pad <= maxWidth) {
                val usedWidth = max(boxWidth, longestWord + 2 * pad + 1f)
                val layoutWidth = (usedWidth - 2 * pad).toInt().coerceAtLeast(1)
                val layout = buildLayout(text, paint, layoutWidth)
                val usedHeight = layout.height + 2 * pad
                if (usedHeight <= maxHeight) {
                    val centerX = (left + right) / 2f
                    val centerY = (top + bottom) / 2f
                    val width = max(boxWidth, usedWidth)
                    val height = max(boxHeight, usedHeight)
                    return Placed(
                        layout = layout,
                        left = centerX - width / 2f,
                        top = centerY - height / 2f,
                        right = centerX + width / 2f,
                        bottom = centerY + height / 2f,
                        size = size,
                    )
                }
            }
            size -= max(1f, size * 0.06f)
        }
        return null
    }

    private fun longestWordWidth(text: String, paint: TextPaint): Float {
        var longest = 0f
        for (word in text.split(' ', '\n', '\t')) {
            if (word.isEmpty()) continue
            val width = paint.measureText(word)
            if (width > longest) longest = width
        }
        return longest
    }

    private fun buildLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            // Room for the diacritics above and below the letters.
            .setLineSpacing(0f, 1.12f)
        builder.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
        builder.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        return builder.build()
    }

    /** Never smaller than this: below it Arabic turns into dots and dashes. */
    private const val MIN_TEXT_SIZE = 12f
    private const val MAX_TEXT_SIZE = 96f

    /** How far a box may grow past the bubble before the block is left untranslated. */
    private const val MAX_OVERFLOW_X = 1.3f
    private const val MAX_OVERFLOW_Y = 2f
}

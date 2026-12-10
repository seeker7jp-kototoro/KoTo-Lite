package org.skepsun.kototoro.reader.lens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** Draws the translated text into the speech bubbles, covering the original lettering. */
internal object LensRenderer {

	fun render(source: Bitmap, blocks: List<Pair<LensTextBlock, String>>): Bitmap {
		val out = source.copy(Bitmap.Config.ARGB_8888, true) ?: source
		val canvas = Canvas(out)
		val background = Paint().apply {
			isAntiAlias = true
			color = Color.WHITE
			style = Paint.Style.FILL
		}
		val textPaint = Paint().apply {
			isAntiAlias = true
			color = Color.BLACK
			textAlign = Paint.Align.CENTER
			typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
		}
		val width = out.width.toFloat()
		val height = out.height.toFloat()
		for ((block, translation) in blocks) {
			val left = block.left.coerceIn(0f, 1f) * width
			val top = block.top.coerceIn(0f, 1f) * height
			val right = block.right.coerceIn(0f, 1f) * width
			val bottom = block.bottom.coerceIn(0f, 1f) * height
			if (right - left < 6f || bottom - top < 6f) {
				continue
			}
			val rect = RectF(left, top, right, bottom)
			rect.inset(-(rect.width() * 0.02f), -(rect.height() * 0.10f))
			val radius = rect.height() * 0.14f
			canvas.drawRoundRect(rect, radius, radius, background)
			drawFitted(canvas, translation, rect, textPaint)
		}
		return out
	}

	private fun drawFitted(canvas: Canvas, text: String, rect: RectF, paint: Paint) {
		val padding = rect.height() * 0.05f
		val maxWidth = rect.width() - padding * 2f
		val maxHeight = rect.height() - padding * 2f
		if (maxWidth <= 4f || maxHeight <= 4f) {
			return
		}
		var size = rect.height() * 0.55f
		while (size >= 7f) {
			paint.textSize = size
			val lines = wrap(text, maxWidth, paint)
			val lineHeight = size * 1.18f
			if (lines.isNotEmpty() && lines.size * lineHeight <= maxHeight) {
				var baseline = rect.top + padding + size
				for (line in lines) {
					canvas.drawText(line, rect.centerX(), baseline, paint)
					baseline += lineHeight
				}
				return
			}
			size *= 0.88f
		}
	}

	private fun wrap(text: String, maxWidth: Float, paint: Paint): List<String> {
		val words = text.split(' ', '\n').filter { it.isNotEmpty() }
		if (words.isEmpty()) {
			return emptyList()
		}
		val lines = ArrayList<String>()
		val current = StringBuilder()
		for (word in words) {
			val candidate = if (current.isEmpty()) word else current.toString() + " " + word
			if (current.isEmpty() || paint.measureText(candidate) <= maxWidth) {
				current.setLength(0)
				current.append(candidate)
			} else {
				lines.add(current.toString())
				current.setLength(0)
				current.append(word)
			}
		}
		if (current.isNotEmpty()) {
			lines.add(current.toString())
		}
		return lines
	}
}

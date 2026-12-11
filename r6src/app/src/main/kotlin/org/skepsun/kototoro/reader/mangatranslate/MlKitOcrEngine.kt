package org.skepsun.kototoro.reader.mangatranslate

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * On-device text detection with ML Kit. The page image never leaves the phone; only the text that
 * comes out of here goes to the translation endpoint.
 *
 * ML Kit splits a bubble into several blocks when its line spacing changes, which used to send half
 * sentences to the translator. Lines are grouped into one paragraph per bubble here, so each bubble
 * is translated as a whole sentence and drawn as one wrapped block.
 */
class MlKitOcrEngine : OcrEngine {

    override val id: String = "mlkit"

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun read(bitmap: Bitmap, language: String): List<TranslateBlock> =
        withContext(Dispatchers.IO) {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = Tasks.await(recognizer.process(image), 60, TimeUnit.SECONDS)
            val width = bitmap.width.toFloat()
            val height = bitmap.height.toFloat()
            if (width <= 0f || height <= 0f) return@withContext emptyList()

            val lines = ArrayList<Line>()
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val box = line.boundingBox ?: continue
                    val text = line.text.trim()
                    if (text.length < 2 || text.none { it.isLetterOrDigit() }) continue
                    lines.add(
                        Line(
                            text = text,
                            left = box.left.toFloat(),
                            top = box.top.toFloat(),
                            right = box.right.toFloat(),
                            bottom = box.bottom.toFloat(),
                        ),
                    )
                }
            }
            if (lines.isEmpty()) return@withContext emptyList()
            lines.sortWith(compareBy({ it.top }, { it.left }))

            val paragraphs = ArrayList<MutableList<Line>>()
            var current = ArrayList<Line>()
            for (line in lines) {
                val previous = current.lastOrNull()
                if (previous != null && !sameParagraph(previous, line)) {
                    paragraphs.add(current)
                    current = ArrayList()
                }
                current.add(line)
            }
            if (current.isNotEmpty()) paragraphs.add(current)

            paragraphs.mapNotNull { paragraph ->
                val left = paragraph.minOf { it.left }
                val top = paragraph.minOf { it.top }
                val right = paragraph.maxOf { it.right }
                val bottom = paragraph.maxOf { it.bottom }
                if (right - left < 4f || bottom - top < 4f) return@mapNotNull null
                TranslateBlock(
                    original = paragraph.joinToString(" ") { it.text },
                    translated = "",
                    left = (left / width).coerceIn(0f, 1f),
                    top = (top / height).coerceIn(0f, 1f),
                    right = (right / width).coerceIn(0f, 1f),
                    bottom = (bottom / height).coerceIn(0f, 1f),
                )
            }
        }

    /** Two lines belong to the same bubble when they sit right under each other and overlap. */
    private fun sameParagraph(previous: Line, next: Line): Boolean {
        val previousHeight = (previous.bottom - previous.top).coerceAtLeast(1f)
        val nextHeight = (next.bottom - next.top).coerceAtLeast(1f)
        val gap = next.top - previous.bottom
        if (gap < -previousHeight * 0.5f) return false
        if (gap > min(previousHeight, nextHeight) * 0.6f) return false
        val overlap = min(previous.right, next.right) - max(previous.left, next.left)
        val narrower = min(previous.right - previous.left, next.right - next.left).coerceAtLeast(1f)
        return overlap / narrower > 0.25f
    }

    private data class Line(
        val text: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    )
}

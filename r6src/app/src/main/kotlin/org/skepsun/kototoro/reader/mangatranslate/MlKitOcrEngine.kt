package org.skepsun.kototoro.reader.mangatranslate

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * On-device text detection with ML Kit. The page image never leaves the phone; only the text
 * that comes out of here goes to the translation endpoint.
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
            val out = ArrayList<TranslateBlock>()
            for (block in result.textBlocks) {
                val box = block.boundingBox ?: continue
                val text = block.lines.joinToString(" ") { it.text }.trim()
                if (text.length < 2 || text.none { it.isLetterOrDigit() }) continue
                val left = (box.left / width).coerceIn(0f, 1f)
                val top = (box.top / height).coerceIn(0f, 1f)
                val right = (box.right / width).coerceIn(0f, 1f)
                val bottom = (box.bottom / height).coerceIn(0f, 1f)
                if (left >= right || top >= bottom) continue
                out += TranslateBlock(
                    original = text,
                    translated = "",
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                )
            }
            out
        }
}

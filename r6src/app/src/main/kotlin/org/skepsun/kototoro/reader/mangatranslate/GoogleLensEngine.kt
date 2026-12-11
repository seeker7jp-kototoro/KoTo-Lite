package org.skepsun.kototoro.reader.mangatranslate

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/**
 * The keyless engine: Lens finds the bubbles on a page, Google Translate turns each one into
 * Arabic. Pure HTTP, no models, no key, no account.
 */
class GoogleLensEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(150, TimeUnit.SECONDS)
        .build()

    private val translateSemaphore = Semaphore(TRANSLATE_CONCURRENCY)

    suspend fun translate(bitmap: Bitmap, source: String, target: String): List<TranslateBlock> =
        withContext(Dispatchers.IO) {
            val tiles = planTiles(bitmap.width, bitmap.height)
            val collected = ArrayList<TranslateBlock>()
            var lastError: Throwable? = null
            var anySucceeded = false
            for (tile in tiles) {
                var region: Bitmap? = null
                var scaled: Bitmap? = null
                try {
                    region = if (tile.y0 == 0 && tile.y1 == bitmap.height) {
                        bitmap
                    } else {
                        Bitmap.createBitmap(bitmap, 0, tile.y0, bitmap.width, tile.y1 - tile.y0)
                    }
                    scaled = scaleDown(region)
                    val jpeg = toJpeg(scaled)
                    val blocks = LensClient.ocr(client, jpeg, scaled.width, scaled.height, source)
                    collected.addAll(mapToPage(blocks, tile, bitmap.height))
                    anySucceeded = true
                } catch (e: Exception) {
                    lastError = e
                } finally {
                    if (scaled != null && scaled !== region) scaled.recycle()
                    if (region != null && region !== bitmap) region.recycle()
                }
            }
            if (!anySucceeded) {
                throw lastError ?: IllegalStateException("Lens found no text")
            }
            val blocks = collected.filter { it.original.isNotBlank() }
            if (blocks.isEmpty()) return@withContext emptyList()
            val translations = translateAll(blocks.map { it.original }.distinct(), source, target)
            val filled = blocks.mapNotNull { block ->
                val translated = translations[block.original]?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                block.copy(translated = translated)
            }
            mergeOverlaps(filled)
        }

    private suspend fun translateAll(
        texts: List<String>,
        source: String,
        target: String,
    ): Map<String, String> = coroutineScope {
        texts.map { text ->
            async(Dispatchers.IO) {
                val translated = runCatching {
                    translateSemaphore.withPermit {
                        GoogleTranslateClient.translate(client, text, source, target)
                    }
                }.getOrNull()
                text to translated.orEmpty()
            }
        }.awaitAll().toMap()
    }

    private fun planTiles(width: Int, height: Int): List<Tile> {
        val scale = minOf(1f, TARGET_WIDTH.toFloat() / width)
        val scaledHeight = height * scale
        if (scaledHeight <= MAX_TILE_HEIGHT) return listOf(Tile(0, height))
        val count = ceil(scaledHeight / MAX_TILE_HEIGHT).toInt().coerceIn(1, MAX_TILES)
        val step = height / count
        val overlap = (step * TILE_OVERLAP).toInt()
        return (0 until count).map { i ->
            val y0 = (i * step - overlap).coerceAtLeast(0)
            val y1 = if (i == count - 1) height else ((i + 1) * step + overlap).coerceAtMost(height)
            Tile(y0, y1)
        }
    }

    private fun scaleDown(source: Bitmap): Bitmap {
        if (source.width <= TARGET_WIDTH) return source
        val ratio = TARGET_WIDTH.toFloat() / source.width
        val height = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, TARGET_WIDTH, height, true)
    }

    private fun toJpeg(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    private fun mapToPage(blocks: List<TranslateBlock>, tile: Tile, pageHeight: Int): List<TranslateBlock> {
        if (tile.y0 == 0 && tile.y1 == pageHeight) return blocks
        val span = (tile.y1 - tile.y0).toFloat()
        val height = pageHeight.toFloat()
        return blocks.map { block ->
            block.copy(
                top = (tile.y0 + block.top * span) / height,
                bottom = (tile.y0 + block.bottom * span) / height,
            )
        }
    }

    /** Two tiles that overlap can report the same bubble twice; keep the larger box once. */
    private fun mergeOverlaps(blocks: List<TranslateBlock>): List<TranslateBlock> {
        if (blocks.size <= 1) return blocks
        val kept = ArrayList<TranslateBlock>(blocks.size)
        for (block in blocks.sortedByDescending { it.width * it.height }) {
            val duplicate = kept.any { other ->
                sameText(other.translated, block.translated) && overlaps(other, block)
            }
            if (!duplicate) kept.add(block)
        }
        return kept
    }

    private fun sameText(a: String, b: String): Boolean {
        val x = a.lowercase().trim()
        val y = b.lowercase().trim()
        if (x.isEmpty() || y.isEmpty()) return false
        return x == y || x.contains(y) || y.contains(x)
    }

    private fun overlaps(a: TranslateBlock, b: TranslateBlock): Boolean {
        val left = maxOf(a.left, b.left)
        val top = maxOf(a.top, b.top)
        val right = minOf(a.right, b.right)
        val bottom = minOf(a.bottom, b.bottom)
        if (left >= right || top >= bottom) return false
        val intersection = (right - left) * (bottom - top)
        val smaller = minOf(a.width * a.height, b.width * b.height)
        return smaller > 0f && intersection / smaller > 0.35f
    }

    private data class Tile(val y0: Int, val y1: Int)

    private companion object {
        const val TARGET_WIDTH = 1080
        const val MAX_TILE_HEIGHT = 1600f
        const val TILE_OVERLAP = 0.04f
        const val MAX_TILES = 20
        const val TRANSLATE_CONCURRENCY = 6
    }
}

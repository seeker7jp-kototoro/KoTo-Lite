package org.skepsun.kototoro.reader.lens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Translates one reader page: Lens reads the lettering, the keyless translate endpoint turns it into
 * the target language, and the result is drawn back into the page. Everything is cached per page.
 */
object LensPageTranslator {

	const val DEFAULT_TARGET = "ar"

	private const val CACHE_VERSION = 1
	private const val MAX_PIXELS = 8_000_000L
	private const val PARALLEL_BLOCKS = 4

	private val client: OkHttpClient by lazy {
		OkHttpClient.Builder()
			.connectTimeout(20, TimeUnit.SECONDS)
			.readTimeout(90, TimeUnit.SECONDS)
			.writeTimeout(90, TimeUnit.SECONDS)
			.build()
	}

	private val pageSlots = Semaphore(2)
	private val blockSlots = Semaphore(PARALLEL_BLOCKS)

	suspend fun translate(
		context: Context,
		pageKey: Long,
		source: Uri,
		target: String = DEFAULT_TARGET,
	): Uri? {
		val file = cachedFile(context, pageKey, target)
		if (file.exists() && file.length() > 0L) {
			return Uri.fromFile(file)
		}
		return pageSlots.withPermit {
			if (file.exists() && file.length() > 0L) {
				return@withPermit Uri.fromFile(file)
			}
			translatePage(context, source, file, target)
		}
	}

	fun cachedFile(context: Context, pageKey: Long, target: String = DEFAULT_TARGET): File =
		File(cacheDir(context), "p${pageKey}_v${CACHE_VERSION}_$target.jpg")

	fun clearCache(context: Context) {
		cacheDir(context).listFiles()?.forEach { it.delete() }
	}

	private suspend fun translatePage(
		context: Context,
		source: Uri,
		target: File,
		language: String,
	): Uri? = withContext(Dispatchers.IO) {
		val bitmap = decode(context, source) ?: return@withContext null
		try {
			val jpeg = toJpeg(bitmap) ?: return@withContext null
			val blocks = runCatching {
				LensOcrClient.recognize(client, jpeg, bitmap.width, bitmap.height)
			}.getOrDefault(emptyList())
			if (blocks.isEmpty() || isAlreadyArabic(blocks)) {
				return@withContext null
			}
			val translated = translateBlocks(blocks, language)
			if (translated.isEmpty()) {
				return@withContext null
			}
			val rendered = LensRenderer.render(bitmap, translated)
			val written = writeJpeg(rendered, target)
			if (rendered !== bitmap) {
				rendered.recycle()
			}
			if (written) Uri.fromFile(target) else null
		} finally {
			if (!bitmap.isRecycled) {
				bitmap.recycle()
			}
		}
	}

	private suspend fun translateBlocks(
		blocks: List<LensTextBlock>,
		target: String,
	): List<Pair<LensTextBlock, String>> = coroutineScope {
		blocks.map { block ->
			async {
				blockSlots.withPermit {
					val text = runCatching {
						KeylessTranslateClient.translate(client, block.text, target)
					}.getOrNull()
					if (text.isNullOrBlank() || text == block.text) {
						null
					} else {
						block to text
					}
				}
			}
		}.awaitAll().filterNotNull()
	}

	private fun cacheDir(context: Context): File = File(context.cacheDir, "lens_translations")

	private fun decode(context: Context, source: Uri): Bitmap? {
		val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		decodeSource(context, source, bounds)
		val width = bounds.outWidth
		val height = bounds.outHeight
		if (width <= 0 || height <= 0) {
			return null
		}
		var sample = 1
		while (width.toLong() / sample * (height.toLong() / sample) > MAX_PIXELS) {
			sample *= 2
		}
		val options = BitmapFactory.Options().apply {
			inSampleSize = sample
			inPreferredConfig = Bitmap.Config.ARGB_8888
		}
		return decodeSource(context, source, options)
	}

	private fun decodeSource(context: Context, source: Uri, options: BitmapFactory.Options): Bitmap? {
		return try {
			when (source.scheme) {
				"file" -> source.path?.let { BitmapFactory.decodeFile(it, options) }
				else -> context.contentResolver.openInputStream(source)?.use {
					BitmapFactory.decodeStream(it, null, options)
				}
			}
		} catch (e: Exception) {
			null
		} catch (e: OutOfMemoryError) {
			null
		}
	}

	private fun toJpeg(bitmap: Bitmap): ByteArray? {
		return try {
			val out = ByteArrayOutputStream()
			bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
			out.toByteArray()
		} catch (e: Exception) {
			null
		}
	}

	private fun writeJpeg(bitmap: Bitmap, target: File): Boolean {
		target.parentFile?.mkdirs()
		return try {
			FileOutputStream(target).use { stream ->
				bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
			}
			target.length() > 0L
		} catch (e: Exception) {
			target.delete()
			false
		}
	}

	private fun isAlreadyArabic(blocks: List<LensTextBlock>): Boolean {
		var arabic = 0
		var letters = 0
		for (block in blocks) {
			for (ch in block.text) {
				if (!ch.isLetter()) {
					continue
				}
				letters++
				if (ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' ||
					ch in '\uFB50'..'\uFDFF' || ch in '\uFE70'..'\uFEFF'
				) {
					arabic++
				}
			}
		}
		return letters > 0 && arabic.toFloat() / letters >= 0.7f
	}
}

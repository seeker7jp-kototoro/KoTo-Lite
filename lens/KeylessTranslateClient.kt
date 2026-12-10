package org.skepsun.kototoro.reader.lens

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder

/** Keyless Google translate endpoint, the same one the translate widget calls. */
internal object KeylessTranslateClient {

	private const val ENDPOINT = "https://translate.googleapis.com/translate_a/single"
	private const val MAX_QUERY_CHARS = 900

	suspend fun translate(
		client: OkHttpClient,
		text: String,
		target: String,
		source: String = "auto",
	): String? = withContext(Dispatchers.IO) {
		val trimmed = text.trim()
		if (trimmed.isEmpty()) {
			return@withContext null
		}
		val parts = splitLongText(trimmed)
		val out = StringBuilder()
		for (part in parts) {
			val translated = translateChunk(client, part, target, source) ?: return@withContext null
			if (out.isNotEmpty()) {
				out.append(' ')
			}
			out.append(translated)
		}
		out.toString().trim().ifEmpty { null }
	}

	private fun splitLongText(text: String): List<String> {
		if (text.length <= MAX_QUERY_CHARS) {
			return listOf(text)
		}
		val parts = ArrayList<String>()
		val current = StringBuilder()
		for (word in text.split(' ')) {
			if (current.isNotEmpty() && current.length + word.length + 1 > MAX_QUERY_CHARS) {
				parts.add(current.toString())
				current.setLength(0)
			}
			if (current.isNotEmpty()) {
				current.append(' ')
			}
			current.append(word)
		}
		if (current.isNotEmpty()) {
			parts.add(current.toString())
		}
		return parts
	}

	private suspend fun translateChunk(
		client: OkHttpClient,
		text: String,
		target: String,
		source: String,
	): String? = withContext(Dispatchers.IO) {
		val url = buildString {
			append(ENDPOINT)
			append("?client=gtx&dt=t&sl=")
			append(source)
			append("&tl=")
			append(target)
			append("&q=")
			append(URLEncoder.encode(text, "UTF-8"))
		}
		val request = Request.Builder()
			.url(url)
			.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
			.build()
		client.newCall(request).execute().use { response ->
			if (!response.isSuccessful) {
				return@withContext null
			}
			parse(response.body.string())
		}
	}

	private fun parse(body: String): String? {
		return try {
			val segments = JSONArray(body).optJSONArray(0) ?: return null
			val out = StringBuilder()
			for (i in 0 until segments.length()) {
				val segment = segments.optJSONArray(i) ?: continue
				out.append(segment.optString(0, ""))
			}
			out.toString().trim().ifEmpty { null }
		} catch (e: Exception) {
			null
		}
	}
}

package org.skepsun.kototoro.reader.mangatranslate

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/** The keyless Google Translate text endpoint, used for the bubbles Lens found. */
internal object GoogleTranslateClient {

    private const val ENDPOINT = "https://translate.googleapis.com/translate_a/single"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    fun translate(client: OkHttpClient, text: String, source: String, target: String): String {
        if (text.isBlank()) return ""
        val url = ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("client", "gtx")
            .addQueryParameter("dt", "t")
            .addQueryParameter("sl", source.ifBlank { "auto" })
            .addQueryParameter("tl", target.ifBlank { "en" })
            .addQueryParameter("q", text)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Google Translate failed: HTTP ${response.code}")
            }
            val root = JSONArray(body)
            val segments = root.optJSONArray(0) ?: return ""
            val sb = StringBuilder()
            for (i in 0 until segments.length()) {
                val segment = segments.optJSONArray(i) ?: continue
                val piece = segment.opt(0) as? String ?: continue
                sb.append(piece)
            }
            return sb.toString().trim()
        }
    }
}

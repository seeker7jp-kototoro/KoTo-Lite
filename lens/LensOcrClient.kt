package org.skepsun.kototoro.reader.lens

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Keyless Lens text recognition. The page image goes up as protobuf, the paragraphs come back with
 * their boxes. Same protocol the Chrome client uses, no account, no API key of the user's.
 */
internal object LensOcrClient {

	private const val ENDPOINT = "https://lensfrontend-pa.googleapis.com/v1/crupload"
	private const val PUBLIC_KEY = "AIzaSyDr2UxVnv_U85AbhhY8XSHSIavUW0DC-sY"
	private const val USER_AGENT =
		"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

	private val protoMediaType = "application/x-protobuf".toMediaType()

	fun buildRequest(jpeg: ByteArray, width: Int, height: Int): ByteArray {
		val payload = LensProto.bytes(1, jpeg)
		val metadata = LensProto.int(1, width.toLong()) + LensProto.int(2, height.toLong())
		val imageData = LensProto.bytes(1, payload) + LensProto.bytes(3, metadata)
		val objectsRequest = LensProto.bytes(3, imageData)
		return LensProto.bytes(1, objectsRequest)
	}

	suspend fun recognize(
		client: OkHttpClient,
		jpeg: ByteArray,
		width: Int,
		height: Int,
	): List<LensTextBlock> = withContext(Dispatchers.IO) {
		val request = Request.Builder()
			.url(ENDPOINT)
			.post(buildRequest(jpeg, width, height).toRequestBody(protoMediaType))
			.header("X-Goog-Api-Key", PUBLIC_KEY)
			.header("User-Agent", USER_AGENT)
			.header("Accept-Language", "en;q=0.9")
			.build()
		client.newCall(request).execute().use { response ->
			if (!response.isSuccessful) {
				return@withContext emptyList()
			}
			parseLensResponse(response.body.bytes())
		}
	}
}

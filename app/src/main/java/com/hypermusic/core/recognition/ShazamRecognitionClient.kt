package com.hypermusic.core.recognition

import com.hypermusic.core.model.RecognizedSongMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ShazamRateLimitException(
    message: String = "Recognition service rate limited",
    val retryAfterSeconds: Long? = null
) : IOException(message)

class ShazamServiceException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * HTTP client for Shazam's discovery endpoint using a dedicated OkHttp client
 * so YouTube-specific interceptors and cookies never leak to third-party requests.
 */
class ShazamRecognitionClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val timestampProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    companion object {
        const val DEFAULT_BASE_URL = "https://amp.shazam.com/discovery/v5"
        internal const val DEFAULT_USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 14; Mobile)"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val LANG_REGEX = Regex("^[a-z]{2}$")
        private val REGION_REGEX = Regex("^[A-Z]{2}$")
        private val YEAR_REGEX = Regex("\\b(19\\d{2}|20\\d{2})\\b")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Queries the recognition service for [signature]. Returns null cleanly on no-match.
     */
    suspend fun identify(
        signature: EncodedAcousticSignature,
        language: String = "en",
        region: String = "US"
    ): RecognizedSongMetadata? {
        val safeLang = language.lowercase(Locale.US).takeIf { LANG_REGEX.matches(it) } ?: "en"
        val safeRegion = region.uppercase(Locale.US).takeIf { REGION_REGEX.matches(it) } ?: "US"
        val uuid1 = UUID.randomUUID().toString().uppercase(Locale.US)
        val uuid2 = UUID.randomUUID().toString().uppercase(Locale.US)
        val url = "$baseUrl/$safeLang/$safeRegion/android/-/tag/$uuid1/$uuid2" +
            "?sync=true&webv3=true&sampling=true&connected=&shazamapiversion=v3&sharehub=true&video=v3"

        val payload = buildJsonObject {
            put("signature", buildJsonObject {
                put("uri", signature.dataUri)
                put("samplems", signature.sampleMs)
            })
            put("timestamp", timestampProvider())
            put("context", buildJsonObject {})
            put("geolocation", buildJsonObject {})
        }.toString()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Content-Language", "${safeLang}_$safeRegion")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            executeAsync(request).use { response ->
                val bodyString = response.body?.string().orEmpty()
                when {
                    response.code == 429 -> {
                        val retryAfterSeconds = response.header("Retry-After")
                            ?.trim()
                            ?.toLongOrNull()
                            ?.takeIf { it > 0L }
                            ?.coerceAtMost(300L)
                        throw ShazamRateLimitException(retryAfterSeconds = retryAfterSeconds)
                    }
                    !response.isSuccessful -> {
                        recognitionError("ShazamRecognitionClient", "Shazam recognition failed with HTTP ${response.code}")
                        throw ShazamServiceException("Shazam HTTP ${response.code}")
                    }
                    bodyString.isBlank() -> {
                        recognitionError("ShazamRecognitionClient", "Shazam recognition returned empty response body")
                        throw ShazamServiceException("Empty Shazam response")
                    }
                    else -> parseResponse(bodyString)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        }
    }

    internal fun parseResponse(jsonBody: String): RecognizedSongMetadata? {
        val root = try {
            json.parseToJsonElement(jsonBody).jsonObject
        } catch (e: Exception) {
            throw ShazamServiceException("Malformed recognition response JSON", e)
        }

        val trackObj = root["track"] as? JsonObject ?: return null
        val title = trackObj.stringValue("title")?.takeIf { it.isNotBlank() } ?: return null
        val artist = trackObj.stringValue("subtitle")?.takeIf { it.isNotBlank() } ?: ""
        val key = trackObj.stringValue("key")?.takeIf { it.isNotBlank() } ?: "${title}_$artist"

        val images = trackObj["images"] as? JsonObject
        val artworkUrl = (images?.stringValue("coverarthq")
            ?: images?.stringValue("coverart")
            ?: images?.stringValue("background"))
            ?.takeIf { it.isNotBlank() }
            ?.let { raw -> if (raw.startsWith("http://")) "https://${raw.removePrefix("http://")}" else raw }

        val (album, releaseYear) = extractSongSectionMetadata(trackObj["sections"] as? JsonArray)

        return RecognizedSongMetadata(
            shazamTrackKey = key,
            title = title.trim(),
            artist = artist.trim(),
            album = album,
            releaseYear = releaseYear,
            artworkUrl = artworkUrl
        )
    }

    private fun extractSongSectionMetadata(sections: JsonArray?): Pair<String?, String?> {
        if (sections == null) return null to null
        var album: String? = null
        var releaseYear: String? = null

        for (element in sections) {
            val section = element as? JsonObject ?: continue
            if (!section.stringValue("type").equals("SONG", ignoreCase = true)) continue
            val metadata = section["metadata"] as? JsonArray ?: continue
            for (metaEl in metadata) {
                val item = metaEl as? JsonObject ?: continue
                val label = item.stringValue("title")?.trim().orEmpty()
                val text = item.stringValue("text")?.trim().orEmpty()
                if (text.isEmpty()) continue
                when {
                    label.equals("Album", ignoreCase = true) && album == null -> album = text
                    label.equals("Released", ignoreCase = true) && releaseYear == null -> {
                        releaseYear = YEAR_REGEX.find(text)?.value ?: text
                    }
                }
            }
        }
        return album to releaseYear
    }

    private fun JsonObject.stringValue(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private suspend fun executeAsync(request: Request): Response = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }
}

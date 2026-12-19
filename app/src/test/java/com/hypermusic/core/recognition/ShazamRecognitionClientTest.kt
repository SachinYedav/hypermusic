package com.hypermusic.core.recognition

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShazamRecognitionClientTest {

    private val dummySignature = EncodedAcousticSignature(
        base64Signature = "AAAA",
        sampleCount = 64_000
    )

    @Test
    fun `parseResponse extracts core metadata and upgrades artwork to HTTPS`() {
        val sampleJson = """
            {
              "matches": [{"id": "m1"}],
              "track": {
                "key": "511234",
                "title": "Blinding Lights",
                "subtitle": "The Weeknd",
                "images": {
                  "coverarthq": "http://is1-ssl.mzstatic.com/image/thumb/cover.jpg"
                },
                "sections": [
                  {
                    "type": "SONG",
                    "metadata": [
                      {"title": "Album", "text": "After Hours"},
                      {"title": "Released", "text": "March 20, 2020"}
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = ShazamRecognitionClient().parseResponse(sampleJson)

        assertNotNull(parsed)
        assertEquals("511234", parsed!!.shazamTrackKey)
        assertEquals("Blinding Lights", parsed.title)
        assertEquals("The Weeknd", parsed.artist)
        assertEquals("After Hours", parsed.album)
        assertEquals("2020", parsed.releaseYear)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/cover.jpg", parsed.artworkUrl)
    }

    @Test
    fun `parseResponse returns null when track object is absent`() {
        assertNull(ShazamRecognitionClient().parseResponse("""{"matches": [], "timestamp": 1234}"""))
    }

    @Test(expected = ShazamServiceException::class)
    fun `parseResponse throws ShazamServiceException on invalid JSON`() {
        ShazamRecognitionClient().parseResponse("{not valid json")
    }

    @Test
    fun `identify sanitizes locale, omits YouTube headers, and parses response`() = runBlocking {
        var capturedUrl = ""
        var capturedOrigin: String? = "sentinel"
        var capturedContentLang: String? = null
        var capturedUserAgent: String? = null

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrl = req.url.toString()
                capturedOrigin = req.header("Origin")
                capturedContentLang = req.header("Content-Language")
                capturedUserAgent = req.header("User-Agent")
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"track":{"key":"12","title":"Kesariya","subtitle":"Arijit Singh"}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            })
            .build()

        val client = ShazamRecognitionClient(httpClient = mockHttp, timestampProvider = { 1700000000000L })
        val result = client.identify(dummySignature, language = "hi", region = "in")

        assertNotNull(result)
        assertEquals("Kesariya", result!!.title)
        assertEquals("Arijit Singh", result.artist)
        assertTrue(capturedUrl.startsWith("https://amp.shazam.com/discovery/v5/hi/IN/android/-/tag/"))
        assertNull(capturedOrigin)
        assertEquals("hi_IN", capturedContentLang)
        assertEquals(ShazamRecognitionClient.DEFAULT_USER_AGENT, capturedUserAgent)
    }

    @Test(expected = ShazamRateLimitException::class)
    fun `identify throws rate limit exception on HTTP 429`() {
        runBlocking {
            val mockHttp = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                })
                .build()

            ShazamRecognitionClient(httpClient = mockHttp).identify(dummySignature)
        }
    }
}

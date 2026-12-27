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
import org.junit.Assert.fail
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

    @Test(expected = ShazamServiceException::class)
    fun `identify throws ShazamServiceException on HTTP 500`() {
        runBlocking {
            val mockHttp = mockClient(code = 500, body = "server error")
            ShazamRecognitionClient(httpClient = mockHttp).identify(dummySignature)
        }
    }

    @Test(expected = ShazamServiceException::class)
    fun `identify throws ShazamServiceException on empty HTTP 200 body`() {
        runBlocking {
            val mockHttp = mockClient(code = 200, body = "   ")
            ShazamRecognitionClient(httpClient = mockHttp).identify(dummySignature)
        }
    }

    @Test
    fun `identify parses Retry-After header on HTTP 429`() = runBlocking {
        val mockHttp = mockClient(code = 429, body = "", retryAfter = "45")
        val error = captureRateLimit(mockHttp)
        assertEquals(45L, error.retryAfterSeconds)
    }

    @Test
    fun `identify clamps huge Retry-After header to 300 seconds`() = runBlocking {
        val mockHttp = mockClient(code = 429, body = "", retryAfter = "9999")
        val error = captureRateLimit(mockHttp)
        assertEquals(300L, error.retryAfterSeconds)
    }

    @Test
    fun `identify leaves retryAfterSeconds null when Retry-After header is invalid or absent`() = runBlocking {
        val invalidError = captureRateLimit(mockClient(code = 429, body = "", retryAfter = "invalid"))
        val absentError = captureRateLimit(mockClient(code = 429, body = "", retryAfter = null))

        assertNull(invalidError.retryAfterSeconds)
        assertNull(absentError.retryAfterSeconds)
    }

    private fun mockClient(code: Int, body: String, retryAfter: String? = null): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val builder = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Mock")
                    .body(body.toResponseBody("application/json".toMediaType()))
                if (retryAfter != null) {
                    builder.header("Retry-After", retryAfter)
                }
                builder.build()
            })
            .build()

    private suspend fun captureRateLimit(mockHttp: OkHttpClient): ShazamRateLimitException {
        try {
            ShazamRecognitionClient(httpClient = mockHttp).identify(dummySignature)
            fail("Expected ShazamRateLimitException")
        } catch (e: ShazamRateLimitException) {
            return e
        }
        error("Unreachable")
    }
}

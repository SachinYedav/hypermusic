package com.hypermusic.core.recognition

import com.hypermusic.core.model.RecognitionStage
import com.hypermusic.core.model.SearchResults
import com.hypermusic.core.model.SongRecognitionError
import com.hypermusic.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SongRecognitionRepositoryTest {

    private class StubEncoder : AcousticSignatureEncoder {
        override fun encode(pcm16kMono: ShortArray): EncodedAcousticSignature =
            EncodedAcousticSignature("AAAA", pcm16kMono.size)
    }

    private fun stubMatcher(): YouTubeTrackMatcher = YouTubeTrackMatcher { _, _ ->
        Result.success(
            SearchResults(
                tracks = listOf(
                    Track(id = "yt_123", title = "Starboy", artist = "The Weeknd", trackType = "song")
                )
            )
        )
    }

    private fun fakeClient(responder: (attempt: Int) -> Pair<Int, String>): ShazamRecognitionClient {
        val count = AtomicInteger(0)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val (code, body) = responder(count.incrementAndGet())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Mock")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        return ShazamRecognitionClient(httpClient = okHttp)
    }

    @Test
    fun `fails fast with OFFLINE without starting capture when disconnected`() = runBlocking {
        val captureStarted = AtomicBoolean(false)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                captureStarted.set(true)
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(),
            recognitionClient = fakeClient { 200 to "{}" },
            trackMatcher = stubMatcher(),
            isOnline = { false },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertFalse(captureStarted.get())
        assertEquals(RecognitionStage.Failed(SongRecognitionError.OFFLINE), stages.last())
    }

    @Test
    fun `cancels capture immediately on first Shazam hit`() = runBlocking {
        val captureCancelled = AtomicBoolean(false)
        val secondWindowEmitted = AtomicBoolean(false)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                try {
                    emit(PcmCaptureEvent.Amplitude(0.5f, 1_500L, 12_000L))
                    emit(PcmCaptureEvent.WindowReady(1, ShortArray(16_000), 3_500L, 12_000L))
                    delay(5_000L)
                    secondWindowEmitted.set(true)
                } catch (ce: CancellationException) {
                    captureCancelled.set(true)
                    throw ce
                }
            }
        }

        val client = fakeClient {
            200 to """{"track":{"key":"7","title":"Starboy","subtitle":"The Weeknd"}}"""
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(),
            recognitionClient = client,
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        val matched = stages.last() as RecognitionStage.Matched
        assertEquals("yt_123", matched.match.matchedTrack?.id)
        assertTrue(captureCancelled.get())
        assertFalse(secondWindowEmitted.get())
    }

    @Test
    fun `retries second window and returns NO_MATCH when all windows miss`() = runBlocking {
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, ShortArray(16_000), 3_500L, 12_000L))
                emit(PcmCaptureEvent.WindowReady(2, ShortArray(16_000), 6_500L, 12_000L))
            }
        }

        val attempts = AtomicInteger(0)
        val client = fakeClient {
            attempts.incrementAndGet()
            200 to """{"matches":[]}"""
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(),
            recognitionClient = client,
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(2, attempts.get())
        assertEquals(RecognitionStage.Failed(SongRecognitionError.NO_MATCH), stages.last())
    }
}

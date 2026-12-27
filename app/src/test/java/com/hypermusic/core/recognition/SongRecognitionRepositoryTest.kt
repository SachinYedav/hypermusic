package com.hypermusic.core.recognition

import com.hypermusic.core.model.RecognitionStage
import com.hypermusic.core.model.SearchResults
import com.hypermusic.core.model.SongRecognitionError
import com.hypermusic.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
import java.io.IOException
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.sin

class SongRecognitionRepositoryTest {

    private class StubEncoder(
        private val hasPeaks: Boolean = true
    ) : AcousticSignatureEncoder {
        val encodeCalls = AtomicInteger(0)
        val releaseCalls = AtomicInteger(0)
        val encodedSampleCounts = mutableListOf<Int>()

        override fun encode(pcm16kMono: ShortArray): EncodedAcousticSignature {
            encodeCalls.incrementAndGet()
            synchronized(encodedSampleCounts) { encodedSampleCounts.add(pcm16kMono.size) }
            return EncodedAcousticSignature("AAAA", pcm16kMono.size, hasPeaks = hasPeaks)
        }

        override fun release() {
            releaseCalls.incrementAndGet()
        }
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

    private fun fakeClient(responder: (attempt: Int) -> Pair<Int, String>): ShazamRecognitionClient =
        fakeClientResponse { attempt, request ->
            val (code, body) = responder(attempt)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("Mock")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }

    private fun fakeClientResponse(
        responder: (attempt: Int, request: okhttp3.Request) -> Response
    ): ShazamRecognitionClient {
        val count = AtomicInteger(0)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                responder(count.incrementAndGet(), chain.request())
            })
            .build()
        return ShazamRecognitionClient(httpClient = okHttp)
    }

    private fun musicLikeWindow(sampleCount: Int = 56_000): ShortArray =
        ShortArray(sampleCount) { i ->
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val envelope = 0.15 + 0.85 * 0.5 * (1.0 + sin(2.0 * PI * 0.8 * t))
            val harmonic = 0.45 * sin(2.0 * PI * 440.0 * t) +
                0.35 * sin(2.0 * PI * 880.0 * t) +
                0.20 * sin(2.0 * PI * 1_320.0 * t)
            (harmonic * envelope * 18_000.0)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

    private fun whiteNoiseWindow(sampleCount: Int = 56_000, seed: Long = 42L): ShortArray {
        val rng = Random(seed)
        return ShortArray(sampleCount) { (rng.nextInt(16_001) - 8_000).toShort() }
    }

    private fun clippedWindow(sampleCount: Int = 56_000): ShortArray =
        ShortArray(sampleCount) { i ->
            val t = i.toDouble() / SAMPLE_RATE_HZ
            (65_000.0 * sin(2.0 * PI * 440.0 * t))
                .toInt()
                .coerceIn(-Short.MAX_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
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
                    emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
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
        val attempt1Entered = CompletableDeferred<Unit>()
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
                attempt1Entered.await()
                emit(PcmCaptureEvent.WindowReady(2, musicLikeWindow(), 6_500L, 12_000L))
            }
        }

        val attempts = AtomicInteger(0)
        val client = fakeClient { attempt ->
            attempts.incrementAndGet()
            if (attempt == 1) attempt1Entered.complete(Unit)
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

    @Test
    fun `silent window skips upload and emits NO_SIGNAL`() = runBlocking {
        val encoder = StubEncoder()
        val httpAttempts = AtomicInteger(0)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, ShortArray(56_000), 3_500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = encoder,
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(0, encoder.encodeCalls.get())
        assertEquals(0, httpAttempts.get())
        assertEquals(SongRecognitionError.NO_SIGNAL, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `quiet audio above the near silence gate can reach recognition`() = runBlocking {
        val encoder = StubEncoder()
        val httpAttempts = AtomicInteger(0)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, ShortArray(56_000) { if (it % 8 < 4) 40 else -40 }, 3_500L, 12_000L))
            }
        }
        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = encoder,
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(1, encoder.encodeCalls.get())
        assertEquals(1, httpAttempts.get())
        assertEquals(RecognitionStage.Failed(SongRecognitionError.NO_MATCH), stages.last())
    }

    @Test
    fun `near silent microphone noise skips recognition`() = runBlocking {
        val encoder = StubEncoder()
        val httpAttempts = AtomicInteger(0)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, ShortArray(56_000) { if (it % 8 < 4) 1 else -1 }, 3_500L, 12_000L))
            }
        }
        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = encoder,
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(0, encoder.encodeCalls.get())
        assertEquals(0, httpAttempts.get())
        assertEquals(RecognitionStage.Failed(SongRecognitionError.NO_SIGNAL), stages.last())
    }

    @Test
    fun `peakless signature skips upload and emits NO_SIGNAL`() = runBlocking {
        val encoder = StubEncoder(hasPeaks = false)
        val httpAttempts = AtomicInteger(0)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = encoder,
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(1, encoder.encodeCalls.get())
        assertEquals(0, httpAttempts.get())
        assertEquals(SongRecognitionError.NO_SIGNAL, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `conflated channel drops stale middle window when attempt 1 lookup is slow`() = runBlocking {
        val encoder = StubEncoder()
        val httpAttempts = AtomicInteger(0)
        val attempt1Started = CompletableDeferred<Unit>()
        val releaseAttempt1 = CountDownLatch(1)

        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(56_000), 3_500L, 12_000L))
                attempt1Started.await()
                // Emit stale window 2 and fresh window 3 back-to-back while attempt 1 is blocked.
                emit(PcmCaptureEvent.WindowReady(2, musicLikeWindow(57_000), 6_500L, 12_000L))
                emit(PcmCaptureEvent.WindowReady(3, musicLikeWindow(58_000), 9_500L, 12_000L))
                releaseAttempt1.countDown()
            }
        }

        val client = fakeClient { attempt ->
            httpAttempts.incrementAndGet()
            if (attempt == 1) {
                attempt1Started.complete(Unit)
                assertTrue("Timed out releasing attempt 1", releaseAttempt1.await(5, TimeUnit.SECONDS))
            }
            200 to """{"matches":[]}"""
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = encoder,
            recognitionClient = client,
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        val matchingAttempts = stages.filterIsInstance<RecognitionStage.Matching>().map { it.attempt }

        assertEquals(2, httpAttempts.get())
        assertEquals(listOf(56_000, 58_000), encoder.encodedSampleCounts)
        assertEquals(listOf(1, 3), matchingAttempts)
        assertEquals(SongRecognitionError.NO_MATCH, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `single transient IOException on attempt 1 continues and succeeds on attempt 2`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val attempt1Entered = CompletableDeferred<Unit>()
        val window2Emitted = CountDownLatch(1)
        val keepCaptureAlive = CompletableDeferred<Unit>()
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
                attempt1Entered.await()
                emit(PcmCaptureEvent.WindowReady(2, musicLikeWindow(), 6_500L, 12_000L))
                window2Emitted.countDown()
                // Hold captureJob active so repository treats the first IOException as transient.
                keepCaptureAlive.await()
            }
        }

        val client = fakeClientResponse { attempt, request ->
            httpAttempts.incrementAndGet()
            if (attempt == 1) {
                attempt1Entered.complete(Unit)
                assertTrue("Timed out emitting window 2", window2Emitted.await(5, TimeUnit.SECONDS))
                throw IOException("transient timeout")
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"track":{"key":"7","title":"Starboy","subtitle":"The Weeknd"}}"""
                    .toResponseBody("application/json".toMediaType()))
                .build()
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
        assertEquals(2, httpAttempts.get())
        assertEquals("yt_123", matched.match.matchedTrack?.id)
    }

    @Test
    fun `consecutive IOExceptions emit NETWORK_ERROR`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val attempt1Entered = CompletableDeferred<Unit>()
        val window2Emitted = CountDownLatch(1)
        val keepCaptureAlive = CompletableDeferred<Unit>()
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
                attempt1Entered.await()
                emit(PcmCaptureEvent.WindowReady(2, musicLikeWindow(), 6_500L, 12_000L))
                window2Emitted.countDown()
                keepCaptureAlive.await()
            }
        }

        val client = fakeClientResponse { attempt, _ ->
            httpAttempts.incrementAndGet()
            if (attempt == 1) {
                attempt1Entered.complete(Unit)
                assertTrue("Timed out emitting window 2", window2Emitted.await(5, TimeUnit.SECONDS))
            }
            throw IOException("connection reset")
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
        val failed = stages.last() as RecognitionStage.Failed
        assertEquals(2, httpAttempts.get())
        assertEquals(SongRecognitionError.NETWORK_ERROR, failed.error)
    }

    @Test
    fun `HTTP 429 emits RATE_LIMITED with retryAfterSeconds`() = runBlocking {
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
            }
        }

        val client = fakeClientResponse { _, request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .header("Retry-After", "42")
                .body("".toResponseBody("text/plain".toMediaType()))
                .build()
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
        val failed = stages.last() as RecognitionStage.Failed
        assertEquals(SongRecognitionError.RATE_LIMITED, failed.error)
        assertEquals(42L, failed.retryAfterSeconds)
    }

    @Test
    fun `uploaded noisy windows returning HTTP no match emit NO_MATCH`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val attempt1Entered = CompletableDeferred<Unit>()
        val encoder = StubEncoder()
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, whiteNoiseWindow(seed = 42L), 3_500L, 12_000L))
                attempt1Entered.await()
                emit(PcmCaptureEvent.WindowReady(2, whiteNoiseWindow(seed = 43L), 6_500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = encoder,
            recognitionClient = fakeClient { attempt ->
                httpAttempts.incrementAndGet()
                if (attempt == 1) attempt1Entered.complete(Unit)
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(2, httpAttempts.get())
        assertEquals(1, encoder.releaseCalls.get())
        assertEquals(SongRecognitionError.NO_MATCH, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `peakless noisy windows emit NOISY_AUDIO`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val encoder = StubEncoder(hasPeaks = false)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, whiteNoiseWindow(seed = 42L), 3_500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = encoder,
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(0, httpAttempts.get())
        assertEquals(1, encoder.releaseCalls.get())
        assertEquals(SongRecognitionError.NOISY_AUDIO, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `mixed GOOD and noisy windows with no match emit NO_MATCH`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val attempt1Entered = CompletableDeferred<Unit>()
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
                attempt1Entered.await()
                emit(PcmCaptureEvent.WindowReady(2, whiteNoiseWindow(), 6_500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(),
            recognitionClient = fakeClient { attempt ->
                httpAttempts.incrementAndGet()
                if (attempt == 1) attempt1Entered.complete(Unit)
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(2, httpAttempts.get())
        assertEquals(SongRecognitionError.NO_MATCH, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `uploaded clipped windows returning HTTP no match emit NO_MATCH`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val attempt1Entered = CompletableDeferred<Unit>()
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, clippedWindow(), 3_500L, 12_000L))
                attempt1Entered.await()
                emit(PcmCaptureEvent.WindowReady(2, clippedWindow(), 6_500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(),
            recognitionClient = fakeClient { attempt ->
                httpAttempts.incrementAndGet()
                if (attempt == 1) attempt1Entered.complete(Unit)
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(2, httpAttempts.get())
        assertEquals(SongRecognitionError.NO_MATCH, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `peakless clipped windows emit AUDIO_CLIPPED`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, clippedWindow(), 3_500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(hasPeaks = false),
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(0, httpAttempts.get())
        assertEquals(SongRecognitionError.AUDIO_CLIPPED, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `amplitude ticks stay Matching while identify lookup is in flight`() = runBlocking {
        val attempt1Started = CompletableDeferred<Unit>()
        val amplitudeSentDuringLookup = CountDownLatch(1)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
                attempt1Started.await()
                emit(PcmCaptureEvent.Amplitude(0.8f, 3_550L, 12_000L))
                amplitudeSentDuringLookup.countDown()
            }
        }

        val client = fakeClient {
            attempt1Started.complete(Unit)
            assertTrue("Timed out sending amplitude", amplitudeSentDuringLookup.await(5, TimeUnit.SECONDS))
            Thread.sleep(30L)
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
        assertTrue(stages.filterIsInstance<RecognitionStage.Listening>().isEmpty())
        assertTrue(stages.filterIsInstance<RecognitionStage.Matching>().any { it.elapsedMs == 3_550L })
    }

    @Test
    fun `transient IOException drains already queued window after capture completes`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val attempt1Started = CompletableDeferred<Unit>()
        val captureFinished = CountDownLatch(1)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
                attempt1Started.await()
                emit(PcmCaptureEvent.WindowReady(2, musicLikeWindow(), 6_500L, 12_000L))
                captureFinished.countDown()
            }
        }

        val client = fakeClientResponse { attempt, request ->
            httpAttempts.incrementAndGet()
            if (attempt == 1) {
                attempt1Started.complete(Unit)
                assertTrue("Timed out finishing capture", captureFinished.await(5, TimeUnit.SECONDS))
                Thread.sleep(30L)
                throw IOException("transient timeout")
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"track":{"key":"7","title":"Starboy","subtitle":"The Weeknd"}}"""
                    .toResponseBody("application/json".toMediaType()))
                .build()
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
        assertEquals(2, httpAttempts.get())
        assertEquals("yt_123", (stages.last() as RecognitionStage.Matched).match.matchedTrack?.id)
    }

    @Test
    fun `HTTP 500 emits SERVICE_ERROR instead of NETWORK_ERROR`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.WindowReady(1, musicLikeWindow(), 3_500L, 12_000L))
                delay(1_000L)
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(),
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                500 to "server error"
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(1, httpAttempts.get())
        assertEquals(SongRecognitionError.SERVICE_ERROR, (stages.last() as RecognitionStage.Failed).error)
    }

    @Test
    fun `zero windows emitted cleanly emits NO_SIGNAL`() = runBlocking {
        val httpAttempts = AtomicInteger(0)
        val capture = object : PcmAudioCapture {
            override fun capture(maxDurationMs: Long, windowScheduleMs: List<Long>): Flow<PcmCaptureEvent> = flow {
                emit(PcmCaptureEvent.Amplitude(0.1f, 500L, 12_000L))
            }
        }

        val repo = SongRecognitionRepository(
            audioCapture = capture,
            signatureEncoder = StubEncoder(),
            recognitionClient = fakeClient {
                httpAttempts.incrementAndGet()
                200 to """{"matches":[]}"""
            },
            trackMatcher = stubMatcher(),
            isOnline = { true },
            localeProvider = { "en" to "US" }
        )

        val stages = repo.recognize().toList()
        assertEquals(0, httpAttempts.get())
        assertEquals(SongRecognitionError.NO_SIGNAL, (stages.last() as RecognitionStage.Failed).error)
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
    }
}

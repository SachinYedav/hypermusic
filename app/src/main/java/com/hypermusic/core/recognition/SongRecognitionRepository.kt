package com.hypermusic.core.recognition

import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.model.RecognitionStage
import com.hypermusic.core.model.SongRecognitionError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

fun interface SongRecognizer {
    fun recognize(): Flow<RecognitionStage>
}

/** Coordinates PCM capture, fingerprinting, Shazam identification, and YouTube Music resolution. */
class SongRecognitionRepository(
    private val audioCapture: PcmAudioCapture,
    private val signatureEncoder: AcousticSignatureEncoder,
    private val recognitionClient: ShazamRecognitionClient,
    private val trackMatcher: YouTubeTrackMatcher,
    private val isOnline: () -> Boolean,
    private val localeProvider: suspend () -> Pair<String, String>,
    private val qualityAnalyzer: AudioSignalQualityAnalyzer = AudioSignalQualityAnalyzer()
) : SongRecognizer {

    override fun recognize(): Flow<RecognitionStage> = channelFlow {
        send(RecognitionStage.Preparing)

        if (!isOnline()) {
            send(RecognitionStage.Failed(SongRecognitionError.OFFLINE))
            return@channelFlow
        }

        val (language, region) = runCatching { localeProvider() }.getOrElse { "en" to "US" }
        // Conflate so slow network calls skip stale windows and process the freshest audio.
        val windows = Channel<PcmCaptureEvent.WindowReady>(Channel.CONFLATED)
        val isResolved = AtomicBoolean(false)

        fun emitFailureOnce(
            error: SongRecognitionError,
            message: String? = null,
            retryAfterSeconds: Long? = null
        ) {
            if (isResolved.compareAndSet(false, true)) {
                trySend(RecognitionStage.Failed(error, message, retryAfterSeconds))
            }
        }

        val latestAmplitudeBits = AtomicInteger(0f.toRawBits())
        val latestElapsedMs = AtomicLong(0L)
        val maxDurationMs = AtomicLong(PcmAudioRecorder.DEFAULT_MAX_DURATION_MS)
        val currentAttempt = AtomicInteger(1)
        val latestEnqueuedAttempt = AtomicInteger(0)
        val isMatchingInFlight = AtomicBoolean(false)

        var sawAnyWindow = false
        var sawUploadedWindow = false
        var sawClipped = false
        var sawNoisy = false
        var sawQuiet = false
        var networkFailureCount = 0
        var lastAttemptWasNetworkError = false
        var lastNetworkErrorMessage: String? = null

        val captureJob = launch(Dispatchers.IO) {
            try {
                audioCapture.capture().collect { event ->
                    if (isResolved.get()) return@collect
                    when (event) {
                        is PcmCaptureEvent.Amplitude -> {
                            latestAmplitudeBits.set(event.level.toRawBits())
                            latestElapsedMs.set(event.elapsedMs)
                            maxDurationMs.set(event.maxDurationMs)
                            val stage = if (isMatchingInFlight.get()) {
                                RecognitionStage.Matching(
                                    amplitude = event.level,
                                    elapsedMs = event.elapsedMs,
                                    maxDurationMs = event.maxDurationMs,
                                    attempt = currentAttempt.get()
                                )
                            } else {
                                RecognitionStage.Listening(
                                    amplitude = event.level,
                                    elapsedMs = event.elapsedMs,
                                    maxDurationMs = event.maxDurationMs,
                                    attempt = currentAttempt.get()
                                )
                            }
                            trySend(stage)
                        }
                        is PcmCaptureEvent.WindowReady -> {
                            currentAttempt.set(event.attempt)
                            latestEnqueuedAttempt.set(event.attempt)
                            windows.trySend(event)
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: MicrophonePermissionDeniedException) {
                emitFailureOnce(SongRecognitionError.PERMISSION_DENIED)
            } catch (e: Exception) {
                if (e is MicrophoneUnavailableException) {
                    recognitionWarn("SongRecognitionRepository", "Microphone capture failed", e)
                } else {
                    recognitionError("SongRecognitionRepository", "Unexpected audio capture error", e)
                }
                emitFailureOnce(SongRecognitionError.MICROPHONE_BUSY_OR_UNAVAILABLE, e.message)
            } finally {
                windows.close()
            }
        }

        try {
            for (window in windows) {
                if (isResolved.get()) break
                sawAnyWindow = true

                val assessment = window.quality ?: qualityAnalyzer.assess(window.samples)
                when (assessment.band) {
                    CaptureQualityBand.GOOD -> Unit
                    CaptureQualityBand.CLIPPED -> sawClipped = true
                    CaptureQualityBand.LOW_BAND_DOMINATED,
                    CaptureQualityBand.LOW_CONTRAST_NOISY -> sawNoisy = true
                    CaptureQualityBand.TOO_QUIET -> sawQuiet = true
                }

                if (qualityAnalyzer.isNearSilence(assessment)) {
                    sawQuiet = true
                    recognitionDebug(
                        "SongRecognitionRepository",
                        "Skipping window attempt=${window.attempt} band=${assessment.band} " +
                            "rmsDbfs=${"%.1f".format(Locale.US, assessment.rmsDbfs)} " +
                            "inBandRmsDbfs=${"%.1f".format(Locale.US, assessment.inBandRmsDbfs)} " +
                            "clipRatio=${"%.3f".format(Locale.US, assessment.clipRatio)} " +
                            "inBandRatio=${"%.3f".format(Locale.US, assessment.inBandEnergyRatio)} " +
                            "spreadDb=${"%.1f".format(Locale.US, assessment.dynamicSpreadDb)}"
                    )
                    continue
                }

                if (!isOnline()) {
                    captureJob.cancel()
                    emitFailureOnce(SongRecognitionError.OFFLINE)
                    return@channelFlow
                }

                isMatchingInFlight.set(true)
                send(
                    RecognitionStage.Matching(
                        amplitude = Float.fromBits(latestAmplitudeBits.get()),
                        elapsedMs = maxOf(latestElapsedMs.get(), window.elapsedMs),
                        maxDurationMs = maxDurationMs.get(),
                        attempt = window.attempt
                    )
                )

                val signature = withContext(Dispatchers.Default) {
                    signatureEncoder.encode(window.samples)
                }

                if (!signature.hasPeaks) {
                    isMatchingInFlight.set(false)
                    sawQuiet = true
                    recognitionDebug(
                        "SongRecognitionRepository",
                        "Skipping peakless signature attempt=${window.attempt} " +
                            "samples=${signature.encodedSampleCount} sampleMs=${signature.sampleMs}"
                    )
                    continue
                }

                val recognized = try {
                    recognitionClient.identify(
                        signature = signature,
                        language = language,
                        region = region
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: ShazamRateLimitException) {
                    captureJob.cancel()
                    emitFailureOnce(
                        error = SongRecognitionError.RATE_LIMITED,
                        message = e.message,
                        retryAfterSeconds = e.retryAfterSeconds
                    )
                    return@channelFlow
                } catch (e: ShazamServiceException) {
                    recognitionWarn("SongRecognitionRepository", "Recognition service error on attempt ${window.attempt}", e)
                    captureJob.cancel()
                    emitFailureOnce(SongRecognitionError.SERVICE_ERROR, e.message)
                    return@channelFlow
                } catch (e: IOException) {
                    isMatchingInFlight.set(false)
                    networkFailureCount++
                    lastAttemptWasNetworkError = true
                    lastNetworkErrorMessage = e.message
                    recognitionWarn("SongRecognitionRepository", "Recognition lookup error on attempt ${window.attempt}", e)
                    if (!isOnline()) {
                        captureJob.cancel()
                        emitFailureOnce(SongRecognitionError.OFFLINE, e.message)
                        return@channelFlow
                    }
                    val hasQueuedWindow = latestEnqueuedAttempt.get() > window.attempt
                    if (networkFailureCount == 1 && (captureJob.isActive || hasQueuedWindow)) {
                        continue
                    }
                    captureJob.cancel()
                    emitFailureOnce(SongRecognitionError.NETWORK_ERROR, e.message)
                    return@channelFlow
                }

                sawUploadedWindow = true
                if (recognized != null) {
                    if (!isResolved.compareAndSet(false, true)) return@channelFlow
                    captureJob.cancel()
                    send(RecognitionStage.Matched(trackMatcher.match(recognized)))
                    return@channelFlow
                } else {
                    isMatchingInFlight.set(false)
                    lastAttemptWasNetworkError = false
                    networkFailureCount = 0
                }
            }

            captureJob.join()
            if (isResolved.get()) return@channelFlow
            when {
                lastAttemptWasNetworkError ->
                    emitFailureOnce(SongRecognitionError.NETWORK_ERROR, lastNetworkErrorMessage)
                sawUploadedWindow ->
                    emitFailureOnce(SongRecognitionError.NO_MATCH)
                sawClipped ->
                    emitFailureOnce(SongRecognitionError.AUDIO_CLIPPED)
                sawNoisy ->
                    emitFailureOnce(SongRecognitionError.NOISY_AUDIO)
                sawQuiet || !sawAnyWindow ->
                    emitFailureOnce(SongRecognitionError.NO_SIGNAL)
                else ->
                    emitFailureOnce(SongRecognitionError.NO_MATCH)
            }
        } finally {
            isMatchingInFlight.set(false)
            windows.close()
            if (captureJob.isActive) captureJob.cancel()
            signatureEncoder.release()
        }
    }
}

internal suspend fun resolveRecognitionLocale(preferencesManager: PreferencesManager): Pair<String, String> {
    val settings = preferencesManager.userSettingsFlow.first()
    val defaultLocale = Locale.getDefault()
    val language = if (settings.contentLanguage == "auto") {
        defaultLocale.language.ifBlank { "en" }
    } else {
        settings.contentLanguage
    }
    val region = if (settings.contentRegion == "auto") {
        defaultLocale.country.ifBlank { "US" }
    } else {
        settings.contentRegion
    }
    return language to region
}

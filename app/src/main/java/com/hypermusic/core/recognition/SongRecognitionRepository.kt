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
    private val localeProvider: suspend () -> Pair<String, String>
) : SongRecognizer {

    override fun recognize(): Flow<RecognitionStage> = channelFlow {
        send(RecognitionStage.Preparing)

        if (!isOnline()) {
            send(RecognitionStage.Failed(SongRecognitionError.OFFLINE))
            return@channelFlow
        }

        val (language, region) = runCatching { localeProvider() }.getOrElse { "en" to "US" }
        val windows = Channel<PcmCaptureEvent.WindowReady>(Channel.UNLIMITED)
        val isResolved = AtomicBoolean(false)

        fun emitFailureOnce(error: SongRecognitionError, message: String? = null) {
            if (isResolved.compareAndSet(false, true)) {
                trySend(RecognitionStage.Failed(error, message))
            }
        }

        var latestAmplitude = 0f
        var latestElapsedMs = 0L
        var maxDurationMs = PcmAudioRecorder.DEFAULT_MAX_DURATION_MS
        var currentAttempt = 1

        val captureJob = launch(Dispatchers.IO) {
            try {
                audioCapture.capture().collect { event ->
                    if (isResolved.get()) return@collect
                    when (event) {
                        is PcmCaptureEvent.Amplitude -> {
                            latestAmplitude = event.level
                            latestElapsedMs = event.elapsedMs
                            maxDurationMs = event.maxDurationMs
                            trySend(
                                RecognitionStage.Listening(
                                    amplitude = event.level,
                                    elapsedMs = event.elapsedMs,
                                    maxDurationMs = event.maxDurationMs,
                                    attempt = currentAttempt
                                )
                            )
                        }
                        is PcmCaptureEvent.WindowReady -> {
                            currentAttempt = event.attempt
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

                if (!isOnline()) {
                    captureJob.cancel()
                    emitFailureOnce(SongRecognitionError.OFFLINE)
                    return@channelFlow
                }

                send(
                    RecognitionStage.Matching(
                        amplitude = latestAmplitude,
                        elapsedMs = maxOf(latestElapsedMs, window.elapsedMs),
                        maxDurationMs = maxDurationMs,
                        attempt = window.attempt
                    )
                )

                val signature = withContext(Dispatchers.Default) {
                    signatureEncoder.encode(window.samples)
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
                    emitFailureOnce(SongRecognitionError.RATE_LIMITED, e.message)
                    return@channelFlow
                } catch (e: IOException) {
                    recognitionWarn("SongRecognitionRepository", "Recognition lookup error on attempt ${window.attempt}", e)
                    captureJob.cancel()
                    val errorType = if (!isOnline()) SongRecognitionError.OFFLINE else SongRecognitionError.NETWORK_ERROR
                    emitFailureOnce(errorType, e.message)
                    return@channelFlow
                }

                if (recognized != null) {
                    isResolved.set(true)
                    captureJob.cancel()
                    send(RecognitionStage.Matched(trackMatcher.match(recognized)))
                    return@channelFlow
                }
            }

            captureJob.join()
            emitFailureOnce(SongRecognitionError.NO_MATCH)
        } finally {
            windows.close()
            if (captureJob.isActive) captureJob.cancel()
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

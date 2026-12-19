package com.hypermusic.feature.search.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

enum class VoiceSearchError {
    NO_SPEECH,
    NETWORK,
    AUDIO_UNAVAILABLE,
    SERVICE_UNAVAILABLE,
    PERMISSION_DENIED,
    UNKNOWN
}

sealed interface SpeechCaptureEvent {
    data object Ready : SpeechCaptureEvent
    data class RmsChanged(val level: Float) : SpeechCaptureEvent
    data class PartialText(val text: String) : SpeechCaptureEvent
    data class FinalResult(val query: String) : SpeechCaptureEvent
    data class Failed(val error: VoiceSearchError) : SpeechCaptureEvent
}

interface SpeechCaptureClient {
    fun isAvailable(): Boolean
    fun start(onEvent: (SpeechCaptureEvent) -> Unit)
    fun stop()
    fun destroy()
}

/**
 * Platform wrapper over Android's [SpeechRecognizer] isolating session lifecycles and RMS mapping.
 * Callers must invoke methods on the main thread, as required by [SpeechRecognizer].
 */
class AndroidSpeechCaptureClient(context: Context) : SpeechCaptureClient {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    private var sessionToken: Long = 0L
    private var sessionEnded: Boolean = true

    override fun isAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(appContext)

    override fun start(onEvent: (SpeechCaptureEvent) -> Unit) {
        tearDownRecognizer()
        if (!isAvailable()) {
            onEvent(SpeechCaptureEvent.Failed(VoiceSearchError.SERVICE_UNAVAILABLE))
            return
        }

        val token = ++sessionToken
        sessionEnded = false

        val instance = try {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        } catch (_: Throwable) {
            sessionEnded = true
            onEvent(SpeechCaptureEvent.Failed(VoiceSearchError.SERVICE_UNAVAILABLE))
            return
        }
        recognizer = instance

        instance.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (!isCurrent(token)) return
                onEvent(SpeechCaptureEvent.Ready)
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) {
                if (!isCurrent(token)) return
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                onEvent(SpeechCaptureEvent.RmsChanged(normalized))
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                if (!isCurrent(token)) return
                sessionEnded = true
                onEvent(SpeechCaptureEvent.Failed(mapSpeechRecognizerError(error)))
            }

            override fun onResults(results: Bundle?) {
                if (!isCurrent(token)) return
                sessionEnded = true
                val query = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { !it.isNullOrBlank() }
                    ?.trim()
                if (!query.isNullOrEmpty()) {
                    onEvent(SpeechCaptureEvent.FinalResult(query))
                } else {
                    onEvent(SpeechCaptureEvent.Failed(VoiceSearchError.NO_SPEECH))
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!isCurrent(token)) return
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { !it.isNullOrBlank() }
                    ?.trim()
                if (!partial.isNullOrEmpty()) {
                    onEvent(SpeechCaptureEvent.PartialText(partial))
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
        }

        try {
            instance.startListening(intent)
        } catch (_: Throwable) {
            if (isCurrent(token)) {
                sessionEnded = true
                tearDownRecognizer()
                onEvent(SpeechCaptureEvent.Failed(VoiceSearchError.SERVICE_UNAVAILABLE))
            }
        }
    }

    override fun stop() {
        tearDownRecognizer()
    }

    override fun destroy() {
        tearDownRecognizer()
    }

    private fun isCurrent(token: Long): Boolean =
        token == sessionToken && !sessionEnded

    private fun tearDownRecognizer() {
        sessionToken++
        sessionEnded = true
        val current = recognizer
        recognizer = null
        if (current != null) {
            runCatching { current.cancel() }
            runCatching { current.destroy() }
        }
    }

    companion object {
        internal fun mapSpeechRecognizerError(error: Int): VoiceSearchError = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceSearchError.NO_SPEECH
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER -> VoiceSearchError.NETWORK
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> VoiceSearchError.AUDIO_UNAVAILABLE
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceSearchError.PERMISSION_DENIED
            SpeechRecognizer.ERROR_CLIENT -> VoiceSearchError.SERVICE_UNAVAILABLE
            else -> VoiceSearchError.UNKNOWN
        }
    }
}

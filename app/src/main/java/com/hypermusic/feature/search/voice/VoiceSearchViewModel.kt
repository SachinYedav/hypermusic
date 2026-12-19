package com.hypermusic.feature.search.voice

import androidx.lifecycle.ViewModel
import com.hypermusic.feature.search.recognition.RecognitionPlaybackHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VoiceSearchUiState {
    data object Idle : VoiceSearchUiState

    data class Listening(
        val partialText: String = "",
        val amplitude: Float = 0f
    ) : VoiceSearchUiState

    data class Recognized(val query: String) : VoiceSearchUiState

    data class Error(val reason: VoiceSearchError) : VoiceSearchUiState
}

/**
 * Coordinates in-app voice search capture using the device's default speech locale
 * while pausing active playback during listening.
 */
class VoiceSearchViewModel(
    private val speechClient: SpeechCaptureClient,
    private val playbackHandler: RecognitionPlaybackHandler
) : ViewModel() {

    private val _uiState = MutableStateFlow<VoiceSearchUiState>(VoiceSearchUiState.Idle)
    val uiState: StateFlow<VoiceSearchUiState> = _uiState.asStateFlow()

    fun startListening() {
        speechClient.stop()
        playbackHandler.pauseIfPlaying()

        _uiState.value = VoiceSearchUiState.Listening()
        speechClient.start { event ->
            when (event) {
                is SpeechCaptureEvent.Ready -> {
                    val current = _uiState.value as? VoiceSearchUiState.Listening
                    _uiState.value = current ?: VoiceSearchUiState.Listening()
                }
                is SpeechCaptureEvent.RmsChanged -> {
                    val current = _uiState.value as? VoiceSearchUiState.Listening ?: return@start
                    _uiState.value = current.copy(amplitude = event.level)
                }
                is SpeechCaptureEvent.PartialText -> {
                    val current = _uiState.value as? VoiceSearchUiState.Listening ?: return@start
                    _uiState.value = current.copy(partialText = event.text)
                }
                is SpeechCaptureEvent.FinalResult -> {
                    _uiState.value = VoiceSearchUiState.Recognized(event.query)
                }
                is SpeechCaptureEvent.Failed -> {
                    _uiState.value = VoiceSearchUiState.Error(event.error)
                }
            }
        }
    }

    fun stopListening() {
        speechClient.stop()
        if (_uiState.value is VoiceSearchUiState.Listening) {
            _uiState.value = VoiceSearchUiState.Idle
        }
    }

    fun finishSessionAndResume() {
        stopListening()
        playbackHandler.resumeIfPausedByUs()
    }

    fun clearPendingResume() {
        playbackHandler.clearPendingResume()
    }

    fun reset() {
        speechClient.stop()
        _uiState.value = VoiceSearchUiState.Idle
    }

    override fun onCleared() {
        speechClient.destroy()
    }
}

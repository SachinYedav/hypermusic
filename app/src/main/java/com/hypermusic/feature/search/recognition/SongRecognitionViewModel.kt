package com.hypermusic.feature.search.recognition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.model.RecognitionStage
import com.hypermusic.core.model.SongRecognitionError
import com.hypermusic.core.model.SongRecognitionMatch
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.recognition.SongRecognizer
import com.hypermusic.core.recognition.recognitionError
import com.hypermusic.core.recognition.recognitionWarn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Playback hook to pause active audio while listening and play a recognized track. */
interface RecognitionPlaybackHandler {
    fun pauseIfPlaying()
    fun resumeIfPausedByUs() = Unit
    fun clearPendingResume() = Unit
    fun playTrack(track: Track)
}

class PlayerRepositoryRecognitionHandler(
    private val playerRepository: PlayerRepository
) : RecognitionPlaybackHandler {
    private var pausedTrackId: String? = null

    override fun pauseIfPlaying() {
        val currentTrackId = playerRepository.currentTrack.value?.id
        if (playerRepository.isPlaying.value) {
            if (pausedTrackId == null && currentTrackId != null) {
                pausedTrackId = currentTrackId
            }
            playerRepository.pause()
        }
    }

    override fun resumeIfPausedByUs() {
        val trackId = pausedTrackId ?: return
        pausedTrackId = null
        if (playerRepository.currentTrack.value?.id == trackId) {
            playerRepository.resume()
        }
    }

    override fun clearPendingResume() {
        pausedTrackId = null
    }

    override fun playTrack(track: Track) {
        pausedTrackId = null
        playerRepository.playTrack(track)
    }
}

sealed interface SongRecognitionUiState {
    data object Idle : SongRecognitionUiState

    data class Listening(
        val amplitude: Float = 0f,
        val elapsedMs: Long = 0L,
        val isMatching: Boolean = false
    ) : SongRecognitionUiState

    data class Matched(
        val match: SongRecognitionMatch
    ) : SongRecognitionUiState

    data class Error(
        val reason: SongRecognitionError,
        val retryAfterSeconds: Long? = null
    ) : SongRecognitionUiState
}

/** Drives the song recognition overlay state machine, playback guard, and match history recording. */
class SongRecognitionViewModel(
    private val recognizer: SongRecognizer,
    private val playbackHandler: RecognitionPlaybackHandler,
    private val onMatchRecorded: suspend (SongRecognitionMatch) -> Unit = {},
    externalScope: CoroutineScope? = null
) : ViewModel() {

    constructor(
        recognizer: SongRecognizer,
        playerRepository: PlayerRepository,
        onMatchRecorded: suspend (SongRecognitionMatch) -> Unit = {}
    ) : this(
        recognizer = recognizer,
        playbackHandler = PlayerRepositoryRecognitionHandler(playerRepository),
        onMatchRecorded = onMatchRecorded
    )

    private val scope: CoroutineScope = externalScope ?: viewModelScope

    private val _uiState = MutableStateFlow<SongRecognitionUiState>(SongRecognitionUiState.Idle)
    val uiState: StateFlow<SongRecognitionUiState> = _uiState.asStateFlow()

    private var activeRecognitionJob: Job? = null

    fun startListening() {
        activeRecognitionJob?.cancel()
        playbackHandler.pauseIfPlaying()

        _uiState.value = SongRecognitionUiState.Listening()
        activeRecognitionJob = scope.launch {
            try {
                recognizer.recognize().collect { stage ->
                    when (stage) {
                        is RecognitionStage.Preparing -> {
                            _uiState.value = SongRecognitionUiState.Listening()
                        }
                        is RecognitionStage.Listening -> {
                            _uiState.value = SongRecognitionUiState.Listening(
                                amplitude = stage.amplitude,
                                elapsedMs = stage.elapsedMs,
                                isMatching = false
                            )
                        }
                        is RecognitionStage.Matching -> {
                            _uiState.value = SongRecognitionUiState.Listening(
                                amplitude = stage.amplitude,
                                elapsedMs = stage.elapsedMs,
                                isMatching = true
                            )
                        }
                        is RecognitionStage.Matched -> {
                            _uiState.value = SongRecognitionUiState.Matched(stage.match)
                            scope.launch {
                                try {
                                    onMatchRecorded(stage.match)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (e: Exception) {
                                    recognitionWarn("SongRecognitionViewModel", "Failed to record recognized match", e)
                                }
                            }
                        }
                        is RecognitionStage.Failed -> {
                            _uiState.value = SongRecognitionUiState.Error(
                                reason = stage.error,
                                retryAfterSeconds = stage.retryAfterSeconds
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                recognitionError("SongRecognitionViewModel", "Unexpected recognition error", e)
                _uiState.value = SongRecognitionUiState.Error(SongRecognitionError.SERVICE_ERROR)
            }
        }
    }

    fun stopListening() {
        activeRecognitionJob?.cancel()
        activeRecognitionJob = null
        if (_uiState.value is SongRecognitionUiState.Listening) {
            _uiState.value = SongRecognitionUiState.Idle
        }
    }

    fun finishSessionAndResume() {
        stopListening()
        playbackHandler.resumeIfPausedByUs()
    }

    fun reset() {
        activeRecognitionJob?.cancel()
        activeRecognitionJob = null
        _uiState.value = SongRecognitionUiState.Idle
    }

    fun playTrack(track: Track) {
        playbackHandler.playTrack(track)
    }

    override fun onCleared() {
        activeRecognitionJob?.cancel()
        super.onCleared()
    }
}

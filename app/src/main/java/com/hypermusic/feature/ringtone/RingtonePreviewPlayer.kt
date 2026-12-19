package com.hypermusic.feature.ringtone

import android.net.Uri
import com.hypermusic.core.player.AudioPreviewPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Wraps [AudioPreviewPlayer] with clipped trim-window tracking and scrubber position polling. */
class RingtonePreviewPlayer(private val audioPreviewPlayer: AudioPreviewPlayer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var uri: Uri? = null
    private var startMs = 0L
    private var endMs = 30_000L

    val isPlaying: StateFlow<Boolean> = audioPreviewPlayer.state
        .map { it.isPlaying }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val _position = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _position.asStateFlow()

    val error: StateFlow<String?> = audioPreviewPlayer.state
        .map { state ->
            state.errorMessage?.let {
                "Preview is unavailable for this audio. You can still try saving the clip."
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            while (isActive) {
                if (audioPreviewPlayer.playWhenReady || isPlaying.value) {
                    _position.value = (startMs + audioPreviewPlayer.currentPositionMs).coerceIn(startMs, endMs)
                }
                delay(50) // UI only. The media source enforces the audible boundary.
            }
        }
    }

    fun prepare(uri: Uri, startMs: Long, endMs: Long) {
        this.uri = uri
        this.startMs = startMs
        this.endMs = endMs
        _position.value = startMs
    }

    fun updateRange(startMs: Long, endMs: Long) {
        if (this.startMs == startMs && this.endMs == endMs) return
        pause()
        audioPreviewPlayer.resetSource()
        this.startMs = startMs
        this.endMs = endMs
        _position.value = startMs
    }

    fun togglePlayPause(startMs: Long, endMs: Long) {
        updateRange(startMs, endMs)
        if (audioPreviewPlayer.playWhenReady) {
            pause()
        } else {
            val targetUri = uri ?: return
            val seekOffset = AudioPreviewPlayer.clipSeekOffsetMs(_position.value, startMs, endMs)
            audioPreviewPlayer.playClip(
                uri = targetUri,
                startMs = startMs,
                endMs = endMs,
                initialSeekOffsetMs = seekOffset,
                repeat = true,
                fadeInMs = 0L
            )
        }
    }

    fun seekTo(positionMs: Long) {
        val position = AudioPreviewPlayer.clampClipSeekTargetMs(positionMs, startMs, endMs)
        audioPreviewPlayer.seekTo(position - startMs)
        _position.value = position
    }

    fun pause() {
        audioPreviewPlayer.pause()
    }

    fun release() {
        audioPreviewPlayer.release()
        scope.cancel()
    }
}

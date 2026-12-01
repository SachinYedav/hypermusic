@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.hypermusic.feature.ringtone

import android.content.Context
import android.net.Uri
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import com.hypermusic.core.player.PlayerRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class RingtonePreviewPlayer(private val context: Context, private val mainPlayer: PlayerRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var uri: Uri? = null
    private var startMs = 0L
    private var endMs = 30_000L
    private val _playing = MutableStateFlow(false)
    val isPlaying = _playing.asStateFlow()
    private val _position = MutableStateFlow(0L)
    val positionMs = _position.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    init {
        scope.launch {
            combine(mainPlayer.isPlaying, mainPlayer.playbackState) { playing, state -> playing || state == Player.STATE_BUFFERING }
                .collect { active -> if (active && player?.playWhenReady == true) pause() }
        }
        scope.launch {
            while (isActive) {
                player?.let { _position.value = (startMs + it.currentPosition).coerceIn(startMs, endMs) }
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
        player?.release()
        player = null
        this.startMs = startMs
        this.endMs = endMs
        _position.value = startMs
    }

    private fun createPlayer(): ExoPlayer {
        return ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).build().also { exo ->
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
                exo.repeatMode = Player.REPEAT_MODE_ONE
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { _playing.value = isPlaying }
                    override fun onPlayerError(error: PlaybackException) {
                        _error.value = "Preview is unavailable for this audio. You can still try saving the clip."
                        pause()
                    }
                })
                exo.setMediaItem(MediaItem.Builder().setUri(checkNotNull(uri)).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()).build())
                exo.prepare()
                exo.seekTo((_position.value - startMs).coerceIn(0, endMs - startMs - 1))
                player = exo
            }
    }

    fun togglePlayPause(startMs: Long, endMs: Long) {
        updateRange(startMs, endMs)
        if (player?.playWhenReady == true) pause() else {
            mainPlayer.pause()
            _error.value = null
            val exo = player ?: createPlayer()
            if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
            exo.play()
        }
    }
    fun seekTo(positionMs: Long) {
        val position = positionMs.coerceIn(startMs, endMs - 1)
        player?.seekTo(position - startMs)
        _position.value = position
    }
    fun pause() { player?.pause(); _playing.value = false }
    fun release() { player?.release(); player = null; scope.cancel() }
}

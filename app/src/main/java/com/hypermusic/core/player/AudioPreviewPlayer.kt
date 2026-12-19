@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.hypermusic.core.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.hypermusic.core.data.repository.DownloadAvailability
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Immutable
data class PreviewPlaybackState(
    val activeTrackId: String? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Lightweight, screen-scoped audio player for ephemeral previews (recap storyboards, clip trimmers)
 * that leaves the main playback queue, notification, widgets, and listening history untouched.
 */
class AudioPreviewPlayer(
    context: Context,
    private val mainPlayer: PlayerRepository,
    private val preferences: PreferencesManager,
    private val musicService: MusicService,
    private val downloads: DownloadAvailability
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var player: ExoPlayer? = null
    private var released = false
    private var activeSourceKey: String? = null
    private var ignoreMainActiveUntilMs = 0L
    private var pausedMainTrackId: String? = null
    private var pendingFadeInMs = 0L
    private var fadeJob: Job? = null

    private val _state = MutableStateFlow(PreviewPlaybackState())
    val state: StateFlow<PreviewPlaybackState> = _state.asStateFlow()

    val currentPositionMs: Long
        get() = player?.currentPosition?.coerceAtLeast(0L) ?: 0L

    val playWhenReady: Boolean
        get() = player?.playWhenReady == true

    init {
        scope.launch {
            combine(mainPlayer.isPlaying, mainPlayer.playbackState) { playing, pbState ->
                playing || pbState == Player.STATE_BUFFERING
            }
                .distinctUntilChanged()
                .collect { mainActive ->
                    val nowMs = SystemClock.elapsedRealtime()
                    if (
                        shouldClearPausedMainTrack(
                            mainActive = mainActive,
                            nowMs = nowMs,
                            ignoreMainActiveUntilMs = ignoreMainActiveUntilMs
                        )
                    ) {
                        pausedMainTrackId = null
                    }
                    if (
                        shouldPauseOnMainPlayerEvent(
                            mainActive = mainActive,
                            nowMs = nowMs,
                            ignoreMainActiveUntilMs = ignoreMainActiveUntilMs,
                            previewPlayWhenReady = player?.playWhenReady == true
                        )
                    ) {
                        pause()
                    }
                }
        }
    }

    fun playTrack(
        track: Track,
        repeat: Boolean = true,
        fadeInMs: Long = 240L
    ) {
        if (released || track.id.isBlank()) return
        val sourceKey = "track:${track.id}"
        val existing = player
        if (activeSourceKey == sourceKey && existing != null) {
            if (existing.playbackState == Player.STATE_IDLE) {
                prepareAndPlayTrack(existing, track, sourceKey, repeat, fadeInMs)
            } else if (!existing.playWhenReady) {
                resumePrepared(existing, repeat, fadeInMs)
            }
            return
        }

        val exo = ensurePlayer()
        prepareAndPlayTrack(exo, track, sourceKey, repeat, fadeInMs)
    }

    fun playClip(
        uri: Uri,
        startMs: Long,
        endMs: Long,
        initialSeekOffsetMs: Long = 0L,
        repeat: Boolean = true,
        fadeInMs: Long = 0L
    ) {
        if (released) return
        val clipKey = "clip:$uri:$startMs:$endMs"
        val existing = player
        if (activeSourceKey == clipKey && existing != null) {
            resumePrepared(existing, repeat, fadeInMs)
            return
        }

        val exo = ensurePlayer()
        activeSourceKey = clipKey
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build()
            )
            .build()
        _state.value = PreviewPlaybackState(
            activeTrackId = null,
            isPlaying = false,
            isLoading = true,
            errorMessage = null
        )
        pauseMainPlayer()
        prepareVolumeForStart(exo, fadeInMs)
        exo.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exo.setMediaItem(mediaItem)
        exo.prepare()
        exo.seekTo(clipSeekOffsetMs(startMs + initialSeekOffsetMs, startMs, endMs))
        exo.play()
    }

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun pause() {
        fadeJob?.cancel()
        pendingFadeInMs = 0L
        player?.pause()
        _state.update { it.copy(isPlaying = false, isLoading = false) }
    }

    fun stop() {
        clearPlaybackState(releasePlayer = false)
    }

    fun resumeMainIfPausedByUs() {
        val trackId = pausedMainTrackId ?: return
        pausedMainTrackId = null
        if (
            shouldResumeMainPlayer(
                pausedMainTrackId = trackId,
                currentMainTrackId = mainPlayer.currentTrack.value?.id
            )
        ) {
            mainPlayer.resume()
        }
    }

    fun resetSource() {
        clearPlaybackState(releasePlayer = true)
    }

    fun release() {
        if (released) return
        released = true
        clearPlaybackState(releasePlayer = true)
        scope.cancel()
    }

    private fun clearPlaybackState(releasePlayer: Boolean) {
        fadeJob?.cancel()
        pendingFadeInMs = 0L
        activeSourceKey = null
        if (releasePlayer) {
            player?.release()
            player = null
        } else {
            player?.apply {
                stop()
                clearMediaItems()
            }
        }
        _state.value = PreviewPlaybackState()
    }

    private fun resumePrepared(exo: ExoPlayer, repeat: Boolean, fadeInMs: Long) {
        pauseMainPlayer()
        prepareVolumeForStart(exo, fadeInMs)
        exo.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (exo.playbackState == Player.STATE_IDLE) {
            exo.prepare()
        }
        exo.play()
        if (exo.isPlaying && fadeInMs > 0L) startFadeIn(fadeInMs)
    }

    private fun prepareAndPlayTrack(
        exo: ExoPlayer,
        track: Track,
        sourceKey: String,
        repeat: Boolean,
        fadeInMs: Long
    ) {
        activeSourceKey = sourceKey
        val mediaItem = MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(resolveTrackUri(track))
            .build()
        _state.value = PreviewPlaybackState(
            activeTrackId = track.id,
            isPlaying = false,
            isLoading = true,
            errorMessage = null
        )
        pauseMainPlayer()
        prepareVolumeForStart(exo, fadeInMs)
        exo.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exo.setMediaItem(mediaItem)
        exo.prepare()
        exo.play()
    }

    private fun pauseMainPlayer() {
        val activeTrackId = mainPlayer.currentTrack.value?.id
        if (pausedMainTrackId == null && mainPlayer.isPlaying.value && activeTrackId != null) {
            pausedMainTrackId = activeTrackId
        }
        ignoreMainActiveUntilMs = SystemClock.elapsedRealtime() + MAIN_PAUSE_SETTLE_WINDOW_MS
        mainPlayer.pause()
    }

    private fun prepareVolumeForStart(exo: ExoPlayer, fadeInMs: Long) {
        fadeJob?.cancel()
        if (fadeInMs > 0L) {
            pendingFadeInMs = fadeInMs
            exo.volume = 0f
        } else {
            pendingFadeInMs = 0L
            exo.volume = 1f
        }
    }

    private fun startFadeIn(durationMs: Long) {
        val exo = player ?: return
        fadeJob?.cancel()
        if (durationMs <= 0L) {
            exo.volume = 1f
            return
        }
        fadeJob = scope.launch {
            val steps = (durationMs / 16L).toInt().coerceAtLeast(1)
            for (step in 1..steps) {
                if (!isActive || player !== exo) return@launch
                exo.volume = (step.toFloat() / steps.toFloat()).coerceIn(0f, 1f)
                delay(16L)
            }
            if (player === exo) {
                exo.volume = 1f
            }
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }

        val dataSourceFactory = HyperDataSourceFactory(
            context = appContext,
            preferences = preferences,
            music = musicService,
            downloads = downloads
        )
        val mediaSourceFactory = DefaultMediaSourceFactory(appContext)
            .setDataSourceFactory(dataSourceFactory)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 5_000,
                /* maxBufferMs = */ 15_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val trackSelector = DefaultTrackSelector(appContext).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        return ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { exo ->
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (player !== exo) return
                        _state.update {
                            it.copy(
                                isPlaying = isPlaying,
                                isLoading = exo.playbackState == Player.STATE_BUFFERING && !isPlaying
                            )
                        }
                        if (isPlaying && pendingFadeInMs > 0L) {
                            val fadeDuration = pendingFadeInMs
                            pendingFadeInMs = 0L
                            startFadeIn(fadeDuration)
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (player !== exo) return
                        _state.update {
                            it.copy(
                                isLoading = playbackState == Player.STATE_BUFFERING && !exo.isPlaying,
                                isPlaying = exo.isPlaying
                            )
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (player !== exo) return
                        fadeJob?.cancel()
                        pendingFadeInMs = 0L
                        exo.pause()
                        _state.update {
                            it.copy(
                                isPlaying = false,
                                isLoading = false,
                                errorMessage = error.message ?: "Preview unavailable"
                            )
                        }
                    }
                })
                player = exo
            }
    }

    internal companion object {
        const val MAIN_PAUSE_SETTLE_WINDOW_MS = 350L

        fun resolveTrackUri(track: Track): String =
            if (track.isDeviceOrigin()) track.id else "hyper://${track.id}/audio"

        fun shouldClearPausedMainTrack(
            mainActive: Boolean,
            nowMs: Long,
            ignoreMainActiveUntilMs: Long
        ): Boolean =
            mainActive && nowMs >= ignoreMainActiveUntilMs

        fun shouldResumeMainPlayer(
            pausedMainTrackId: String?,
            currentMainTrackId: String?
        ): Boolean =
            pausedMainTrackId != null && pausedMainTrackId == currentMainTrackId

        fun shouldPauseOnMainPlayerEvent(
            mainActive: Boolean,
            nowMs: Long,
            ignoreMainActiveUntilMs: Long,
            previewPlayWhenReady: Boolean
        ): Boolean =
            mainActive && previewPlayWhenReady && nowMs >= ignoreMainActiveUntilMs

        fun clipSeekOffsetMs(positionMs: Long, startMs: Long, endMs: Long): Long {
            val safeEnd = endMs.coerceAtLeast(startMs)
            val maxOffset = (safeEnd - startMs - 1L).coerceAtLeast(0L)
            return (positionMs - startMs).coerceIn(0L, maxOffset)
        }

        fun clampClipSeekTargetMs(positionMs: Long, startMs: Long, endMs: Long): Long {
            val safeEnd = endMs.coerceAtLeast(startMs)
            return positionMs.coerceIn(startMs, (safeEnd - 1L).coerceAtLeast(startMs))
        }
    }
}

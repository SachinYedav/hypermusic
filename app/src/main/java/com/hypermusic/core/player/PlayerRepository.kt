@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.hypermusic.core.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.data.repository.PlaybackStateStore
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import com.hypermusic.core.model.isDeviceUri
import com.hypermusic.core.model.isVideoCapable
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.ArtworkUrlResolver
import com.hypermusic.core.utils.ColorExtractor
import coil.Coil
import coil.request.ImageRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.hypermusic.core.lyrics.LyricsDiskCache
import com.hypermusic.core.lyrics.LyricsTranslationService

@androidx.compose.runtime.Immutable
data class PlaybackPositionSample(
    val trackId: String? = null,
    val positionMs: Long = 0L,
    val capturedAtNanos: Long = 0L,
    val playbackSpeed: Float = 1f,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val discontinuitySeq: Long = 0L
)

data class QueuePresentation(
    val tracks: List<Track> = emptyList(),
    val currentEntryId: String? = null,
    val previousTrack: Track? = null,
    val nextTrack: Track? = null,
    val source: PlaybackSource? = null,
    val radioChips: List<RadioChip> = emptyList(),
    val station: Boolean = false
)

class PlayerRepository(
    private val context: Context,
    private val musicService: MusicService,
    val sleepTimerManager: SleepTimerManager = SleepTimerManager(),
    private val playbackStateStore: PlaybackStateStore = PlaybackStateStore(context),
    private val lyricsDiskCache: LyricsDiskCache = LyricsDiskCache(context),
    private val lyricsTranslationService: LyricsTranslationService = LyricsTranslationService(),
    private val runtime: PlaybackRuntimeState,
    private val discoveryRepository: DiscoveryRepository
) {

    private val _mediaController = MutableStateFlow<MediaController?>(null)
    val mediaController: StateFlow<MediaController?> = _mediaController.asStateFlow()

    private val controller: MediaController?
        get() = _mediaController.value

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackState = MutableStateFlow(Player.STATE_IDLE)
    val playbackState: StateFlow<Int> = _playbackState.asStateFlow()

    private val _currentQueue = MutableStateFlow<List<Track>>(emptyList())
    val currentQueue: StateFlow<List<Track>> = _currentQueue.asStateFlow()

    private val _queuePresentation = MutableStateFlow(QueuePresentation())
    val queuePresentation: StateFlow<QueuePresentation> = _queuePresentation.asStateFlow()

    private val _currentMediaItemIndex = MutableStateFlow(0)
    val currentMediaItemIndex: StateFlow<Int> = _currentMediaItemIndex.asStateFlow()

    private val _playbackPosition = MutableStateFlow(0L)
    val playbackPosition: StateFlow<Long> = _playbackPosition.asStateFlow()

    private var discontinuitySeq = 0L
    private val _playbackPositionSample = MutableStateFlow(PlaybackPositionSample())
    val playbackPositionSample: StateFlow<PlaybackPositionSample> = _playbackPositionSample.asStateFlow()

    private val _totalDuration = MutableStateFlow(0L)
    val totalDuration: StateFlow<Long> = _totalDuration.asStateFlow()

    private val _shuffleModeEnabled = MutableStateFlow(false)
    val shuffleModeEnabled: StateFlow<Boolean> = _shuffleModeEnabled.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()
    
    private val _playerSheetState = MutableStateFlow(0) // 0: Hidden, 1: Mini, 2: Fullscreen, 3: QueueHalf, 4: QueueFull
    val playerSheetState: StateFlow<Int> = _playerSheetState.asStateFlow()

    fun updatePlayerSheetState(state: Int) {
        _playerSheetState.value = state
    }
    
    private val scope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private var pendingPlaybackAction: (() -> Unit)? = null
    private var reconnectAttempts = 0
    private var released = false
    private var reconnectJob: Job? = null
    private var connectionDeadline: Job? = null
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    enum class Connection { DISCONNECTED, CONNECTING, RESTORING, READY, FAILED }
    private val _connection = MutableStateFlow(Connection.DISCONNECTED)
    val connection: StateFlow<Connection> = _connection.asStateFlow()
    val autoplayStatus: StateFlow<AutoplayStatus> = runtime.autoplay
    private val _isFetchingRadio = MutableStateFlow(false)
    val isFetchingRadio: StateFlow<Boolean> = _isFetchingRadio.asStateFlow()

    val playbackMode: StateFlow<PlaybackModeState> = runtime.mode.asStateFlow()


    private val _activeOverlaySheet = MutableStateFlow(PlayerOverlaySheet.NONE)
    val activeOverlaySheet: StateFlow<PlayerOverlaySheet> = _activeOverlaySheet.asStateFlow()

    private val content = PlayerContentRepository(
        music = musicService,
        disk = lyricsDiskCache,
        translator = lyricsTranslationService,
        discovery = discoveryRepository,
        isOnline = { com.hypermusic.core.utils.NetworkUtils.isConnected(context) }
    )
    val lyricsState: StateFlow<LyricsUiState> = content.lyrics
    val relatedState: StateFlow<RelatedUiState> = content.related
    val isTranslationEnabled: StateFlow<Boolean> = content.translationEnabled
    val isTranslatingLyrics: StateFlow<Boolean> = content.translating
    val targetTranslationLang: StateFlow<String> = content.language

    private val _playerError = MutableStateFlow<String?>(null)
    val playerError: StateFlow<String?> = _playerError.asStateFlow()


    init {
        initializeController()
        scope.launch {
            runtime.queue.collect { queue ->
                val previous = _currentTrack.value?.id
                _currentQueue.value = queue.tracks
                _currentMediaItemIndex.value = queue.currentIndex
                _queuePresentation.value = queue.presentation
                val track = queue.tracks.getOrNull(queue.currentIndex)
                _currentTrack.value = track
                if (previous != track?.id) onTrackChanged(track)
            }
        }
        scope.launch { runtime.error.collect { _playerError.value = it } }
        scope.launch { runtime.autoplay.collect { _isFetchingRadio.value = it is AutoplayStatus.Loading } }
    }

    private fun initializeController() {
        if (released) return
        _connection.value = Connection.CONNECTING
        val token = SessionToken(context, ComponentName(context, HyperMediaService::class.java))
        val future = MediaController.Builder(context, token).setListener(object : MediaController.Listener {
            override fun onDisconnected(controller: MediaController) {
                if (released || this@PlayerRepository.controller !== controller) return
                connectionDeadline?.cancel()
                controller.removeListener(listener)
                _mediaController.value = null
                stopProgressUpdate()
                _connection.value = Connection.DISCONNECTED
                controller.release()
                scheduleReconnect()
            }
        }).buildAsync()
        controllerFuture = future
        connectionDeadline?.cancel()
        connectionDeadline = scope.launch {
            delay(10_000)
            if (controllerFuture !== future || _connection.value == Connection.READY) return@launch
            controllerFuture = null
            controller?.removeListener(listener)
            _mediaController.value = null
            MediaController.releaseFuture(future)
            _connection.value = Connection.FAILED
            _playerError.value = "Playback connection timed out"
            scheduleReconnect()
        }
        future.addListener({
            if (released || controllerFuture !== future) return@addListener
            try {
                val ctrl = future.get()
                _mediaController.value = ctrl
                ctrl.addListener(listener)
                publish(ctrl)
                _connection.value = Connection.RESTORING
                scope.launch {
                    val ready = withTimeoutOrNull(10_000) { runtime.ready.first { it } }
                    if (ready != true) {
                        return@launch
                    }
                    if (controller !== ctrl) return@launch
                    connectionDeadline?.cancel()
                    _connection.value = Connection.READY
                    reconnectAttempts = 0
                    publish(ctrl)
                    val action = pendingPlaybackAction
                    pendingPlaybackAction = null
                    action?.invoke()
                }
            } catch (e: Exception) {
                connectionDeadline?.cancel()
                _connection.value = Connection.FAILED
                _playerError.value = "Unable to connect to playback"
                scheduleReconnect()
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(context))
    }

    private fun scheduleReconnect() {
        if (released || reconnectJob?.isActive == true) return
        if (reconnectAttempts >= 3) { _connection.value = Connection.FAILED; return }
        val attempt = ++reconnectAttempts
        reconnectJob = scope.launch { delay(attempt * 500L); reconnectJob = null; initializeController() }
    }

    fun close() {
        released = true
        pendingPlaybackAction = null
        content.cancel()
        controller?.removeListener(listener)
        controllerFuture?.let(MediaController::releaseFuture)
        _mediaController.value = null
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        _connection.value = Connection.DISCONNECTED
    }

    private val listener by lazy { object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { publish(player) }
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            discontinuitySeq++
            controller?.let { updateProgressImmediate(explicitPositionMs = newPosition.positionMs.coerceAtLeast(0L), player = it) }
        }
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            controller?.let { updateProgressImmediate(player = it) }
        }
    } }

    private fun publish(player: Player) {
        _isPlaying.value = player.isPlaying
        _playbackState.value = if (pendingPlaybackAction != null && player.playbackState == Player.STATE_IDLE)
            Player.STATE_BUFFERING
        else
            player.playbackState
        _shuffleModeEnabled.value = player.shuffleModeEnabled
        _repeatMode.value = player.repeatMode

        updateProgressImmediate()
        if (player.isPlaying) startProgressUpdate() else stopProgressUpdate()
    }

    private fun onTrackChanged(track: Track?) {
        discontinuitySeq++
        content.onTrackChanged()
        updateProgressImmediate(explicitPositionMs = 0L)
        if (track != null) when (_activeOverlaySheet.value) {
            PlayerOverlaySheet.LYRICS -> fetchLyrics(track.id)
            PlayerOverlaySheet.RELATED -> {
                if (track.isDeviceOrigin()) {
                    _activeOverlaySheet.value = PlayerOverlaySheet.NONE
                } else {
                    fetchRelated(track.id)
                }
            }
            else -> {}
        }
    }

    fun isVideoTrack(track: Track): Boolean = track.isVideoCapable()
    private fun startProgressUpdate() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch { while (true) { updateProgressImmediate(); delay(250) } }
    }
    private fun stopProgressUpdate() { progressJob?.cancel(); progressJob = null; updateProgressImmediate() }
    private fun updateProgressImmediate(
        explicitPositionMs: Long? = null,
        player: Player? = controller
    ) {
        val nowNanos = System.nanoTime()
        val pos = (explicitPositionMs ?: player?.currentPosition ?: 0L).coerceAtLeast(0L)
        _playbackPosition.value = pos
        if (player != null) {
            _totalDuration.value = player.duration.takeIf { d -> d > 0 } ?: ((_currentTrack.value?.duration ?: 0) * 1000)
        }
        _playbackPositionSample.value = PlaybackPositionSample(
            trackId = _currentTrack.value?.id,
            positionMs = pos,
            capturedAtNanos = nowNanos,
            playbackSpeed = player?.playbackParameters?.speed?.takeIf { it > 0f } ?: 1f,
            isPlaying = player?.isPlaying == true,
            isBuffering = player?.playbackState == Player.STATE_BUFFERING,
            discontinuitySeq = discontinuitySeq
        )
    }
    private fun submit(command: QueueCommand, onSuccess: ((Int) -> Unit)? = null) {
        val request = QueueRequest(command)
        if (!runtime.commands.trySend(request).isSuccess) {
            _playerError.value = "Playback queue is busy"
            return
        }
        scope.launch {
            try {
                val result = withTimeoutOrNull(25_000) { request.result.await() }
                if (result == null) {
                    request.result.cancel()
                    _playerError.value = "Playback request timed out"
                } else onSuccess?.invoke(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _playerError.value = e.message ?: "Unable to update the queue"
            }
        }
    }

    fun playTrack(track: Track) = playTracks(listOf(track), source = PlaybackSource.single(track))

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int? = null,
        source: PlaybackSource = PlaybackSource(
            PlaybackSource.Kind.QUEUE, tracks.getOrNull(startIndex ?: 0)?.album ?: "Your Queue"
        ),
        requireOfflineWhenDisconnected: Boolean = false
    ) = submit(
        QueueCommand.Load(
            source = source,
            placement = QueuePlacement.PLAY,
            tracks = tracks.toList(),
            startIndex = startIndex,
            requireOfflineWhenDisconnected = requireOfflineWhenDisconnected
        )
    )

    fun playTracksShuffled(
        tracks: List<Track>,
        source: PlaybackSource = PlaybackSource(PlaybackSource.Kind.QUEUE, "Your Queue"),
        requireOfflineWhenDisconnected: Boolean = false
    ) = submit(
        QueueCommand.Load(
            source = source,
            placement = QueuePlacement.SHUFFLE,
            tracks = tracks.toList(),
            requireOfflineWhenDisconnected = requireOfflineWhenDisconnected
        )
    )

    fun queueCollection(
        source: PlaybackSource,
        placement: QueuePlacement,
        localOnly: Boolean = false,
        loadedTracks: List<Track>? = null,
        fallbackTracks: List<Track>? = null,
        requireOfflineWhenDisconnected: Boolean = false,
        onSuccess: ((Int) -> Unit)? = null
    ) = submit(
        QueueCommand.Load(
            source = source,
            placement = placement,
            tracks = loadedTracks?.toList(),
            localOnly = localOnly,
            fallbackTracks = fallbackTracks?.toList(),
            requireOfflineWhenDisconnected = requireOfflineWhenDisconnected
        ),
        onSuccess
    )

    fun queueTracks(tracks: List<Track>, placement: QueuePlacement, source: PlaybackSource) =
        submit(QueueCommand.Load(source, placement, tracks.toList()))

    fun startMix(
        title: String,
        endpoint: RadioEndpoint,
        seed: Track? = null,
        fallbackTracks: List<Track> = emptyList()
    ) = submit(
        QueueCommand.StartMix(
            PlaybackSource(PlaybackSource.Kind.MIX, title, endpoint.playlistId),
            endpoint,
            seed,
            fallbackTracks.toList()
        )
    )

    fun tuneRadio(endpoint: RadioEndpoint) = submit(QueueCommand.Tune(endpoint))

    fun playQueueEntry(track: Track) { track.queueEntryId?.let { submit(QueueCommand.PlayEntry(it)) } }
    fun moveQueueEntry(entryId: String, beforeEntryId: String?) = submit(QueueCommand.Move(entryId, beforeEntryId))
    fun removeQueueEntry(queueEntryId: String) = submit(QueueCommand.Remove(queueEntryId))
    fun removeTrack(track: Track) { track.queueEntryId?.let { removeQueueEntry(it) } }
    fun removeMediaItem(index: Int) {
        _currentQueue.value.getOrNull(index)?.queueEntryId?.let(::removeQueueEntry)
    }
    fun clearQueue() {
        pendingPlaybackAction = null
        submit(QueueCommand.Clear)
        closeOverlaySheet()
    }
    fun clearSavedPlaybackState() { playbackStateStore.clearState() }
    fun pause() {
        pendingPlaybackAction = null
        if (_connection.value != Connection.READY && _playbackState.value == Player.STATE_BUFFERING) {
            _playbackState.value = Player.STATE_IDLE
        }
        controller?.pause()
    }
    fun resume() {
        val ctrl = controller ?: return
        if (_connection.value != Connection.READY) return
        if (ctrl.currentMediaItem != null && !ctrl.playWhenReady) {
            ctrl.play()
        }
    }
    fun togglePlayPause() {
        val ctrl = controller
        if (_connection.value == Connection.FAILED) {
            pendingPlaybackAction = null
            return
        }
        if (_connection.value != Connection.READY) {
            if (pendingPlaybackAction != null) {
                pendingPlaybackAction = null
                _playbackState.value = Player.STATE_IDLE
            } else {
                pendingPlaybackAction = { _mediaController.value?.let { if (!it.playWhenReady) it.play() } }
                _playbackState.value = Player.STATE_BUFFERING
            }
            return
        }
        if (ctrl == null) {
            pendingPlaybackAction = null
            return
        }
        if (ctrl.playWhenReady) {
            ctrl.pause()
        } else {
            ctrl.play()
        }
    }
    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0)
        discontinuitySeq++
        controller?.seekTo(target)
        updateProgressImmediate(explicitPositionMs = target)
    }
    fun seekRelative(offsetMs: Long) {
        val ctrl = controller ?: return
        seekTo((ctrl.currentPosition + offsetMs).coerceIn(0, _totalDuration.value.coerceAtLeast(0)))
    }
    fun seekForward(offsetMs: Long = 10_000) = seekRelative(offsetMs)
    fun seekBackward(offsetMs: Long = 10_000) = seekRelative(-offsetMs)
    fun skipNext() {
        val ctrl = controller ?: return
        ctrl.seekToNextMediaItem()
        if (!ctrl.playWhenReady) {
            ctrl.play()
        }
    }
    fun skipPrevious() {
        val ctrl = controller ?: return
        ctrl.seekToPreviousMediaItem()
        if (!ctrl.playWhenReady) {
            ctrl.play()
        }
    }
    fun setPlaybackMode(state: PlaybackModeState, target: PlaybackMode) {
        val entry = state.entryId ?: return
        controller?.sendCustomCommand(
            androidx.media3.session.SessionCommand("SET_VIDEO_MODE", android.os.Bundle.EMPTY),
            android.os.Bundle().apply {
                putString("queueEntryId", entry)
                putString("targetMode", target.name)
                putLong("generation", state.generation)
            }
        )
    }

    fun retryPlayback() { clearPlayerError(); controller?.sendCustomCommand(androidx.media3.session.SessionCommand("RETRY_PLAYBACK", android.os.Bundle.EMPTY), android.os.Bundle.EMPTY) }
    fun clearPlayerError() { runtime.error.value = null; _playerError.value = null }
    fun retryAutoplay() { controller?.sendCustomCommand(androidx.media3.session.SessionCommand("RETRY_AUTOPLAY", android.os.Bundle.EMPTY), android.os.Bundle.EMPTY) }
    internal val playbackSpeed = runtime.playbackSpeed.asStateFlow()

    fun setPlaybackSpeed(entryId: String, speed: Float) = submit(QueueCommand.SetPlaybackSpeed(entryId, speed))

    fun toggleShuffle() = submit(QueueCommand.ToggleShuffle)
    fun toggleRepeat() { controller?.let { it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } } }

    suspend fun executeWidgetActionWhenReady(action: () -> Unit): Boolean = withTimeoutOrNull(6_000) {
        connection.first { it == Connection.READY || it == Connection.FAILED }
        if (connection.value != Connection.READY) return@withTimeoutOrNull false
        withContext(Dispatchers.Main) { action() }
        true
    } ?: false

    fun insertNext(track: Track) = queueTracks(listOf(track), QueuePlacement.NEXT, PlaybackSource.single(track))
    fun appendToQueue(track: Track) = queueTracks(listOf(track), QueuePlacement.APPEND, PlaybackSource.single(track))
    fun openLyrics(trackId: String? = null) {
        _activeOverlaySheet.value = PlayerOverlaySheet.LYRICS
        val id = trackId ?: _currentTrack.value?.id ?: return
        fetchLyrics(id)
    }

    fun openRelated(trackId: String? = null) {
        val current = _currentTrack.value
        val id = trackId ?: current?.id ?: return
        if ((current?.id == id && current.isDeviceOrigin()) || isDeviceUri(id)) return
        _activeOverlaySheet.value = PlayerOverlaySheet.RELATED
        fetchRelated(id)
    }

    fun closeOverlaySheet() {
        content.cancel()
        _activeOverlaySheet.value = PlayerOverlaySheet.NONE
    }

    fun fetchLyrics(trackId: String, forceRefresh: Boolean = false) = content.fetchLyrics(trackId, _currentTrack.value, forceRefresh)
    fun fetchRelated(trackId: String, forceRefresh: Boolean = false) {
        val isLocal = _currentTrack.value?.takeIf { it.id == trackId }?.isDeviceOrigin() == true
        content.fetchRelated(trackId, isDeviceLocal = isLocal, force = forceRefresh)
    }
    fun toggleLyricsTranslation() = content.toggleTranslation()
    fun setLyricsTranslationLanguage(langCode: String) = content.setLanguage(langCode)
    fun ensureLyricsTranslated(force: Boolean = false) = content.translate(force)
}

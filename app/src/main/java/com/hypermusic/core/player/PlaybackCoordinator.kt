@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.hypermusic.core.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.net.Uri
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.hypermusic.core.data.repository.*
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.canStartMusicMix
import com.hypermusic.core.model.isDeviceOrigin
import com.hypermusic.core.utils.NetworkUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.util.UUID
import com.hypermusic.core.data.mapper.toDomain
import com.hypermusic.core.data.repository.restoreQueue
import kotlinx.coroutines.channels.Channel

/** Application-owned projection shared by the service runtime and controller client. */
class PlaybackRuntimeState {
    val ready = MutableStateFlow(false)
    val autoplay = MutableStateFlow<AutoplayStatus>(AutoplayStatus.Idle)
    val error = MutableStateFlow<String?>(null)
    internal val playbackSpeed = MutableStateFlow(PlaybackSpeedState())
    internal val mode = MutableStateFlow(PlaybackModeState())
    internal val queue = MutableStateFlow(CommittedQueue())
    internal val commands = Channel<QueueRequest>(64) { it.result.completeExceptionally(CancellationException("Playback stopped")) }
}

/** Owns queue side effects and persistence on the service's player looper, for every controller. */
class PlaybackCoordinator(
    private val context: Context,
    private val player: ExoPlayer,
    private val preferences: PreferencesManager,
    private val music: MusicService,
    private val downloads: DownloadAvailability,
    private val snapshots: PlaybackStateStore,
    private val history: PlaybackHistoryWriter,
    private val timer: SleepTimerManager,
    private val localMedia: LocalMediaRepository,
    private val state: PlaybackRuntimeState
) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var revision = 0L
    private val queueEntries = mutableMapOf<String, QueueEntry>()
    private var source: PlaybackSource? = null
    private var allowExplicit = true
    private var intentGeneration = 0L
    private val commandLane = QueueCommandLane(scope)
    private var commandsJob: Job? = null
    private var released = false
    private var restoring = true
    private var pendingPlay = false
    private var autoplay = false
    private var persistent = true
    private var quality = "normal"
    private var cellularQuality = "same"
    private var saver = false
    private val effectiveQuality: String
        get() = resolveEffectiveStreamQuality(context, quality, cellularQuality, saver)
    private var radio: Job? = null
    private var station: RadioStation? = null
    private var podcastPlaybackSpeed = 1f
    private var radioGeneration = 0L
    private var autoplaySeed: RadioEndpoint? = null
    private var prefetch: Job? = null
    private var prefetchKey: String? = null
    private var track: Track? = null
    private var session = UUID.randomUUID().toString()
    private var activeMs = 0L
    private var lastTick = SystemClock.elapsedRealtime()
    private var wasPlaying = false
    private var historyEpoch = history.generation
    private var trackGeneration = 0L
    private var episodeGeneration = 0L
    private var lastCheckpoint = 0L
    private var lastHistoryFlush = 0L
    private val podcastProgress = PodcastProgressTracker(history.generation)
    private var retriedEntry: String? = null
    private val failures = ConsecutiveFailurePolicy()
    private var recovery: Job? = null
    private var recoveryRevision = 0L
    private var skippedToEntry: String? = null
    private val speedOverrides = mutableMapOf<String, Float>()
    private val modeOverrides = mutableMapOf<String, PlaybackMode>()
    private var modeGeneration = 0L
    private var modeJob: Job? = null
    private var capabilityJob: Job? = null
    private var replacingModeSource = false
    private data class ModeReplacement(val previous: MediaItem, val entryId: String, val generation: Long)
    private var modeReplacement: ModeReplacement? = null

    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            scope.launch { schedulePrefetch(); refreshVideoCapability(force = true) }
        }
        override fun onLost(network: Network) {
            scope.launch { cancelPrefetch(); refreshVideoCapability(force = true) }
        }
    }

    init {
        state.ready.value = false
        player.addListener(this)
        timer.setPauseCallback { cancelRadioLoad(); player.pause() }
        timer.setVolumeChangeCallback { player.volume = it }
        timer.setVolumeProvider { player.volume }
        timer.setIsPlayingProvider { player.isPlaying }
        connectivity.registerDefaultNetworkCallback(networkCallback)
        scope.launch {
            try {
                val settings = preferences.userSettingsFlow.first()
                allowExplicit = settings.allowExplicitContent
                autoplay = settings.isAutoplayEnabled
                persistent = settings.isPersistentQueueEnabled
                podcastPlaybackSpeed = validatedPodcastSpeed(settings.podcastPlaybackSpeed)
                val capturedRevision = revision
                val saved = if (persistent) withContext(Dispatchers.IO) { snapshots.loadState() } else null
                if (revision == capturedRevision && player.mediaItemCount == 0 && saved != null) {
                    val restored = saved.restoreQueue(allowExplicit, autoplay || saved.source?.kind == PlaybackSource.Kind.MIX)
                    modeOverrides.putAll(restored.modeOverrides)
                    source = saved.source
                    station = saved.station?.takeIf { autoplay || source?.kind == PlaybackSource.Kind.MIX }?.let {
                        RadioStation(it.endpoint, source?.kind == PlaybackSource.Kind.MIX, it.tuning).apply {
                            cursor = it.cursor
                            opened = it.opened
                        }
                    }
                    autoplaySeed = station?.endpoint
                    val items = restored.tracks.mapIndexed { index, track ->
                        val origin = saved.origins[track.queueEntryId]
                            ?: if (track.isImplicit) QueueOrigin.STATION else QueueOrigin.SOURCE
                        mediaItem(QueueEntry(track, origin, retained = !track.isImplicit || index == restored.index))
                    }
                    if (items.isNotEmpty()) {
                        player.setMediaItems(items, restored.index, restored.positionMs)
                        if (saved.shuffleModeEnabled) {
                            if (restored.traversal.isNotEmpty()) {
                                player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(restored.traversal.toIntArray(), System.nanoTime()))
                            } else generateAndApplyShuffleOrder()
                        }
                        player.shuffleModeEnabled = saved.shuffleModeEnabled
                    }
                    player.repeatMode = saved.repeatMode.takeIf { it in 0..2 } ?: Player.REPEAT_MODE_OFF
                }
                if (!persistent) snapshots.clearState()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                state.error.value = "Unable to restore playback"
            }
            finally {
                restoring = false
                publishQueue()
                checkpoint()
                state.ready.value = !released
                if (pendingPlay && !released && player.mediaItemCount > 0) {
                    player.prepare()
                    player.play()
                }
                pendingPlay = false
            }
        }
        commandsJob = scope.launch {
            state.ready.first { it }
            for (request in state.commands) dispatch(request)
        }
        scope.launch {
            preferences.userSettingsFlow.collect { settings ->
                allowExplicit = settings.allowExplicitContent
                val changed = quality != settings.streamQuality ||
                    cellularQuality != settings.cellularStreamQuality ||
                    saver != settings.dataSaverEnabled
                quality = settings.streamQuality
                cellularQuality = settings.cellularStreamQuality
                saver = settings.dataSaverEnabled
                val disableAutoplay = autoplay && !settings.isAutoplayEnabled && station?.intentional != true
                autoplay = settings.isAutoplayEnabled
                if (disableAutoplay) {
                    invalidateRadio()
                    val currentId = player.currentMediaItem?.let(::queueTrack)?.queueEntryId
                    removeSuggestions(queueEntries.values.filter { it.pendingSuggestion && it.id != currentId }.map { it.id }.toSet())
                    publishQueue()
                }
                persistent = settings.isPersistentQueueEnabled
                player.skipSilenceEnabled = settings.isSkipSilenceEnabled
                podcastPlaybackSpeed = validatedPodcastSpeed(settings.podcastPlaybackSpeed)
                applyPlaybackSpeed(player.currentMediaItem?.let(::queueTrack))
                if (!persistent) snapshots.clearState() else checkpoint()
                if (changed) cancelPrefetch()
                reconcileQueue()
            }
        }
        scope.launch {
            while (isActive) {
                delay(1_000)
                accrue()
                if (player.isPlaying) {
                    val now = SystemClock.elapsedRealtime()
                    if (persistent && now - lastCheckpoint >= 10_000) {
                        checkpoint()
                    }
                    if (now - lastHistoryFlush >= 10_000) {
                        flushHistory()
                    }
                }
            }
        }
    }

    private fun mediaItem(entry: QueueEntry): MediaItem {
        queueEntries[entry.id] = entry
        val track = entry.display
        val mode = modeOverrides[entry.id] ?: defaultPlaybackMode(track)
        return TrackMediaItemMapper.toMediaItem(track,
            if (track.isDeviceOrigin()) track.id else playbackUri(track, mode).toString())
    }

    internal fun queueTrack(item: MediaItem): Track =
        queueEntries[item.mediaMetadata.extras?.getString("queueEntryId")]?.display ?: TrackMediaItemMapper.fromMediaItem(item)

    private fun publishQueue() {
        val physical = (0 until player.mediaItemCount).map { queueTrack(player.getMediaItemAt(it)) }
        val current = player.currentMediaItem?.let(::queueTrack)
        state.queue.value = CommittedQueue(physical, QueuePresentation(
            tracks = traversal().mapNotNull(physical::getOrNull),
            currentEntryId = current?.queueEntryId,
            previousTrack = physical.getOrNull(player.previousMediaItemIndex),
            nextTrack = physical.getOrNull(player.nextMediaItemIndex),
            source = if (station?.intentional == true) source?.copy(title = station?.title ?: source?.title.orEmpty()) else source,
            radioChips = station?.chips.orEmpty(),
            station = station?.intentional == true
        ), player.currentMediaItemIndex.coerceAtLeast(0))
    }

    private fun playbackUri(track: Track, mode: PlaybackMode, attempt: Long? = null): Uri =
        Uri.Builder().scheme("hyper").authority(track.id).appendPath(mode.sourceType).apply {
            track.queueEntryId?.let { appendQueryParameter("entry", it) }
            if (mode == PlaybackMode.VIDEO && attempt == null) appendQueryParameter("fallback", "audio")
            if (attempt != null) appendQueryParameter("attempt", attempt.toString())
        }.build()

    private fun selectMode(mode: PlaybackMode) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, mode == PlaybackMode.AUDIO).build()
    }

    private fun hasAudioAndVideoTracks(): Boolean =
        player.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO) &&
            player.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)

    private fun supportsVideo(track: Track): Boolean =
        !track.isDeviceOrigin() && !(track.trackType == "song" && track.isAudioTypeConfirmed)

    private fun refreshVideoCapability(force: Boolean = false) {
        val current = track ?: return
        val mode = state.mode.value
        if (!supportsVideo(current) || mode.switchingTo != null) return
        if (hasAudioAndVideoTracks()) {
            capabilityJob?.cancel()
            state.mode.value = mode.copy(video = VideoAvailability.AVAILABLE)
            return
        }
        if (player.playbackState != Player.STATE_READY ||
            (!force && mode.video !in setOf(VideoAvailability.UNKNOWN, VideoAvailability.CHECKING))
        ) return
        if (capabilityJob?.isActive == true && !force) return
        capabilityJob?.cancel()
        state.mode.value = mode.copy(video = VideoAvailability.CHECKING)
        capabilityJob = scope.launch {
            val availability = checkVideo(current)
            if (state.mode.value.accepts(mode.entryId ?: return@launch, mode.generation)) {
                state.mode.value = state.mode.value.copy(video = availability)
            }
        }
    }

    private suspend fun checkVideo(track: Track): VideoAvailability = withContext(Dispatchers.IO) {
        val request = playbackUri(track, PlaybackMode.VIDEO).buildUpon().clearQuery().build()
        try {
            resolvePlaybackSource(context, request, effectiveQuality, downloads, music)
            VideoAvailability.AVAILABLE
        } catch (e: CancellationException) {
            throw e
        } catch (e: VideoUnavailable) {
            e.availability
        } catch (_: Exception) {
            VideoAvailability.FAILED
        }
    }

    fun setPlaybackMode(entryId: String, target: PlaybackMode, expectedGeneration: Long): Boolean {
        val current = track ?: return false
        val mode = state.mode.value
        if (released || !mode.accepts(entryId, expectedGeneration) || !matchesActiveMediaItem(current) ||
            current.isDeviceOrigin() || (target == PlaybackMode.VIDEO && !supportsVideo(current))) return false
        if (mode.switchingTo == target) return true
        cancelRecovery()
        val generation = ++modeGeneration
        capabilityJob?.cancel()
        modeJob?.cancel()
        val isRetryFromFailedVideo = target == PlaybackMode.VIDEO &&
            mode.effective == PlaybackMode.VIDEO &&
            mode.video == VideoAvailability.FAILED &&
            !hasAudioAndVideoTracks()
        if (isRetryFromFailedVideo) {
            failures.reset()
            retriedEntry = null
            state.error.value = null
            StreamUrlCache.remove(current.id)
        }
        state.mode.value = mode.copy(generation = generation, switchingTo = target)
        when (modeChange(target, hasAudioAndVideoTracks())) {
            ModeChange.RENDER_AUDIO -> {
                val replacement = modeReplacement
                modeReplacement = null
                if (replacement != null) replaceModeItem(replacement.previous, target)
                else selectMode(target)
                finishMode(entryId, target)
                return true
            }
            ModeChange.RENDER_VIDEO -> {
                selectMode(target)
                updateEffectiveMode()
                return true
            }
            ModeChange.RESOLVE_VIDEO -> Unit
        }
        modeJob = scope.launch {
            val availability = checkVideo(current)
            if (!state.mode.value.accepts(entryId, generation) || !matchesActiveMediaItem(current)) return@launch
            if (availability != VideoAvailability.AVAILABLE) {
                state.mode.value = state.mode.value.copy(switchingTo = null, video = availability)
                if (isRetryFromFailedVideo && availability == VideoAvailability.FAILED) {
                    state.error.value = "Couldn't load video. Retry or switch to audio."
                }
                return@launch
            }
            val item = player.currentMediaItem ?: return@launch
            modeReplacement = ModeReplacement(item, entryId, generation)
            replaceModeItem(
                item.buildUpon().setUri(playbackUri(current, target, generation)).build(),
                target,
                forcePlay = isRetryFromFailedVideo
            )
            delay(15_000)
            if (modeReplacement?.generation == generation) failModeSwitch()
        }
        return true
    }

    private fun replaceModeItem(item: MediaItem, target: PlaybackMode, forcePlay: Boolean = false) {
        val index = player.currentMediaItemIndex
        val position = player.currentPosition.coerceAtLeast(0)
        val play = forcePlay || player.playWhenReady
        val shuffled = if (player.shuffleModeEnabled) traversalEntries() else emptyList()
        replacingModeSource = true
        try {
            selectMode(target)
            replacePlaybackResource(
                position, play, shuffled,
                replace = { player.replaceMediaItem(index, item) },
                restoreTraversal = ::installTraversal,
                seek = { player.seekTo(index, it) },
                prepare = player::prepare,
                restorePlayIntent = { player.playWhenReady = it }
            )
        } finally {
            replacingModeSource = false
        }
        if (wasPlaying != player.isPlaying) onIsPlayingChanged(player.isPlaying)
        publishQueue()
    }

    private fun finishMode(entryId: String, target: PlaybackMode) {
        modeReplacement = null
        modeJob?.cancel()
        modeOverrides[entryId] = target
        val stateBefore = state.mode.value
        state.mode.value = stateBefore.copy(
            effective = target, switchingTo = null,
            video = if (target == PlaybackMode.VIDEO) VideoAvailability.AVAILABLE else stateBefore.video
        )
        checkpoint()
    }

    private fun abandonModeReplacement() {
        val abandoned = modeReplacement ?: return
        modeReplacement = null
        val index = entries().indexOf(abandoned.entryId)
        if (index < 0 || index == player.currentMediaItemIndex) return
        val shuffled = if (player.shuffleModeEnabled) traversalEntries() else emptyList()
        replacingModeSource = true
        try {
            player.replaceMediaItem(index, abandoned.previous)
            if (shuffled.isNotEmpty()) installTraversal(shuffled)
        } finally {
            replacingModeSource = false
        }
    }

    private fun failModeSwitch() {
        val failed = modeReplacement ?: return
        modeReplacement = null
        modeJob?.cancel()
        player.currentMediaItem?.localConfiguration?.uri?.let(SourceAttempts::find)?.let { source ->
            source.representation?.takeIf { it.hasVideo }?.let { StreamUrlCache.remove(failed.previous.mediaId, it) }
            if (source.completeCopyType == "video") source.cacheKey?.let { key ->
                scope.launch(Dispatchers.IO) { CompleteCopyLookup.invalidateResource(key, context) }
            }
        }
        if (state.mode.value.accepts(failed.entryId, failed.generation)) {
            state.mode.value = state.mode.value.copy(switchingTo = null, video = VideoAvailability.FAILED)
            replaceModeItem(failed.previous, state.mode.value.effective)
        }
    }

    private fun updateEffectiveMode() {
        if (replacingModeSource) return
        val mode = state.mode.value
        val selected = C.TRACK_TYPE_VIDEO !in player.trackSelectionParameters.disabledTrackTypes &&
            player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        if (mode.switchingTo == PlaybackMode.VIDEO) {
            if (selected && player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) {
                mode.entryId?.let { finishMode(it, PlaybackMode.VIDEO) }
            } else if (
                modeReplacement == null &&
                hasAudioAndVideoTracks() &&
                C.TRACK_TYPE_VIDEO !in player.trackSelectionParameters.disabledTrackTypes &&
                player.playbackState in setOf(Player.STATE_IDLE, Player.STATE_ENDED)
            ) {
                mode.entryId?.let { finishMode(it, PlaybackMode.VIDEO) }
            } else if (
                modeReplacement != null &&
                player.playbackState in setOf(Player.STATE_READY, Player.STATE_ENDED) &&
                !hasAudioAndVideoTracks()
            ) {
                failModeSwitch()
            }
            return
        }
        if (player.playbackState != Player.STATE_READY) return
        state.mode.value = mode.copy(effective = if (selected) PlaybackMode.VIDEO else PlaybackMode.AUDIO)
        refreshVideoCapability()
    }
    private fun entries() = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaMetadata.extras?.getString("queueEntryId") ?: player.getMediaItemAt(it).mediaId }

    private fun matchesActiveMediaItem(current: Track?): Boolean {
        current ?: return false
        val activeItem = player.currentMediaItem ?: return false
        val activeEntryId = activeItem.mediaMetadata.extras?.getString("queueEntryId") ?: activeItem.mediaId
        val currentEntryId = current.queueEntryId ?: current.id
        return activeEntryId == currentEntryId
    }

    private fun persistPodcastCommand(command: PodcastProgressTracker.PersistCommand?) {
        command ?: return
        history.saveEpisodeProgress(
            track = command.track,
            positionMs = command.positionMs,
            durationMs = command.durationMs,
            completed = command.completed,
            generation = command.generation,
            forcePersistPosition = command.forcePersistPosition
        )
    }

    /** Called synchronously by the session adapter, before its mutation reaches event callbacks. */
    fun invalidateSelection(clear: Boolean = false) {
        cancelRecovery()
        failures.reset()
        revision++
        pendingPlay = false
        modeJob?.cancel()
        modeJob = null
        capabilityJob?.cancel()
        capabilityJob = null
        modeReplacement = null
        modeGeneration++
        invalidateRadio()
        cancelPrefetch()
        if (clear) {
            track = null
            modeOverrides.clear()
            speedOverrides.clear()
            state.playbackSpeed.value = PlaybackSpeedState()
            state.mode.value = PlaybackModeState(generation = modeGeneration)
            timer.cancel()
            snapshots.clearState()
        }
    }

    fun requestPlay(): Boolean {
        if (restoring) {
            pendingPlay = true
            return false
        }
        failures.reset()
        return true
    }

    private fun cancelRecovery() { recoveryRevision++; recovery?.cancel(); recovery = null }
    fun pauseRequested() { pendingPlay = false; cancelRecovery() }

    fun stopRequested() {
        pauseRequested()
        modeJob?.cancel()
        capabilityJob?.cancel()
        val replacement = modeReplacement
        modeReplacement = null
        state.mode.value = state.mode.value.copy(switchingTo = null, generation = ++modeGeneration)
        if (replacement != null && matchesActiveMediaItem(track)) {
            replaceModeItem(replacement.previous, state.mode.value.effective)
        }
        cancelRadioLoad()
        cancelPrefetch()
    }
    fun retryAutoplay() {
        val active = station ?: return
        val tuning = active.failedTuning
        active.failed = false
        active.failedTuning = null
        if (tuning != null) tune(tuning)
        else if (active.cursor != null && player.repeatMode == Player.REPEAT_MODE_OFF) {
            loadRadio(active, active.tuning ?: active.endpoint, active.cursor, retune = false, reopenOnFailure = true)
        } else reconcileQueue()
    }

    private fun applyPlaybackSpeed(currentTrack: Track?) {
        val entryId = currentTrack?.queueEntryId
        val speed = if (podcastProgress.isTrackedEpisode(currentTrack)) podcastPlaybackSpeed
            else speedOverrides[entryId] ?: 1f
        if (player.playbackParameters.speed != speed && player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
            player.setPlaybackSpeed(speed)
        }
        state.playbackSpeed.value = PlaybackSpeedState(entryId, player.playbackParameters.speed)
    }

    private suspend fun changePlaybackSpeed(entryId: String, speed: Float) {
        val current = player.currentMediaItem?.let(::queueTrack) ?: return
        if (current.queueEntryId != entryId || speed !in playbackSpeedPresets ||
            !player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)
        ) return

        if (podcastProgress.isTrackedEpisode(current)) {
            podcastPlaybackSpeed = speed
            applyPlaybackSpeed(current)
            preferences.setPodcastPlaybackSpeed(speed)
            return
        } else if (speed == 1f) {
            speedOverrides.remove(entryId)
        } else {
            speedOverrides[entryId] = speed
        }
        applyPlaybackSpeed(player.currentMediaItem?.let(::queueTrack))
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (replacingModeSource) return
        val nextTrack = mediaItem?.let(::queueTrack)
        val nextEntry = nextTrack?.queueEntryId ?: nextTrack?.id
        val activeEntry = player.currentMediaItem?.let(::queueTrack)?.let { it.queueEntryId ?: it.id }
        if (nextEntry != activeEntry) return
        applyPlaybackSpeed(nextTrack)
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && nextEntry != skippedToEntry) {
            cancelRecovery()
            failures.reset()
        }
        skippedToEntry = null
        val sameEntry = (nextTrack?.queueEntryId ?: nextTrack?.id) == (track?.queueEntryId ?: track?.id)
        if (sameEntry && reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            track = nextTrack
            return
        }
        if (!sameEntry) {
            modeJob?.cancel()
            capabilityJob?.cancel()
            capabilityJob = null
            abandonModeReplacement()
            val overrideMode = nextEntry?.let(modeOverrides::get)
            val defaultMode = nextTrack?.let(::defaultPlaybackMode) ?: PlaybackMode.AUDIO
            val desired = overrideMode ?: defaultMode
            val decision = resolveInitialMode(
                supportsVideo = nextTrack != null && supportsVideo(nextTrack),
                defaultMode = defaultMode,
                overrideMode = overrideMode,
                cached = nextTrack?.let { StreamUrlCache.get(it.id, checkVideo = false) }
            )
            val generation = ++modeGeneration
            state.mode.value = PlaybackModeState(
                entryId = nextEntry,
                effective = decision.effective,
                video = decision.video,
                generation = generation
            )
            // Keep desired track selection enabled so a compatible local copy can still satisfy Video default.
            selectMode(desired)
            if (nextTrack != null && nextEntry != null && decision.effective != desired && desired == PlaybackMode.VIDEO) {
                val trackId = nextTrack.id
                capabilityJob = scope.launch {
                    val localAvailable = withContext(Dispatchers.IO) {
                        downloads.find(trackId).fileForVideo() != null ||
                            CompleteCopyLookup.compatible(trackId, "video", effectiveQuality, context) != null
                    }
                    if (localAvailable &&
                        state.mode.value.accepts(nextEntry, generation) &&
                        state.mode.value.switchingTo == null
                    ) {
                        state.mode.value = state.mode.value.copy(
                            video = VideoAvailability.AVAILABLE
                        )
                    }
                }
            }
        }
        accrue()
        flushHistory(completed = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        track = nextTrack
        session = UUID.randomUUID().toString()
        activeMs = 0
        lastTick = SystemClock.elapsedRealtime()
        historyEpoch = history.generation
        trackGeneration = nextTrack?.let { history.trackGeneration(it.id) } ?: 0L
        episodeGeneration = nextTrack?.let { history.episodeGeneration(it.id) } ?: 0L
        podcastProgress.resetForTrack(historyEpoch)
        retriedEntry = null
        state.error.value = null
        timer.onTrackTransition(reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
    }

    private fun retainCurrentEntry() {
        player.currentMediaItem?.let(::queueTrack)?.queueEntryId?.let(::retainEntry)
    }

    private fun retainEntry(id: String) {
        val entry = queueEntries[id]?.takeIf { it.pendingSuggestion } ?: return
        val physical = entries()
        val pending = pendingSuggestionIds()
        val from = physical.indexOf(id)
        if (from < 0) return
        val to = QueueOrder.promoteSuggestion(physical, id, pending).indexOf(id)
        val shuffledOrder = if (player.shuffleModeEnabled) {
            val order = traversalEntries()
            QueueOrder.promoteSuggestion(order, id, pending).takeIf { it != order || from != to }
        } else null

        queueEntries[id] = entry.copy(retained = true)
        if (from != to) player.moveMediaItem(from, to)
        shuffledOrder?.let(::installTraversal)
    }

    private fun pendingSuggestionIds(): Set<String> =
        queueEntries.values.filter { it.pendingSuggestion }.mapTo(mutableSetOf()) { it.id }


    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (replacingModeSource) return
        timer.onPlayingChanged(isPlaying)
        if (isPlaying) {
            podcastProgress.onPlayingStarted(history.generation)
        }
        accrue()
        wasPlaying = isPlaying
        if (!isPlaying) flushHistory()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
    ) {
        if (released || restoring || replacingModeSource) return
        if (reason != Player.DISCONTINUITY_REASON_SEEK && reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) return
        if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) return
        val current = track ?: return
        if (!matchesActiveMediaItem(current)) return
        persistPodcastCommand(
            podcastProgress.onExplicitSeek(
                track = current,
                seekPositionMs = newPosition.positionMs,
                playerDurationMs = player.duration,
                currentEpoch = history.generation,
                restoring = restoring
            )
        )
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (replacingModeSource) return
        if (playbackState == Player.STATE_ENDED) {
            val current = track
            if (matchesActiveMediaItem(current)) {
                persistPodcastCommand(
                    podcastProgress.onEnded(
                        track = current,
                        playerDurationMs = player.duration,
                        currentEpoch = history.generation,
                        restoring = restoring
                    )
                )
            }
            timer.onTrackTransition(true)
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (released || restoring || replacingModeSource) return
        updateEffectiveMode()
        if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
            val live = entries().toSet()
            queueEntries.keys.retainAll(live)
            modeOverrides.keys.retainAll(live)
            speedOverrides.keys.retainAll(live)
            retainCurrentEntry()
            publishQueue()
        }
        if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED) && player.repeatMode != Player.REPEAT_MODE_OFF) cancelRadioLoad()
        if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
            events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) ||
            events.contains(Player.EVENT_REPEAT_MODE_CHANGED) || events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
            reconcileQueue()
        }
        if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) checkpoint()
    }

    private fun traversal(): List<Int> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val indices = mutableListOf<Int>()
        var index = timeline.getFirstWindowIndex(player.shuffleModeEnabled)
        while (index != C.INDEX_UNSET && indices.size < timeline.windowCount) {
            indices += index
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        }
        return indices
    }

    private fun traversalEntries(): List<String> =
        traversal().map { player.getMediaItemAt(it).mediaMetadata.extras?.getString("queueEntryId") ?: player.getMediaItemAt(it).mediaId }

    fun generateAndApplyShuffleOrder() {
        if (player.mediaItemCount == 0) return
        val physical = entries()
        val idToIdx = physical.withIndex().associate { it.value to it.index }
        val implicitIds = (0 until player.mediaItemCount).filter {
            queueTrack(player.getMediaItemAt(it)).isImplicit
        }.map { physical[it] }.toSet()
        val currentEntryId = player.currentMediaItem?.mediaMetadata?.extras?.getString("queueEntryId")
            ?: player.currentMediaItem?.mediaId
        val currentOrder = traversalEntries()
        val newOrder = QueueOrder.buildShuffledTraversal(currentOrder, currentEntryId, implicitIds)
        val indices = newOrder.mapNotNull { idToIdx[it] }.toIntArray()
        if (indices.size == player.mediaItemCount) {
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(indices, System.nanoTime()))
        }
    }

    fun isShuffleModeEnabled(): Boolean = player.shuffleModeEnabled

    fun setShuffleModeEnabled(enabled: Boolean) {
        if (player.shuffleModeEnabled == enabled) return
        if (enabled) {
            generateAndApplyShuffleOrder()
            player.shuffleModeEnabled = true
        } else {
            player.shuffleModeEnabled = false
        }
        checkpoint()
        schedulePrefetch()
    }

    private fun reconcileQueue() {
        if (released || restoring) return
        schedulePrefetch()
        if (player.mediaItemCount == 0) { invalidateRadio(); timer.cancel(); return }
        if ((!autoplay && station?.intentional != true) || player.repeatMode != Player.REPEAT_MODE_OFF ||
            !player.playWhenReady || radio?.isActive == true) return
        if (source?.kind in setOf(PlaybackSource.Kind.DEVICE, PlaybackSource.Kind.EPISODE, PlaybackSource.Kind.SHOW)) return
        val remaining = traversal().dropWhile { it != player.currentMediaItemIndex }
        if (remaining.size > 4) return
        val current = player.currentMediaItem?.let(::queueTrack)
        if (current?.canStartMusicMix() != true) {
            if (current?.isDeviceOrigin() == true) state.autoplay.value = AutoplayStatus.LocalOnly
            return
        }
        val active = station ?: RadioStation(
            autoplaySeed ?: RadioEndpoint.track(current.id).also { autoplaySeed = it },
            intentional = false
        ).also { station = it }
        if (active.failed || active.opened && active.cursor == null) return
        loadRadio(active, active.tuning ?: active.endpoint, active.cursor, retune = false)
    }

    private fun tune(endpoint: RadioEndpoint) {
        val active = station ?: return
        if (active.chips.none { it.endpoint == endpoint } || player.repeatMode != Player.REPEAT_MODE_OFF) return
        loadRadio(active, endpoint, null, retune = true)
    }

    private fun loadRadio(
        active: RadioStation, endpoint: RadioEndpoint, cursor: String?, retune: Boolean, reopenOnFailure: Boolean = false
    ) {
        cancelRadioLoad()
        val generation = radioGeneration
        active.failed = false
        active.failedTuning = null
        state.autoplay.value = if (retune) AutoplayStatus.Tuning(endpoint) else AutoplayStatus.Loading
        radio = scope.launch {
            try {
                val response = music.getRadioPage(endpoint, cursor)
                val reopened = response.isFailure && cursor != null && reopenOnFailure
                val page = (if (reopened) music.getRadioPage(endpoint) else response).getOrThrow()
                ensureActive()
                if (!active.accepts(generation, radioGeneration, station, cursor, retune, autoplay,
                    player.repeatMode == Player.REPEAT_MODE_OFF)) return@launch
                val replacing = if (retune) pendingSuggestions() else emptySet()
                val additions = active.candidates(page.tracks, queueEntries.values.map { it.display }, replacing) {
                    eligible(it) && it.canStartMusicMix()
                }.map { newEntry(it, QueueOrigin.STATION) }
                if (retune) {
                    active.tuning = endpoint
                    active.consumedCursors.clear()
                    active.emptyPages = 0
                    removeSuggestions(replacing)
                }
                active.title = page.title ?: active.title
                page.chips?.let { active.chips = it }
                if (retune && page.chips == null) active.chips = active.chips.map { it.copy(selected = it.endpoint == endpoint) }
                if (reopened) {
                    active.consumedCursors.clear()
                    active.emptyPages = 0
                }
                active.advance(cursor.takeUnless { reopened }, page.cursor, additions.size)
                appendSuggestions(additions)
                state.autoplay.value = AutoplayStatus.Idle
                publishQueue()
                checkpoint()
                if (additions.isNotEmpty() && player.playbackState == Player.STATE_ENDED && player.playWhenReady) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == radioGeneration && station === active) {
                    active.failed = true
                    if (retune) active.failedTuning = endpoint
                    state.autoplay.value = if (retune) {
                        AutoplayStatus.Error("Couldn't tune this mix", tuningRequestId = generation)
                    } else {
                        AutoplayStatus.Error("Unable to load similar tracks")
                    }
                }
            } finally {
                if (generation == radioGeneration) {
                    radio = null
                    if (!active.failed && (!active.opened || active.cursor != null)) {
                        if (player.playWhenReady) scope.launch { yield(); reconcileQueue() }
                    }
                }
            }
        }
    }

    private fun pendingSuggestions(): Set<String> {
        val order = traversalEntries()
        val current = player.currentMediaItem?.let(::queueTrack)?.queueEntryId
        return order.drop(order.indexOf(current) + 1).filter { queueEntries[it]?.pendingSuggestion == true }.toSet()
    }

    private fun removeSuggestions(ids: Set<String>) {
        val physical = entries()
        var end = physical.size
        while (end > 0) {
            if (physical[end - 1] !in ids) { end--; continue }
            var start = end - 1
            while (start > 0 && physical[start - 1] in ids) start--
            player.removeMediaItems(start, end)
            end = start
        }
        queueEntries.keys.removeAll(ids)
    }

    private fun appendSuggestions(additions: List<QueueEntry>) {
        if (additions.isEmpty()) return
        val order = traversalEntries()
        player.addMediaItems(additions.map(::mediaItem))
        if (player.shuffleModeEnabled) installTraversal(order + additions.map { it.id })
    }

    private fun installTraversal(order: List<String>) {
        val indices = entries().withIndex().associate { it.value to it.index }
        player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.map(indices::getValue).toIntArray(), System.nanoTime()))
    }

    private fun cancelRadioLoad() {
        radioGeneration++
        radio?.cancel()
        radio = null
        state.autoplay.value = AutoplayStatus.Idle
    }

    private fun invalidateRadio() {
        cancelRadioLoad()
        station = null
    }

    private fun cancelPrefetch() { prefetch?.cancel(); prefetch = null; prefetchKey = null; BytePreloader.cancel() }

    private fun schedulePrefetch() {
        if (released || !player.playWhenReady || saver || !NetworkUtils.isValidatedConnection(context) || player.currentTimeline.isEmpty) { cancelPrefetch(); return }
        val next = player.currentTimeline.getNextWindowIndex(player.currentMediaItemIndex, player.repeatMode, player.shuffleModeEnabled)
        if (next == C.INDEX_UNSET || next == player.currentMediaItemIndex) { cancelPrefetch(); return }
        val target = queueTrack(player.getMediaItemAt(next))
        if (target.isDeviceOrigin()) { cancelPrefetch(); return }
        val type = defaultPlaybackMode(target).sourceType
        val key = listOf(target.queueEntryId, type, effectiveQuality, revision).joinToString("|")
        if (key == prefetchKey) return
        cancelPrefetch()
        prefetchKey = key
        val targetQuality = effectiveQuality
        val cacheEpoch = StreamUrlCache.generation
        prefetch = scope.launch {
            var success = false
            try {
                val resolved = withContext(Dispatchers.IO) {
                    resolvePlaybackSource(context, playbackUri(target, defaultPlaybackMode(target)), targetQuality, downloads, music, prefetch = true)
                }
                ensureActive()
                if (prefetchKey != key || cacheEpoch != StreamUrlCache.generation || !NetworkUtils.isValidatedConnection(context) || saver) return@launch
                resolved.representation?.url?.let { BytePreloader.preload(context, it) }
                success = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                if (!success && prefetchKey == key) {
                    prefetchKey = null
                }
            }
        }
    }

    private fun capturePodcastProgress() {
        if (restoring || released) return
        val current = track ?: return
        if (!matchesActiveMediaItem(current)) return
        podcastProgress.samplePosition(
            track = current,
            positionMs = player.currentPosition,
            playerDurationMs = player.duration,
            isPlaying = player.isPlaying,
            restoring = restoring
        )
    }

    private fun accrue() {
        val now = SystemClock.elapsedRealtime()
        val currentTrack = track
        if (historyEpoch != history.generation) {
            activeMs = if (wasPlaying) (now - maxOf(lastTick, history.clearedAtMs)).coerceAtLeast(0) else 0
            session = UUID.randomUUID().toString()
            historyEpoch = history.generation
            trackGeneration = currentTrack?.let { history.trackGeneration(it.id) } ?: 0L
            episodeGeneration = currentTrack?.let { history.episodeGeneration(it.id) } ?: 0L
            podcastProgress.syncHistoryEpoch(historyEpoch, isPlaying = wasPlaying)
        } else if (currentTrack != null && trackGeneration != history.trackGeneration(currentTrack.id)) {
            trackGeneration = history.trackGeneration(currentTrack.id)
            episodeGeneration = history.episodeGeneration(currentTrack.id)
            activeMs = 0L
            session = UUID.randomUUID().toString()
            podcastProgress.resetOnExternalClear(isPlaying = wasPlaying)
        } else {
            if (currentTrack != null && episodeGeneration != history.episodeGeneration(currentTrack.id)) {
                episodeGeneration = history.episodeGeneration(currentTrack.id)
                podcastProgress.resetOnExternalClear(isPlaying = wasPlaying)
            }
            if (wasPlaying) activeMs += (now - lastTick).coerceAtLeast(0)
        }
        failures.onPlayingTime(activeMs)
        capturePodcastProgress()
        lastTick = now
    }

    private fun flushHistory(completed: Boolean = false) {
        lastHistoryFlush = SystemClock.elapsedRealtime()
        val currentTrack = track ?: return
        if (historyEpoch != history.generation) return
        if (trackGeneration != history.trackGeneration(currentTrack.id)) return
        history.checkpoint(currentTrack, session, activeMs, historyEpoch)
        if (episodeGeneration != history.episodeGeneration(currentTrack.id)) return
        persistPodcastCommand(
            podcastProgress.buildFlush(
                track = currentTrack,
                completed = completed,
                currentEpoch = history.generation
            )
        )
    }

    fun checkpoint() {
        if (restoring || !persistent || released) return
        lastCheckpoint = SystemClock.elapsedRealtime()
        if (player.mediaItemCount == 0) { snapshots.clearState(); return }
        snapshots.saveState(PlaybackStateSnapshot(
            (0 until player.mediaItemCount).map { queueTrack(player.getMediaItemAt(it)) },
            player.currentMediaItemIndex.coerceAtLeast(0), player.currentPosition.coerceAtLeast(0),
            player.duration.coerceAtLeast(0), player.shuffleModeEnabled, player.repeatMode,
            state.mode.value.effective == PlaybackMode.VIDEO, traversal(), source,
            station?.let { SavedRadioStation(it.endpoint, it.tuning, it.cursor, it.opened) },
            queueEntries.mapValues { it.value.origin }, modeOverrides.toMap()))
    }

    override fun onPlayerError(error: PlaybackException) {
        val replacement = modeReplacement
        if (replacement != null && state.mode.value.accepts(replacement.entryId, replacement.generation)) {
            failModeSwitch()
            return
        }
        cancelRecovery()
        val entry = track?.queueEntryId ?: track?.id
        val failure = PlaybackFailure.classify(error, isDeviceTrack = track?.isDeviceOrigin() == true)
        val item = player.currentMediaItem
        val uri = item?.localConfiguration?.uri
        val sourceAttempt = uri?.let { SourceAttempts.find(it) }
        val isCacheFailure = failure == PlaybackFailure.CACHE || (sourceAttempt?.isCacheOnly == true)
        val isVideoUri = uri?.scheme == "hyper" && uri.pathSegments.firstOrNull() == "video"
        val isOnline = NetworkUtils.isConnected(context)
        val canRetryRecoverable = (failure == PlaybackFailure.EXPIRED_URL || isCacheFailure) &&
            entry != null && retriedEntry != entry && track?.isDeviceOrigin() != true && uri != null &&
            (!isVideoUri || isOnline)

        if (canRetryRecoverable) {
            retriedEntry = entry
            val generation = revision
            val intentRevision = recoveryRevision
            val cacheKey = sourceAttempt?.cacheKey
            if (sourceAttempt?.splitAudio != null) {
                val failedUri = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.HttpDataSourceException>()
                    .firstOrNull()?.dataSpec?.uri?.toString()
                val failed = sourceAttempt.splitAudio.takeIf { it.uri.toString() == failedUri }?.representation
                    ?: sourceAttempt.representation
                if (failed != null) track?.id?.let { StreamUrlCache.remove(it, failed) }
            }
            recovery = scope.launch {
                try {
                    if (cacheKey != null) withContext(Dispatchers.IO) {
                        if (isCacheFailure) HyperCache.getInstance(context).removeResource(cacheKey)
                        CompleteCopyLookup.invalidateResource(cacheKey, context)
                    }
                    ensureActive()
                    val current = player.currentMediaItem?.let(::queueTrack)
                    if (released || generation != revision || intentRevision != recoveryRevision || (current?.queueEntryId ?: current?.id) != entry) {
                        return@launch
                    }
                    if (!NetworkUtils.isConnected(context)) {
                        player.pause()
                        state.error.value = "Playback failed offline. Reconnect to stream this track."
                        return@launch
                    }
                    restartAttempt(play = player.playWhenReady)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    player.pause()
                    state.error.value = failure.userMessage
                }
            }
        } else if (isVideoUri && failure != PlaybackFailure.BOT_CHECK) {
            val current = track ?: return
            val active = item ?: return
            sourceAttempt?.representation?.takeIf { it.hasVideo }?.let { StreamUrlCache.remove(current.id, it) }
            replaceModeItem(active.buildUpon().setUri(playbackUri(current, PlaybackMode.AUDIO)).build(), PlaybackMode.AUDIO)
            state.mode.value = state.mode.value.copy(
                effective = PlaybackMode.AUDIO,
                switchingTo = null,
                video = if (isOnline) VideoAvailability.FAILED else VideoAvailability.OFFLINE
            )
            return
        } else if (failure in setOf(PlaybackFailure.CONTENT_UNAVAILABLE, PlaybackFailure.UNSUPPORTED) && entry != null) {
            val next = player.nextMediaItemIndex
            val canSkip = failures.shouldSkip(entry, player.playWhenReady, next != C.INDEX_UNSET && next != player.currentMediaItemIndex,
                player.repeatMode == Player.REPEAT_MODE_ONE)
            if (!canSkip) {
                player.pause()
                state.error.value = if (failures.count >= 3) "Three consecutive tracks failed. Playback stopped. Retry or select another track." else failure.userMessage
                return
            }
            val target = entries()[next]
            val generation = revision
            val intentRevision = recoveryRevision
            recovery = scope.launch {
                yield()
                val current = player.currentMediaItem?.let(::queueTrack)
                if (released || generation != revision || intentRevision != recoveryRevision || !player.playWhenReady ||
                    (current?.queueEntryId ?: current?.id) != entry) return@launch
                val targetIndex = entries().indexOf(target)
                if (targetIndex < 0) return@launch
                skippedToEntry = target
                player.seekToDefaultPosition(targetIndex)
                player.prepare()
                state.error.value = "Skipped an unavailable track."
            }
        } else {
            player.pause()
            if (isVideoUri && failure == PlaybackFailure.BOT_CHECK) {
                state.mode.value = state.mode.value.copy(switchingTo = null, video = VideoAvailability.FAILED)
            }
            state.error.value = failure.userMessage
        }
    }

    private fun restartAttempt(play: Boolean) {
        val item = player.currentMediaItem ?: return
        val uri = item.localConfiguration?.uri ?: return
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        StreamUrlCache.remove(item.mediaId, SourceAttempts.find(uri)?.representation)
        val builder = uri.buildUpon().clearQuery()
        uri.queryParameterNames.filter { it != "attempt" }.forEach { name ->
            uri.getQueryParameters(name).forEach { builder.appendQueryParameter(name, it) }
        }
        builder.appendQueryParameter("attempt", UUID.randomUUID().toString())
        player.replaceMediaItem(index, item.buildUpon().setUri(if (uri.scheme == "hyper") builder.build() else uri).build())
        player.seekTo(index, position)
        player.prepare()
        player.playWhenReady = play
    }

    fun retryPlayback() {
        cancelRecovery()
        failures.reset()
        retriedEntry = null
        state.error.value = null
        restartAttempt(play = true)
    }

    private suspend fun dispatch(request: QueueRequest) {
        if (!request.result.isActive) return
        val command = request.command
        if (command is QueueCommand.SetPlaybackSpeed) {
            complete(request) {
                changePlaybackSpeed(command.entryId, command.speed)
                0
            }
            return
        }
        if (command is QueueCommand.Tune) {
            tune(command.endpoint)
            request.result.complete(0)
            return
        }
        if (command is QueueCommand.Clear || command is QueueCommand.StartMix ||
            command is QueueCommand.Load && command.startsSession) {
            intentGeneration++
            commandLane.replace()
            if (command is QueueCommand.Clear) {
                invalidateSelection(clear = true)
                source = null
                player.stop()
                player.clearMediaItems()
                queueEntries.clear()
                publishQueue()
                request.result.complete(0)
                return
            }
            val generation = intentGeneration
            commandLane.start {
                complete(request) {
                    when (command) {
                        is QueueCommand.Load -> {
                            val batch = resolve(command)
                            ensureCurrent(generation, request)
                            startQueue(command.copy(startIndex = batch.startIndex), batch.tracks)
                        }
                        is QueueCommand.StartMix -> {
                            val seed = command.seed
                            require(seed == null || eligible(seed) && seed.canStartMusicMix()) { "This track cannot start a mix" }
                            val plan = resolveMixStartupPlan(
                                connected = NetworkUtils.isConnected(context),
                                fallbackTracks = command.fallbackTracks,
                                eligible = ::eligible,
                                isOfflineAvailable = ::isTrackAvailableOffline,
                                fetchRadio = { music.getRadioPage(command.endpoint).getOrThrow() },
                                seed = seed
                            )
                            ensureCurrent(generation, request)
                            val page = plan.station
                            if (page != null) {
                                startQueue(
                                    QueueCommand.Load(command.source, QueuePlacement.PLAY),
                                    plan.batch,
                                    RadioStation(command.endpoint, intentional = true).apply {
                                        title = page.title
                                        chips = page.chips.orEmpty()
                                        advance(null, page.cursor, plan.batch.size)
                                    }
                                )
                            } else {
                                startQueue(QueueCommand.Load(command.source, QueuePlacement.PLAY), plan.batch)
                            }
                        }
                        else -> error("Unsupported start")
                    }
                }
            }.also { it.invokeOnCompletion { cause -> if (cause != null) request.result.completeExceptionally(cause) } }
            return
        }
        val generation = intentGeneration
        commandLane.edit { started ->
            complete(request) {
                if (!started) error("The requested playback source could not start")
                ensureCurrent(generation, request)
                when (command) {
                    is QueueCommand.Load -> {
                        val batch = resolve(command)
                        ensureCurrent(generation, request)
                        enqueue(batch.tracks, command.placement == QueuePlacement.NEXT)
                    }
                    is QueueCommand.PlayEntry -> { playEntry(command.id); 0 }
                    is QueueCommand.Remove -> { removeEntry(command.id); 0 }
                    is QueueCommand.Move -> { moveEntry(command.id, command.before); 0 }
                    QueueCommand.ToggleShuffle -> { setShuffleModeEnabled(!player.shuffleModeEnabled); 0 }
                    QueueCommand.Clear, is QueueCommand.StartMix, is QueueCommand.Tune,
                    is QueueCommand.SetPlaybackSpeed -> error("Command is handled immediately")
                }
            }
        }.also { it.invokeOnCompletion { cause -> if (cause != null) request.result.completeExceptionally(cause) } }
    }

    private fun ensureCurrent(generation: Long, request: QueueRequest) {
        if (released || !request.result.isActive || generation != intentGeneration) throw CancellationException("Playback request superseded")
    }

    private suspend fun complete(request: QueueRequest, action: suspend () -> Int): Boolean {
        return try {
            if (!request.result.isActive) throw CancellationException("Playback request expired")
            request.result.complete(action())
            true
        } catch (e: CancellationException) {
            request.result.completeExceptionally(e)
            throw e
        } catch (e: Exception) {
            request.result.completeExceptionally(e)
            false
        }
    }

    private suspend fun isTrackAvailableOffline(track: Track): Boolean = withContext(Dispatchers.IO) {
        if (track.isDeviceOrigin()) return@withContext true
        val download = downloads.find(track.id)
        if (download.file != null) return@withContext true
        CompleteCopyLookup.compatible(track.id, "audio", effectiveQuality, context) != null ||
            CompleteCopyLookup.compatible(track.id, "video", effectiveQuality, context) != null
    }

    private suspend fun resolve(command: QueueCommand.Load): QueueLoadBatch {
        val id = command.source.id
        val playlist = if (command.tracks == null && id != null && command.source.kind == PlaybackSource.Kind.PLAYLIST) {
            localMedia.getPlaylistWithTracks(id).first()
        } else null
        val local = if (command.tracks == null && id != null) {
            if (command.source.kind == PlaybackSource.Kind.ALBUM) {
                localMedia.getAlbumWithTracks(id).first()?.tracks
            } else {
                playlist?.tracks
            }
        } else null
        val forceLocal = command.localOnly || playlist?.playlist?.isLocal == true

        return selectCollectionLoadBatch(
            connected = NetworkUtils.isConnected(context),
            explicitTracks = command.tracks,
            requireOfflineWhenDisconnected = command.requireOfflineWhenDisconnected,
            localOnly = forceLocal,
            localTracks = local?.map { it.toDomain() },
            fallbackTracks = command.fallbackTracks,
            eligible = ::eligible,
            isOfflineAvailable = ::isTrackAvailableOffline,
            startIndex = command.startIndex,
            fetchRemote = {
                val targetId = requireNotNull(id)
                when (command.source.kind) {
                    PlaybackSource.Kind.ALBUM -> music.getAlbumDetails(targetId).map { it.tracks }
                    PlaybackSource.Kind.PLAYLIST -> music.getPlaylistDetails(targetId).map { it.tracks }
                    PlaybackSource.Kind.SHOW -> music.getPodcastDetails(targetId).map { it.tracks }
                    else -> Result.failure(IllegalStateException("Unsupported collection"))
                }
            }
        )
    }

    private fun startQueue(command: QueueCommand.Load, batch: List<Track>, newStation: RadioStation? = null): Int {
        val indexed = batch.withIndex().filter { eligible(it.value) }
        require(indexed.isNotEmpty()) { "No playable tracks in this source" }
        val shuffled = command.placement == QueuePlacement.SHUFFLE
        val start = if (shuffled) indexed.indices.random() else if (command.startIndex == null) 0 else {
            indexed.indexOfFirst { it.index == command.startIndex }.also {
                require(it >= 0) { "The selected track is unavailable" }
            }
        }
        val tracks = indexed.mapIndexed { index, item -> newEntry(item.value, if (newStation != null && index != start) QueueOrigin.STATION else QueueOrigin.SOURCE) }
        invalidateSelection()
        source = command.source
        station = newStation
        autoplaySeed = tracks.lastOrNull { it.track.canStartMusicMix() }?.let { RadioEndpoint.track(it.track.id) }
        player.shuffleModeEnabled = false
        player.setMediaItems(tracks.map(::mediaItem), start, indexed[start].value.resumePositionMs?.coerceAtLeast(0) ?: 0)
        if (shuffled) {
            val order = (listOf(start) + tracks.indices.filterNot { it == start }.shuffled()).toIntArray()
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
            player.shuffleModeEnabled = true
        }
        player.prepare()
        player.play()
        publishQueue()
        checkpoint()
        return tracks.size
    }

    private fun eligible(track: Track) = track.id.isNotBlank() && (allowExplicit || !track.isExplicitContent)
    private fun newEntry(track: Track, origin: QueueOrigin) =
        QueueEntry(track.copy(queueEntryId = UUID.randomUUID().toString()), origin)

    private fun playEntry(id: String) {
        val entry = requireNotNull(queueEntries[id]) { "This queue entry is no longer available" }
        require(eligible(entry.track)) { "This track is unavailable" }
        cancelRecovery()
        retainEntry(id)
        val index = entries().indexOf(id)
        require(index >= 0) { "This queue entry is no longer available" }
        if (index != player.currentMediaItemIndex || player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(index)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
        publishQueue()
        checkpoint()
    }

    fun removeEntry(entryId: String) {
        val index = entries().indexOf(entryId)
        if (index < 0) return
        if (player.mediaItemCount == 1) {
            source = null
            invalidateSelection(clear = true)
            player.stop()
            player.clearMediaItems()
        } else {
            val removed = queueTrack(player.getMediaItemAt(index))
            if (removed.isImplicit) station?.dismiss(removed.id)
            val next = if (index == player.currentMediaItemIndex) player.nextMediaItemIndex else C.INDEX_UNSET
            if (next != C.INDEX_UNSET && next != index) player.seekToDefaultPosition(next)
            player.removeMediaItem(index)
            queueEntries.remove(entryId)
            retainCurrentEntry()
        }
        publishQueue()
    }

    fun moveEntry(entryId: String, beforeEntryId: String?) {
        val currentEntryId = player.currentMediaItem?.mediaMetadata?.extras?.getString("queueEntryId")
            ?: player.currentMediaItem?.mediaId
        val physicalEntries = entries()
        val implicitIds = (0 until player.mediaItemCount).filter {
            queueTrack(player.getMediaItemAt(it)).isImplicit
        }.map { physicalEntries[it] }.toSet()

        if (player.shuffleModeEnabled) {
            val currentTraversal = traversalEntries()
            val newTraversal = QueueOrder.moveInTraversal(currentTraversal, currentEntryId, entryId, beforeEntryId, implicitIds) ?: return
            val idToIdx = physicalEntries.withIndex().associate { it.value to it.index }
            val indices = newTraversal.mapNotNull { idToIdx[it] }.toIntArray()
            if (indices.size == player.mediaItemCount) {
                player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(indices, System.nanoTime()))
                checkpoint()
                schedulePrefetch()
            }
        } else {
            val newPhysical = QueueOrder.moveInTraversal(physicalEntries, currentEntryId, entryId, beforeEntryId, implicitIds) ?: return
            val from = physicalEntries.indexOf(entryId)
            val to = newPhysical.indexOf(entryId)
            if (from >= 0 && to >= 0 && from != to) {
                player.moveMediaItem(from, to)
                checkpoint()
                schedulePrefetch()
            }
        }
    }

    private fun enqueue(tracks: List<Track>, next: Boolean): Int {
        val additions = tracks.filter(::eligible).map { newEntry(it, QueueOrigin.MANUAL) }
        require(additions.isNotEmpty()) { "No playable tracks to add" }
        val physical = entries()
        val order = traversalEntries()
        val current = player.currentMediaItem?.let(::queueTrack)?.queueEntryId
        val pending = pendingSuggestionIds()
        fun insertionPoint(ids: List<String>): Int =
            if (next) ids.indexOf(current) + 1 else QueueOrder.suggestionBoundary(ids, pending)
        if (source == null) source = PlaybackSource(PlaybackSource.Kind.QUEUE, "Your Queue")
        val insertion = insertionPoint(physical)
        player.addMediaItems(insertion, additions.map(::mediaItem))
        if (player.shuffleModeEnabled) {
            val desired = order.toMutableList().apply {
                addAll(insertionPoint(order), additions.map { it.id })
            }
            installTraversal(desired)
        }
        publishQueue()
        checkpoint()
        schedulePrefetch()
        return additions.size
    }

    fun release() {
        commandsJob?.cancel()
        commandLane.close()
        state.queue.value = CommittedQueue()
        cancelRecovery()
        accrue(); flushHistory(); checkpoint()
        released = true
        state.ready.value = false
        state.playbackSpeed.value = PlaybackSpeedState()
        state.mode.value = PlaybackModeState()
        player.removeListener(this)
        invalidateRadio(); cancelPrefetch()
        timer.releaseCallbacks()
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
        scope.cancel()
    }
}

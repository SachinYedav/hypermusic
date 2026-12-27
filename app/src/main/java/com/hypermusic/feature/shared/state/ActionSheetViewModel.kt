package com.hypermusic.feature.shared.state

import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.canStartMusicMix
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.local.entity.AlbumEntity
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.PlaylistEntity
import com.hypermusic.core.data.local.entity.PodcastEntity
import com.hypermusic.core.data.mapper.toDomain
import com.hypermusic.core.data.repository.CustomMixRepository
import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.data.repository.DownloadEnqueueResult
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.data.repository.LocalMediaRepository
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.AUTO_MIX_ID_PREFIX
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.CUSTOM_MIX_ID_PREFIX
import com.hypermusic.core.model.CustomMix
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import com.hypermusic.core.model.normalizedArtistCredits
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.QueuePlacement
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.navigation.NavigationEventBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

sealed class ActionContext {
    data class TrackContext(val track: Track, val isFromSpeedDial: Boolean = false) : ActionContext()
    data class DeviceLocalTrackContext(val track: Track) : ActionContext()
    data class PlaylistTrackContext(val playlistId: String, val track: Track, val isLocalPlaylist: Boolean) : ActionContext()
    data class HistoryTrackContext(val track: Track) : ActionContext()
    data class DownloadTrackContext(val track: Track) : ActionContext()
    data class PlaylistContext(
        val id: String,
        val title: String,
        val artworkUrl: String?,
        val isLocal: Boolean = false,
        val radioEndpoint: RadioEndpoint? = null,
        val loadedTracks: List<Track>? = null,
        val isDetailsScreen: Boolean = false,
        val creatorId: String? = null,
        val creatorIsUserProfile: Boolean = false,
        val isFromSpeedDial: Boolean = false
    ) : ActionContext()
    data class AlbumContext(
        val id: String,
        val title: String,
        val artist: String,
        val artworkUrl: String?,
        val isLocal: Boolean = false,
        val radioEndpoint: RadioEndpoint? = null,
        val loadedTracks: List<Track>? = null,
        val isDetailsScreen: Boolean = false,
        val artists: List<ArtistInfo>? = null,
        val isFromSpeedDial: Boolean = false
    ) : ActionContext()
    data class ArtistContext(
        val id: String,
        val name: String,
        val avatarUrl: String?,
        val radioEndpoint: RadioEndpoint? = null,
        val isUserProfile: Boolean = false,
        val isFromSpeedDial: Boolean = false
    ) : ActionContext()
    data class PodcastContext(
        val id: String,
        val title: String,
        val author: String,
        val artworkUrl: String?,
        val loadedTracks: List<Track>? = null,
        val isDetailsScreen: Boolean = false,
        val creatorId: String? = null,
        val creatorIsUserProfile: Boolean = false,
        val isFromSpeedDial: Boolean = false
    ) : ActionContext()
    data class PodcastEpisodeContext(
        val track: Track,
        val showId: String? = null,
        val showTitle: String? = null,
        val isKeepListening: Boolean = false,
        val isFromSpeedDial: Boolean = false
    ) : ActionContext()
    data class CustomMixContext(
        val mixId: String,
        val title: String,
        val artworkUrl: String?,
        val subtitle: String,
        val tracks: List<Track>,
        val isDetailsScreen: Boolean = false
    ) : ActionContext()
    data class AutoMixContext(
        val seedTrackId: String,
        val title: String,
        val subtitle: String,
        val artworkUrl: String?,
        val tracks: List<Track>,
        val seeds: List<MixSeed> = emptyList(),
        val isDetailsScreen: Boolean = false
    ) : ActionContext()
}

class ActionSheetViewModel(
    private val toastViewModel: GlobalToastViewModel,
    private val playerRepository: PlayerRepository,
    private val localMediaRepository: LocalMediaRepository,
    private val downloadRepository: DownloadRepository,
    private val musicService: MusicService,
    private val navigationEventBus: NavigationEventBus,
    private val customMixRepository: CustomMixRepository,
    private val discoveryRepository: DiscoveryRepository
) : ViewModel() {
    private val _currentContext = MutableStateFlow<ActionContext?>(null)
    val currentContext = _currentContext.asStateFlow()

    private val _playlistSelectorTracks = MutableStateFlow<List<Track>?>(null)
    val playlistSelectorTracks = _playlistSelectorTracks.asStateFlow()

    private val _artistSelectorArtists = MutableStateFlow<List<ArtistInfo>?>(null)
    val artistSelectorArtists = _artistSelectorArtists.asStateFlow()

    private val pendingMixActions = mutableSetOf<String>()

    private fun runMixAction(mixId: String, failureMessage: String, action: suspend () -> Unit) {
        if (!pendingMixActions.add(mixId)) return
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toastViewModel.showToast(failureMessage, ToastType.ERROR)
            } finally {
                pendingMixActions.remove(mixId)
            }
        }
    }

    fun openSheet(context: ActionContext) {
        val isLocalPlaylistCleanup = context is ActionContext.PlaylistTrackContext && context.isLocalPlaylist
        val track = when (context) {
            is ActionContext.TrackContext -> context.track
            is ActionContext.PlaylistTrackContext -> context.track
            is ActionContext.HistoryTrackContext -> context.track
            is ActionContext.DownloadTrackContext -> context.track
            is ActionContext.PodcastEpisodeContext -> context.track
            else -> null
        }
        if (!isLocalPlaylistCleanup && track?.isDeviceOrigin() == true) {
            toastViewModel.showToast("Unsupported for local files", ToastType.INFO)
            return
        }
        _currentContext.value = context
    }

    fun closeSheet() {
        _currentContext.value = null
    }

    var preservePlaylistOccurrences = false
        private set

    fun openPlaylistSelector(tracks: List<Track>, preserveOccurrences: Boolean = false) {
        val eligibleTracks = tracks.filter { !it.isDeviceOrigin() }
        if (eligibleTracks.isEmpty()) {
            if (tracks.any { it.isDeviceOrigin() }) {
                toastViewModel.showToast("Unsupported for local files", ToastType.INFO)
            }
            return
        }
        preservePlaylistOccurrences = preserveOccurrences
        _currentContext.value = null
        _playlistSelectorTracks.value = eligibleTracks
    }

    fun closePlaylistSelector() {
        _playlistSelectorTracks.value = null
    }

    fun openArtistSelector(artists: List<ArtistInfo>) {
        val normalized = artists.normalizedArtistCredits()
        if (normalized.isEmpty()) return
        _currentContext.value = null
        _artistSelectorArtists.value = normalized
    }

    fun closeArtistSelector() {
        _artistSelectorArtists.value = null
    }

    fun isTrackLikedFlow(trackId: String): Flow<Boolean> = localMediaRepository.isTrackLiked(trackId)
    fun isEpisodeSavedFlow(episodeId: String): Flow<Boolean> = localMediaRepository.isEpisodeSaved(episodeId)
    fun isAlbumSavedFlow(albumId: String): Flow<Boolean> = localMediaRepository.isAlbumSaved(albumId)
    fun isPlaylistSavedFlow(playlistId: String): Flow<Boolean> = localMediaRepository.isPlaylistSaved(playlistId)
    fun isPodcastSavedFlow(podcastId: String): Flow<Boolean> = localMediaRepository.isPodcastSaved(podcastId)
    fun isPinnedToSpeedDialFlow(itemId: String): Flow<Boolean> = localMediaRepository.isPinnedToSpeedDial(itemId)

    suspend fun isArtistSaved(artistId: String): Boolean = localMediaRepository.isArtistSaved(artistId)

    fun toggleSpeedDialPin(track: Track, isPinned: Boolean, closeSheetOnDone: Boolean = true) {
        viewModelScope.launch {
            if (isPinned) {
                localMediaRepository.unpinFromSpeedDial(track.id)
                toastViewModel.showToast("Unpinned from Speed dial", ToastType.INFO)
            } else {
                when (localMediaRepository.pinToSpeedDial(track)) {
                    LocalMediaRepository.PinSpeedDialResult.PINNED ->
                        toastViewModel.showToast("Pinned to Speed dial", ToastType.SUCCESS)
                    LocalMediaRepository.PinSpeedDialResult.ALREADY_PINNED ->
                        toastViewModel.showToast("Already pinned to Speed dial", ToastType.INFO)
                    LocalMediaRepository.PinSpeedDialResult.FULL ->
                        toastViewModel.showToast(
                            "Speed dial is full (max ${LocalMediaRepository.MAX_SPEED_DIAL_PINNED} pinned)",
                            ToastType.INFO
                        )
                    LocalMediaRepository.PinSpeedDialResult.UNSUPPORTED ->
                        toastViewModel.showToast("Unsupported for Speed dial", ToastType.INFO)
                }
            }
            if (closeSheetOnDone) closeSheet()
        }
    }

    fun dismissFromSpeedDial(track: Track) {
        viewModelScope.launch {
            localMediaRepository.dismissFromSpeedDial(track)
            toastViewModel.showToast("Removed from Speed dial", ToastType.INFO)
            closeSheet()
        }
    }

    fun playTrack(track: Track) {
        playerRepository.playTrack(track)
        closeSheet()
    }

    fun playNext(track: Track, isEpisode: Boolean = false) {
        playerRepository.insertNext(track)
        toastViewModel.showToast(if (isEpisode) "Episode playing next" else "Added to play next", ToastType.INFO)
        closeSheet()
    }

    fun appendToQueue(track: Track, isEpisode: Boolean = false) {
        playerRepository.appendToQueue(track)
        toastViewModel.showToast("Added to queue", ToastType.INFO)
        closeSheet()
    }

    fun toggleLike(track: Track, isLiked: Boolean, showToast: Boolean = true) {
        if (!isLiked && track.isDeviceOrigin()) {
            if (showToast) toastViewModel.showToast("Unsupported for local files", ToastType.INFO)
            closeSheet()
            return
        }
        viewModelScope.launch {
            localMediaRepository.setLiked(track, !isLiked)
            if (showToast) {
                toastViewModel.showToast(
                    if (isLiked) "Removed from Liked Songs" else "Added to Liked Songs",
                    if (isLiked) ToastType.INFO else ToastType.LIKED
                )
            }
            closeSheet()
        }
    }

    fun downloadTrack(track: Track) {
        viewModelScope.launch {
            if (downloadRepository.isDownloaded(track.id)) {
                toastViewModel.showToast("Already Downloaded", ToastType.INFO)
            } else {
                val queueItem = downloadRepository.getQueueItem(track.id)
                if (queueItem != null && (queueItem.status == "PENDING" || queueItem.status == "DOWNLOADING")) {
                    toastViewModel.showToast(
                        message = "Already Downloading",
                        type = ToastType.INFO,
                        action = ToastAction("View") {
                            navigationEventBus.navigateTo("downloads")
                        }
                    )
                } else {
                    val result = downloadRepository.enqueueDownload(track)
                    if (result == DownloadEnqueueResult.UNSUPPORTED) {
                        toastViewModel.showToast("Unsupported for local files", ToastType.INFO)
                        closeSheet()
                        return@launch
                    }
                    val message = if (result == DownloadEnqueueResult.WAITING_FOR_WIFI) {
                        "Queued • Waiting for Wi-Fi"
                    } else {
                        "Download Started"
                    }
                    toastViewModel.showToast(
                        message = message,
                        type = ToastType.INFO,
                        action = ToastAction("View") {
                            navigationEventBus.navigateTo("downloads")
                        }
                    )
                }
            }
            closeSheet()
        }
    }

    fun removeFromHistory(trackId: String) {
        viewModelScope.launch {
            localMediaRepository.removeTrackFromHistory(trackId)
            toastViewModel.showToast("Removed from history", ToastType.INFO)
            closeSheet()
        }
    }

    fun removeFromKeepListening(episodeId: String) {
        viewModelScope.launch {
            localMediaRepository.removeEpisodeProgress(episodeId)
            toastViewModel.showToast("Removed from resume list", ToastType.INFO)
            closeSheet()
        }
    }

    fun removeDownload(trackId: String) {
        viewModelScope.launch {
            downloadRepository.removeDownload(trackId)
            toastViewModel.showToast("Download removed", ToastType.INFO)
            closeSheet()
        }
    }

    fun removeFromPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            localMediaRepository.removeTrackFromPlaylist(playlistId, trackId)
            toastViewModel.showToast("Removed from playlist", ToastType.INFO)
            closeSheet()
        }
    }

    fun toggleSaveEpisode(
        track: Track,
        isSaved: Boolean,
        showId: String? = null,
        showTitle: String? = null
    ) {
        viewModelScope.launch {
            if (isSaved) {
                localMediaRepository.unsaveEpisodeForLater(track.id)
                toastViewModel.showToast("Removed from Saved Episodes", ToastType.INFO)
            } else {
                localMediaRepository.saveEpisodeForLater(track, showId, showTitle)
                toastViewModel.showToast("Saved for Later", ToastType.LIKED)
            }
            closeSheet()
        }
    }

    fun startMix(track: Track) {
        if (track.canStartMusicMix()) startMix(track.title, RadioEndpoint.track(track.id), track)
    }

    fun startMix(title: String, endpoint: RadioEndpoint, seed: Track? = null) {
        closeSheet()
        playerRepository.startMix(title, endpoint, seed)
    }

    fun playContainer(
        source: PlaybackSource, placement: QueuePlacement, localOnly: Boolean = false, loadedTracks: List<Track>? = null
    ) {
        closeSheet()
        playerRepository.queueCollection(source, placement, localOnly, loadedTracks) { count ->
            if (placement == QueuePlacement.NEXT || placement == QueuePlacement.APPEND) {
                toastViewModel.showToast("$count added to queue", ToastType.INFO)
            }
        }
    }

    private fun bulkDownloadMessage(result: DownloadEnqueueResult, typeName: String): String = when (result) {
        DownloadEnqueueResult.WAITING_FOR_WIFI -> "Queued $typeName • Waiting for Wi-Fi"
        DownloadEnqueueResult.STARTED -> "Downloading $typeName..."
        DownloadEnqueueResult.ALREADY_EXISTS -> "Already Downloaded"
        DownloadEnqueueResult.UNSUPPORTED -> "Unsupported for local files"
    }

    fun downloadContainer(id: String, isAlbum: Boolean) {
        val typeName = if (isAlbum) "album" else "playlist"
        toastViewModel.showToast("Fetching $typeName for download...", ToastType.INFO)
        closeSheet()
        viewModelScope.launch {
            val localTracks = if (isAlbum) {
                localMediaRepository.getAlbumWithTracks(id).firstOrNull()?.tracks
            } else {
                localMediaRepository.getPlaylistWithTracks(id).firstOrNull()?.tracks
            }
            if (!localTracks.isNullOrEmpty()) {
                val tracks = localTracks.map { it.toDomain() }
                val result = downloadRepository.enqueueBulkDownload(tracks)
                toastViewModel.showToast(bulkDownloadMessage(result, typeName), ToastType.INFO)
                return@launch
            }

            val result = if (isAlbum) musicService.getAlbumDetails(id) else musicService.getPlaylistDetails(id)
            result.onSuccess { details ->
                val enqueueResult = downloadRepository.enqueueBulkDownload(details.tracks)
                toastViewModel.showToast(bulkDownloadMessage(enqueueResult, typeName), ToastType.INFO)
            }.onFailure {
                toastViewModel.showToast("Failed to fetch $typeName for download", ToastType.ERROR)
            }
        }
    }

    fun toggleSaveAlbum(id: String, isSaved: Boolean) {
        viewModelScope.launch {
            if (isSaved) {
                localMediaRepository.unsaveAlbum(id)
                toastViewModel.showToast("Removed from Library", ToastType.INFO)
            } else {
                toastViewModel.showToast("Saving to Library...", ToastType.INFO)
                musicService.getAlbumDetails(id).onSuccess { details ->
                    localMediaRepository.saveCollectionDetails("album", details)
                    toastViewModel.showToast("Saved to Library", ToastType.LIKED)
                }.onFailure {
                    toastViewModel.showToast("Failed to save album", ToastType.ERROR)
                }
            }
            closeSheet()
        }
    }

    fun toggleSavePlaylist(id: String, isSaved: Boolean) {
        viewModelScope.launch {
            if (isSaved) {
                localMediaRepository.unsavePlaylist(id)
                toastViewModel.showToast("Removed from Library", ToastType.INFO)
            } else {
                toastViewModel.showToast("Saving to Library...", ToastType.INFO)
                musicService.getPlaylistDetails(id).onSuccess { details ->
                    localMediaRepository.saveCollectionDetails("playlist", details)
                    toastViewModel.showToast("Saved to Library", ToastType.LIKED)
                }.onFailure {
                    toastViewModel.showToast("Failed to save playlist", ToastType.ERROR)
                }
            }
            closeSheet()
        }
    }

    fun queuePodcastShow(id: String, title: String, placement: QueuePlacement, loadedTracks: List<Track>?) =
        playContainer(PlaybackSource(PlaybackSource.Kind.SHOW, title, id), placement, loadedTracks = loadedTracks)

    fun toggleSavePodcastShow(
        id: String,
        isSaved: Boolean,
        title: String,
        author: String,
        artworkUrl: String?
    ) {
        viewModelScope.launch {
            if (isSaved) {
                localMediaRepository.unsavePodcast(id)
                toastViewModel.showToast("Removed from Library", ToastType.INFO)
            } else {
                toastViewModel.showToast("Saving to Library...", ToastType.INFO)
                val result = musicService.getPodcastDetails(id)
                result.onSuccess { details ->
                    localMediaRepository.saveCollectionDetails("podcast", details)
                    toastViewModel.showToast("Saved to Library", ToastType.LIKED)
                }.onFailure {
                    if (id.startsWith("MPSP") || id.startsWith("MPP")) {
                        localMediaRepository.savePodcast(
                            PodcastEntity(
                                podcastId = id,
                                title = title,
                                author = author,
                                authorId = null,
                                artworkUrl = artworkUrl,
                                episodeCount = 0
                            )
                        )
                        toastViewModel.showToast("Saved to Library", ToastType.LIKED)
                    } else {
                        toastViewModel.showToast("Failed to save podcast", ToastType.ERROR)
                    }
                }
            }
            closeSheet()
        }
    }

    fun toggleFollowArtist(id: String, name: String, avatarUrl: String?, isSaved: Boolean) {
        viewModelScope.launch {
            if (isSaved) {
                localMediaRepository.unsaveArtist(id)
                toastViewModel.showToast("Unfollowed artist", ToastType.INFO)
            } else {
                localMediaRepository.saveArtist(ArtistEntity(id, name, avatarUrl))
                toastViewModel.showToast("Following artist", ToastType.LIKED)
            }
            closeSheet()
        }
    }

    fun openCustomMixSheet(mix: CustomMix, isDetailsScreen: Boolean = false) {
        openSheet(
            ActionContext.CustomMixContext(
                mixId = mix.mixId,
                title = mix.title,
                artworkUrl = mix.artworkUrls.firstOrNull() ?: mix.tracks.firstOrNull()?.artwork,
                subtitle = if (mix.tracks.size == 1) "Mix • 1 song" else "Mix • ${mix.tracks.size} songs",
                tracks = mix.tracks,
                isDetailsScreen = isDetailsScreen
            )
        )
    }

    fun openCustomMixSheet(mixId: String, isDetailsScreen: Boolean = false) {
        val cleanId = mixId.removePrefix(CUSTOM_MIX_ID_PREFIX).trim()
        if (cleanId.isEmpty()) return
        viewModelScope.launch {
            try {
                val mix = customMixRepository.getMixById(cleanId) ?: return@launch
                openCustomMixSheet(mix, isDetailsScreen)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toastViewModel.showToast("Couldn't open mix", ToastType.ERROR)
            }
        }
    }

    fun playCustomMix(ctx: ActionContext.CustomMixContext, shuffle: Boolean) {
        closeSheet()
        if (ctx.tracks.isEmpty()) return
        val source = PlaybackSource(PlaybackSource.Kind.MIX, ctx.title, "$CUSTOM_MIX_ID_PREFIX${ctx.mixId}")
        if (shuffle) {
            playerRepository.playTracksShuffled(ctx.tracks, source = source)
        } else {
            playerRepository.playTracks(ctx.tracks, startIndex = 0, source = source)
        }
    }

    fun queueCustomMix(ctx: ActionContext.CustomMixContext, placement: QueuePlacement) {
        if (ctx.tracks.isEmpty()) {
            closeSheet()
            return
        }
        playContainer(
            source = PlaybackSource(PlaybackSource.Kind.MIX, ctx.title, "$CUSTOM_MIX_ID_PREFIX${ctx.mixId}"),
            placement = placement,
            localOnly = false,
            loadedTracks = ctx.tracks
        )
    }

    fun saveCustomMixAsPlaylist(ctx: ActionContext.CustomMixContext) {
        closeSheet()
        if (ctx.tracks.isEmpty()) return
        runMixAction(ctx.mixId, "Couldn't save mix as playlist") {
            val playlistId = localMediaRepository.createPlaylist(name = ctx.title, description = ctx.subtitle)
            localMediaRepository.addTracksToPlaylist(playlistId, ctx.tracks)
            toastViewModel.showToast("Saved as playlist", ToastType.SUCCESS)
        }
    }

    fun deleteCustomMix(mixId: String) {
        runMixAction(mixId, "Couldn't delete mix") {
            customMixRepository.deleteMix(mixId)
            toastViewModel.showToast("Mix deleted", ToastType.INFO)
        }
    }

    fun openAutoMixSheet(mix: CustomMix, isDetailsScreen: Boolean = false) {
        val seedTrackId = mix.mixId.removePrefix(AUTO_MIX_ID_PREFIX).trim()
        if (seedTrackId.isEmpty()) return
        openSheet(
            ActionContext.AutoMixContext(
                seedTrackId = seedTrackId,
                title = mix.title,
                subtitle = if (mix.tracks.size == 1) "Auto Mix • 1 song" else "Auto Mix • ${mix.tracks.size} songs",
                artworkUrl = mix.artworkUrls.firstOrNull() ?: mix.tracks.firstOrNull()?.artwork,
                tracks = mix.tracks,
                seeds = mix.seeds,
                isDetailsScreen = isDetailsScreen
            )
        )
    }

    fun openAutoMixSheet(seedTrackId: String, isDetailsScreen: Boolean = false) {
        val cleanId = seedTrackId.removePrefix(AUTO_MIX_ID_PREFIX).trim()
        if (cleanId.isEmpty()) return
        viewModelScope.launch {
            try {
                val snapshot = discoveryRepository.getAutoMixSnapshot(cleanId) ?: return@launch
                openSheet(
                    ActionContext.AutoMixContext(
                        seedTrackId = snapshot.seedTrackId,
                        title = snapshot.title,
                        subtitle = snapshot.subtitle,
                        artworkUrl = snapshot.artworkUrl,
                        tracks = snapshot.tracks,
                        seeds = snapshot.seeds,
                        isDetailsScreen = isDetailsScreen
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                toastViewModel.showToast("Couldn't open mix", ToastType.ERROR)
            }
        }
    }

    fun playAutoMix(ctx: ActionContext.AutoMixContext, shuffle: Boolean) {
        closeSheet()
        if (ctx.tracks.isEmpty()) return
        val source = PlaybackSource(PlaybackSource.Kind.MIX, ctx.title, "$AUTO_MIX_ID_PREFIX${ctx.seedTrackId}")
        if (shuffle) {
            playerRepository.playTracksShuffled(ctx.tracks, source = source)
        } else {
            playerRepository.playTracks(ctx.tracks, startIndex = 0, source = source)
        }
    }

    fun queueAutoMix(ctx: ActionContext.AutoMixContext, placement: QueuePlacement) {
        if (ctx.tracks.isEmpty()) {
            closeSheet()
            return
        }
        playContainer(
            source = PlaybackSource(PlaybackSource.Kind.MIX, ctx.title, "$AUTO_MIX_ID_PREFIX${ctx.seedTrackId}"),
            placement = placement,
            localOnly = false,
            loadedTracks = ctx.tracks
        )
    }

    fun saveAutoMixAsPlaylist(ctx: ActionContext.AutoMixContext) {
        closeSheet()
        if (ctx.tracks.isEmpty()) return
        runMixAction("$AUTO_MIX_ID_PREFIX${ctx.seedTrackId}", "Couldn't save mix as playlist") {
            val playlistId = localMediaRepository.createPlaylist(name = ctx.title, description = ctx.subtitle)
            localMediaRepository.addTracksToPlaylist(playlistId, ctx.tracks)
            toastViewModel.showToast("Saved as playlist", ToastType.SUCCESS)
        }
    }

    fun saveAutoMixToMixes(ctx: ActionContext.AutoMixContext) {
        closeSheet()
        runMixAction("$AUTO_MIX_ID_PREFIX${ctx.seedTrackId}", "Couldn't save mix") {
            val seeds = ctx.seeds.ifEmpty {
                val seedTrack = ctx.tracks.firstOrNull { it.id == ctx.seedTrackId }
                    ?: ctx.tracks.firstOrNull()
                if (seedTrack != null) {
                    listOf(
                        MixSeed(
                            id = seedTrack.id,
                            title = seedTrack.title,
                            subtitle = seedTrack.artist.takeIf { it.isNotBlank() },
                            artworkUrl = seedTrack.artwork ?: ctx.artworkUrl,
                            type = if (seedTrack.trackType == "video") "video" else "song"
                        )
                    )
                } else {
                    listOf(
                        MixSeed(
                            id = ctx.seedTrackId,
                            title = ctx.title,
                            subtitle = ctx.subtitle.takeIf { it.isNotBlank() },
                            artworkUrl = ctx.artworkUrl,
                            type = "song"
                        )
                    )
                }
            }
            customMixRepository.createAndSaveMix(
                seeds = seeds,
                variety = MixVariety.MEDIUM,
                discovery = MixDiscovery.BLEND,
                selectedFilterLabels = emptyList(),
                customTitle = ctx.title
            ).getOrThrow()
            toastViewModel.showToast("Saved to Mixes", ToastType.SUCCESS)
        }
    }
}

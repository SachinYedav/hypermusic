package com.hypermusic.feature.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.local.entity.AlbumEntity
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.local.entity.PlaylistEntity
import com.hypermusic.core.data.local.entity.PodcastEntity
import com.hypermusic.core.data.local.entity.RecentCollectionEntity
import com.hypermusic.core.data.local.entity.SpeedDialItemEntity
import com.hypermusic.core.data.repository.CustomMixRepository
import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.data.repository.LocalMediaRepository
import com.hypermusic.core.data.repository.ScoredArtistSeed
import com.hypermusic.core.data.repository.ScoredTrackSeed
import com.hypermusic.core.data.repository.StatsRepository
import com.hypermusic.core.data.repository.TasteProfileScorer
import com.hypermusic.core.data.repository.TrackSignal
import com.hypermusic.core.data.repository.toTrackSignal
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.CUSTOM_MIX_ID_PREFIX
import com.hypermusic.core.model.CustomMix
import com.hypermusic.core.model.FilterChip
import com.hypermusic.core.model.HomeRecapBanner
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.canStartMusicMix
import com.hypermusic.core.model.isDeviceOrigin
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.player.QueuePlacement
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import com.hypermusic.core.utils.Logger
import com.hypermusic.feature.shared.utils.MediaActionHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
sealed interface HomeUiState {
    @Immutable
    object Loading : HomeUiState

    @Immutable
    data class Success(
        val remoteShelves: List<BrowseShelf>,
        val chips: List<FilterChip>,
        val headerBackdropUrl: String? = null,
        val activeChip: FilterChip? = null,
        val isLoadingShelves: Boolean = false,
        val pendingChip: FilterChip? = null,
        val continuationToken: String? = null,
        val visitorData: String? = null,
        val isLoadingMore: Boolean = false,
        val continuationError: Boolean = false,
        val isExhausted: Boolean = continuationToken == null,
        val consecutiveEmptyPages: Int = 0,
        val shelves: List<BrowseShelf> = remoteShelves,
        val continuationFailedAfter: Int? = null,
        val speedDialPinnedIds: Set<String> = emptySet()
    ) : HomeUiState

    @Immutable
    data class Error(val message: String, val friendlyError: FriendlyError? = null) : HomeUiState
}

class HomeViewModel(
    private val musicService: MusicService,
    private val localMediaRepository: LocalMediaRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val preferencesManager: PreferencesManager,
    private val downloadRepository: DownloadRepository? = null,
    private val statsRepository: StatsRepository? = null,
    private val customMixRepository: CustomMixRepository? = null
) : ViewModel() {

    private data class SignalSnapshot(
        val trackSignals: List<TrackSignal> = emptyList(),
        val likedTracks: List<Track> = emptyList(),
        val downloadedTracks: List<Track> = emptyList(),
        val savedEpisodes: List<Track> = emptyList(),
        val followedArtists: List<ArtistEntity> = emptyList(),
        val recentCollections: List<RecentCollectionEntity> = emptyList(),
        val playAgainIds: Set<String> = emptySet(),
        val localeKey: String = "",
        val scoredTrackSeeds: List<ScoredTrackSeed> = emptyList(),
        val scoredArtistSeeds: List<ScoredArtistSeed> = emptyList()
    )

    private data class ActivityInputs(
        val signalRows: List<com.hypermusic.core.data.local.dao.TrackSignalRow>,
        val collections: List<RecentCollectionEntity>,
        val artists: List<ArtistEntity>,
        val keepListeningEpisodes: List<EpisodeProgressEntity>,
        val podcasts: List<PodcastEntity>
    )

    private data class LibraryInputs(
        val liked: List<Track>,
        val downloaded: List<Track>,
        val savedEpisodes: List<Track>,
        val playlists: List<PlaylistEntity>,
        val albums: List<AlbumEntity>
    )

    private data class DiscoverySelection(
        val listenedIds: Set<String>,
        val playAgainIds: Set<String>,
        val likedIds: Set<String>,
        val recentCollectionIds: Set<String>,
        val trackSeedIds: List<String>,
        val artistSeedIds: List<String>
    )

    private data class LocalComputation(
        val localShelves: List<BrowseShelf>,
        val speedDialPinnedIds: Set<String>,
        val snapshot: SignalSnapshot,
        val seedSignature: String,
        val selection: DiscoverySelection
    )

    private val _filterFailures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val filterFailures = _filterFailures.asSharedFlow()

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val recapBanner: StateFlow<HomeRecapBanner?> =
        (statsRepository?.observeActiveHomeRecapBanner() ?: flowOf(null))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = null
            )

    fun refreshHomeRecap() {
        statsRepository?.refreshHomeRecapBanner()
    }

    private val feedCache = mutableMapOf<String?, HomeUiState.Success>()

    private var fetchJob: Job? = null
    private var continuationJob: Job? = null
    private val discoveryWork = HomeDiscoveryWork(viewModelScope)
    private var requestedChip: FilterChip? = null
    private var localShelves: List<BrowseShelf> = emptyList()
    private var speedDialPinnedIds: Set<String> = emptySet()
    private var discoveryShelves: List<BrowseShelf> = emptyList()
    private var latestSnapshot: SignalSnapshot? = null
    private val firstLocalSnapshotReady = CompletableDeferred<Unit>()
    private var lastSeedSignature: String? = null
    private var lastDiscoverySelection: DiscoverySelection? = null
    private var lastLocaleKey: String? = null
    private val localShelfRefresh = MutableStateFlow(0L)
    private var feedRevision = 0L

    init {
        val localeFlow = preferencesManager.userSettingsFlow
            .map { "${it.contentLanguage}|${it.contentRegion}|${it.allowExplicitContent}" }
            .distinctUntilChanged()

        viewModelScope.launch {
            var previousRawHistoryStamp: List<Long>? = null
            var previousCollections: List<RecentCollectionEntity>? = null
            var previousLikes: List<Track>? = null
            var previousDownloads: List<Track>? = null
            var previousSavedEpisodes: List<Track>? = null
            var previousPlaylists: List<PlaylistEntity>? = null
            var previousAlbums: List<AlbumEntity>? = null
            var previousArtists: List<ArtistEntity>? = null
            var previousKeepListening: List<EpisodeProgressEntity>? = null
            var previousPodcasts: List<PodcastEntity>? = null
            var previousCustomMixes: List<CustomMix>? = null
            var previousSpeedDialEntries: List<SpeedDialItemEntity>? = null
            var previousAllowExplicit: Boolean? = null
            var previousSignalCount = 0
            var speedDialInitialized = false
            var lastSpeedDialRefreshStamp = -1L
            var speedDialShelf: BrowseShelf? = null
            var currentPinnedIds: Set<String> = emptySet()
            var jumpBackIn: BrowseShelf? = null
            var libraryBanners: BrowseShelf? = null
            var favoriteArtists: BrowseShelf? = null
            var keepListening: BrowseShelf? = null
            var podcastShows: BrowseShelf? = null
            var artistScoresValidUntil = 0L
            val previewCache = mutableMapOf<String, List<Track>>()

            val activityFlow = combine(
                localMediaRepository.getTrackSignals(limit = 150).distinctUntilChanged(),
                localMediaRepository.getRecentCollections(limit = 20).distinctUntilChanged(),
                localMediaRepository.getAllArtists().distinctUntilChanged(),
                localMediaRepository.getKeepListeningEpisodes(limit = 10).distinctUntilChanged(),
                localMediaRepository.getAllPodcasts().distinctUntilChanged(),
                ::ActivityInputs
            )
            val libraryFlow = combine(
                localMediaRepository.getLikedTracks().distinctUntilChanged(),
                (downloadRepository?.getAllDownloadedTracks()?.onStart { emit(emptyList()) } ?: flowOf(emptyList()))
                    .distinctUntilChanged(),
                localMediaRepository.getSavedEpisodeTracks().distinctUntilChanged(),
                localMediaRepository.getAllPlaylists().distinctUntilChanged(),
                localMediaRepository.getAllAlbums().distinctUntilChanged(),
                ::LibraryInputs
            )
            val speedDialRefreshFlow = combine(
                localMediaRepository.observeSpeedDialEntries().distinctUntilChanged(),
                (customMixRepository?.observeAllMixes() ?: flowOf(emptyList())).distinctUntilChanged(),
                localShelfRefresh,
                ::Triple
            )

            combine(
                activityFlow,
                libraryFlow,
                localeFlow,
                discoveryRepository.generationFlow,
                speedDialRefreshFlow
            ) { activity, library, localeKey, cacheEpoch, (speedDialEntries, customMixes, refreshStamp) ->
                val signalRows = activity.signalRows
                val collections = activity.collections
                val artists = activity.artists
                val keepListeningEpisodes = activity.keepListeningEpisodes
                val podcasts = activity.podcasts
                val liked = library.liked
                val downloaded = library.downloaded
                val savedEpisodes = library.savedEpisodes
                val playlists = library.playlists
                val albums = library.albums
                val allowExplicit = localeKey.substringAfterLast('|').toBooleanStrictOrNull() ?: true
                val explicitChanged = previousAllowExplicit != allowExplicit

                val signals = signalRows.map { it.toTrackSignal() }
                val permittedSignals = if (allowExplicit) signals else signals.filter { !it.track.isExplicitContent }
                val musicSignals = permittedSignals.filter { TasteProfileScorer.isMusicSeedCandidate(it.track) }
                val permittedLiked = if (allowExplicit) liked else liked.filterNot { it.isExplicitContent }
                val now = System.currentTimeMillis()
                val rawHistoryStamp = musicSignals.take(10).map { it.lastPlayedAt }
                val listenUpdated = previousRawHistoryStamp != rawHistoryStamp || explicitChanged
                val collectionsChanged = previousCollections != collections

                val allTrackSeeds = TasteProfileScorer.scoreTrackSeeds(permittedSignals, permittedLiked, now, limit = 26)
                val allArtistSeeds = TasteProfileScorer.scoreArtistSeeds(
                    signals = permittedSignals,
                    followedArtists = artists,
                    recentCollections = collections,
                    nowMs = now,
                    limit = 12
                )

                val pinnedLibraryChanged = currentPinnedIds.isNotEmpty() && (
                    (previousPlaylists != playlists && playlists.any { it.playlistId in currentPinnedIds }) ||
                        (previousAlbums != albums && albums.any { it.albumId in currentPinnedIds }) ||
                        (previousPodcasts != podcasts && podcasts.any { it.podcastId in currentPinnedIds }) ||
                        (previousCustomMixes != customMixes && (
                            customMixes.any { "$CUSTOM_MIX_ID_PREFIX${it.mixId}" in currentPinnedIds } ||
                                previousCustomMixes.orEmpty().any { "$CUSTOM_MIX_ID_PREFIX${it.mixId}" in currentPinnedIds }
                            ))
                    )
                val historyReduced = signalRows.size < previousSignalCount

                val shouldRebuildSpeedDial = !speedDialInitialized ||
                    speedDialShelf == null ||
                    previousSpeedDialEntries != speedDialEntries ||
                    lastSpeedDialRefreshStamp != refreshStamp ||
                    explicitChanged ||
                    historyReduced ||
                    pinnedLibraryChanged

                if (shouldRebuildSpeedDial) {
                    val speedDialResult = TasteProfileScorer.buildSpeedDialShelf(
                        speedDialEntries = speedDialEntries,
                        trackSignals = permittedSignals,
                        likedTracks = permittedLiked,
                        followedArtists = artists,
                        recentCollections = collections,
                        savedPlaylists = playlists,
                        savedAlbums = albums,
                        savedPodcasts = podcasts,
                        savedCustomMixes = customMixes,
                        precomputedTrackSeeds = allTrackSeeds,
                        precomputedArtistSeeds = allArtistSeeds,
                        decodePreviewTracks = { json ->
                            previewCache.getOrPut(json) { LocalMediaRepository.deserializePreviewTracks(json) }
                        },
                        allowExplicit = allowExplicit,
                        nowMs = now
                    )
                    speedDialShelf = speedDialResult.shelf
                    currentPinnedIds = speedDialResult.pinnedIds
                    speedDialInitialized = true
                    lastSpeedDialRefreshStamp = refreshStamp
                }

                val speedDialIds = speedDialShelf?.items?.mapTo(mutableSetOf()) { it.id }.orEmpty()
                val recentTrackIds = musicSignals
                    .asSequence()
                    .map { it.track.id }
                    .filter { it !in speedDialIds }
                    .take(10)
                    .toList()
                // Preserve Play Again exclusion semantics for discovery/taste filtering without rendering the shelf.
                val playAgainIds = if (recentTrackIds.size >= 3) recentTrackIds.toSet() else emptySet()

                if (previousKeepListening != keepListeningEpisodes || explicitChanged) {
                    keepListening = TasteProfileScorer.buildKeepListeningShelf(
                        episodes = keepListeningEpisodes,
                        allowExplicit = allowExplicit
                    )
                }

                if (collectionsChanged || explicitChanged) {
                    if (collectionsChanged) {
                        val activePreviews = collections.mapNotNull { it.previewTracksJson }.toSet()
                        previewCache.keys.retainAll(activePreviews)
                    }
                    jumpBackIn = TasteProfileScorer.buildJumpBackInShelf(
                        collections = collections,
                        decodePreviewTracks = { json ->
                            previewCache.getOrPut(json) { LocalMediaRepository.deserializePreviewTracks(json) }
                        },
                        allowExplicit = allowExplicit
                    )
                }
                val permittedDownloads = if (allowExplicit) downloaded else downloaded.filterNot { it.isExplicitContent }
                val permittedSavedEpisodes = if (allowExplicit) savedEpisodes else savedEpisodes.filterNot { it.isExplicitContent }
                if (previousLikes != liked || previousDownloads != downloaded || previousSavedEpisodes != savedEpisodes || explicitChanged) {
                    libraryBanners = TasteProfileScorer.buildLibraryBannerShelf(
                        likedTracks = permittedLiked,
                        downloadedTracks = permittedDownloads,
                        savedEpisodes = permittedSavedEpisodes,
                        allowExplicit = true
                    )
                }

                if (collectionsChanged || previousArtists != artists || listenUpdated || now >= artistScoresValidUntil) {
                    favoriteArtists = buildFavoriteArtistsShelf(collections, artists, permittedSignals, now)
                    artistScoresValidUntil = nextArtistScoreChange(collections, artists, now)
                }
                if (collectionsChanged || previousPodcasts != podcasts || explicitChanged) {
                    podcastShows = TasteProfileScorer.buildPodcastShowsShelf(
                        savedPodcasts = podcasts,
                        recentCollections = collections,
                        decodePreviewTracks = { json ->
                            previewCache.getOrPut(json) { LocalMediaRepository.deserializePreviewTracks(json) }
                        },
                        allowExplicit = allowExplicit
                    )
                }

                previousRawHistoryStamp = rawHistoryStamp
                previousSignalCount = signalRows.size
                previousCollections = collections
                previousLikes = liked
                previousDownloads = downloaded
                previousSavedEpisodes = savedEpisodes
                previousPlaylists = playlists
                previousAlbums = albums
                previousArtists = artists
                previousKeepListening = keepListeningEpisodes
                previousPodcasts = podcasts
                previousCustomMixes = customMixes
                previousSpeedDialEntries = speedDialEntries
                previousAllowExplicit = allowExplicit

                val trackSeeds = allTrackSeeds.take(8)
                val artistSeeds = allArtistSeeds.take(8)
                val topTrack = trackSeeds.firstOrNull()?.track?.id.orEmpty()
                val topArtists = artistSeeds.take(2).joinToString(",") { it.id }
                val signature = "$topTrack|$topArtists|$localeKey|$cacheEpoch"
                val selection = DiscoverySelection(
                    listenedIds = permittedSignals.mapTo(mutableSetOf()) { it.track.id },
                    playAgainIds = playAgainIds,
                    likedIds = permittedLiked.mapTo(mutableSetOf()) { it.id },
                    recentCollectionIds = collections.asSequence()
                        .filter { it.type == "album" || it.type == "playlist" }
                        .map { it.id }
                        .toSet(),
                    trackSeedIds = trackSeeds.map { it.track.id },
                    artistSeedIds = artistSeeds.map { it.id }
                )

                LocalComputation(
                    localShelves = listOfNotNull(
                        speedDialShelf,
                        jumpBackIn,
                        libraryBanners,
                        favoriteArtists,
                        keepListening,
                        podcastShows
                    ),
                    speedDialPinnedIds = currentPinnedIds,
                    snapshot = SignalSnapshot(
                        trackSignals = permittedSignals,
                        likedTracks = permittedLiked,
                        downloadedTracks = permittedDownloads,
                        savedEpisodes = permittedSavedEpisodes,
                        followedArtists = artists,
                        recentCollections = collections,
                        playAgainIds = playAgainIds,
                        localeKey = localeKey,
                        scoredTrackSeeds = trackSeeds,
                        scoredArtistSeeds = artistSeeds
                    ),
                    seedSignature = signature,
                    selection = selection
                )
            }.flowOn(Dispatchers.Default).distinctUntilChanged().catch { error ->
                if (error !is Exception || error is CancellationException) throw error
                Logger.w("HomeViewModel", "Unable to load local Home shelves", error)
                firstLocalSnapshotReady.complete(Unit)
            }.collect { computed ->
                val localeChanged = lastLocaleKey != null && lastLocaleKey != computed.snapshot.localeKey
                lastLocaleKey = computed.snapshot.localeKey
                localShelves = computed.localShelves
                speedDialPinnedIds = computed.speedDialPinnedIds
                latestSnapshot = computed.snapshot
                firstLocalSnapshotReady.complete(Unit)

                if (localeChanged) {
                    feedCache.clear()
                    discoveryShelves = emptyList()
                    lastSeedSignature = computed.seedSignature
                    lastDiscoverySelection = computed.selection
                    scheduleDiscoveryRefresh(computed.snapshot, force = true)
                    refreshPersonalizedShelves()
                    loadHomeFeed(requestedChip, forceRefresh = true, refreshDiscovery = false)
                } else {
                    refreshPersonalizedShelves()
                    val seedChanged = computed.seedSignature != lastSeedSignature
                    val reselectChanged = computed.selection != lastDiscoverySelection
                    if (seedChanged || reselectChanged) {
                        lastSeedSignature = computed.seedSignature
                        lastDiscoverySelection = computed.selection
                        scheduleDiscoveryRefresh(computed.snapshot, force = false, cacheOnly = !seedChanged)
                    }
                }
            }
        }
        loadHomeFeed(null)
    }

    private suspend fun <T> safeCall(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun scheduleDiscoveryRefresh(snapshot: SignalSnapshot, force: Boolean, cacheOnly: Boolean = false) {
        discoveryWork.submit(cacheOnly) { isCurrent ->
            try {
                val previousDiscovery = discoveryShelves.filter { it.id.startsWith("home_seed_") }
                val previousMixes = discoveryShelves.filter {
                    it.id == "home_mixed_for_you" || it.id == "home_daily_discover"
                }

                val (cachedDiscovery, cachedMixes) = coroutineScope {
                    val discovery = async {
                        safeCall {
                            discoveryRepository.loadCachedHomeDiscoveryShelves(
                                trackSignals = snapshot.trackSignals,
                                likedTracks = snapshot.likedTracks,
                                followedArtists = snapshot.followedArtists,
                                recentCollections = snapshot.recentCollections,
                                playAgainIds = snapshot.playAgainIds,
                                precomputedTrackSeeds = snapshot.scoredTrackSeeds,
                                precomputedArtistSeeds = snapshot.scoredArtistSeeds
                            )
                        }
                    }
                    val mixes = async {
                        safeCall {
                            discoveryRepository.loadCachedHomeMixShelves(
                                trackSignals = snapshot.trackSignals,
                                likedTracks = snapshot.likedTracks,
                                playAgainIds = snapshot.playAgainIds,
                                precomputedTrackSeeds = snapshot.scoredTrackSeeds
                            )
                        }
                    }
                    discovery.await() to mixes.await()
                }
                val resolvedCachedDiscovery = cachedDiscovery ?: previousDiscovery
                val resolvedCachedMixes = cachedMixes ?: previousMixes
                val combinedCached = resolvedCachedDiscovery + resolvedCachedMixes
                if (isCurrent() && (combinedCached.isNotEmpty() || cacheOnly)) {
                    discoveryShelves = combinedCached
                    refreshPersonalizedShelves()
                }
                if (cacheOnly) return@submit

                val (refreshedDiscovery, refreshedMixes) = coroutineScope {
                    val discovery = async {
                        safeCall {
                            discoveryRepository.refreshHomeDiscoveryShelves(
                                trackSignals = snapshot.trackSignals,
                                likedTracks = snapshot.likedTracks,
                                followedArtists = snapshot.followedArtists,
                                recentCollections = snapshot.recentCollections,
                                playAgainIds = snapshot.playAgainIds,
                                force = force,
                                precomputedTrackSeeds = snapshot.scoredTrackSeeds,
                                precomputedArtistSeeds = snapshot.scoredArtistSeeds
                            )
                        }
                    }
                    val mixes = async {
                        safeCall {
                            discoveryRepository.refreshHomeMixShelves(
                                trackSignals = snapshot.trackSignals,
                                likedTracks = snapshot.likedTracks,
                                playAgainIds = snapshot.playAgainIds,
                                force = force,
                                precomputedTrackSeeds = snapshot.scoredTrackSeeds
                            )
                        }
                    }
                    discovery.await() to mixes.await()
                }
                val finalDiscovery = refreshedDiscovery?.takeIf { it.isNotEmpty() }
                    ?: resolvedCachedDiscovery.ifEmpty { if (force) previousDiscovery else emptyList() }
                val finalMixes = refreshedMixes?.takeIf { it.isNotEmpty() }
                    ?: resolvedCachedMixes.ifEmpty { if (force) previousMixes else emptyList() }
                val combinedRefreshed = finalDiscovery + finalMixes
                if (isCurrent() && (combinedRefreshed.isNotEmpty() || combinedCached.isEmpty())) {
                    discoveryShelves = combinedRefreshed
                    refreshPersonalizedShelves()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the shelves already on screen if discovery fails.
            }
        }
    }

    fun playCustomMix(mixId: String, playerRepository: PlayerRepository) {
        val cleanId = mixId.removePrefix(CUSTOM_MIX_ID_PREFIX).trim()
        val repository = customMixRepository ?: return
        if (cleanId.isEmpty()) return
        viewModelScope.launch {
            try {
                val mix = repository.getMixById(cleanId) ?: return@launch
                if (mix.tracks.isEmpty()) return@launch
                playerRepository.playTracks(
                    tracks = mix.tracks,
                    startIndex = 0,
                    source = PlaybackSource(
                        kind = PlaybackSource.Kind.MIX,
                        title = mix.title,
                        id = "$CUSTOM_MIX_ID_PREFIX${mix.mixId}"
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                Logger.w("HomeViewModel", "Unable to play pinned custom mix: $cleanId", error)
            }
        }
    }

    fun playSpeedDialQuickMix(
        shelfItems: List<Track>,
        playerRepository: PlayerRepository,
        isOnline: Boolean
    ) {
        val currentTrackId = playerRepository.currentTrack.value?.id
        val snapshotTracks = buildList {
            latestSnapshot?.scoredTrackSeeds?.forEach { add(it.track) }
            latestSnapshot?.trackSignals?.forEach { add(it.track) }
            latestSnapshot?.likedTracks?.forEach { add(it) }
        }
        val candidates = (shelfItems + snapshotTracks)
            .asSequence()
            .filter {
                MediaActionHandler.isPlayable(it) &&
                    TasteProfileScorer.isMusicSeedCandidate(it) &&
                    !it.isDeviceOrigin()
            }
            .distinctBy { it.id }
            .toList()

        val pickPool = candidates
            .filterNot { it.id == currentTrackId }
            .ifEmpty { candidates }
            .take(12)

        val seed = pickPool.randomOrNull()
        if (seed != null) {
            if (isOnline && seed.canStartMusicMix()) {
                playerRepository.startMix(
                    title = "Quick mix",
                    endpoint = RadioEndpoint.track(seed.id),
                    seed = seed,
                    fallbackTracks = candidates.shuffled()
                )
            } else {
                playerRepository.playTracksShuffled(
                    tracks = candidates.ifEmpty { listOf(seed) },
                    source = PlaybackSource(PlaybackSource.Kind.SHELF, "Quick mix", "local_speed_dial"),
                    requireOfflineWhenDisconnected = true
                )
            }
            return
        }

        val collection = shelfItems
            .filter {
                MediaActionHandler.isAlbum(it) ||
                    MediaActionHandler.isPlaylist(it) ||
                    MediaActionHandler.isPodcastShow(it)
            }
            .randomOrNull()
        if (collection != null) {
            val kind = when {
                MediaActionHandler.isPodcastShow(collection) -> PlaybackSource.Kind.SHOW
                MediaActionHandler.isAlbum(collection) -> PlaybackSource.Kind.ALBUM
                else -> PlaybackSource.Kind.PLAYLIST
            }
            playerRepository.queueCollection(
                source = PlaybackSource(kind, collection.title, collection.id),
                placement = QueuePlacement.SHUFFLE,
                requireOfflineWhenDisconnected = true
            )
            return
        }

        val artistWithMix = shelfItems
            .filter { MediaActionHandler.isArtist(it) && it.radioEndpoint != null }
            .randomOrNull()
        if (artistWithMix != null && isOnline) {
            playerRepository.startMix(artistWithMix.title, artistWithMix.radioEndpoint!!)
        }
    }

    fun playLibraryCollection(id: String, playerRepository: PlayerRepository) {
        val snapshot = latestSnapshot ?: return
        when (id) {
            "local_liked_songs" -> if (snapshot.likedTracks.isNotEmpty()) {
                playerRepository.playTracks(
                    snapshot.likedTracks,
                    source = PlaybackSource(PlaybackSource.Kind.LIBRARY, "Liked Songs", id)
                )
            }
            "local_downloads" -> if (snapshot.downloadedTracks.isNotEmpty()) {
                playerRepository.playTracks(
                    snapshot.downloadedTracks,
                    source = PlaybackSource(PlaybackSource.Kind.LIBRARY, "Downloads", id)
                )
            }
            "local_saved_episodes" -> if (snapshot.savedEpisodes.isNotEmpty()) {
                playerRepository.playTracks(
                    snapshot.savedEpisodes,
                    source = PlaybackSource(PlaybackSource.Kind.SHOW, "Episodes for later", id)
                )
            }
        }
    }

    private fun refreshPersonalizedShelves() {
        val nextState = reducePersonalizedState(
            currentState = _uiState.value,
            requestedChip = requestedChip,
            cachedDefaultState = feedCache[null],
            localShelves = localShelves,
            discoveryShelves = discoveryShelves,
            speedDialPinnedIds = speedDialPinnedIds
        )
        if (nextState != _uiState.value) {
            _uiState.value = nextState
        }
    }

    fun loadHomeFeed(chip: FilterChip?, forceRefresh: Boolean = false) {
        loadHomeFeed(chip, forceRefresh, refreshDiscovery = true)
    }

    private fun loadHomeFeed(
        chip: FilterChip?,
        forceRefresh: Boolean = false,
        refreshDiscovery: Boolean = true
    ) {
        val revision = ++feedRevision
        requestedChip = chip
        if (forceRefresh) {
            localShelfRefresh.value++
        }
        val cacheKey = chip?.params
        fetchJob?.cancel()
        continuationJob?.cancel()

        if (chip == null && forceRefresh && refreshDiscovery) {
            latestSnapshot?.let { scheduleDiscoveryRefresh(it, force = true) }
        }

        if (!forceRefresh) {
            val cached = feedCache[cacheKey]
            if (cached != null) {
                _uiState.value = cached.withPersonalization(localShelves, discoveryShelves, speedDialPinnedIds)
                return
            }
        }

        fetchJob = viewModelScope.launch {
            val currentState = _uiState.value
            val currentChips = (currentState as? HomeUiState.Success)?.chips ?: emptyList()
            if (currentState is HomeUiState.Success) {
                _uiState.value = currentState.copy(
                    pendingChip = chip,
                    isLoadingShelves = true,
                    isLoadingMore = false
                )
            } else {
                _uiState.value = HomeUiState.Loading
            }

            val result = musicService.getHomeFeed(chip?.params)
            if (chip == null) firstLocalSnapshotReady.await()
            if (revision != feedRevision) return@launch

            if (result.isSuccess) {
                val data = result.getOrThrow()
                val finalChips = data.chips.ifEmpty { currentChips }
                val newState = HomeUiState.Success(
                    remoteShelves = appendShelves(emptyList(), data.shelves),
                    chips = finalChips,
                    headerBackdropUrl = data.backgroundImageUrl,
                    activeChip = chip,
                    continuationToken = data.continuationToken,
                    visitorData = data.visitorData
                )

                feedCache[cacheKey] = newState
                _uiState.value = newState.withPersonalization(localShelves, discoveryShelves, speedDialPinnedIds)

                if (chip == null && newState.remoteShelves.size < PREFETCH_SHELF_THRESHOLD) {
                    loadContinuation(prefetch = true)
                }
            } else {
                val visibleFeed = _uiState.value as? HomeUiState.Success
                if (visibleFeed != null) {
                    requestedChip = visibleFeed.activeChip
                    _uiState.value = visibleFeed.copy(isLoadingShelves = false, pendingChip = null)
                    _filterFailures.tryEmit(Unit)
                    return@launch
                }
                val cachedDefault = feedCache[null]
                val fallback = if (chip == null) {
                    HomeUiState.Success(
                        remoteShelves = cachedDefault?.remoteShelves.orEmpty(),
                        chips = cachedDefault?.chips.orEmpty().ifEmpty { currentChips },
                        headerBackdropUrl = cachedDefault?.headerBackdropUrl,
                        continuationFailedAfter = cachedDefault?.continuationFailedAfter
                    ).withPersonalization(localShelves, discoveryShelves, speedDialPinnedIds)
                } else null
                if (fallback != null && fallback.shelves.isNotEmpty()) {
                    _uiState.value = fallback
                } else {
                    val exception = result.exceptionOrNull()
                    val friendly = ErrorClassifier.classify(exception)
                    _uiState.value = HomeUiState.Error(friendly.title, friendly)
                }
            }
        }
    }

    fun loadMore() = loadContinuation(prefetch = false)

    private fun loadContinuation(prefetch: Boolean) {
        val revision = feedRevision
        val current = _uiState.value as? HomeUiState.Success ?: return
        val token = current.continuationToken ?: return
        if (current.isLoadingShelves || current.isExhausted || continuationJob?.isActive == true) return

        if (!prefetch) {
            _uiState.value = current.copy(isLoadingMore = true, continuationError = false)
        }

        continuationJob = viewModelScope.launch {
            val result = musicService.getHomeContinuation(token, current.visitorData)
            val active = _uiState.value as? HomeUiState.Success ?: return@launch
            if (revision != feedRevision || active.activeChip != current.activeChip || active.continuationToken != token) return@launch

            if (result.isFailure) {
                _uiState.value = active.copy(
                    isLoadingMore = false,
                    continuationError = true,
                    continuationFailedAfter = active.continuationFailedAfter ?: active.remoteShelves.size
                ).withPersonalization(localShelves, discoveryShelves, speedDialPinnedIds)
                return@launch
            }

            val page = result.getOrThrow()
            val remote = appendShelves(active.remoteShelves, page.shelves)
            val emptyPages = if (remote.size == active.remoteShelves.size) active.consecutiveEmptyPages + 1 else 0
            val nextToken = page.continuationToken?.takeUnless { it == token || emptyPages >= 2 }
            val next = HomeUiState.Success(
                remoteShelves = remote,
                chips = active.chips,
                headerBackdropUrl = active.headerBackdropUrl,
                activeChip = active.activeChip,
                visitorData = active.visitorData,
                continuationToken = nextToken,
                consecutiveEmptyPages = emptyPages,
                continuationFailedAfter = active.continuationFailedAfter
            )
            feedCache[active.activeChip?.params] = next
            _uiState.value = next.withPersonalization(localShelves, discoveryShelves, speedDialPinnedIds)
        }
    }

    private fun buildFavoriteArtistsShelf(
        localRecentCollections: List<RecentCollectionEntity>,
        localFollowedArtists: List<ArtistEntity>,
        signals: List<TrackSignal>,
        now: Long
    ): BrowseShelf? {
        val visitedArtists = localRecentCollections.filter { it.type == "artist" }
        val followedArtistIds = localFollowedArtists.map { it.artistId }.toSet()

        val allArtistIds = (followedArtistIds + visitedArtists.map { it.id }).toSet()
        if (allArtistIds.size < 3) return null

        val listenCountsByArtist = mutableMapOf<String, Int>()
        for (signal in signals) {
            if (!TasteProfileScorer.isMusicSeedCandidate(signal.track)) continue
            val ids = signal.track.artists.orEmpty().map { it.id }
            ids.distinct().forEach { artistId ->
                if (artistId in allArtistIds) {
                    listenCountsByArtist[artistId] = listenCountsByArtist.getOrDefault(artistId, 0) + signal.playCount
                }
            }
        }

        data class ScoredArtist(
            val id: String,
            val name: String,
            val avatarUrl: String?,
            val score: Int
        )

        val scoredList = allArtistIds.mapNotNull { artistId ->
            val followed = localFollowedArtists.find { it.artistId == artistId }
            val visited = visitedArtists.find { it.id == artistId }

            val name = followed?.name ?: visited?.title ?: return@mapNotNull null
            val avatar = followed?.avatarUrl ?: visited?.artworkUrl

            val isFollowed = followed != null
            val visitBoost = minOf(visited?.visitCount ?: 0, 15) * 2
            val listenBoost = minOf(listenCountsByArtist.getOrDefault(artistId, 0), 10)
            val lastVisitedAt = visited?.lastVisitedAt ?: followed?.savedAt ?: 0L

            val recencyBonus = when {
                now - lastVisitedAt < 48L * 3600 * 1000 -> 5
                now - lastVisitedAt < 7L * 24 * 3600 * 1000 -> 2
                else -> 0
            }

            val score = (if (isFollowed) 10 else 0) + visitBoost + listenBoost + recencyBonus
            ScoredArtist(artistId, name, avatar, score)
        }.sortedByDescending { it.score }

        if (scoredList.size < 3) return null

        val topArtists = scoredList.take(10).map { artist ->
            Track(
                id = artist.id,
                title = artist.name,
                artist = "Artist",
                artwork = artist.avatarUrl,
                trackType = "artist"
            )
        }

        return BrowseShelf(
            id = "local_favorite_artists",
            title = "Familiar artists",
            type = "carousel",
            items = topArtists
        )
    }

    private fun nextArtistScoreChange(
        collections: List<RecentCollectionEntity>,
        artists: List<ArtistEntity>,
        now: Long
    ): Long {
        val visits = collections.filter { it.type == "artist" }.associateBy { it.id }
        val followed = artists.associateBy { it.artistId }
        return (visits.keys + followed.keys).asSequence().flatMap { id ->
            val lastVisit = visits[id]?.lastVisitedAt ?: followed.getValue(id).savedAt
            sequenceOf(lastVisit + 48L * 3600 * 1000, lastVisit + 7L * 24 * 3600 * 1000)
        }.filter { it > now }.minOrNull() ?: Long.MAX_VALUE
    }

    companion object {
        private const val PREFETCH_SHELF_THRESHOLD = 4

        internal fun appendShelves(existing: List<BrowseShelf>, incoming: List<BrowseShelf>): List<BrowseShelf> {
            val result = existing.toMutableList()
            val byId = existing.associateBy { it.id }.toMutableMap()
            for (shelf in incoming) {
                if (shelf.items.isEmpty()) continue
                var candidate = shelf
                var occurrence = 2
                while (true) {
                    val previous = byId[candidate.id]
                    if (previous == null) {
                        byId[candidate.id] = candidate
                        result.add(candidate)
                        break
                    }
                    if (previous == candidate) break
                    candidate = shelf.copy(id = "${shelf.id}#$occurrence")
                    occurrence++
                }
            }
            return result
        }

        private fun HomeUiState.Success.withPersonalization(
            localShelves: List<BrowseShelf>,
            discoveryShelves: List<BrowseShelf>,
            speedDialPinnedIds: Set<String> = emptySet()
        ): HomeUiState.Success {
            if (activeChip != null) return this

            val local = localShelves.associateBy { it.id }
            val personalized = listOfNotNull(
                local["local_speed_dial"],
                discoveryShelves.firstOrNull { it.id == "home_daily_discover" },
                discoveryShelves.firstOrNull { it.id.startsWith("home_seed_track:") },
                discoveryShelves.firstOrNull {
                    it.id.startsWith("home_seed_artist_primary:") || it.id.startsWith("home_seed_artist:")
                },
                discoveryShelves.firstOrNull { it.id == "home_mixed_for_you" },
                discoveryShelves.firstOrNull { it.id.startsWith("home_seed_artist_secondary:") },
                local["local_library_banners"],
                local["local_jump_back_in"],
                local["local_favorite_artists"],
                local["local_keep_listening"],
                local["local_podcast_shows"]
            )
            // A successful retry appends new remote shelves after those already revealed on failure.
            val pairedCount = minOf(personalized.size, continuationFailedAfter ?: remoteShelves.size)
            val visible = buildList {
                personalized.forEachIndexed { index, shelf ->
                    add(shelf)
                    if (index < pairedCount) add(remoteShelves[index])
                }
                addAll(remoteShelves.subList(pairedCount, remoteShelves.size))
            }
            return if (shelves == visible && this.speedDialPinnedIds == speedDialPinnedIds) {
                this
            } else {
                copy(shelves = visible, speedDialPinnedIds = speedDialPinnedIds)
            }
        }

        internal fun reducePersonalizedState(
            currentState: HomeUiState,
            requestedChip: FilterChip?,
            cachedDefaultState: HomeUiState.Success?,
            localShelves: List<BrowseShelf>,
            discoveryShelves: List<BrowseShelf>,
            speedDialPinnedIds: Set<String> = emptySet()
        ): HomeUiState {
            if (requestedChip != null || currentState is HomeUiState.Loading) return currentState
            if (currentState is HomeUiState.Success) {
                if (currentState.isLoadingShelves) return currentState
                return currentState.withPersonalization(localShelves, discoveryShelves, speedDialPinnedIds)
            }

            val base = cachedDefaultState ?: HomeUiState.Success(
                remoteShelves = emptyList(),
                chips = emptyList()
            )
            val recovered = base.withPersonalization(localShelves, discoveryShelves, speedDialPinnedIds)
            return if (recovered.shelves.isEmpty()) currentState else recovered
        }
    }
}

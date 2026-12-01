package com.hypermusic.feature.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.local.entity.RecentCollectionEntity
import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.data.repository.LocalMediaRepository
import com.hypermusic.core.data.repository.ScoredArtistSeed
import com.hypermusic.core.data.repository.ScoredTrackSeed
import com.hypermusic.core.data.repository.TasteProfileScorer
import com.hypermusic.core.data.repository.TrackSignal
import com.hypermusic.core.data.repository.toTrackSignal
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.FilterChip
import com.hypermusic.core.model.Track
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import com.hypermusic.core.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
        val continuationToken: String? = null,
        val visitorData: String? = null,
        val isLoadingMore: Boolean = false,
        val continuationError: Boolean = false,
        val isExhausted: Boolean = continuationToken == null,
        val consecutiveEmptyPages: Int = 0,
        val shelves: List<BrowseShelf> = remoteShelves
    ) : HomeUiState

    @Immutable
    data class Error(val message: String, val friendlyError: FriendlyError? = null) : HomeUiState
}

class HomeViewModel(
    private val musicService: MusicService,
    private val localMediaRepository: LocalMediaRepository,
    private val discoveryRepository: DiscoveryRepository,
    preferencesManager: PreferencesManager
) : ViewModel() {

    private data class SignalSnapshot(
        val trackSignals: List<TrackSignal> = emptyList(),
        val likedTracks: List<Track> = emptyList(),
        val followedArtists: List<ArtistEntity> = emptyList(),
        val recentCollections: List<RecentCollectionEntity> = emptyList(),
        val playAgainIds: Set<String> = emptySet(),
        val localeKey: String = "",
        val scoredTrackSeeds: List<ScoredTrackSeed> = emptyList(),
        val scoredArtistSeeds: List<ScoredArtistSeed> = emptyList()
    )

    private data class LocalComputation(
        val localShelves: List<BrowseShelf>,
        val snapshot: SignalSnapshot,
        val seedSignature: String
    )

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val feedCache = mutableMapOf<String?, HomeUiState.Success>()

    private var fetchJob: Job? = null
    private var continuationJob: Job? = null
    private var discoveryJob: Job? = null
    private var requestedChip: FilterChip? = null
    private var localShelves: List<BrowseShelf> = emptyList()
    private var discoveryShelves: List<BrowseShelf> = emptyList()
    private var latestSnapshot: SignalSnapshot? = null
    private val firstLocalSnapshotReady = CompletableDeferred<Unit>()
    private var lastSeedSignature: String? = null
    private var lastLocaleKey: String? = null
    private val localShelfRefresh = MutableStateFlow(0L)
    private var feedRevision = 0L
    private var discoveryRevision = 0L

    init {
        val localeFlow = preferencesManager.userSettingsFlow
            .map { "${it.contentLanguage}|${it.contentRegion}|${it.allowExplicitContent}" }
            .distinctUntilChanged()

        viewModelScope.launch {
            var previousHistoryIds: List<Long>? = null
            var previousHistoryTracks: List<Track>? = null
            var previousCollections: List<RecentCollectionEntity>? = null
            var previousLikes: List<Track>? = null
            var previousArtists: List<ArtistEntity>? = null
            var previousKeepListening: List<EpisodeProgressEntity>? = null
            var previousAllowExplicit: Boolean? = null
            var collectionCards: List<Track> = emptyList()
            var playAgain: BrowseShelf? = null
            var jumpBackIn: BrowseShelf? = null
            var favoriteArtists: BrowseShelf? = null
            var keepListening: BrowseShelf? = null
            var artistScoresValidUntil = 0L
            val previewCache = mutableMapOf<String, List<Track>>()

            @Suppress("UNCHECKED_CAST")
            combine(
                localMediaRepository.getTrackSignals(limit = 150).distinctUntilChanged(),
                localMediaRepository.getRecentCollections(limit = 20).distinctUntilChanged(),
                localMediaRepository.getLikedTracks().distinctUntilChanged(),
                localMediaRepository.getAllArtists().distinctUntilChanged(),
                localMediaRepository.getKeepListeningEpisodes(limit = 10).distinctUntilChanged(),
                localeFlow,
                discoveryRepository.generationFlow,
                localShelfRefresh
            ) { values ->
                val signalRows = values[0] as List<com.hypermusic.core.data.local.dao.TrackSignalRow>
                val collections = values[1] as List<RecentCollectionEntity>
                val liked = values[2] as List<Track>
                val artists = values[3] as List<ArtistEntity>
                val keepListeningEpisodes = values[4] as List<EpisodeProgressEntity>
                val localeKey = values[5] as String
                val cacheEpoch = values[6] as Long
                val allowExplicit = localeKey.substringAfterLast('|').toBooleanStrictOrNull() ?: true
                val explicitChanged = previousAllowExplicit != allowExplicit

                val signals = signalRows.map { it.toTrackSignal() }
                val permittedSignals = if (allowExplicit) signals else signals.filter { !it.track.isExplicitContent }
                val musicSignals = permittedSignals.filter { TasteProfileScorer.isMusicSeedCandidate(it.track) }
                val recentTracks = musicSignals.take(10).map { it.track }
                val historyStamp = musicSignals.take(10).map { it.lastPlayedAt }

                if (previousHistoryIds != historyStamp || previousHistoryTracks != recentTracks || explicitChanged) {
                    playAgain = recentTracks.takeIf { it.size >= 3 }?.let(::createPlayAgainShelf)
                }

                if (previousKeepListening != keepListeningEpisodes || explicitChanged) {
                    keepListening = TasteProfileScorer.buildKeepListeningShelf(
                        episodes = keepListeningEpisodes,
                        allowExplicit = allowExplicit
                    )
                }

                val collectionsChanged = previousCollections != collections
                if (collectionsChanged || explicitChanged) {
                    if (collectionsChanged) {
                        val activePreviews = collections.mapNotNull { it.previewTracksJson }.toSet()
                        previewCache.keys.retainAll(activePreviews)
                    }
                    collectionCards = buildRecentCollectionCards(collections, previewCache, allowExplicit)
                }
                val permittedLiked = if (allowExplicit) liked else liked.filterNot { it.isExplicitContent }
                if (collectionsChanged || previousLikes != liked || explicitChanged) {
                    jumpBackIn = buildLocalCollectionCards(permittedLiked, collectionCards)
                        .takeIf { it.isNotEmpty() }?.let(::createJumpBackInShelf)
                }

                val now = System.currentTimeMillis()
                val listenUpdated = previousHistoryIds != historyStamp || explicitChanged
                if (collectionsChanged || previousArtists != artists || listenUpdated || now >= artistScoresValidUntil) {
                    favoriteArtists = buildFavoriteArtistsShelf(collections, artists, permittedSignals, now)
                    artistScoresValidUntil = nextArtistScoreChange(collections, artists, now)
                }

                previousHistoryIds = historyStamp
                previousHistoryTracks = recentTracks
                previousCollections = collections
                previousLikes = liked
                previousArtists = artists
                previousKeepListening = keepListeningEpisodes
                previousAllowExplicit = allowExplicit

                val playAgainIds = playAgain?.items?.map { it.id }?.toSet() ?: emptySet()
                val trackSeeds = TasteProfileScorer.scoreTrackSeeds(permittedSignals, permittedLiked, now, limit = 8)
                val artistSeeds = TasteProfileScorer.scoreArtistSeeds(
                    signals = permittedSignals,
                    followedArtists = artists,
                    recentCollections = collections,
                    nowMs = now,
                    limit = 8
                )
                val topTrack = trackSeeds.firstOrNull()?.track?.id.orEmpty()
                val topArtists = artistSeeds.take(2).joinToString(",") { it.id }
                val signature = "$topTrack|$topArtists|$localeKey|$cacheEpoch"

                LocalComputation(
                    localShelves = listOfNotNull(playAgain, jumpBackIn, favoriteArtists, keepListening),
                    snapshot = SignalSnapshot(
                        trackSignals = permittedSignals,
                        likedTracks = permittedLiked,
                        followedArtists = artists,
                        recentCollections = collections,
                        playAgainIds = playAgainIds,
                        localeKey = localeKey,
                        scoredTrackSeeds = trackSeeds,
                        scoredArtistSeeds = artistSeeds
                    ),
                    seedSignature = signature
                )
            }.flowOn(Dispatchers.Default).distinctUntilChanged().catch { error ->
                if (error !is Exception || error is CancellationException) throw error
                Logger.w("HomeViewModel", "Unable to load local Home shelves", error)
                firstLocalSnapshotReady.complete(Unit)
            }.collect { computed ->
                val localeChanged = lastLocaleKey != null && lastLocaleKey != computed.snapshot.localeKey
                lastLocaleKey = computed.snapshot.localeKey
                localShelves = computed.localShelves
                latestSnapshot = computed.snapshot
                firstLocalSnapshotReady.complete(Unit)

                if (localeChanged) {
                    feedCache.clear()
                    discoveryShelves = emptyList()
                    lastSeedSignature = computed.seedSignature
                    invalidateDiscoveryWork()
                    scheduleDiscoveryRefresh(computed.snapshot, force = true)
                    refreshPersonalizedShelves()
                    loadHomeFeed(requestedChip, forceRefresh = true, refreshDiscovery = false)
                } else {
                    refreshPersonalizedShelves()
                    if (computed.seedSignature != lastSeedSignature) {
                        lastSeedSignature = computed.seedSignature
                        scheduleDiscoveryRefresh(computed.snapshot, force = false)
                    }
                }
            }
        }
        loadHomeFeed(null)
    }

    private fun invalidateDiscoveryWork() {
        discoveryRevision++
        discoveryJob?.cancel()
        discoveryJob = null
    }

    private fun scheduleDiscoveryRefresh(snapshot: SignalSnapshot, force: Boolean) {
        val rev = ++discoveryRevision
        discoveryJob?.cancel()
        discoveryJob = viewModelScope.launch {
            try {
                val cached = discoveryRepository.loadCachedHomeDiscoveryShelves(
                    trackSignals = snapshot.trackSignals,
                    likedTracks = snapshot.likedTracks,
                    followedArtists = snapshot.followedArtists,
                    recentCollections = snapshot.recentCollections,
                    playAgainIds = snapshot.playAgainIds,
                    precomputedTrackSeeds = snapshot.scoredTrackSeeds,
                    precomputedArtistSeeds = snapshot.scoredArtistSeeds
                )
                if (rev == discoveryRevision) {
                    discoveryShelves = cached
                    refreshPersonalizedShelves()
                }

                val refreshed = discoveryRepository.refreshHomeDiscoveryShelves(
                    trackSignals = snapshot.trackSignals,
                    likedTracks = snapshot.likedTracks,
                    followedArtists = snapshot.followedArtists,
                    recentCollections = snapshot.recentCollections,
                    playAgainIds = snapshot.playAgainIds,
                    force = force,
                    precomputedTrackSeeds = snapshot.scoredTrackSeeds,
                    precomputedArtistSeeds = snapshot.scoredArtistSeeds
                )
                if (rev == discoveryRevision && (refreshed.isNotEmpty() || cached.isEmpty())) {
                    discoveryShelves = refreshed
                    refreshPersonalizedShelves()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the shelves already on screen if discovery fails.
            }
        }
    }

    private fun refreshPersonalizedShelves() {
        val nextState = reducePersonalizedState(
            currentState = _uiState.value,
            requestedChip = requestedChip,
            cachedDefaultState = feedCache[null],
            localShelves = localShelves,
            discoveryShelves = discoveryShelves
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
                _uiState.value = cached.withPersonalization(localShelves, discoveryShelves)
                return
            }
        }

        fetchJob = viewModelScope.launch {
            val currentState = _uiState.value
            val currentChips = (currentState as? HomeUiState.Success)?.chips ?: emptyList()
            if (currentState is HomeUiState.Success) {
                _uiState.value = currentState.copy(
                    activeChip = chip,
                    isLoadingShelves = true,
                    continuationError = false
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
                _uiState.value = newState.withPersonalization(localShelves, discoveryShelves)

                if (chip == null && newState.remoteShelves.size < PREFETCH_SHELF_THRESHOLD) {
                    loadContinuation(prefetch = true)
                }
            } else {
                val cachedDefault = feedCache[null]
                val fallback = if (chip == null) {
                    HomeUiState.Success(
                        remoteShelves = cachedDefault?.remoteShelves.orEmpty(),
                        chips = cachedDefault?.chips.orEmpty().ifEmpty { currentChips },
                        headerBackdropUrl = cachedDefault?.headerBackdropUrl
                    ).withPersonalization(localShelves, discoveryShelves)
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
                _uiState.value = active.copy(isLoadingMore = false, continuationError = true)
                    .withPersonalization(localShelves, discoveryShelves)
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
                consecutiveEmptyPages = emptyPages
            )
            feedCache[active.activeChip?.params] = next
            _uiState.value = next.withPersonalization(localShelves, discoveryShelves)
        }
    }

    private fun buildLocalCollectionCards(localLikedTracks: List<Track>, recentCards: List<Track>): List<Track> {
        val cards = mutableListOf<Track>()

        if (localLikedTracks.size >= 3) {
            val firstArtwork = localLikedTracks.firstOrNull()?.artwork
            cards.add(
                Track(
                    id = "local_liked_songs",
                    title = "Liked Songs",
                    artist = "Favorites • ${localLikedTracks.size} songs",
                    artwork = firstArtwork,
                    trackType = "playlist",
                    previewTracks = localLikedTracks.take(3)
                )
            )
        }

        cards.addAll(recentCards)
        return cards.distinctBy { it.id }.take(4)
    }

    private fun buildRecentCollectionCards(
        collections: List<RecentCollectionEntity>,
        previewCache: MutableMap<String, List<Track>>,
        allowExplicit: Boolean = true
    ): List<Track> {
        val cards = mutableListOf<Track>()
        for (item in collections) {
            val rawPreviewList = item.previewTracksJson?.let { json ->
                previewCache.getOrPut(json) { LocalMediaRepository.deserializePreviewTracks(json) }
            }.orEmpty()
            val previewList = if (allowExplicit) rawPreviewList else rawPreviewList.filterNot { it.isExplicitContent }
            if (previewList.size >= 3) {
                val subtitle = item.subtitle ?: when (item.type) {
                    "album" -> "Album"
                    "podcast" -> "Podcast"
                    else -> "Playlist"
                }
                cards.add(
                    Track(
                        id = item.id,
                        title = item.title,
                        artist = subtitle,
                        artwork = item.artworkUrl ?: previewList.firstOrNull()?.artwork,
                        trackType = item.type,
                        previewTracks = previewList.take(3)
                    )
                )
            }
        }

        return cards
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
            val ids = signal.track.artists.orEmpty().map { it.id } + listOfNotNull(signal.primaryArtistId)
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
            val visitCount = visited?.visitCount ?: 0
            val listenBoost = minOf(listenCountsByArtist.getOrDefault(artistId, 0), 10)
            val lastVisitedAt = visited?.lastVisitedAt ?: followed?.savedAt ?: 0L

            val recencyBonus = when {
                now - lastVisitedAt < 48L * 3600 * 1000 -> 5
                now - lastVisitedAt < 7L * 24 * 3600 * 1000 -> 2
                else -> 0
            }

            val score = (if (isFollowed) 10 else 0) + (visitCount * 2) + listenBoost + recencyBonus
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
            title = "Artists you love",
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

    private fun createJumpBackInShelf(cards: List<Track>): BrowseShelf {
        return BrowseShelf(
            id = "local_jump_back_in",
            title = "Jump back in",
            type = "collection_cards",
            items = cards
        )
    }

    private fun createPlayAgainShelf(tracks: List<Track>): BrowseShelf {
        return BrowseShelf(
            id = "local_play_again",
            title = "Play again",
            type = "grid",
            items = tracks
        )
    }

    companion object {
        private const val REMOTE_SHELVES_PER_PERSONALIZED = 2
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
            discoveryShelves: List<BrowseShelf>
        ): HomeUiState.Success {
            if (activeChip != null) return this

            val local = localShelves.associateBy { it.id }
            val personalized = listOfNotNull(
                local["local_jump_back_in"],
                discoveryShelves.firstOrNull { it.id.startsWith("home_seed_track:") },
                local["local_favorite_artists"],
                discoveryShelves.firstOrNull { it.id.startsWith("home_seed_artist_primary:") || it.id.startsWith("home_seed_artist:") },
                local["local_keep_listening"],
                discoveryShelves.firstOrNull { it.id.startsWith("home_seed_artist_secondary:") }
            ).iterator()

            val visible = buildList {
                local["local_play_again"]?.let { add(it) }
                remoteShelves.forEachIndexed { index, shelf ->
                    add(shelf)
                    if ((index + 1) % REMOTE_SHELVES_PER_PERSONALIZED == 0 && personalized.hasNext()) {
                        add(personalized.next())
                    }
                }
                if (isExhausted || (continuationError && remoteShelves.isEmpty())) {
                    for (shelf in personalized) add(shelf)
                }
            }
            return if (shelves == visible) this else copy(shelves = visible)
        }

        internal fun reducePersonalizedState(
            currentState: HomeUiState,
            requestedChip: FilterChip?,
            cachedDefaultState: HomeUiState.Success?,
            localShelves: List<BrowseShelf>,
            discoveryShelves: List<BrowseShelf>
        ): HomeUiState {
            if (requestedChip != null || currentState is HomeUiState.Loading) return currentState
            if (currentState is HomeUiState.Success) {
                if (currentState.isLoadingShelves) return currentState
                return currentState.withPersonalization(localShelves, discoveryShelves)
            }

            val base = cachedDefaultState ?: HomeUiState.Success(
                remoteShelves = emptyList(),
                chips = emptyList()
            )
            val recovered = base.withPersonalization(localShelves, discoveryShelves)
            return if (recovered.shelves.isEmpty()) currentState else recovered
        }
    }
}

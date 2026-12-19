package com.hypermusic.feature.shared.screens

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.CollectionContinuationData
import com.hypermusic.core.model.CollectionDetails
import com.hypermusic.core.model.CollectionSortOption
import com.hypermusic.core.model.Track
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import com.hypermusic.feature.shared.components.shouldPaginateCollection
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
sealed interface CollectionUiState {
    val details: CollectionDetails?

    @Immutable
    data class Loading(override val details: CollectionDetails?) : CollectionUiState

    @Immutable
    data class Success(override val details: CollectionDetails) : CollectionUiState

    @Immutable
    data class Error(
        val message: String,
        override val details: CollectionDetails?,
        val friendlyError: FriendlyError? = null
    ) : CollectionUiState
}

enum class PodcastEpisodeFilter(val id: String, val label: String) {
    ALL("all", "All"),
    UNPLAYED("unplayed", "Unplayed"),
    IN_PROGRESS("in_progress", "In progress"),
    PLAYED("played", "Played"),
    DOWNLOADED("downloaded", "Downloaded")
}

internal object CollectionTrackOrganizer {
    fun ensureStableOccurrenceKeys(tracks: List<Track>): List<Track> {
        val seenByTrackId = mutableMapOf<String, Int>()
        return tracks.map { track ->
            val count = seenByTrackId.getOrDefault(track.id, 0) + 1
            seenByTrackId[track.id] = count
            if (!track.occurrenceId.isNullOrBlank()) {
                track
            } else {
                track.copy(occurrenceId = "${track.id}#$count")
            }
        }
    }

    fun availableSortOptions(type: String, details: CollectionDetails): List<CollectionSortOption> {
        return when (type) {
            "podcast" -> {
                details.sortOptions.takeIf { it.isNotEmpty() } ?: listOf(
                    CollectionSortOption("DEFAULT", "Latest", isSelected = true),
                    CollectionSortOption("TITLE", "Title (A–Z)"),
                    CollectionSortOption("DURATION_LONG", "Longest first"),
                    CollectionSortOption("DURATION_SHORT", "Shortest first")
                )
            }
            "playlist" -> {
                if (details.isLocal) {
                    listOf(
                        CollectionSortOption("DEFAULT", "Custom order", isSelected = true),
                        CollectionSortOption("NEWEST", "Recently added"),
                        CollectionSortOption("OLDEST", "Oldest added"),
                        CollectionSortOption("TITLE", "Title (A–Z)"),
                        CollectionSortOption("ARTIST", "Artist (A–Z)"),
                        CollectionSortOption("DURATION_LONG", "Duration")
                    )
                } else {
                    val base = details.sortOptions.takeIf { it.isNotEmpty() } ?: listOf(
                        CollectionSortOption("DEFAULT", "Default ordering", isSelected = true),
                        CollectionSortOption("TITLE", "Title"),
                        CollectionSortOption("ARTIST", "Artist")
                    )
                    if (details.continuationToken == null && base.none { it.id == "DURATION_LONG" }) {
                        base + CollectionSortOption("DURATION_LONG", "Duration")
                    } else {
                        base
                    }
                }
            }
            "album" -> buildList {
                add(CollectionSortOption("DEFAULT", "Track order", isSelected = true))
                if (details.tracks.any { it.playCountEstimate != null }) {
                    add(CollectionSortOption("MOST_PLAYED", "Most played"))
                }
                add(CollectionSortOption("TITLE", "Title (A–Z)"))
                add(CollectionSortOption("DURATION_LONG", "Duration"))
            }
            else -> listOf(CollectionSortOption("DEFAULT", "Default", isSelected = true))
        }
    }

    fun resolveSelectedSortId(
        selectedOverride: String?,
        options: List<CollectionSortOption>
    ): String {
        if (selectedOverride != null && options.any { it.id == selectedOverride }) {
            return selectedOverride
        }
        return options.firstOrNull { it.isSelected }?.id
            ?: options.firstOrNull()?.id
            ?: "DEFAULT"
    }

    fun sortTracksLocally(tracks: List<Track>, sortId: String, type: String): List<Track> = when (sortId) {
        "DEFAULT" -> if (type == "album" && tracks.any { it.trackNumber != null }) {
            tracks.sortedBy { it.trackNumber ?: Int.MAX_VALUE }
        } else {
            tracks
        }
        "NEWEST" -> tracks.sortedWith(compareByDescending<Track> { it.addedAt ?: 0L })
        "OLDEST" -> tracks.sortedWith(compareBy<Track> { it.addedAt ?: Long.MAX_VALUE })
        "TITLE" -> tracks.sortedBy { it.title.lowercase() }
        "ARTIST" -> tracks.sortedWith(compareBy<Track> { it.artist.lowercase() }.thenBy { it.title.lowercase() })
        "ALBUM" -> tracks.sortedWith(compareBy<Track> { it.album?.lowercase() ?: "\uffff" }.thenBy { it.title.lowercase() })
        "MOST_PLAYED" -> tracks.sortedByDescending { it.playCountEstimate ?: -1L }
        "DURATION_LONG" -> tracks.sortedByDescending { it.duration ?: -1L }
        "DURATION_SHORT" -> tracks.sortedBy { it.duration ?: Long.MAX_VALUE }
        else -> tracks
    }

    fun filterPodcastEpisodes(
        tracks: List<Track>,
        filter: PodcastEpisodeFilter,
        progressById: Map<String, EpisodeProgressEntity>,
        downloadedIds: Set<String>
    ): List<Track> = when (filter) {
        PodcastEpisodeFilter.ALL -> tracks
        PodcastEpisodeFilter.DOWNLOADED -> tracks.filter { it.id in downloadedIds }
        PodcastEpisodeFilter.PLAYED -> tracks.filter { isEpisodeCompleted(progressById[it.id]) }
        PodcastEpisodeFilter.IN_PROGRESS -> tracks.filter { isEpisodeInProgress(progressById[it.id]) }
        PodcastEpisodeFilter.UNPLAYED -> tracks.filter {
            val p = progressById[it.id]
            !isEpisodeCompleted(p) && !isEpisodeInProgress(p)
        }
    }

    private fun isEpisodeCompleted(progress: EpisodeProgressEntity?): Boolean {
        if (progress == null) return false
        if (progress.isCompleted) return true
        if (progress.durationMs <= 0L) return false
        return (progress.positionMs * 100L >= progress.durationMs * 93L) ||
            (progress.durationMs > 120_000L && progress.durationMs - progress.positionMs <= 30_000L)
    }

    private fun isEpisodeInProgress(progress: EpisodeProgressEntity?): Boolean {
        if (progress == null || isEpisodeCompleted(progress)) return false
        return progress.positionMs >= 15_000L
    }
}

class CollectionViewModel(
    savedStateHandle: SavedStateHandle,
    private val musicService: MusicService,
    private val repository: com.hypermusic.core.data.repository.LocalMediaRepository
) : ViewModel() {

    private val collectionId: String = checkNotNull(savedStateHandle["id"])
    private val collectionType: String = checkNotNull(savedStateHandle["type"])

    private val optimisticTitle: String? = savedStateHandle["title"]
    private val optimisticSubtitle: String? = savedStateHandle["subtitle"]
    private val optimisticArtworkUrl: String? = savedStateHandle["artworkUrl"]

    private val initialOptimisticDetails = if (optimisticTitle != null && optimisticArtworkUrl != null) {
        CollectionDetails(
            id = collectionId,
            title = optimisticTitle,
            subtitle = optimisticSubtitle ?: "",
            artworkUrl = optimisticArtworkUrl,
            tracks = emptyList()
        )
    } else null

    private val _baseState = MutableStateFlow<CollectionUiState>(CollectionUiState.Loading(initialOptimisticDetails))
    private val _selectedSortId = MutableStateFlow<String?>(null)
    private val _isServerSorted = MutableStateFlow(false)

    val uiState: StateFlow<CollectionUiState> = combine(
        _baseState,
        _selectedSortId,
        _isServerSorted
    ) { base, sortOverride, isServerSorted ->
        if (base is CollectionUiState.Success) {
            val details = base.details
            val options = CollectionTrackOrganizer.availableSortOptions(collectionType, details)
            val activeSortId = CollectionTrackOrganizer.resolveSelectedSortId(sortOverride, options)
            val updatedOptions = options.map { it.copy(isSelected = it.id == activeSortId) }
            val sortedTracks = if (isServerSorted && sortOverride != null && options.any { it.id == activeSortId && it.reloadToken != null }) {
                details.tracks
            } else {
                CollectionTrackOrganizer.sortTracksLocally(details.tracks, activeSortId, collectionType)
            }
            CollectionUiState.Success(
                details.copy(
                    tracks = sortedTracks,
                    sortOptions = updatedOptions
                )
            )
        } else {
            base
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CollectionUiState.Loading(initialOptimisticDetails)
    )

    private val _isSorting = MutableStateFlow(false)
    val isSorting: StateFlow<Boolean> = _isSorting.asStateFlow()

    private val _podcastFilter = MutableStateFlow(PodcastEpisodeFilter.ALL)
    val podcastFilter: StateFlow<PodcastEpisodeFilter> = _podcastFilter.asStateFlow()

    private val _isSaved = MutableStateFlow(false)
    val isSaved: StateFlow<Boolean> = _isSaved.asStateFlow()

    private val _paging = MutableStateFlow(CollectionPagingState())
    internal val paging = _paging.asStateFlow()

    private var continuationJob: Job? = null
    private var sortJob: Job? = null
    private var localObserverJob: Job? = null

    val savedEpisodeIds: StateFlow<Set<String>> = if (collectionType == "podcast") {
        repository.getAllSavedEpisodes()
            .map { episodes -> episodes.map { it.episodeId }.toSet() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    } else {
        MutableStateFlow(emptySet())
    }

    val episodeProgressById: StateFlow<Map<String, EpisodeProgressEntity>> = if (collectionType == "podcast") {
        repository.observeAllEpisodeProgress()
            .map { list -> list.associateBy { it.episodeId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    } else {
        MutableStateFlow(emptyMap())
    }

    init {
        loadCollection()
        checkIfSaved()
    }

    private fun checkIfSaved() {
        viewModelScope.launch {
            when (collectionType) {
                "album" -> repository.isAlbumSaved(collectionId).collect { _isSaved.value = it }
                "playlist" -> repository.isPlaylistSaved(collectionId).collect { _isSaved.value = it }
                "podcast" -> repository.isPodcastSaved(collectionId).collect { _isSaved.value = it }
            }
        }
    }

    fun setPodcastFilter(filter: PodcastEpisodeFilter) {
        _podcastFilter.value = filter
    }

    fun selectSortOption(optionId: String) {
        val currentSuccess = _baseState.value as? CollectionUiState.Success ?: return
        val options = CollectionTrackOrganizer.availableSortOptions(collectionType, currentSuccess.details)
        val activeId = CollectionTrackOrganizer.resolveSelectedSortId(_selectedSortId.value, options)
        if (activeId == optionId) return

        val chosen = options.firstOrNull { it.id == optionId } ?: return
        val details = currentSuccess.details
        val shouldUseServerReload = !details.isLocal &&
            chosen.reloadToken != null &&
            (collectionType == "podcast" || details.continuationToken != null || chosen.id == "TOP_VOTED")

        if (!shouldUseServerReload) {
            sortJob?.cancel()
            _isSorting.value = false
            _isServerSorted.value = false
            _selectedSortId.value = optionId
            return
        }

        val reloadToken = chosen.reloadToken ?: return
        sortJob?.cancel()
        continuationJob?.cancel()
        _isSorting.value = true
        sortJob = viewModelScope.launch {
            try {
                val result = musicService.reloadCollectionSection(
                    type = collectionType,
                    reloadToken = reloadToken,
                    title = details.title,
                    subtitle = details.creator?.name ?: details.subtitle,
                    creatorId = details.creator?.id ?: details.artists?.firstOrNull()?.id,
                    artworkUrl = details.artworkUrl,
                    collectionId = collectionId,
                    creatorIsUserProfile = details.creator?.isUserProfile ?: details.creatorIsUserProfile
                )
                result.onSuccess { page ->
                    val normalizedTracks = CollectionTrackOrganizer.ensureStableOccurrenceKeys(page.tracks)
                    _paging.value = CollectionPagingState()
                    _isServerSorted.value = true
                    _selectedSortId.value = optionId
                    _baseState.value = CollectionUiState.Success(
                        details.copy(
                            tracks = normalizedTracks,
                            continuationToken = page.continuationToken,
                            sortOptions = page.sortOptions ?: details.sortOptions
                        )
                    )
                }.onFailure {
                    if (collectionType != "podcast") {
                        _isServerSorted.value = false
                        _selectedSortId.value = optionId
                    }
                }
            } finally {
                _isSorting.value = false
            }
        }
    }

    fun toggleSave() {
        viewModelScope.launch {
            val state = _baseState.value
            if (state is CollectionUiState.Success) {
                if (_isSaved.value) {
                    when (collectionType) {
                        "album" -> repository.unsaveAlbum(collectionId)
                        "playlist" -> repository.unsavePlaylist(collectionId)
                        "podcast" -> repository.unsavePodcast(collectionId)
                    }
                } else {
                    repository.saveCollectionDetails(collectionType, state.details)
                }
            }
        }
    }

    fun isEpisodeSaved(episodeId: String) = repository.isEpisodeSaved(episodeId)

    fun toggleSaveEpisode(track: Track, showTitle: String? = null) {
        viewModelScope.launch {
            repository.isEpisodeSaved(track.id).firstOrNull()?.let { isSaved ->
                if (isSaved) {
                    repository.unsaveEpisodeForLater(track.id)
                } else {
                    repository.saveEpisodeForLater(
                        track,
                        showId = collectionId,
                        showTitle = showTitle ?: (_baseState.value as? CollectionUiState.Success)?.details?.title
                    )
                }
            }
        }
    }

    fun loadCollection() {
        _paging.value = CollectionPagingState()
        continuationJob?.cancel()
        sortJob?.cancel()
        localObserverJob?.cancel()
        _isSorting.value = false
        _isServerSorted.value = false
        _selectedSortId.value = null
        val retainedDetails = _baseState.value.details ?: initialOptimisticDetails
        _baseState.value = CollectionUiState.Loading(retainedDetails)
        viewModelScope.launch {
            var hadLocal = false
            try {
                val localDetails: CollectionDetails? = when (collectionType) {
                    "album" -> repository.observeOrderedAlbumDetails(collectionId).firstOrNull()
                    "playlist" -> repository.observeOrderedPlaylistDetails(collectionId).firstOrNull()
                    "podcast" -> repository.loadSavedPodcastDetails(collectionId)
                    else -> null
                }
                if (localDetails != null) {
                    hadLocal = true
                    val localArtwork = localDetails.artworkUrl.ifBlank { retainedDetails?.artworkUrl.orEmpty() }
                    val resolvedLocal = localDetails.copy(
                        artworkUrl = localArtwork,
                        tracks = CollectionTrackOrganizer.ensureStableOccurrenceKeys(localDetails.tracks)
                    )
                    _baseState.value = CollectionUiState.Success(resolvedLocal)
                    recordVisitIfValid(resolvedLocal)
                    if (collectionType == "playlist" && resolvedLocal.isLocal) {
                        observeLocalPlaylistUpdates(localArtwork)
                        return@launch
                    }
                }
            } catch (_: Exception) {
            }

            // Refresh remotely after local snapshot; retain local data if refresh fails.
            val result = when (collectionType) {
                "album" -> musicService.getAlbumDetails(collectionId)
                "playlist" -> musicService.getPlaylistDetails(collectionId)
                "podcast" -> musicService.getPodcastDetails(collectionId)
                else -> Result.failure(Exception("Unknown collection type"))
            }

            if (result.isSuccess) {
                val remoteDetails = result.getOrNull()!!
                val currentArtwork = when (val state = _baseState.value) {
                    is CollectionUiState.Success -> state.details.artworkUrl
                    is CollectionUiState.Loading -> state.details?.artworkUrl
                    else -> null
                }
                val finalArtwork = when {
                    remoteDetails.artworkUrl.isNotBlank() -> remoteDetails.artworkUrl
                    !currentArtwork.isNullOrBlank() -> currentArtwork
                    !retainedDetails?.artworkUrl.isNullOrBlank() -> retainedDetails.artworkUrl
                    else -> ""
                }
                val mergedDetails = remoteDetails.copy(
                    artworkUrl = finalArtwork,
                    tracks = CollectionTrackOrganizer.ensureStableOccurrenceKeys(remoteDetails.tracks)
                )
                _baseState.value = CollectionUiState.Success(mergedDetails)
                recordVisitIfValid(mergedDetails)
            } else if (!hadLocal) {
                val exception = result.exceptionOrNull()
                val friendly = ErrorClassifier.classify(exception)
                _baseState.value = CollectionUiState.Error(
                    message = friendly.title,
                    details = retainedDetails,
                    friendlyError = friendly
                )
            }
        }
    }

    private fun observeLocalPlaylistUpdates(fallbackArtwork: String) {
        localObserverJob?.cancel()
        localObserverJob = viewModelScope.launch {
            repository.observeOrderedPlaylistDetails(collectionId).collect { latest ->
                if (latest != null) {
                    _baseState.value = CollectionUiState.Success(
                        latest.copy(
                            artworkUrl = latest.artworkUrl.ifBlank { fallbackArtwork },
                            tracks = CollectionTrackOrganizer.ensureStableOccurrenceKeys(latest.tracks)
                        )
                    )
                }
            }
        }
    }

    fun loadMore(retry: Boolean = false) {
        if (_isSorting.value) return
        val details = (_baseState.value as? CollectionUiState.Success)?.details ?: return
        if (
            !shouldPaginateCollection(
                type = collectionType,
                podcastFilter = _podcastFilter.value,
                visibleTracksEmpty = details.tracks.isEmpty(),
                continuationToken = details.continuationToken
            )
        ) return
        val token = details.continuationToken ?: return
        val request = _paging.value.request(token, retry) ?: return
        _paging.value = request
        continuationJob = viewModelScope.launch {
            try {
                val result = musicService.getCollectionContinuation(
                    type = collectionType,
                    continuationToken = token,
                    title = details.title,
                    subtitle = details.creator?.name ?: details.subtitle,
                    creatorId = details.creator?.id ?: details.artists?.firstOrNull()?.id,
                    artworkUrl = details.artworkUrl,
                    collectionId = collectionId,
                    creatorIsUserProfile = details.creator?.isUserProfile ?: details.creatorIsUserProfile
                )
                val latest = (_baseState.value as? CollectionUiState.Success)?.details ?: return@launch
                if (_paging.value !== request || latest.continuationToken != token) return@launch
                val completed = request.complete(success = result.isSuccess)
                result.onSuccess { page ->
                    val merged = completed.merge(latest, page, preserveOccurrences = collectionType == "playlist")
                    _baseState.value = CollectionUiState.Success(
                        merged.copy(tracks = CollectionTrackOrganizer.ensureStableOccurrenceKeys(merged.tracks))
                    )
                }
                _paging.value = completed
            } finally {
                if (_paging.value === request) _paging.value = request.copy(loadingCursor = null)
            }
        }
    }

    private fun recordVisitIfValid(details: CollectionDetails) {
        if (details.title.isNotBlank()) {
            viewModelScope.launch {
                repository.recordCollectionVisit(
                    id = details.id.ifBlank { collectionId },
                    type = collectionType,
                    title = details.title,
                    subtitle = (details.creator?.name ?: details.subtitle).ifBlank { null },
                    artworkUrl = details.artworkUrl.ifBlank { null },
                    previewTracks = details.tracks.take(3)
                )
            }
        }
    }
}

internal data class CollectionPagingState(
    val loadingCursor: String? = null,
    val failedCursor: String? = null,
    val appliedCursors: Set<String> = emptySet()
) {
    fun request(cursor: String, retry: Boolean = false): CollectionPagingState? {
        if (loadingCursor != null || cursor in appliedCursors || (!retry && cursor == failedCursor)) return null
        return copy(loadingCursor = cursor, failedCursor = null)
    }

    fun complete(success: Boolean): CollectionPagingState {
        val cursor = requireNotNull(loadingCursor)
        return copy(
            loadingCursor = null,
            failedCursor = cursor.takeUnless { success },
            appliedCursors = if (success) appliedCursors + cursor else appliedCursors
        )
    }

    fun merge(details: CollectionDetails, page: CollectionContinuationData, preserveOccurrences: Boolean): CollectionDetails {
        val tracks = if (preserveOccurrences) page.tracks else {
            val existing = details.tracks.mapTo(mutableSetOf()) { it.id }
            page.tracks.filter { existing.add(it.id) }
        }
        val shelves = details.shelves.mapTo(mutableSetOf()) { it.id }
        return details.copy(
            tracks = details.tracks + tracks,
            shelves = details.shelves + page.shelves.filter { shelves.add(it.id) },
            continuationToken = page.continuationToken?.takeUnless { it in appliedCursors }
        )
    }
}

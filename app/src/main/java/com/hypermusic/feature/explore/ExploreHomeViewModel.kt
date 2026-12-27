package com.hypermusic.feature.explore

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Immutable
sealed interface ExploreHomeUiState {
    @Immutable
    object Loading : ExploreHomeUiState

    @Immutable
    data class Error(
        val message: String,
        val friendlyError: FriendlyError? = null
    ) : ExploreHomeUiState

    @Immutable
    data class Success(
        val shortcuts: List<Track>,
        val genreShelves: List<BrowseShelf>,
        val shelves: List<BrowseShelf>
    ) : ExploreHomeUiState
}

class ExploreHomeViewModel(
    private val musicService: MusicService
) : ViewModel() {

    private val _uiState = MutableStateFlow<ExploreHomeUiState>(ExploreHomeUiState.Loading)
    val uiState: StateFlow<ExploreHomeUiState> = _uiState.asStateFlow()

    private var fetchJob: Job? = null
    private var loadRevision = 0L

    init {
        loadExplore()
    }

    fun loadExplore() {
        val revision = ++loadRevision
        fetchJob?.cancel()
        _uiState.value = ExploreHomeUiState.Loading

        fetchJob = viewModelScope.launch {
            try {
                val result = musicService.getExplorePage(EXPLORE_BROWSE_ID)
                ensureActive()
                if (revision != loadRevision) return@launch

                result.onSuccess { rawShelves ->
                    _uiState.value = classifyShelves(rawShelves)
                }.onFailure { exception ->
                    if (exception is CancellationException) throw exception
                    val friendly = ErrorClassifier.classify(exception)
                    _uiState.value = ExploreHomeUiState.Error(friendly.title, friendly)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                if (revision != loadRevision) return@launch
                val friendly = ErrorClassifier.classify(e)
                _uiState.value = ExploreHomeUiState.Error(friendly.title, friendly)
            }
        }
    }

    private fun classifyShelves(rawShelves: List<BrowseShelf>): ExploreHomeUiState.Success {
        val shortcuts = mutableListOf<Track>()
        val genreShelves = mutableListOf<BrowseShelf>()
        val contentShelves = mutableListOf<BrowseShelf>()

        for (shelf in rawShelves) {
            if (shelf.items.isEmpty()) continue
            val allGenres = shelf.items.all { it.trackType == "genre" }
            if (allGenres) {
                val (shortcutItems, genreItems) = shelf.items.partition {
                    it.id.substringBefore("|||") in SHORTCUT_IDS
                }
                shortcuts.addAll(shortcutItems)
                if (genreItems.isNotEmpty()) {
                    genreShelves.add(shelf.copy(items = genreItems.distinctBy { it.id }))
                }
            } else {
                contentShelves.add(shelf)
            }
        }

        return ExploreHomeUiState.Success(
            shortcuts = shortcuts.distinctBy { it.id },
            genreShelves = genreShelves,
            shelves = contentShelves
        )
    }

    companion object {
        private const val EXPLORE_BROWSE_ID = "FEmusic_explore"
        private val SHORTCUT_IDS = setOf(
            "FEmusic_new_releases", "new", "FEmusic_charts", "charts",
            "FEmusic_moods_and_genres", "moods", "moods_and_genres",
            "FEmusic_non_music_audio", "FEmusic_podcasts", "podcasts"
        )
    }
}

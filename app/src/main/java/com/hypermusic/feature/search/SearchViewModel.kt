package com.hypermusic.feature.search

import android.util.LruCache
import androidx.compose.runtime.Immutable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.local.entity.SearchHistoryEntity
import com.hypermusic.core.data.repository.SearchHistoryRepository
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.SearchFilter
import com.hypermusic.core.model.SearchSuggestions
import com.hypermusic.core.model.Track
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch

@Immutable
sealed interface SearchUiState {
    @Immutable
    object Initial : SearchUiState
    @Immutable
    data class Categories(val shelves: List<BrowseShelf>, val isLoading: Boolean = false) : SearchUiState
    @Immutable
    object Searching : SearchUiState
    @Immutable
    data class Success(
        val query: String,
        val results: List<Track>,
        val filters: List<SearchFilter>,
        val activeFilter: SearchFilter?,
        val pendingFilter: SearchFilter? = null,
        val isFiltering: Boolean = false
    ) : SearchUiState
    @Immutable
    data class Error(val message: String, val friendlyError: FriendlyError? = null) : SearchUiState
}

@Immutable
data class SearchScreenState(
    val uiState: SearchUiState = SearchUiState.Initial,
    val suggestions: SearchSuggestions = SearchSuggestions(),
    val isFocused: Boolean = false
)

class SearchViewModel(
    private val musicService: MusicService,
    private val searchHistoryRepository: SearchHistoryRepository
) : ViewModel() {

    val recentHistory: StateFlow<List<SearchHistoryEntity>> = searchHistoryRepository
        .recentSearchHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _filterFailures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val filterFailures = _filterFailures.asSharedFlow()

    private val _uiState = MutableStateFlow<SearchUiState>(SearchUiState.Initial)
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _suggestions = MutableStateFlow(SearchSuggestions())
    val suggestions: StateFlow<SearchSuggestions> = _suggestions.asStateFlow()

    private val _isFocused = MutableStateFlow(false)
    val isFocused: StateFlow<Boolean> = _isFocused.asStateFlow()

    private val suggestionCache = LruCache<String, SearchSuggestions>(30)

    val screenState: StateFlow<SearchScreenState> = combine(
        _uiState,
        _suggestions,
        _isFocused
    ) { ui, sugg, foc ->
        SearchScreenState(uiState = ui, suggestions = sugg, isFocused = foc)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchScreenState())

    private var searchJob: Job? = null
    private var suggestionFetchJob: Job? = null
    private var activeSuggestionFetchKey: String? = null
    private var cachedCategories = emptyList<BrowseShelf>()

    init {
        loadExploreCategories()
        setupSuggestionDebounce()
    }

    fun loadExploreCategories() {
        viewModelScope.launch {
            if (_uiState.value is SearchUiState.Initial || _uiState.value is SearchUiState.Error) {
                _uiState.value = SearchUiState.Categories(cachedCategories, isLoading = true)
            }

            val result = musicService.getExplorePage("FEmusic_moods_and_genres")
            val nextState = resolveExploreCategoriesState(result, cachedCategories)
            cachedCategories = nextState.shelves
            if (_uiState.value is SearchUiState.Categories || _uiState.value is SearchUiState.Initial) {
                _uiState.value = nextState
            }
        }
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private fun setupSuggestionDebounce() {
        viewModelScope.launch {
            _searchQuery
                .debounce(200)
                .distinctUntilChanged()
                .filter { it.trim().length >= 2 && _isFocused.value }
                .collectLatest { query ->
                    requestSuggestions(query)
                }
        }
    }

    private fun requestSuggestions(query: String) {
        val cleanQuery = query.lowercase().trim()
        if (cleanQuery.length < 2) return

        val cached = suggestionCache.get(cleanQuery)
        if (cached != null) {
            if (_searchQuery.value.trim().lowercase() == cleanQuery) {
                _suggestions.value = cached
            }
            return
        }

        if (activeSuggestionFetchKey == cleanQuery && suggestionFetchJob?.isActive == true) {
            return
        }

        suggestionFetchJob?.cancel()
        activeSuggestionFetchKey = cleanQuery
        suggestionFetchJob = viewModelScope.launch {
            try {
                fetchSuggestionsInternal(cleanQuery)
            } finally {
                if (activeSuggestionFetchKey == cleanQuery) {
                    activeSuggestionFetchKey = null
                }
            }
        }
    }

    private suspend fun fetchSuggestionsInternal(cleanQuery: String) {
        val result = musicService.getSearchSuggestions(cleanQuery)
        if (result.isSuccess) {
            val raw = result.getOrNull() ?: SearchSuggestions()
            val filtered = SearchSuggestions(
                queries = raw.queries
                    .map { it.trim() }
                    .distinctBy { it.lowercase() }
                    .take(8),
                richItems = raw.richItems
                    .distinctBy { it.id }
                    .take(3)
            )

            suggestionCache.put(cleanQuery, filtered)

            if (_searchQuery.value.trim().lowercase() == cleanQuery) {
                _suggestions.value = filtered
            }
        }
    }

    fun onQueryChange(query: String) {
        _searchQuery.value = query
        val clean = query.trim().lowercase()
        if (clean.length < 2) {
            _suggestions.value = SearchSuggestions()
        } else {
            suggestionCache.get(clean)?.let { cached ->
                _suggestions.value = cached
            }
        }
        if (query.isEmpty()) resetResults()
    }

    fun setFocused(focused: Boolean) {
        _isFocused.value = focused
        if (!focused) {
            suggestionFetchJob?.cancel()
            activeSuggestionFetchKey = null
            _suggestions.value = SearchSuggestions()
        } else if (_searchQuery.value.trim().length >= 2) {
            requestSuggestions(_searchQuery.value)
        }
    }

    fun cancelSearch() {
        suggestionFetchJob?.cancel()
        activeSuggestionFetchKey = null
        _searchQuery.value = ""
        _isFocused.value = false
        _suggestions.value = SearchSuggestions()
        resetResults()
    }

    private fun resetResults() {
        searchJob?.cancel()
        val showLoader = cachedCategories.isEmpty() && _uiState.value !is SearchUiState.Categories
        _uiState.value = SearchUiState.Categories(cachedCategories, isLoading = showLoader)
        if (cachedCategories.isEmpty()) loadExploreCategories()
    }

    fun insertQueryToBar(query: String) {
        _searchQuery.value = query
        setFocused(true)
    }

    fun removeHistoryEntry(normalizedQuery: String) {
        viewModelScope.launch {
            searchHistoryRepository.removeSearchEntry(normalizedQuery)
        }
    }

    fun submitSearch(query: String, recordHistory: Boolean = true) {
        val finalQuery = query.trim()
        if (finalQuery.isEmpty()) return

        _searchQuery.value = finalQuery
        setFocused(false)
        _uiState.value = SearchUiState.Searching
        _suggestions.value = SearchSuggestions()

        if (recordHistory) {
            viewModelScope.launch {
                searchHistoryRepository.recordQuery(finalQuery)
            }
        }

        requestResults(finalQuery)
    }

    fun selectFilter(filter: SearchFilter?) {
        val current = _uiState.value as? SearchUiState.Success ?: return
        if (current.isFiltering && current.pendingFilter == filter) return
        _uiState.value = current.copy(pendingFilter = filter, isFiltering = true)
        requestResults(current.query, filter, current)
    }

    private fun requestResults(query: String, filter: SearchFilter? = null, previous: SearchUiState.Success? = null) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val result = musicService.search(query, filter)
            ensureActive()
            val page = result.getOrNull()
            _uiState.value = when {
                page != null -> SearchUiState.Success(
                    query = query,
                    results = page.tracks.distinctBy { it.id },
                    filters = page.filters.ifEmpty { previous?.filters.orEmpty() },
                    activeFilter = page.selectedFilter ?: filter
                )
                previous != null -> {
                    _filterFailures.tryEmit(Unit)
                    previous.copy(pendingFilter = null, isFiltering = false)
                }
                else -> {
                    val friendly = ErrorClassifier.classify(result.exceptionOrNull())
                    SearchUiState.Error(friendly.title, friendly)
                }
            }
        }
    }
}

internal fun resolveExploreCategoriesState(
    result: Result<List<BrowseShelf>>,
    cachedCategories: List<BrowseShelf>
): SearchUiState.Categories {
    val shelves = result.getOrNull() ?: cachedCategories
    return SearchUiState.Categories(shelves = shelves, isLoading = false)
}

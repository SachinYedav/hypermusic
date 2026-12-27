package com.hypermusic.feature.mix

import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.repository.CustomMixRepository
import com.hypermusic.core.model.MAX_MIX_FILTERS
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val MAX_MIX_SEEDS = 5
const val MIN_SEARCH_QUERY_LENGTH = 2

enum class CreateMixStep {
    PICK_MUSIC,
    ADJUST
}

@Immutable
data class CreateMixUiState(
    val step: CreateMixStep = CreateMixStep.PICK_MUSIC,
    val suggestedSeeds: List<MixSeed> = emptyList(),
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val searchResults: List<MixSeed> = emptyList(),
    val isLoadingSeeds: Boolean = true,
    val isSearching: Boolean = false,
    val seedsError: FriendlyError? = null,
    val searchError: FriendlyError? = null,
    val selectedSeeds: List<MixSeed> = emptyList(),
    val variety: MixVariety = MixVariety.MEDIUM,
    val discovery: MixDiscovery = MixDiscovery.BLEND,
    val availableFilterChips: List<RadioChip> = emptyList(),
    val isLoadingFilters: Boolean = false,
    val selectedFilterLabels: List<String> = emptyList(),
    val isCreating: Boolean = false,
    val createError: FriendlyError? = null
) {
    val isActiveSearchQuery: Boolean
        get() = searchQuery.trim().length >= MIN_SEARCH_QUERY_LENGTH

    val displayedSeeds: List<MixSeed>
        get() = if (isActiveSearchQuery) searchResults else suggestedSeeds
}

sealed interface CreateMixEvent {
    data class MixCreated(val mixId: String) : CreateMixEvent
    data class ShowMessage(val message: String, val isError: Boolean = false) : CreateMixEvent
}

class CreateMixViewModel(
    private val customMixRepository: CustomMixRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CreateMixUiState())
    val uiState: StateFlow<CreateMixUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<CreateMixEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<CreateMixEvent> = _events.asSharedFlow()

    private val searchCache = LruCache<String, List<MixSeed>>(20)
    private var lastFetchedQueryKey: String? = null
    private var searchJob: Job? = null
    private var filterChipsJob: Job? = null
    private var lastChipsSeedSignature: List<String>? = null

    init {
        loadSuggestedSeeds()
    }

    fun loadSuggestedSeeds() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSeeds = true, seedsError = null) }
            try {
                val seeds = customMixRepository.loadSuggestedSeeds(limit = 24)
                _uiState.update {
                    it.copy(
                        suggestedSeeds = seeds,
                        isLoadingSeeds = false,
                        seedsError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingSeeds = false,
                        seedsError = ErrorClassifier.classify(e)
                    )
                }
            }
        }
    }

    fun setSearchActive(active: Boolean) {
        if (active) {
            _uiState.update { it.copy(isSearchActive = true) }
        } else {
            searchJob?.cancel()
            lastFetchedQueryKey = null
            _uiState.update {
                it.copy(
                    isSearchActive = false,
                    searchQuery = "",
                    searchResults = emptyList(),
                    isSearching = false,
                    searchError = null
                )
            }
        }
    }

    fun searchSeeds(query: String) {
        val trimmed = query.trim()
        val key = trimmed.lowercase()
        if (trimmed.length < MIN_SEARCH_QUERY_LENGTH) {
            searchJob?.cancel()
            lastFetchedQueryKey = null
            _uiState.update {
                it.copy(
                    searchQuery = query,
                    searchResults = emptyList(),
                    isSearching = false,
                    searchError = null
                )
            }
            return
        }

        val cached = searchCache.get(key)
        if (cached != null) {
            searchJob?.cancel()
            lastFetchedQueryKey = key
            _uiState.update {
                it.copy(
                    searchQuery = query,
                    searchResults = cached,
                    isSearching = false,
                    searchError = null
                )
            }
            return
        }

        if (key == lastFetchedQueryKey && _uiState.value.searchError == null) {
            _uiState.update { it.copy(searchQuery = query) }
            return
        }

        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = query, searchError = null) }

        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            executeSeedSearch(trimmed, key)
        }
    }

    fun submitSearch(query: String) {
        val trimmed = query.trim()
        val key = trimmed.lowercase()
        if (trimmed.length < MIN_SEARCH_QUERY_LENGTH) return

        searchCache.get(key)?.let { cached ->
            searchJob?.cancel()
            lastFetchedQueryKey = key
            _uiState.update {
                it.copy(
                    searchQuery = query,
                    searchResults = cached,
                    isSearching = false,
                    searchError = null
                )
            }
            return
        }

        searchJob?.cancel()
        _uiState.update { it.copy(searchQuery = query, searchError = null) }
        searchJob = viewModelScope.launch {
            executeSeedSearch(trimmed, key)
        }
    }

    private suspend fun executeSeedSearch(trimmed: String, key: String) {
        _uiState.update { it.copy(isSearching = true, searchError = null) }
        val result = try {
            customMixRepository.searchSeeds(trimmed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        currentCoroutineContext().ensureActive()
        if (_uiState.value.searchQuery.trim().lowercase() != key) return

        result.onSuccess { results ->
            searchCache.put(key, results)
            lastFetchedQueryKey = key
            _uiState.update {
                it.copy(
                    searchResults = results,
                    isSearching = false,
                    searchError = null
                )
            }
        }.onFailure { throwable ->
            _uiState.update {
                it.copy(
                    isSearching = false,
                    searchError = ErrorClassifier.classify(throwable)
                )
            }
        }
    }

    fun retryCurrentList() {
        val currentQuery = _uiState.value.searchQuery
        if (currentQuery.trim().length >= MIN_SEARCH_QUERY_LENGTH) {
            lastFetchedQueryKey = null
            submitSearch(currentQuery)
        } else {
            loadSuggestedSeeds()
        }
    }

    fun toggleSeedSelection(seed: MixSeed) {
        val current = _uiState.value.selectedSeeds
        val existingIndex = current.indexOfFirst { it.id == seed.id }
        if (existingIndex >= 0) {
            val updated = current.toMutableList().apply { removeAt(existingIndex) }
            _uiState.update { it.copy(selectedSeeds = updated) }
            return
        }
        if (current.size >= MAX_MIX_SEEDS) {
            _events.tryEmit(CreateMixEvent.ShowMessage("Up to $MAX_MIX_SEEDS artists or songs"))
            return
        }
        _uiState.update { it.copy(selectedSeeds = current + seed) }
    }

    fun removeSeed(seed: MixSeed) {
        val updated = _uiState.value.selectedSeeds.filterNot { it.id == seed.id }
        val shouldReturnToPick = _uiState.value.step == CreateMixStep.ADJUST && updated.isEmpty()
        _uiState.update {
            it.copy(
                selectedSeeds = updated,
                step = if (shouldReturnToPick) CreateMixStep.PICK_MUSIC else it.step
            )
        }
        if (_uiState.value.step == CreateMixStep.ADJUST && updated.isNotEmpty()) {
            loadFilterChips(updated)
        }
    }

    fun goToAdjustStep() {
        val seeds = _uiState.value.selectedSeeds
        if (seeds.isEmpty()) return
        _uiState.update { it.copy(step = CreateMixStep.ADJUST, createError = null) }
        val signature = seeds.map { it.id }
        if (signature != lastChipsSeedSignature) {
            loadFilterChips(seeds)
        }
    }

    fun backToPickMusic() {
        _uiState.update { it.copy(step = CreateMixStep.PICK_MUSIC, createError = null) }
    }

    fun setVariety(variety: MixVariety) {
        _uiState.update { it.copy(variety = variety) }
    }

    fun setDiscovery(discovery: MixDiscovery) {
        _uiState.update { it.copy(discovery = discovery) }
    }

    fun toggleFilterChip(label: String) {
        val next = toggleMixFilter(_uiState.value.selectedFilterLabels, label)
        if (next == null) {
            _events.tryEmit(CreateMixEvent.ShowMessage("Up to $MAX_MIX_FILTERS filters"))
            return
        }
        _uiState.update { it.copy(selectedFilterLabels = next) }
    }

    fun resetAdjustments() {
        _uiState.update {
            it.copy(
                variety = MixVariety.MEDIUM,
                discovery = MixDiscovery.BLEND,
                selectedFilterLabels = emptyList(),
                createError = null
            )
        }
    }

    fun createMix() {
        val state = _uiState.value
        if (state.isCreating || state.selectedSeeds.isEmpty()) return

        _uiState.update { it.copy(isCreating = true, createError = null) }
        viewModelScope.launch {
            val result = try {
                customMixRepository.createAndSaveMix(
                    seeds = state.selectedSeeds,
                    variety = state.variety,
                    discovery = state.discovery,
                    selectedFilterLabels = state.selectedFilterLabels
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                _uiState.update { it.copy(isCreating = false) }
            }

            result.onSuccess { mix ->
                _uiState.update { it.copy(isCreating = false, createError = null) }
                _events.tryEmit(CreateMixEvent.MixCreated(mix.mixId))
            }.onFailure { throwable ->
                val friendly = ErrorClassifier.classify(throwable)
                _uiState.update { it.copy(isCreating = false, createError = friendly) }
                _events.tryEmit(CreateMixEvent.ShowMessage(friendly.title, isError = true))
            }
        }
    }

    private fun loadFilterChips(seeds: List<MixSeed>) {
        filterChipsJob?.cancel()
        val signature = seeds.map { it.id }
        lastChipsSeedSignature = signature
        _uiState.update { it.copy(isLoadingFilters = true) }

        filterChipsJob = viewModelScope.launch {
            val chips = try {
                customMixRepository.fetchAvailableFilterChips(seeds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            ensureActive()
            if (lastChipsSeedSignature != signature) return@launch

            _uiState.update { state ->
                val availableTitles = chips.mapTo(hashSetOf()) { it.title }
                val preservedSelection = state.selectedFilterLabels.filter { it in availableTitles }
                state.copy(
                    availableFilterChips = chips,
                    isLoadingFilters = false,
                    selectedFilterLabels = preservedSelection
                )
            }
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
    }
}

package com.hypermusic.feature.mix

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.repository.CustomMixRepository
import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.model.AUTO_MIX_ID_PREFIX
import com.hypermusic.core.model.CUSTOM_MIX_ID_PREFIX
import com.hypermusic.core.model.CustomMix
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import com.hypermusic.feature.shared.state.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class MixDetailUiState(
    val mix: CustomMix? = null,
    val isLoading: Boolean = true,
    val isAutoMix: Boolean = false,
    val isSavingToMixes: Boolean = false,
    val error: FriendlyError? = null,
    val availableFilterChips: List<RadioChip> = emptyList(),
    val isLoadingFilters: Boolean = false,
    val isUpdating: Boolean = false
)

sealed interface MixDetailEvent {
    data class ShowMessage(val message: String, val type: ToastType = ToastType.INFO) : MixDetailEvent
    data object MixUpdated : MixDetailEvent
    data class PromotedToCustomMix(val mixId: String) : MixDetailEvent
}

class MixDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val customMixRepository: CustomMixRepository,
    private val discoveryRepository: DiscoveryRepository
) : ViewModel() {

    private val rawMixId: String? = savedStateHandle.get<String>("mixId")
    private val rawAutoSeedId: String? = savedStateHandle.get<String>("autoSeedId")
    val isAutoMix: Boolean = rawAutoSeedId?.isNotBlank() == true
    val mixId: String = if (isAutoMix) {
        ""
    } else {
        decodeRouteId(rawMixId, CUSTOM_MIX_ID_PREFIX)
    }
    val autoSeedId: String = if (isAutoMix) {
        decodeRouteId(rawAutoSeedId, AUTO_MIX_ID_PREFIX)
    } else {
        ""
    }

    private val _uiState = MutableStateFlow(MixDetailUiState(isAutoMix = isAutoMix))
    val uiState: StateFlow<MixDetailUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<MixDetailEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<MixDetailEvent> = _events.asSharedFlow()

    private var observeJob: Job? = null
    private var filterChipsJob: Job? = null
    private var loadedChipsSeedSignature: List<String>? = null
    private var mutationInFlight = false

    init {
        observeMix()
    }

    fun observeMix() {
        if (isAutoMix) {
            if (autoSeedId.isBlank()) {
                _uiState.update { it.copy(isLoading = false, isAutoMix = true, mix = null, error = null) }
                return
            }
            observeJob?.cancel()
            observeJob = viewModelScope.launch {
                _uiState.update { it.copy(isLoading = it.mix == null, isAutoMix = true, error = null) }
                try {
                    val snap = discoveryRepository.getAutoMixSnapshot(autoSeedId)
                    if (snap == null) {
                        _uiState.update { it.copy(mix = null, isLoading = false, isAutoMix = true, error = null) }
                    } else {
                        val now = System.currentTimeMillis()
                        val ephemeralMix = CustomMix(
                            mixId = "$AUTO_MIX_ID_PREFIX${snap.seedTrackId}",
                            title = snap.title,
                            seeds = snap.seeds,
                            variety = MixVariety.MEDIUM,
                            discovery = MixDiscovery.BLEND,
                            selectedFilterLabel = null,
                            artworkUrls = listOfNotNull(snap.artworkUrl),
                            tracks = snap.tracks,
                            createdAt = now,
                            updatedAt = now
                        )
                        _uiState.update {
                            it.copy(
                                mix = ephemeralMix,
                                isLoading = false,
                                isAutoMix = true,
                                error = null
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isAutoMix = true,
                            error = ErrorClassifier.classify(e)
                        )
                    }
                }
            }
            return
        }
        if (mixId.isBlank()) {
            _uiState.update { it.copy(isLoading = false, mix = null, error = null) }
            return
        }
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = it.mix == null, error = null) }
            customMixRepository.observeMixById(mixId)
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = ErrorClassifier.classify(throwable)
                        )
                    }
                }
                .collect { mix ->
                    _uiState.update { state ->
                        state.copy(
                            mix = mix,
                            isLoading = false,
                            error = null
                        )
                    }
                }
        }
    }

    fun ensureFilterChipsLoaded() {
        val seeds = _uiState.value.mix?.seeds ?: return
        if (seeds.isEmpty()) return
        val signature = seeds.map { it.id }
        if (signature == loadedChipsSeedSignature && _uiState.value.availableFilterChips.isNotEmpty()) {
            return
        }
        loadFilterChips(seeds, signature)
    }

    private fun loadFilterChips(seeds: List<MixSeed>, signature: List<String>) {
        filterChipsJob?.cancel()
        loadedChipsSeedSignature = signature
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
            if (loadedChipsSeedSignature != signature) return@launch

            _uiState.update {
                it.copy(
                    availableFilterChips = chips,
                    isLoadingFilters = false
                )
            }
        }
    }

    fun saveAutoMixToMixes() {
        if (!isAutoMix) return
        val mix = _uiState.value.mix ?: return
        if (_uiState.value.isSavingToMixes || mix.seeds.isEmpty()) return

        launchMutation {
            _uiState.update { it.copy(isSavingToMixes = true) }
            try {
                val saved = customMixRepository.createAndSaveMix(
                    seeds = mix.seeds,
                    variety = mix.variety,
                    discovery = mix.discovery,
                    selectedFilterLabels = emptyList(),
                    customTitle = mix.title
                ).getOrThrow()
                _events.tryEmit(MixDetailEvent.ShowMessage("Saved to Mixes", ToastType.SUCCESS))
                _events.tryEmit(MixDetailEvent.PromotedToCustomMix(saved.mixId))
            } finally {
                _uiState.update { it.copy(isSavingToMixes = false) }
            }
        }
    }

    fun updateMix(
        variety: MixVariety,
        discovery: MixDiscovery,
        selectedFilterLabels: List<String>
    ) {
        val mix = _uiState.value.mix ?: return
        launchMutation {
            _uiState.update { it.copy(isUpdating = true) }
            try {
                if (isAutoMix) {
                    val saved = customMixRepository.createAndSaveMix(
                        seeds = mix.seeds,
                        variety = variety,
                        discovery = discovery,
                        selectedFilterLabels = selectedFilterLabels,
                        customTitle = mix.title
                    ).getOrThrow()
                    _events.tryEmit(MixDetailEvent.MixUpdated)
                    _events.tryEmit(MixDetailEvent.ShowMessage("Saved to Mixes", ToastType.SUCCESS))
                    _events.tryEmit(MixDetailEvent.PromotedToCustomMix(saved.mixId))
                } else {
                    val updated = customMixRepository.updateMix(
                        mixId = mix.mixId,
                        title = mix.title,
                        seeds = mix.seeds,
                        variety = variety,
                        discovery = discovery,
                        selectedFilterLabels = selectedFilterLabels,
                        rebuildTracks = true
                    ).getOrThrow()
                    _uiState.update { it.copy(mix = updated) }
                    _events.tryEmit(MixDetailEvent.MixUpdated)
                    _events.tryEmit(MixDetailEvent.ShowMessage("Mix updated", ToastType.SUCCESS))
                }
            } finally {
                _uiState.update { it.copy(isUpdating = false) }
            }
        }
    }

    fun renameMix(newTitle: String) {
        if (isAutoMix) return
        val mix = _uiState.value.mix ?: return
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty() || trimmed == mix.title) return

        launchMutation {
            val updated = customMixRepository.updateMix(
                mixId = mix.mixId,
                title = trimmed,
                seeds = mix.seeds,
                variety = mix.variety,
                discovery = mix.discovery,
                selectedFilterLabels = mix.selectedFilterLabels,
                rebuildTracks = false
            ).getOrThrow()
            _uiState.update { it.copy(mix = updated) }
            _events.tryEmit(MixDetailEvent.ShowMessage("Mix renamed", ToastType.SUCCESS))
        }
    }

    private fun decodeRouteId(raw: String?, prefix: String): String =
        raw.orEmpty().removePrefix(prefix).trim()

    private fun launchMutation(block: suspend () -> Unit) {
        if (mutationInFlight) return
        mutationInFlight = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(MixDetailEvent.ShowMessage(ErrorClassifier.classify(e).title, ToastType.ERROR))
            } finally {
                mutationInFlight = false
            }
        }
    }
}

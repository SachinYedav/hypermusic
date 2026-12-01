package com.hypermusic.feature.ringtone

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.ringtone.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@Immutable
sealed interface RingtoneEditorPhase {
    data object PreparingSource : RingtoneEditorPhase
    data object Ready : RingtoneEditorPhase
    data class Exporting(val progress: Float = 0f) : RingtoneEditorPhase
    data class Error(val message: String) : RingtoneEditorPhase
}

@Immutable
data class RingtoneEditorUiState(
    val track: Track,
    val phase: RingtoneEditorPhase = RingtoneEditorPhase.PreparingSource,
    val totalDurationMs: Long = 0,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 30_000,
    val windowAmplitudes: List<Float> = emptyList(),
    val windowStartMs: Long = 0,
    val windowEndMs: Long = 0,
    val waveformLoading: Boolean = false,
    val waveformError: String? = null,
    val showWriteSettingsRationale: Boolean = false,
    val requestLegacyStoragePermission: Boolean = false,
    val applyResult: RingtoneApplyResult? = null
)

class RingtoneEditorViewModel(
    private val savedStateHandle: SavedStateHandle,
    context: Context,
    playerRepository: PlayerRepository,
    private val sourceResolver: RingtoneSourceResolver,
    private val waveformExtractor: AudioWaveformExtractor,
    private val exporter: RingtoneExporter,
    private val ringtoneWriter: SystemRingtoneWriter,
    private val tempRegistry: RingtoneTempRegistry
) : ViewModel() {
    // Navigation has already decoded String arguments. Decoding again corrupts literal % sequences.
    private val track = Track(
        id = checkNotNull(savedStateHandle[ARG_TRACK_ID]),
        title = savedStateHandle[ARG_TITLE] ?: "Unknown track",
        artist = savedStateHandle[ARG_ARTIST] ?: "Unknown artist",
        trackType = savedStateHandle[ARG_TRACK_TYPE] ?: "song",
        isDeviceLocal = savedStateHandle[ARG_IS_DEVICE_LOCAL] ?: false
    )
    private val preview = RingtonePreviewPlayer(context.applicationContext, playerRepository)
    val isPreviewPlaying = preview.isPlaying
    val previewPositionMs = preview.positionMs
    val previewError = preview.error
    private var sourceUri: Uri? = null
    private var sourceMetadata: AudioMetadata? = null
    private var prepareJob: Job? = null
    private var waveformJob: Job? = null
    private var exportJob: Job? = null
    private var requestedWaveformWindow: Pair<Long, Long>? = null
    private var foreground = false
    private val _uiState = MutableStateFlow(RingtoneEditorUiState(track,
        trimStartMs = savedStateHandle[KEY_START] ?: 0,
        trimEndMs = savedStateHandle[KEY_END] ?: DEFAULT_CLIP_MS))
    val uiState = _uiState.asStateFlow()

    init { prepareEditor() }

    fun prepareEditor() {
        if (exportJob?.isActive == true) return
        val previous = prepareJob
        previous?.cancel()
        prepareJob = viewModelScope.launch {
            previous?.join()
            waveformJob?.cancelAndJoin()
            waveformJob = null
            requestedWaveformWindow = null
            preview.pause()
            sourceUri = null
            sourceMetadata = null
            _uiState.update { it.copy(phase = RingtoneEditorPhase.PreparingSource, applyResult = null) }
            try {
                val uri = sourceResolver.resolve(track)
                val metadata = waveformExtractor.probe(uri)
                val selection = RingtonePolicy.selection(_uiState.value.trimStartMs, _uiState.value.trimEndMs, metadata.durationMs)
                sourceUri = uri
                sourceMetadata = metadata
                persistRange(selection.first, selection.last)
                preview.prepare(uri, selection.first, selection.last)
                _uiState.update { it.copy(phase = RingtoneEditorPhase.Ready, totalDurationMs = metadata.durationMs,
                    trimStartMs = selection.first, trimEndMs = selection.last, windowAmplitudes = emptyList(),
                    windowStartMs = 0, windowEndMs = 0, waveformError = null) }
                resumePendingAction()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(phase = RingtoneEditorPhase.Error(e.message ?: "Unable to open this audio.")) }
            }
        }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val state = _uiState.value
        if (state.phase != RingtoneEditorPhase.Ready) return
        val range = RingtonePolicy.selection(startMs, endMs, state.totalDurationMs)
        persistRange(range.first, range.last)
        _uiState.update { it.copy(trimStartMs = range.first, trimEndMs = range.last) }
        syncPreview()
    }

    fun moveSelection(startMs: Long) {
        val state = _uiState.value
        val length = state.trimEndMs - state.trimStartMs
        val start = startMs.coerceIn(0, (state.totalDurationMs - length).coerceAtLeast(0))
        updateTrimRange(start, start + length)
    }

    private fun syncPreview() {
        val state = _uiState.value
        preview.updateRange(state.trimStartMs, state.trimEndMs)
    }

    fun requestWaveformWindow(startMs: Long, endMs: Long) {
        val uri = sourceUri ?: return
        val metadata = sourceMetadata ?: return
        val state = _uiState.value
        if (state.phase != RingtoneEditorPhase.Ready || endMs <= startMs ||
            endMs - startMs > RingtonePolicy.MAX_WAVEFORM_MS) return
        val targetWindow = startMs to endMs
        requestedWaveformWindow = targetWindow
        if (state.windowStartMs == startMs && state.windowEndMs == endMs && state.windowAmplitudes.isNotEmpty()) {
            waveformJob?.cancel()
            waveformJob = null
            if (state.waveformLoading || state.waveformError != null) {
                _uiState.update { it.copy(waveformLoading = false, waveformError = null) }
            }
            return
        }
        val previous = waveformJob
        previous?.cancel()
        waveformJob = viewModelScope.launch {
            previous?.join()
            if (previous != null) delay(160)
            if (requestedWaveformWindow != targetWindow) return@launch
            _uiState.update { it.copy(waveformLoading = true, waveformError = null) }
            try {
                val bars = waveformExtractor.extractWindow(uri, metadata, startMs, endMs, 180)
                ensureActive()
                if (requestedWaveformWindow != targetWindow) return@launch
                _uiState.update { it.copy(windowAmplitudes = bars,
                    windowStartMs = startMs, windowEndMs = endMs, waveformLoading = false) }
            } catch (e: TimeoutCancellationException) {
                if (requestedWaveformWindow == targetWindow) {
                    _uiState.update { it.copy(waveformLoading = false, waveformError = "Waveform unavailable. You can still preview and trim.") }
                }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                if (requestedWaveformWindow == targetWindow) {
                    _uiState.update { it.copy(waveformLoading = false, waveformError = "Waveform unavailable. You can still preview and trim.") }
                }
            }
        }
    }

    fun togglePreviewPlayback() {
        val state = _uiState.value
        if (state.phase == RingtoneEditorPhase.Ready) preview.togglePlayPause(state.trimStartMs, state.trimEndMs)
    }
    fun seekPreview(positionMs: Long) = preview.seekTo(positionMs)
    fun onLifecycleStop() { foreground = false; preview.pause() }
    fun onLifecycleResume() { foreground = true; resumePendingAction() }
    fun onApplyRingtoneClicked() = requestAction(true)
    fun onSaveToRingtonesOnlyClicked() = requestAction(false)

    private fun requestAction(apply: Boolean) {
        if (_uiState.value.phase != RingtoneEditorPhase.Ready) return
        preview.pause()
        savedStateHandle[KEY_ACTION] = if (apply) "apply" else "save"
        when {
            !ringtoneWriter.hasLegacyStorageWritePermission() -> _uiState.update { it.copy(requestLegacyStoragePermission = true) }
            apply && !ringtoneWriter.canWriteSystemSettings() -> _uiState.update { it.copy(showWriteSettingsRationale = true) }
            else -> resumePendingAction()
        }
    }

    private fun resumePendingAction() {
        val action = savedStateHandle.get<String>(KEY_ACTION) ?: return
        if (!foreground || _uiState.value.phase != RingtoneEditorPhase.Ready || exportJob?.isActive == true) return
        if (!ringtoneWriter.hasLegacyStorageWritePermission() || (action == "apply" && !ringtoneWriter.canWriteSystemSettings())) return
        savedStateHandle[KEY_ACTION] = null
        _uiState.update { it.copy(showWriteSettingsRationale = false, requestLegacyStoragePermission = false) }
        exportAndApply(action == "apply")
    }

    fun onLegacyStoragePermissionResult(granted: Boolean) {
        _uiState.update { it.copy(requestLegacyStoragePermission = false) }
        if (!granted) {
            savedStateHandle[KEY_ACTION] = null
            _uiState.update { it.copy(applyResult = RingtoneApplyResult.Failed("Storage access is needed to save audio on this Android version.")) }
        } else if (savedStateHandle.get<String>(KEY_ACTION) == "apply" && !ringtoneWriter.canWriteSystemSettings()) {
            _uiState.update { it.copy(showWriteSettingsRationale = true) }
        } else resumePendingAction()
    }
    fun dismissWriteSettingsRationale() {
        savedStateHandle[KEY_ACTION] = null
        _uiState.update { it.copy(showWriteSettingsRationale = false) }
    }
    fun dismissApplyResult() { _uiState.update { it.copy(applyResult = null) } }

    fun cancelExport() {
        val job = exportJob?.takeIf { it.isActive } ?: return
        job.cancel()
        viewModelScope.launch {
            job.join()
            if (exportJob === job) _uiState.update { it.copy(phase = RingtoneEditorPhase.Ready) }
        }
    }

    private fun exportAndApply(apply: Boolean) {
        val uri = sourceUri ?: return
        val snapshot = _uiState.value
        waveformJob?.cancel()
        _uiState.update { it.copy(phase = RingtoneEditorPhase.Exporting(), waveformLoading = false) }
        exportJob = viewModelScope.launch {
            var output: java.io.File? = null
            try {
                waveformJob?.join()
                val result = ringtoneWriter.reuseSavedRingtone(track, snapshot.trimStartMs, snapshot.trimEndMs, apply)
                    ?: run {
                        check(sourceResolver.resolve(track) == uri) { "This file changed. Reopen the editor to use it." }
                        val exported = exporter.exportToM4a(uri, snapshot.trimStartMs, snapshot.trimEndMs) { progress ->
                            _uiState.update { it.copy(phase = RingtoneEditorPhase.Exporting(progress * 0.9f)) }
                        }
                        output = exported
                        ensureActive()
                        ringtoneWriter.saveAndApplyRingtone(exported, track, snapshot.trimStartMs, snapshot.trimEndMs, apply)
                    }
                when (result) {
                    RingtoneApplyResult.WriteSettingsPermissionRequired -> {
                        savedStateHandle[KEY_ACTION] = if (apply) "apply" else "save"
                        _uiState.update { it.copy(phase = RingtoneEditorPhase.Ready, showWriteSettingsRationale = true) }
                    }
                    RingtoneApplyResult.LegacyStoragePermissionRequired -> {
                        savedStateHandle[KEY_ACTION] = if (apply) "apply" else "save"
                        _uiState.update { it.copy(phase = RingtoneEditorPhase.Ready, requestLegacyStoragePermission = true) }
                    }
                    else -> _uiState.update { it.copy(phase = RingtoneEditorPhase.Ready, applyResult = result) }
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(phase = RingtoneEditorPhase.Ready,
                    applyResult = RingtoneApplyResult.Failed(e.message ?: "Unable to save this ringtone.")) }
            } finally { tempRegistry.releaseAndDelete(output) }
        }
    }

    private fun persistRange(start: Long, end: Long) { savedStateHandle[KEY_START] = start; savedStateHandle[KEY_END] = end }
    override fun onCleared() {
        prepareJob?.cancel(); waveformJob?.cancel(); exportJob?.cancel(); preview.release()
        super.onCleared()
    }

    companion object {
        const val ARG_TRACK_ID = "trackId"
        const val ARG_TITLE = "title"
        const val ARG_ARTIST = "artist"
        const val ARG_TRACK_TYPE = "trackType"
        const val ARG_IS_DEVICE_LOCAL = "isDeviceLocal"
        private const val DEFAULT_CLIP_MS = 30_000L
        private const val KEY_START = "ringtone_trim_start_ms"
        private const val KEY_END = "ringtone_trim_end_ms"
        private const val KEY_ACTION = "ringtone_pending_action"
    }
}

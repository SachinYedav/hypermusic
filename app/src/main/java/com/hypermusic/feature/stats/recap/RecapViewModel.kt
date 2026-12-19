package com.hypermusic.feature.stats.recap

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.repository.RecapEventPlanner
import com.hypermusic.core.data.repository.StatsRepository
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.AudioPreviewPlayer
import com.hypermusic.core.player.PreviewPlaybackState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

@Immutable
data class RecapUiState(
    val isLoading: Boolean = true,
    val selectedEvent: RecapEventSpec = RecapEventPlanner.yearEventSpec(LocalDate.now().year),
    val summary: ListeningStatsSummary = ListeningStatsSummary(StatsTimeframe.THIS_YEAR),
    val slides: List<RecapSlide> = emptyList()
)

class RecapViewModel(
    savedStateHandle: SavedStateHandle,
    private val statsRepository: StatsRepository,
    private val previewPlayer: AudioPreviewPlayer
) : ViewModel() {

    private val eventSpec: RecapEventSpec = resolveEvent(savedStateHandle)

    val previewState: StateFlow<PreviewPlaybackState> = previewPlayer.state

    val uiState: StateFlow<RecapUiState> = statsRepository
        .observeRecapInsights(event = eventSpec, topLimit = 10)
        .map { insights ->
            RecapUiState(
                isLoading = false,
                selectedEvent = insights.event,
                summary = insights.summary,
                slides = RecapSlideBuilder.buildSlides(insights)
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = RecapUiState(selectedEvent = eventSpec)
        )

    fun playSlideTrack(track: Track) {
        previewPlayer.playTrack(track = track, repeat = true, fadeInMs = 240L)
    }

    fun pausePreview() {
        previewPlayer.pause()
    }

    fun stopPreview() {
        previewPlayer.stop()
    }

    fun resumeMainIfPausedByUs() {
        previewPlayer.resumeMainIfPausedByUs()
    }

    fun markRecapCompleted(eventKey: String) {
        viewModelScope.launch {
            statsRepository.markRecapCompleted(eventKey)
        }
    }

    override fun onCleared() {
        previewPlayer.release()
        super.onCleared()
    }

    internal companion object {
        fun resolveEvent(savedStateHandle: SavedStateHandle): RecapEventSpec {
            val year = when (val rawYear = savedStateHandle.get<Any?>("year")) {
                is Number -> rawYear.toInt()
                is String -> rawYear.toIntOrNull()
                else -> null
            }?.takeIf { it > 0 }
            if (year != null) {
                return RecapEventPlanner.yearEventSpec(year)
            }
            return RecapEventPlanner.activeYearBannerEvent(System.currentTimeMillis())
                ?: RecapEventPlanner.yearEventSpec(LocalDate.now().year)
        }
    }
}

package com.hypermusic.feature.stats

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.repository.StatsRepository
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsTimeframe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth

@Immutable
data class StatsUiState(
    val isLoading: Boolean = true,
    val selectedPeriod: StatsPeriod = StatsPeriod.Preset(StatsTimeframe.ALL_TIME),
    val summary: ListeningStatsSummary = ListeningStatsSummary(StatsTimeframe.ALL_TIME),
    val availablePastYears: List<Int> = emptyList(),
    val availableActiveMonths: List<YearMonth> = emptyList(),
    val availableRecapYears: List<Int> = emptyList(),
    val completedRecapKeys: Set<String> = emptySet()
)

class StatsViewModel(
    private val statsRepository: StatsRepository
) : ViewModel() {

    private val _selectedPeriod = MutableStateFlow<StatsPeriod>(StatsPeriod.Preset(StatsTimeframe.ALL_TIME))

    @OptIn(ExperimentalCoroutinesApi::class)
    private val summaryFlow = _selectedPeriod.flatMapLatest { period ->
        statsRepository.observePeriodStats(period = period, topLimit = STATS_SHELF_LIMIT)
    }

    val uiState: StateFlow<StatsUiState> = combine(
        _selectedPeriod,
        summaryFlow,
        statsRepository.observeStatsMetadata()
    ) { period, summary, metadata ->
        StatsUiState(
            isLoading = false,
            selectedPeriod = period,
            summary = summary,
            availablePastYears = metadata.availablePastYears,
            availableActiveMonths = metadata.availableActiveMonths,
            availableRecapYears = metadata.availableRecapYears,
            completedRecapKeys = metadata.completedRecapKeys
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = StatsUiState()
    )

    fun selectPeriod(period: StatsPeriod) {
        if (period != _selectedPeriod.value) {
            _selectedPeriod.value = period
        }
    }

    private companion object {
        const val STATS_SHELF_LIMIT = 15
    }
}

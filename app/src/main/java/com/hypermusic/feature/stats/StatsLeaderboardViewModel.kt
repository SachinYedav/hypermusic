package com.hypermusic.feature.stats

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.repository.StatsRepository
import com.hypermusic.core.model.RankedAlbumStat
import com.hypermusic.core.model.RankedArtistStat
import com.hypermusic.core.model.RankedTrackStat
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsSectionType
import com.hypermusic.core.model.StatsSortOrder
import com.hypermusic.core.model.StatsTimeframe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

@Immutable
data class StatsLeaderboardUiState(
    val isLoading: Boolean = true,
    val sectionType: StatsSectionType = StatsSectionType.TOP_TRACKS,
    val title: String = StatsSectionType.TOP_TRACKS.defaultTitle,
    val subtitle: String = StatsTimeframe.ALL_TIME.label,
    val period: StatsPeriod = StatsPeriod.Preset(StatsTimeframe.ALL_TIME),
    val sortOrder: StatsSortOrder = StatsSortOrder.PLAYS,
    val rankedTracks: List<RankedTrackStat> = emptyList(),
    val rankedArtists: List<RankedArtistStat> = emptyList(),
    val rankedAlbums: List<RankedAlbumStat> = emptyList()
) {
    val isEmpty: Boolean
        get() = when (sectionType) {
            StatsSectionType.TOP_TRACKS -> rankedTracks.isEmpty()
            StatsSectionType.TOP_ARTISTS -> rankedArtists.isEmpty()
            StatsSectionType.TOP_ALBUMS -> rankedAlbums.isEmpty()
        }
}

class StatsLeaderboardViewModel(
    savedStateHandle: SavedStateHandle,
    statsRepository: StatsRepository
) : ViewModel() {

    private val sectionId: String = savedStateHandle["section"] ?: StatsSectionType.TOP_TRACKS.routeId
    private val initialTitle: String? = savedStateHandle["title"]
    private val sectionType: StatsSectionType =
        StatsSectionType.fromRouteId(sectionId) ?: StatsSectionType.TOP_TRACKS
    private val resolvedPeriod: StatsPeriod = resolvePeriod(savedStateHandle)
    private val sortOrderFlow = MutableStateFlow(StatsSortOrder.PLAYS)

    fun setSortOrder(order: StatsSortOrder) {
        sortOrderFlow.value = order
    }

    val uiState: StateFlow<StatsLeaderboardUiState> = combine(
        statsRepository.observePeriodStats(period = resolvedPeriod, topLimit = Int.MAX_VALUE),
        sortOrderFlow
    ) { summary, sortOrder ->
        val tracks = if (sectionType == StatsSectionType.TOP_TRACKS) {
            sortTracks(summary.topTracks, sortOrder)
        } else {
            emptyList()
        }
        val artists = if (sectionType == StatsSectionType.TOP_ARTISTS) {
            sortArtists(summary.topArtists, sortOrder)
        } else {
            emptyList()
        }
        val albums = if (sectionType == StatsSectionType.TOP_ALBUMS) {
            sortAlbums(summary.topAlbums, sortOrder)
        } else {
            emptyList()
        }
        val count = when (sectionType) {
            StatsSectionType.TOP_TRACKS -> tracks.size
            StatsSectionType.TOP_ARTISTS -> artists.size
            StatsSectionType.TOP_ALBUMS -> albums.size
        }
        StatsLeaderboardUiState(
            isLoading = false,
            sectionType = sectionType,
            title = initialTitle?.ifBlank { null } ?: sectionType.defaultTitle,
            subtitle = buildSubtitle(sectionType, resolvedPeriod, count),
            period = resolvedPeriod,
            sortOrder = sortOrder,
            rankedTracks = tracks,
            rankedArtists = artists,
            rankedAlbums = albums
        )
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = StatsLeaderboardUiState(
                sectionType = sectionType,
                title = initialTitle?.ifBlank { null } ?: sectionType.defaultTitle,
                subtitle = StatsFormatters.formatPeriodLabel(resolvedPeriod),
                period = resolvedPeriod
            )
        )

    internal companion object {
        fun resolvePeriod(savedStateHandle: SavedStateHandle): StatsPeriod {
            val startDay = savedStateHandle.get<String>("startDay")?.toLongOrNull()
            val endDay = savedStateHandle.get<String>("endDay")?.toLongOrNull()
            if (startDay != null && endDay != null) {
                return StatsPeriod.CustomRange(
                    startDate = LocalDate.ofEpochDay(startDay),
                    endDate = LocalDate.ofEpochDay(endDay)
                )
            }
            val year = savedStateHandle.get<String>("year")?.toIntOrNull()?.takeIf { it > 0 }
            val month = savedStateHandle.get<String>("month")?.toIntOrNull()?.takeIf { it in 1..12 }
            if (year != null && month != null) {
                return StatsPeriod.Month(year, month)
            }
            if (year != null) {
                return StatsPeriod.Year(year)
            }
            val timeframeName = savedStateHandle.get<String>("timeframe")
            val timeframe = StatsTimeframe.entries.firstOrNull { it.name == timeframeName }
                ?: StatsTimeframe.ALL_TIME
            return StatsPeriod.Preset(timeframe)
        }

        fun buildSubtitle(
            sectionType: StatsSectionType,
            period: StatsPeriod,
            count: Int
        ): String {
            val periodLabel = StatsFormatters.formatPeriodLabel(period)
            if (count <= 0) return periodLabel
            val noun = when (sectionType) {
                StatsSectionType.TOP_TRACKS -> if (count == 1) "song" else "songs"
                StatsSectionType.TOP_ARTISTS -> if (count == 1) "artist" else "artists"
                StatsSectionType.TOP_ALBUMS -> if (count == 1) "album" else "albums"
            }
            return "$periodLabel • $count $noun"
        }

        fun sortTracks(
            items: List<RankedTrackStat>,
            sortOrder: StatsSortOrder
        ): List<RankedTrackStat> = sortByOrder(
            items = items,
            sortOrder = sortOrder,
            listenTimeMs = { it.totalListenTimeMs },
            playCount = { it.playCount },
            label = { it.track.title }
        )

        fun sortArtists(
            items: List<RankedArtistStat>,
            sortOrder: StatsSortOrder
        ): List<RankedArtistStat> = sortByOrder(
            items = items,
            sortOrder = sortOrder,
            listenTimeMs = { it.totalListenTimeMs },
            playCount = { it.playCount },
            label = { it.name }
        )

        fun sortAlbums(
            items: List<RankedAlbumStat>,
            sortOrder: StatsSortOrder
        ): List<RankedAlbumStat> = sortByOrder(
            items = items,
            sortOrder = sortOrder,
            listenTimeMs = { it.totalListenTimeMs },
            playCount = { it.playCount },
            label = { it.title }
        )

        private inline fun <T> sortByOrder(
            items: List<T>,
            sortOrder: StatsSortOrder,
            crossinline listenTimeMs: (T) -> Long,
            crossinline playCount: (T) -> Int,
            crossinline label: (T) -> String
        ): List<T> = when (sortOrder) {
            StatsSortOrder.PLAYS -> items
            StatsSortOrder.LISTEN_TIME -> items.sortedWith(
                compareByDescending<T> { listenTimeMs(it) }
                    .thenByDescending { playCount(it) }
                    .thenBy { label(it).lowercase() }
            )
        }
    }
}

package com.hypermusic.feature.library

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.data.repository.LocalMediaRepository
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.DatedSection
import com.hypermusic.core.utils.groupByDateBucket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId

enum class HistoryFilter(val label: String) {
    SONGS("Songs"),
    PODCASTS("Podcasts")
}

@Immutable
data class HistoryUiState(
    val activeFilter: HistoryFilter? = null,
    val hasAnyHistory: Boolean = false,
    val sections: List<DatedSection<Track>> = emptyList(),
    val filteredTracks: List<Track> = emptyList()
)

/** Exposes date-grouped listening history with Songs/Podcasts filtering and removal actions. */
class HistoryViewModel(
    localMediaRepository: LocalMediaRepository,
    private val playerRepository: PlayerRepository,
    downloadRepository: DownloadRepository
) : ViewModel() {

    private val _activeFilter = MutableStateFlow<HistoryFilter?>(null)

    val currentTrack = playerRepository.currentTrack
    val isPlaying = playerRepository.isPlaying
    val downloadQueue = downloadRepository.downloadQueue

    val uiState: StateFlow<HistoryUiState> = combine(
        localMediaRepository.getRecentHistory(limit = 200),
        _activeFilter
    ) { tracks, filter ->
        val filtered = tracks.filter { it.matchesHistoryFilter(filter) }
        HistoryUiState(
            activeFilter = filter,
            hasAnyHistory = tracks.isNotEmpty(),
            sections = groupByDateBucket(
                items = filtered,
                timestampSelector = { it.lastPlayedAt ?: 0L }
            ),
            filteredTracks = filtered
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HistoryUiState())

    fun setFilter(filter: HistoryFilter?) {
        _activeFilter.value = filter
    }

    fun playTrack(track: Track) {
        val visibleTracks = uiState.value.filteredTracks
        val index = visibleTracks.indexOfFirst { it.id == track.id }
        if (index >= 0) {
            playerRepository.playTracks(visibleTracks, index, PlaybackSource(PlaybackSource.Kind.LIBRARY, "History"))
        } else {
            playerRepository.playTrack(track)
        }
    }
}

internal fun Track.matchesHistoryFilter(filter: HistoryFilter?): Boolean = when (filter) {
    null -> true
    HistoryFilter.SONGS -> trackType != "podcast_episode" && trackType != "podcast"
    HistoryFilter.PODCASTS -> trackType == "podcast_episode" || trackType == "podcast"
}

internal fun buildHistorySections(
    tracks: List<Track>,
    filter: HistoryFilter?,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<DatedSection<Track>> =
    groupByDateBucket(
        items = tracks.filter { it.matchesHistoryFilter(filter) },
        timestampSelector = { it.lastPlayedAt ?: 0L },
        nowMillis = nowMillis,
        zoneId = zoneId
    )

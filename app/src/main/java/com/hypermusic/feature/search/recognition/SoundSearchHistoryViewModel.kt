package com.hypermusic.feature.search.recognition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.local.entity.RecognitionHistoryEntity
import com.hypermusic.core.data.repository.SearchHistoryRepository
import com.hypermusic.core.data.repository.toDomainTrack
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.DatedSection
import com.hypermusic.core.utils.groupByDateBucket
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

typealias SoundHistorySection = DatedSection<RecognitionHistoryEntity>

class SoundSearchHistoryViewModel(
    private val searchHistoryRepository: SearchHistoryRepository,
    private val playerRepository: PlayerRepository
) : ViewModel() {

    val sections: StateFlow<List<SoundHistorySection>> = searchHistoryRepository
        .recentRecognitionHistory
        .map { entries -> groupRecognitionHistoryByDate(entries) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentTrack = playerRepository.currentTrack
    val isPlaying = playerRepository.isPlaying

    fun playRecognizedTrack(entry: RecognitionHistoryEntity): Boolean {
        if (entry.matchedTrackId.isNullOrBlank()) return false
        playerRepository.playTrack(entry.toDomainTrack())
        return true
    }

    fun removeEntry(trackKey: String) {
        viewModelScope.launch {
            searchHistoryRepository.removeRecognitionEntry(trackKey)
        }
    }
}

internal fun groupRecognitionHistoryByDate(
    entries: List<RecognitionHistoryEntity>,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<SoundHistorySection> =
    groupByDateBucket(
        items = entries,
        timestampSelector = { it.recognizedAt },
        nowMillis = nowMillis,
        zoneId = zoneId
    )

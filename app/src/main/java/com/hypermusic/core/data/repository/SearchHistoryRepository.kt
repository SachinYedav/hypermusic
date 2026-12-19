package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.RecognitionHistoryDao
import com.hypermusic.core.data.local.dao.SearchHistoryDao
import com.hypermusic.core.data.local.entity.RecognitionHistoryEntity
import com.hypermusic.core.data.local.entity.SearchHistoryEntity
import com.hypermusic.core.model.SongRecognitionMatch
import com.hypermusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class SearchHistoryRepository(
    private val searchHistoryDao: SearchHistoryDao,
    private val recognitionHistoryDao: RecognitionHistoryDao
) {
    companion object {
        const val MAX_SEARCH_HISTORY_ENTRIES = 30
        const val MAX_RECOGNITION_HISTORY_ENTRIES = 50
    }

    val recentSearchHistory: Flow<List<SearchHistoryEntity>> =
        searchHistoryDao.observeRecent(MAX_SEARCH_HISTORY_ENTRIES)

    val recentRecognitionHistory: Flow<List<RecognitionHistoryEntity>> =
        recognitionHistoryDao.observeRecent(MAX_RECOGNITION_HISTORY_ENTRIES)

    suspend fun recordQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        val entry = SearchHistoryEntity(
            normalizedQuery = SearchHistoryEntity.normalize(clean),
            query = clean,
            searchedAt = System.currentTimeMillis()
        )
        withContext(Dispatchers.IO) {
            searchHistoryDao.recordAndPrune(entry, MAX_SEARCH_HISTORY_ENTRIES)
        }
    }

    suspend fun removeSearchEntry(normalizedQuery: String) {
        withContext(Dispatchers.IO) {
            searchHistoryDao.deleteByKey(normalizedQuery)
        }
    }

    suspend fun recordRecognition(match: SongRecognitionMatch) {
        val metadata = match.metadata
        val key = metadata.shazamTrackKey.trim()
        if (key.isEmpty() || metadata.title.isBlank()) return

        val matchedTrack = match.matchedTrack
        val resolvedArtwork = (matchedTrack?.artwork ?: metadata.artworkUrl)?.takeIf { it.isNotBlank() }
        val entry = RecognitionHistoryEntity(
            trackKey = key,
            title = metadata.title.trim(),
            artist = metadata.artist.trim(),
            album = metadata.album?.trim()?.takeIf { it.isNotEmpty() },
            releaseYear = metadata.releaseYear?.trim()?.takeIf { it.isNotEmpty() },
            artworkUrl = resolvedArtwork,
            matchedTrackId = matchedTrack?.id?.takeIf { it.isNotBlank() },
            matchedTrackType = matchedTrack?.trackType?.takeIf { it.isNotBlank() },
            searchQuery = match.searchQuery.ifBlank { "${metadata.title} ${metadata.artist}".trim() },
            recognizedAt = System.currentTimeMillis()
        )
        withContext(Dispatchers.IO) {
            recognitionHistoryDao.recordAndPrune(entry, MAX_RECOGNITION_HISTORY_ENTRIES)
        }
    }

    suspend fun removeRecognitionEntry(trackKey: String) {
        withContext(Dispatchers.IO) {
            recognitionHistoryDao.deleteByKey(trackKey)
        }
    }
}

internal fun RecognitionHistoryEntity.toDomainTrack(): Track = Track(
    id = matchedTrackId ?: trackKey,
    title = title,
    artist = artist,
    artwork = artworkUrl,
    album = album,
    trackType = matchedTrackType ?: "song",
    subtitleOverride = listOfNotNull(
        artist.takeIf { it.isNotBlank() },
        album?.takeIf { it.isNotBlank() }
    ).joinToString(" • ").takeIf { it.isNotBlank() }
)

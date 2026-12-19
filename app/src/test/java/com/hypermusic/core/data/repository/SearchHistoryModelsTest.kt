package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.entity.RecognitionHistoryEntity
import com.hypermusic.core.data.local.entity.SearchHistoryEntity
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.feature.search.SearchUiState
import com.hypermusic.feature.search.resolveExploreCategoriesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SearchHistoryModelsTest {

    @Test
    fun `normalize collapses leading trailing spaces and casing cleanly`() {
        assertEquals("arijit singh", SearchHistoryEntity.normalize("  Arijit Singh "))
    }

    @Test
    fun `recognition entity maps matchedTrackId and subtitle cleanly`() {
        val rec = RecognitionHistoryEntity(
            trackKey = "shz1",
            title = "Blinding Lights",
            artist = "The Weeknd",
            album = "After Hours",
            releaseYear = "2020",
            artworkUrl = "https://img/bl.jpg",
            matchedTrackId = "yt_bl",
            matchedTrackType = "song",
            searchQuery = "Blinding Lights The Weeknd"
        )

        val track = rec.toDomainTrack()
        assertEquals("yt_bl", track.id)
        assertEquals("Blinding Lights", track.title)
        assertEquals("The Weeknd • After Hours", track.subtitleOverride)
    }

    @Test
    fun `history caps keep search at 30 and recognition at 50`() {
        assertEquals(30, SearchHistoryRepository.MAX_SEARCH_HISTORY_ENTRIES)
        assertEquals(50, SearchHistoryRepository.MAX_RECOGNITION_HISTORY_ENTRIES)
    }

    @Test
    fun `explore category failure falls back silently to non-loading categories state`() {
        val state = resolveExploreCategoriesState(
            result = Result.failure(RuntimeException("offline")),
            cachedCategories = emptyList()
        )
        assertEquals(SearchUiState.Categories(emptyList(), isLoading = false), state)
        assertFalse(state.isLoading)

        val cached = listOf(BrowseShelf(id = "moods", title = "Moods", items = listOf(Track(id = "t1", title = "Chill", artist = ""))))
        val retained = resolveExploreCategoriesState(
            result = Result.failure(RuntimeException("offline")),
            cachedCategories = cached
        )
        assertEquals(cached, retained.shelves)
        assertFalse(retained.isLoading)
    }
}

package com.hypermusic.feature.shared.screens

import androidx.lifecycle.SavedStateHandle
import com.hypermusic.core.data.mapper.encodeArtistsJson
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.SongCreditSection
import com.hypermusic.core.model.SongCredits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SongCreditsStateTest {

    @Test
    fun parseInitialHeaderDecodesAndDeduplicatesArtists() {
        val encodedArtists = encodeArtistsJson(
            listOf(
                ArtistInfo("UC1", "Primary Artist"),
                ArtistInfo("UC1", "Duplicate Entry"),
                ArtistInfo("UC2", "Feature Profile", isUserProfile = true)
            )
        )
        val handle = SavedStateHandle(
            mapOf(
                "trackId" to "vid_123",
                "title" to "Starlight",
                "artist" to "Primary Artist, Feature Profile",
                "album" to "Midnight EP",
                "artworkUrl" to "https://img.example/cover.jpg",
                "trackType" to "song",
                "artistsJson" to encodedArtists
            )
        )

        val header = SongCreditsViewModel.parseInitialHeader(handle)
        assertEquals("vid_123", header.videoId)
        assertEquals("Starlight", header.title)
        assertEquals("Primary Artist, Feature Profile", header.artist)
        assertEquals("Midnight EP", header.album)
        assertEquals("https://img.example/cover.jpg", header.artworkUrl)
        assertEquals("song", header.trackType)
        assertEquals(
            listOf(
                ArtistInfo("UC1", "Primary Artist", isUserProfile = false),
                ArtistInfo("UC2", "Feature Profile", isUserProfile = true)
            ),
            header.artists
        )
    }

    @Test
    fun reduceResultUpgradesHeaderWithFallbacksAndMapsEmptyAndErrorStates() {
        val initial = SongCreditsHeader(
            videoId = "vid_123",
            title = "Initial Title",
            artist = "Initial Artist",
            album = "After Hours",
            artworkUrl = "https://img.example/initial.jpg",
            trackType = "song",
            artists = listOf(ArtistInfo("UCinitial", "Initial Artist"))
        )

        val resolved = SongCredits(
            videoId = "vid_123",
            title = "Blinding Lights",
            artist = "The Weeknd",
            artworkUrl = null,
            metadataLine = "After Hours • 2020",
            artists = emptyList(),
            sections = listOf(SongCreditSection("Performed by", listOf("The Weeknd")))
        )
        val readyState = SongCreditsViewModel.reduceResult(initial, Result.success(resolved))
        assertTrue(readyState is SongCreditsUiState.Ready)
        val ready = readyState as SongCreditsUiState.Ready
        assertEquals("Blinding Lights", ready.header.title)
        assertEquals("The Weeknd", ready.header.artist)
        assertEquals("https://img.example/initial.jpg", ready.header.artworkUrl)
        assertEquals(listOf(ArtistInfo("UCinitial", "Initial Artist")), ready.header.artists)
        assertEquals("After Hours • 2020", ready.header.metadataLine)

        val emptySections = resolved.copy(sections = emptyList())
        val emptyState = SongCreditsViewModel.reduceResult(initial, Result.success(emptySections))
        assertTrue(emptyState is SongCreditsUiState.Empty)

        val errorState = SongCreditsViewModel.reduceResult(initial, Result.failure(IOException("timeout")))
        assertTrue(errorState is SongCreditsUiState.Error)
        assertEquals(initial, errorState.header)
    }

    @Test
    fun mergeSongCreditsMetadataDeduplicatesAlbumAndMetadataTokens() {
        assertEquals("After Hours • 2020", mergeSongCreditsMetadata("After Hours", "After Hours • 2020"))
        assertEquals("Album Title • Song", mergeSongCreditsMetadata("Album Title", "Song • album title"))
        assertNull(mergeSongCreditsMetadata(null, "   "))
    }
}

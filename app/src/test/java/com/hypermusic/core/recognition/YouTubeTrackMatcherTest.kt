package com.hypermusic.core.recognition

import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.RecognizedSongMetadata
import com.hypermusic.core.model.SearchResults
import com.hypermusic.core.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeTrackMatcherTest {

    @Test
    fun `prefers single official song over slowed reverb or video upload`() = runBlocking {
        val recognized = RecognizedSongMetadata(
            shazamTrackKey = "1",
            title = "Night Changes (Remastered 2024)",
            artist = "One Direction",
            album = "FOUR"
        )
        val slowedVideo = Track(
            id = "vid_slowed",
            title = "Night Changes (Slowed + Reverb)",
            artist = "Some LoFi Channel",
            trackType = "video"
        )
        val officialVideo = Track(
            id = "vid_mv",
            title = "Night Changes",
            artist = "One Direction",
            trackType = "video"
        )
        val officialSong = Track(
            id = "song_official",
            title = "Night Changes",
            artist = "One Direction",
            artists = listOf(ArtistInfo("uc1", "One Direction")),
            album = "FOUR",
            trackType = "song",
            isAudioTypeConfirmed = true
        )

        var searchCalls = 0
        val matcher = YouTubeTrackMatcher { _, _ ->
            searchCalls++
            Result.success(SearchResults(tracks = listOf(slowedVideo, officialVideo, officialSong)))
        }

        val result = matcher.match(recognized)
        assertEquals(1, searchCalls)
        assertNotNull(result.matchedTrack)
        assertEquals("song_official", result.matchedTrack!!.id)
        assertEquals("Night Changes One Direction", result.searchQuery)
    }

    @Test
    fun `ignores non-playable items like albums or playlists`() = runBlocking {
        val recognized = RecognizedSongMetadata(
            shazamTrackKey = "2",
            title = "After Hours",
            artist = "The Weeknd"
        )
        val albumItem = Track(id = "MPRE1", title = "After Hours", artist = "The Weeknd", trackType = "album")
        val songItem = Track(id = "song1", title = "After Hours", artist = "The Weeknd", trackType = "song")

        val matcher = YouTubeTrackMatcher { _, _ ->
            Result.success(SearchResults(tracks = listOf(albumItem, songItem)))
        }

        val result = matcher.match(recognized)
        assertEquals("song1", result.matchedTrack?.id)
    }

    @Test
    fun `falls back gracefully with search query when YT search fails`() = runBlocking {
        val recognized = RecognizedSongMetadata(
            shazamTrackKey = "3",
            title = "Mock Track (feat. Guest)",
            artist = "Artist One & Artist Two"
        )
        val matcher = YouTubeTrackMatcher { _, _ ->
            Result.failure(RuntimeException("network error"))
        }

        val result = matcher.match(recognized)
        assertNull(result.matchedTrack)
        assertEquals("Mock Track Artist One", result.searchQuery)
    }

    @Test
    fun `prefers matching album when duplicate songs share title and artist`() = runBlocking {
        val recognized = RecognizedSongMetadata(
            shazamTrackKey = "4",
            title = "Midnight Rain",
            artist = "Test Artist",
            album = "Original Soundtrack"
        )
        val compilationTrack = Track(
            id = "song_compilation",
            title = "Midnight Rain",
            artist = "Test Artist",
            album = "Greatest Hits 2025",
            trackType = "song"
        )
        val albumTrack = Track(
            id = "song_album",
            title = "Midnight Rain",
            artist = "Test Artist",
            album = "Original Soundtrack",
            trackType = "song"
        )

        val matcher = YouTubeTrackMatcher { _, filter ->
            assertNull(filter)
            Result.success(SearchResults(tracks = listOf(compilationTrack, albumTrack)))
        }

        val result = matcher.match(recognized)
        assertEquals("song_album", result.matchedTrack?.id)
    }

    @Test
    fun `keeps video-only match working when no song result or album exists`() = runBlocking {
        val recognized = RecognizedSongMetadata(
            shazamTrackKey = "5",
            title = "Live Session Theme",
            artist = "Indie Band",
            album = null
        )
        val videoTrack = Track(
            id = "vid_only",
            title = "Live Session Theme",
            artist = "Indie Band",
            trackType = "video"
        )

        val matcher = YouTubeTrackMatcher { _, _ ->
            Result.success(SearchResults(tracks = listOf(videoTrack)))
        }

        val result = matcher.match(recognized)
        assertEquals("vid_only", result.matchedTrack?.id)
    }
}

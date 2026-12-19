package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.entity.AlbumEntity
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.PlaylistEntity
import com.hypermusic.core.data.local.entity.PodcastEntity
import com.hypermusic.core.data.local.entity.RecentCollectionEntity
import com.hypermusic.core.data.local.entity.SpeedDialStatus
import com.hypermusic.core.data.mapper.toDomainTrack
import com.hypermusic.core.data.mapper.toSpeedDialEntity
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedDialScorerTest {

    private fun song(
        id: String,
        title: String = "Song $id",
        artistId: String = "UC_artist000001",
        explicit: Boolean = false
    ) = Track(
        id = id,
        title = title,
        artist = "Artist",
        artwork = "https://img.example/$id.jpg",
        duration = 210L,
        trackType = "song",
        isExplicitContent = explicit,
        artists = listOf(ArtistInfo(artistId, "Artist")),
        album = "Album $id",
        albumId = "MPREb_$id",
        radioEndpoint = RadioEndpoint.track(id),
        isAudioTypeConfirmed = true
    )

    @Test
    fun mapperRoundTripsPlaybackAndRoutingMetadata() {
        val original = song("trk_1").copy(
            hasSongCredits = false
        )
        val entity = original.toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = 2, updatedAt = 1234L)
        val restored = entity.toDomainTrack()

        assertEquals(original.id, restored.id)
        assertEquals(original.title, restored.title)
        assertEquals(original.artist, restored.artist)
        assertEquals(original.artwork, restored.artwork)
        assertEquals(original.duration, restored.duration)
        assertEquals(original.trackType, restored.trackType)
        assertEquals(original.artists, restored.artists)
        assertEquals(original.album, restored.album)
        assertEquals(original.albumId, restored.albumId)
        assertEquals(original.radioEndpoint, restored.radioEndpoint)
        assertEquals(original.isAudioTypeConfirmed, restored.isAudioTypeConfirmed)
        assertEquals(original.hasSongCredits, restored.hasSongCredits)
    }

    @Test
    fun coldStartReturnsNullWhenFewerThanFiveAutoItemsAndNoPins() {
        val now = 1_000_000_000L
        val fourSignals = (1..4).map { i ->
            TrackSignal(song("s$i"), 10 - i, now, 180_000L, false)
        }

        val belowThreshold = TasteProfileScorer.buildSpeedDialShelf(
            trackSignals = fourSignals,
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            nowMs = now
        )

        assertNull(belowThreshold.shelf)
        assertTrue(belowThreshold.pinnedIds.isEmpty())

        val fiveSignals = (1..5).map { i ->
            TrackSignal(song("s$i"), 10 - i, now, 180_000L, false)
        }
        val atThreshold = TasteProfileScorer.buildSpeedDialShelf(
            trackSignals = fiveSignals,
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            nowMs = now
        )
        assertEquals(5, atThreshold.shelf!!.items.size)
    }

    @Test
    fun singlePinnedItemStillBuildsSpeedDialShelfInPinOrder() {
        val now = 1_000_000_000L
        val pin1 = Track("VL_pin1", title = "Morning Mix", artist = "Playlist", trackType = "playlist")
            .toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = 0, updatedAt = 100L)
        val pin2 = song("s_pin2").toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = 1, updatedAt = 200L)

        val singleResult = TasteProfileScorer.buildSpeedDialShelf(
            speedDialEntries = listOf(pin1),
            trackSignals = emptyList(),
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            nowMs = now
        )
        assertNotNull(singleResult.shelf)
        assertEquals(listOf("VL_pin1"), singleResult.shelf!!.items.map { it.id })
        assertEquals(setOf("VL_pin1"), singleResult.pinnedIds)

        val twoPinsResult = TasteProfileScorer.buildSpeedDialShelf(
            speedDialEntries = listOf(pin2, pin1),
            trackSignals = emptyList(),
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            nowMs = now
        )
        assertEquals(listOf("VL_pin1", "s_pin2"), twoPinsResult.shelf!!.items.map { it.id })
        assertEquals(setOf("VL_pin1", "s_pin2"), twoPinsResult.pinnedIds)
    }

    @Test
    fun pinnedAndDismissedFilterAutoCandidatesAndMixDiverseMediaTypes() {
        val now = 1_000_000_000L
        val pinnedSong = song("s_pinned").toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = 0, updatedAt = now)
        val dismissedSong = song("s_dismissed").toSpeedDialEntity(status = SpeedDialStatus.DISMISSED, position = 0, updatedAt = now)

        val signals = (1..8).map { i ->
            val id = if (i == 1) "s_pinned" else if (i == 2) "s_dismissed" else "s_$i"
            TrackSignal(song(id, artistId = "UC_artist00000$i"), 10 - i, now, 300_000L, true)
        }
        val collections = listOf(
            RecentCollectionEntity("MPREb_alb1", "album", "Top Album", "Artist", visitCount = 5, lastVisitedAt = now),
            RecentCollectionEntity("VL_pl1", "playlist", "Focus", "Playlist", visitCount = 4, lastVisitedAt = now)
        )
        val artists = listOf(
            ArtistEntity("UC_artist000003", "Artist 3", savedAt = now)
        )

        val result = TasteProfileScorer.buildSpeedDialShelf(
            speedDialEntries = listOf(pinnedSong, dismissedSong),
            trackSignals = signals,
            likedTracks = emptyList(),
            followedArtists = artists,
            recentCollections = collections,
            nowMs = now
        )

        val items = result.shelf!!.items
        assertEquals(10, items.size)
        assertEquals("s_pinned", items.first().id)
        assertFalse(items.any { it.id == "s_dismissed" })
        assertEquals(1, items.count { it.id == "s_pinned" })
        assertTrue(items.any { it.trackType == "album" || it.trackType == "playlist" })
        assertTrue(items.any { it.trackType == "artist" })
    }

    @Test
    fun autoCandidatesCapAtMaxAutoWhileOverflowPinsBackfillUpToTwentySix() {
        val now = 1_000_000_000L
        val manySignals = (1..26).map { i ->
            TrackSignal(song("s_$i", artistId = "UC_artist000001"), 30 - i, now, 300_000L, false)
        }
        val autoOnly = TasteProfileScorer.buildSpeedDialShelf(
            trackSignals = manySignals,
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            nowMs = now
        )
        assertEquals(19, autoOnly.shelf!!.items.size)

        val twentyPins = (1..20).map { i ->
            song("pin_$i").toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = i, updatedAt = now)
        }
        val pinsOverflow = TasteProfileScorer.buildSpeedDialShelf(
            speedDialEntries = twentyPins,
            trackSignals = manySignals.take(8),
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            nowMs = now
        )
        assertEquals(26, pinsOverflow.shelf!!.items.size)
        assertTrue((1..20).all { idx -> pinsOverflow.shelf!!.items.any { it.id == "pin_$idx" } })
    }

    @Test
    fun explicitFilterExcludesExplicitTracksPinnedItemsAndExplicitCollections() {
        val now = 1_000_000_000L
        val explicitPin = song("pin_exp", explicit = true)
            .toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = 0, updatedAt = now)
        val signals = listOf(
            TrackSignal(song("s_exp", explicit = true), 20, now, 600_000L, true),
            TrackSignal(song("s_clean1", explicit = false), 7, now, 300_000L, false),
            TrackSignal(song("s_clean2", explicit = false), 6, now, 250_000L, false),
            TrackSignal(song("s_clean3", explicit = false), 5, now, 200_000L, false),
            TrackSignal(song("s_clean4", explicit = false), 4, now, 180_000L, false),
            TrackSignal(song("s_clean5", explicit = false), 3, now, 150_000L, false)
        )
        val collections = listOf(
            RecentCollectionEntity("MPREb_exp", "album", "Explicit Album", "Artist", previewTracksJson = "exp_json", visitCount = 8, lastVisitedAt = now)
        )

        val result = TasteProfileScorer.buildSpeedDialShelf(
            speedDialEntries = listOf(explicitPin),
            trackSignals = signals,
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = collections,
            decodePreviewTracks = { listOf(song("alb_t1", explicit = true)) },
            allowExplicit = false,
            nowMs = now
        )

        val items = result.shelf!!.items
        assertFalse(items.any { it.id == "pin_exp" || it.id == "s_exp" || it.id == "MPREb_exp" })
        assertEquals(listOf("s_clean1", "s_clean2", "s_clean3", "s_clean4", "s_clean5"), items.map { it.id })
    }

    @Test
    fun pinnedPlaylistPicksUpUpdatedLocalPlaylistMetadata() {
        val now = 1_000_000_000L
        val pinnedPlaylist = Track("local_pl_1", title = "Old Name", artist = "Playlist", trackType = "playlist")
            .toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = 0, updatedAt = now)

        val result = TasteProfileScorer.buildSpeedDialShelf(
            speedDialEntries = listOf(pinnedPlaylist),
            trackSignals = emptyList(),
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            savedPlaylists = listOf(
                PlaylistEntity(
                    playlistId = "local_pl_1",
                    name = "Renamed Gym Mix",
                    artworkUrl = "https://img.example/updated.jpg",
                    isLocal = true
                )
            ),
            savedAlbums = emptyList<AlbumEntity>(),
            savedPodcasts = emptyList<PodcastEntity>(),
            nowMs = now
        )

        val item = result.shelf!!.items.single()
        assertEquals("Renamed Gym Mix", item.title)
        assertEquals("https://img.example/updated.jpg", item.artwork)
    }

    @Test
    fun visitedArtistsAppearWhileUnfollowedTrackArtistsDoNotClutterSpeedDial() {
        val now = 1_000_000_000L
        val signals = listOf(
            TrackSignal(song("s1", artistId = "UC_inferred0001"), 8, now, 300_000L, true),
            TrackSignal(song("s2", artistId = "UC_inferred0001"), 7, now, 300_000L, false),
            TrackSignal(song("s3", artistId = "UC_inferred0001"), 6, now, 300_000L, false),
            TrackSignal(song("s4", artistId = "UC_inferred0001"), 5, now, 300_000L, false),
            TrackSignal(song("s5", artistId = "UC_inferred0001"), 4, now, 300_000L, false)
        )
        val visited = listOf(
            RecentCollectionEntity("UC_visited00001", "artist", "Visited Artist", "Artist", visitCount = 3, lastVisitedAt = now)
        )

        val result = TasteProfileScorer.buildSpeedDialShelf(
            trackSignals = signals,
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = visited,
            nowMs = now
        )

        val ids = result.shelf!!.items.map { it.id }
        assertTrue("UC_visited00001" in ids)
        assertFalse("UC_inferred0001" in ids)
    }

    @Test
    fun leadingNegativePositionsPlaceNewestPinsOnFirstPageAheadOfAutoFill() {
        val now = 1_000_000_000L
        val firstPin = song("pin_oldest").toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = 0, updatedAt = 100L)
        val secondPin = song("pin_middle").toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = -1, updatedAt = 200L)
        val newestPin = song("pin_newest").toSpeedDialEntity(status = SpeedDialStatus.PINNED, position = -2, updatedAt = 300L)
        val autoSignals = (1..4).map { i ->
            TrackSignal(song("auto_$i", artistId = "UC_artist00000$i"), 10 - i, now, 240_000L, true)
        }

        val result = TasteProfileScorer.buildSpeedDialShelf(
            speedDialEntries = listOf(firstPin, newestPin, secondPin),
            trackSignals = autoSignals,
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = emptyList(),
            nowMs = now
        )

        val items = result.shelf!!.items
        assertEquals(
            listOf("pin_newest", "pin_middle", "pin_oldest"),
            items.take(3).map { it.id }
        )
        assertEquals(setOf("pin_newest", "pin_middle", "pin_oldest"), result.pinnedIds)
    }

    @Test
    fun unvisitedSavedCollectionsDoNotAutoClutterSpeedDialAndPreviewsStayNull() {
        val now = 1_000_000_000L
        var previewDecodes = 0
        val signals = (1..5).map { i ->
            TrackSignal(song("s_$i", artistId = "UC_artist00000$i"), 10 - i, now, 240_000L, true)
        }
        val visited = listOf(
            RecentCollectionEntity("VL_visited", "playlist", "Visited Mix", "Playlist", previewTracksJson = "ignored", visitCount = 4, lastVisitedAt = now)
        )
        val untouchedSaved = listOf(
            PlaylistEntity("VL_saved_unused", name = "Saved But Unused", isLocal = false)
        )

        val result = TasteProfileScorer.buildSpeedDialShelf(
            trackSignals = signals,
            likedTracks = emptyList(),
            followedArtists = emptyList(),
            recentCollections = visited,
            savedPlaylists = untouchedSaved,
            decodePreviewTracks = {
                previewDecodes++
                listOf(song("p1"))
            },
            allowExplicit = true,
            nowMs = now
        )

        val ids = result.shelf!!.items.map { it.id }
        assertTrue("VL_visited" in ids)
        assertFalse("VL_saved_unused" in ids)
        assertEquals(0, previewDecodes)
        assertTrue(result.shelf!!.items.all { it.previewTracks == null })
    }
}

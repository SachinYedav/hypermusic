package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.local.entity.RecentCollectionEntity
import com.hypermusic.core.model.ArtistDetails
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteProfileScorerTest {

    private fun song(
        id: String,
        title: String = "Song $id",
        artistId: String? = "UCartist123456",
        artistName: String = "Artist",
        type: String? = "song",
        explicit: Boolean = false
    ) = Track(
        id = id,
        title = title,
        artist = artistName,
        trackType = type,
        isExplicitContent = explicit,
        artists = artistId?.let { listOf(ArtistInfo(it, artistName)) }
    )

    @Test
    fun trackScoringExcludesDeviceAndPodcastCandidatesAndCapsRunawayCounts() {
        val now = 1_000_000_000L
        val signals = listOf(
            TrackSignal(song("content://media/external/audio/1"), null, 50, now, 999_000L, true),
            TrackSignal(song("ep1", type = "podcast_episode"), null, 30, now, 600_000L, true),
            TrackSignal(song("MPSP123", type = null), null, 10, now, 300_000L, false),
            TrackSignal(song("looped"), "UC_A0000000001", 500, now - 10 * 24 * 3600_000L, 10_000_000L, false),
            TrackSignal(song("fresh_favorite"), "UC_B0000000001", 20, now - 1000L, 45 * 60_000L, true)
        )

        val ranked = TasteProfileScorer.scoreTrackSeeds(signals, likedTracks = emptyList(), nowMs = now)
        assertEquals(listOf("fresh_favorite", "looped"), ranked.map { it.track.id })
        assertFalse(TasteProfileScorer.isMusicSeedCandidate(song("local", type = "device_local")))
    }

    @Test
    fun likedTracksProvideSeedsEvenWithoutPlaybackHistory() {
        val liked = listOf(
            song("liked_1", title = "Liked Song"),
            song("ep_liked", type = "episode")
        )
        val ranked = TasteProfileScorer.scoreTrackSeeds(emptyList(), liked, nowMs = 1_000_000L)
        assertEquals(listOf("liked_1"), ranked.map { it.track.id })
    }

    @Test
    fun artistScoringHandlesMissingIdsAndCombinesListensWithFollows() {
        val now = 1_000_000_000L
        val signals = listOf(
            TrackSignal(song("t1", artistId = null), primaryArtistId = null, playCount = 5, lastPlayedAt = now, totalListenTimeMs = 600_000L, isLiked = true),
            TrackSignal(song("t2", artistId = "UCvalidchannel01", artistName = "Listened Hero"), primaryArtistId = "UCvalidchannel01", playCount = 8, lastPlayedAt = now, totalListenTimeMs = 1_200_000L, isLiked = true),
            TrackSignal(song("t3", artistId = "UCvalidchannel01", artistName = "Listened Hero"), primaryArtistId = "UCvalidchannel01", playCount = 4, lastPlayedAt = now, totalListenTimeMs = 600_000L, isLiked = false)
        )
        val followed = listOf(ArtistEntity("UCfollowedonly01", "Followed Artist", savedAt = now - 20 * 24 * 3600_000L))
        val visits = listOf(RecentCollectionEntity("UCvisited000001", "artist", "Visited Artist", visitCount = 1, lastVisitedAt = now - 20 * 24 * 3600_000L))

        val ranked = TasteProfileScorer.scoreArtistSeeds(signals, followed, visits, nowMs = now)
        assertEquals("UCvalidchannel01", ranked.first().id)
        assertTrue(ranked.any { it.id == "UCfollowedonly01" })
        assertTrue(ranked.any { it.id == "UCvisited000001" })
    }

    @Test
    fun trackDiscoverySelectionFiltersSelfPodcastsExplicitAndHandlesSmallPools() {
        val seed = song("seed_1", title = "Night Drive")
        val bio = BrowseShelf("bio", "About", type = "artist_bio", items = emptyList(), description = "Bio text")
        val podcastOnly = BrowseShelf(
            "pod",
            "Episodes",
            items = listOf(
                song("p1", type = "podcast_episode"),
                song("p2", type = "podcast_episode"),
                song("p3", type = "podcast_episode"),
                song("p4", type = "podcast_episode")
            )
        )
        val localizedTracks = BrowseShelf(
            "rel",
            "Localized Title",
            items = listOf(
                song("seed_1"),
                song("s1", artistId = "UC_111111111111"),
                song("s2", artistId = "UC_111111111111"),
                song("s3", artistId = "UC_111111111111"),
                song("s4", artistId = null, explicit = true),
                song("s5", artistId = "UC_222222222222")
            )
        )

        val selected = TasteProfileScorer.selectTrackDiscoveryShelf(
            seed = seed,
            rawShelves = listOf(bio, podcastOnly, localizedTracks),
            playAgainIds = setOf("s1"),
            allowExplicit = false
        )

        assertNotNull(selected)
        assertEquals("home_seed_track:seed_1", selected!!.id)
        assertEquals("More like Night Drive", selected.title)
        assertFalse(selected.items.any { it.id == "seed_1" || it.id == "s4" })
        assertEquals(4, selected.items.size)
    }

    @Test
    fun artistDiscoverySelectionPrioritizesReleasesPlaylistsSongsVideosBeforeRelatedArtists() {
        val podcastShelf = BrowseShelf(
            "ep",
            "Latest",
            items = listOf(song("e1", type = "podcast_episode"), song("e2", type = "podcast_episode"), song("e3", type = "podcast_episode"))
        )
        val relatedArtistsShelf = BrowseShelf(
            "sim",
            "Fans might also like",
            items = listOf(
                song("UC_artistX_self", type = "artist"),
                song("UC_other1", type = "artist"),
                song("UC_other2", type = "artist"),
                song("UC_other3", type = "artist")
            )
        )
        val albumsShelf = BrowseShelf(
            "alb",
            "Albums",
            moreEndpoint = "MPADUC_artistX",
            items = listOf(song("alb1", type = "album"), song("alb2", type = "album"), song("alb3", type = "album"))
        )
        val playlistShelf = BrowseShelf(
            "pl",
            "Playlists by Artist X",
            items = listOf(song("VL_p1", type = "playlist"), song("VL_p2", type = "playlist"), song("VL_p3", type = "playlist"))
        )
        val videosShelf = BrowseShelf(
            "vid",
            "Videos",
            items = listOf(song("v1", type = "video"), song("v2", type = "video"), song("v3", type = "video"))
        )

        val fullProfile = ArtistDetails("Artist X", "", "https://img/artist_x.jpg", shelves = listOf(podcastShelf, relatedArtistsShelf, videosShelf, playlistShelf, albumsShelf))
        val selectedAlbums = TasteProfileScorer.selectArtistDiscoveryShelf("UC_artistX_self", "Artist X", fullProfile)
        assertNotNull(selectedAlbums)
        assertEquals("home_seed_artist:UC_artistX_self", selectedAlbums!!.id)
        assertEquals("Artist X", selectedAlbums.title)
        assertEquals("Albums", selectedAlbums.headerSubtitle)
        assertEquals(ArtistInfo("UC_artistX_self", "Artist X"), selectedAlbums.headerArtist)
        assertEquals("https://img/artist_x.jpg", selectedAlbums.headerArtworkUrl)
        assertEquals("MPADUC_artistX", selectedAlbums.moreEndpoint)
        assertEquals(listOf("alb1", "alb2", "alb3"), selectedAlbums.items.map { it.id })

        val playlistProfile = ArtistDetails("Artist X", "", "", shelves = listOf(podcastShelf, relatedArtistsShelf, videosShelf, playlistShelf))
        val selectedPlaylist = TasteProfileScorer.selectArtistDiscoveryShelf(
            artistId = "UC_artistX_self",
            artistTitle = "Artist X",
            profile = playlistProfile,
            fallbackAvatarUrl = "https://img/fallback_x.jpg"
        )
        assertEquals("Artist X", selectedPlaylist!!.title)
        assertEquals("Playlists", selectedPlaylist.headerSubtitle)
        assertEquals("https://img/fallback_x.jpg", selectedPlaylist.headerArtworkUrl)

        val videoOnlyMusicProfile = ArtistDetails("Artist X", "", "", shelves = listOf(podcastShelf, relatedArtistsShelf, videosShelf))
        val selectedVideos = TasteProfileScorer.selectArtistDiscoveryShelf("UC_artistX_self", "Artist X", videoOnlyMusicProfile)
        assertEquals("Artist X", selectedVideos!!.title)
        assertEquals("Videos", selectedVideos.headerSubtitle)

        val artistFallbackProfile = ArtistDetails("Artist X", "", "https://img/artist_x.jpg", shelves = listOf(podcastShelf, relatedArtistsShelf))
        val fallbackArtists = TasteProfileScorer.selectArtistDiscoveryShelf("UC_artistX_self", "Artist X", artistFallbackProfile)
        assertEquals("Similar to Artist X", fallbackArtists!!.title)
        assertNull(fallbackArtists.headerArtist)
        assertNull(fallbackArtists.headerArtworkUrl)
        assertEquals(listOf("UC_other1", "UC_other2", "UC_other3"), fallbackArtists.items.map { it.id })

        val podcastOnlyProfile = ArtistDetails("Artist X", "", "", shelves = listOf(podcastShelf))
        assertNull(TasteProfileScorer.selectArtistDiscoveryShelf("UC_artistX_self", "Artist X", podcastOnlyProfile))
    }

    @Test
    fun artistDiscoveryCombinesSmallAlbumAndSingleShelvesBeforeFallingBack() {
        val albums = BrowseShelf("alb", "Albums", items = listOf(song("a1", type = "album"), song("a2", type = "album")))
        val singles = BrowseShelf("sng", "Singles & EPs", items = listOf(song("s1", type = "album"), song("s2", type = "album")))
        val related = BrowseShelf("rel", "Similar", items = listOf(song("UC_1", type = "artist"), song("UC_2", type = "artist"), song("UC_3", type = "artist")))

        val shelf = TasteProfileScorer.selectArtistDiscoveryShelf(
            "UC_indie",
            "Indie Act",
            ArtistDetails("Indie Act", "", "", shelves = listOf(related, albums, singles))
        )
        assertNotNull(shelf)
        assertEquals("Indie Act", shelf!!.title)
        assertEquals("Releases", shelf.headerSubtitle)
        assertEquals(listOf("a1", "a2", "s1", "s2"), shelf.items.map { it.id })
    }

    @Test
    fun artistDiscoveryRespectsPlaylistPreferenceAndCustomPrefix() {
        val albumsShelf = BrowseShelf(
            "alb",
            "Albums",
            items = listOf(song("a1", type = "album"), song("a2", type = "album"), song("a3", type = "album"))
        )
        val playlistShelf = BrowseShelf(
            "pl",
            "Featured on",
            items = listOf(song("p1", type = "playlist"), song("p2", type = "playlist"), song("p3", type = "playlist"))
        )
        val profile = ArtistDetails("Artist Two", "", "https://img/artist_two.jpg", shelves = listOf(albumsShelf, playlistShelf))

        val selected = TasteProfileScorer.selectArtistDiscoveryShelf(
            artistId = "UC_artistTwo01",
            artistTitle = "Artist Two",
            profile = profile,
            preferPlaylists = true,
            shelfIdPrefix = "home_seed_artist_secondary"
        )

        assertNotNull(selected)
        assertEquals("home_seed_artist_secondary:UC_artistTwo01", selected!!.id)
        assertEquals("Artist Two", selected.title)
        assertEquals("Featured on", selected.headerSubtitle)
        assertEquals(ArtistInfo("UC_artistTwo01", "Artist Two"), selected.headerArtist)
        assertEquals("https://img/artist_two.jpg", selected.headerArtworkUrl)
        assertEquals(listOf("p1", "p2", "p3"), selected.items.map { it.id })
    }

    @Test
    fun keepListeningShelfFiltersIncompleteEpisodesAndPreservesCleanArtist() {
        assertNull(TasteProfileScorer.buildKeepListeningShelf(emptyList()))

        val episodes = listOf(
            EpisodeProgressEntity(
                episodeId = "too_early",
                showId = "MPSP1",
                showTitle = "Daily Tech",
                title = "Early Tap",
                artist = "Host A",
                positionMs = 10_000L,
                durationMs = 1_800_000L,
                isCompleted = false,
                updatedAt = 500L
            ),
            EpisodeProgressEntity(
                episodeId = "completed_ep",
                showId = "MPSP1",
                showTitle = "Daily Tech",
                title = "Done",
                artist = "Host A",
                positionMs = 1_750_000L,
                durationMs = 1_800_000L,
                isCompleted = true,
                updatedAt = 600L
            ),
            EpisodeProgressEntity(
                episodeId = "near_end",
                showId = "MPSP1",
                showTitle = "Daily Tech",
                title = "Credits",
                artist = "Host A",
                positionMs = 1_780_000L,
                durationMs = 1_800_000L,
                isCompleted = false,
                updatedAt = 700L
            ),
            EpisodeProgressEntity(
                episodeId = "older_valid",
                showId = "MPSP2",
                showTitle = "Long Show",
                title = "Deep Dive",
                artist = "Host B",
                positionMs = 600_000L,
                durationMs = 4_800_000L,
                isCompleted = false,
                updatedAt = 800L
            ),
            EpisodeProgressEntity(
                episodeId = "latest_valid",
                showId = "MPSP3",
                showTitle = "Science Hour",
                title = "AI Futures",
                artist = "Host C",
                positionMs = 360_000L,
                durationMs = 1_800_000L,
                isCompleted = false,
                updatedAt = 900L
            )
        )

        val shelf = TasteProfileScorer.buildKeepListeningShelf(episodes)
        assertNotNull(shelf)
        assertEquals("local_keep_listening", shelf!!.id)
        assertEquals("Keep listening", shelf.title)
        assertEquals(listOf("latest_valid", "older_valid"), shelf.items.map { it.id })

        val first = shelf.items[0]
        assertEquals("24m left • Science Hour", first.subtitleOverride)
        assertEquals("Host C", first.artist)
        assertEquals(360_000L, first.resumePositionMs)
        assertEquals(1800L, first.duration)
        assertEquals("podcast_episode", first.trackType)

        val second = shelf.items[1]
        assertEquals("1h 10m left • Long Show", second.subtitleOverride)
        assertEquals("Host B", second.artist)

        val withExplicit = episodes + EpisodeProgressEntity(
            episodeId = "explicit_ep",
            showId = "MPSP4",
            showTitle = "Uncut Show",
            title = "Explicit Episode",
            artist = "Host D",
            positionMs = 300_000L,
            durationMs = 1_800_000L,
            isCompleted = false,
            updatedAt = 1000L,
            isExplicit = true
        )
        val explicitAllowed = TasteProfileScorer.buildKeepListeningShelf(withExplicit, allowExplicit = true)
        assertTrue(explicitAllowed!!.items.first().isExplicitContent)
        assertEquals("explicit_ep", explicitAllowed.items.first().id)

        val explicitBlocked = TasteProfileScorer.buildKeepListeningShelf(withExplicit, allowExplicit = false)
        assertFalse(explicitBlocked!!.items.any { it.id == "explicit_ep" })
        assertEquals(listOf("latest_valid", "older_valid"), explicitBlocked.items.map { it.id })
    }

    @Test
    fun trackDiscoverySelectionValidatesCountsAndLabelsCollectionsAccurately() {
        val seed = song("seed_x", title = "Sunset")
        val tooFewTracks = BrowseShelf(
            "small_tracks",
            "Similar",
            items = listOf(song("s1"), song("s2"), song("s3"))
        )
        val artistsOnly = BrowseShelf(
            "artists",
            "Related artists",
            items = listOf(
                song("UCa1", type = "artist"),
                song("UCa2", type = "artist"),
                song("UCa3", type = "artist")
            )
        )
        val albumsShelf = BrowseShelf(
            "albums",
            "Recommended",
            items = listOf(
                song("al1", type = "album"),
                song("al2", type = "album"),
                song("al3", type = "album")
            )
        )

        val picked = TasteProfileScorer.selectTrackDiscoveryShelf(
            seed = seed,
            rawShelves = listOf(tooFewTracks, artistsOnly, albumsShelf),
            allowExplicit = true
        )
        assertNotNull(picked)
        assertEquals("Albums for Sunset", picked!!.title)
        assertEquals(listOf("al1", "al2", "al3"), picked.items.map { it.id })
    }
}

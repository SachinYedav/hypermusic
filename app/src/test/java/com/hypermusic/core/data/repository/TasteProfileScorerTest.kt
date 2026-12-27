package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.local.entity.PodcastEntity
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
            TrackSignal(song("content://media/external/audio/1"), 50, now, 999_000L, true),
            TrackSignal(song("ep1", type = "podcast_episode"), 30, now, 600_000L, true),
            TrackSignal(song("MPSP123", type = null), 10, now, 300_000L, false),
            TrackSignal(song("looped"), 500, now - 10 * 24 * 3600_000L, 10_000_000L, false),
            TrackSignal(song("fresh_favorite"), 20, now - 1000L, 45 * 60_000L, true)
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
            TrackSignal(song("t1", artistId = null), playCount = 5, lastPlayedAt = now, totalListenTimeMs = 600_000L, isLiked = true),
            TrackSignal(song("t2", artistId = "UCvalidchannel01", artistName = "Listened Hero"), playCount = 8, lastPlayedAt = now, totalListenTimeMs = 1_200_000L, isLiked = true),
            TrackSignal(song("t3", artistId = "UCvalidchannel01", artistName = "Listened Hero"), playCount = 4, lastPlayedAt = now, totalListenTimeMs = 600_000L, isLiked = false)
        )
        val followed = listOf(ArtistEntity("UCfollowedonly01", "Followed Artist", savedAt = now - 20 * 24 * 3600_000L))
        val visits = listOf(RecentCollectionEntity("UCvisited000001", "artist", "Visited Artist", visitCount = 1, lastVisitedAt = now - 20 * 24 * 3600_000L))

        val ranked = TasteProfileScorer.scoreArtistSeeds(signals, followed, visits, nowMs = now)
        assertEquals("UCvalidchannel01", ranked.first().id)
        assertTrue(ranked.any { it.id == "UCfollowedonly01" })
        assertTrue(ranked.any { it.id == "UCvisited000001" })
    }

    @Test
    fun artistScoringExcludesProfileCredits() {
        val now = 1_000_000_000L
        val profile = ArtistInfo("UCprofile123456", "Creator", isUserProfile = true)
        val musicArtist = ArtistInfo("UCmusic123456", "Musical Artist")
        val profileOnly = song("profile_only").copy(artists = listOf(profile.copy(isUserProfile = false), profile))
        val mixed = song("mixed").copy(artists = listOf(profile, musicArtist))
        val signals = listOf(profileOnly, mixed).map {
            TrackSignal(it, 8, now, 600_000L, true)
        }

        val ranked = TasteProfileScorer.scoreArtistSeeds(signals, emptyList(), emptyList(), nowMs = now)
        assertEquals(listOf(musicArtist.id), ranked.map { it.id })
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
        assertEquals("Resume episodes", shelf.title)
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

    @Test
    fun jumpBackInAndLibraryBannersSeparatePlaylistsAlbumsFromLikedAndDownloads() {
        val collections = listOf(
            RecentCollectionEntity(
                id = "OLAK_single",
                type = "album",
                title = "Single EP",
                subtitle = "Artist",
                previewTracksJson = "s1",
                lastVisitedAt = 300L
            ),
            RecentCollectionEntity(
                id = "PL_user",
                type = "playlist",
                title = "Road Trip",
                subtitle = "You",
                previewTracksJson = "p3",
                lastVisitedAt = 200L
            ),
            RecentCollectionEntity(
                id = "MPSP_pod",
                type = "podcast",
                title = "Podcast Show",
                subtitle = "Host",
                previewTracksJson = "p3",
                lastVisitedAt = 400L
            )
        )
        val previewMap = mapOf(
            "s1" to listOf(song("t_single")),
            "p3" to listOf(song("t1"), song("t2"), song("t3"))
        )

        val jumpBackIn = TasteProfileScorer.buildJumpBackInShelf(
            collections = collections,
            decodePreviewTracks = { previewMap[it].orEmpty() },
            allowExplicit = true
        )
        assertNotNull(jumpBackIn)
        assertEquals("collection_cards", jumpBackIn!!.type)
        assertEquals("Recent albums & playlists", jumpBackIn.title)
        assertEquals(listOf("OLAK_single", "PL_user"), jumpBackIn.items.map { it.id })

        val banners = TasteProfileScorer.buildLibraryBannerShelf(
            likedTracks = listOf(song("l1"), song("l2", explicit = true)),
            downloadedTracks = listOf(song("d1")),
            savedEpisodes = listOf(
                song("ep1", type = "podcast_episode"),
                song("ep2", type = "podcast_episode", explicit = true)
            ),
            allowExplicit = false
        )
        assertNotNull(banners)
        assertEquals("banner_cards", banners!!.type)
        assertEquals("From your library", banners.title)
        assertEquals(
            listOf("local_liked_songs", "local_downloads", "local_saved_episodes"),
            banners.items.map { it.id }
        )
        assertEquals("Favorites • 1 song", banners.items[0].artist)
        assertEquals("Offline • 1 track", banners.items[1].artist)
        assertEquals("Saved • 1 episode", banners.items[2].artist)
    }

    @Test
    fun mixSeedsPreferDistinctLeadArtistsAndDailyDiscoverExcludesPlayedTracks() {
        val seeds = listOf(
            ScoredTrackSeed(song("t1", artistId = "UC_art1_000001", artistName = "Artist A"), 30.0),
            ScoredTrackSeed(song("t2", artistId = "UC_art1_000001", artistName = "Artist A"), 25.0),
            ScoredTrackSeed(song("t3", artistId = "UC_art2_000002", artistName = "Artist B"), 20.0),
            ScoredTrackSeed(song("t4", artistId = "UC_art3_000003", artistName = "Artist C"), 15.0)
        )
        val mixSeeds = TasteProfileScorer.pickMixSeeds(seeds, limit = 3)
        assertEquals(listOf("t1", "t3", "t4"), mixSeeds.map { it.track.id })

        val mixCard = TasteProfileScorer.buildMixCardTrack(
            seed = seeds.first().track,
            rawTracks = listOf(song("m1"), song("m2"), song("m3"), song("t1"))
        )
        assertNotNull(mixCard)
        assertEquals("home_mix:t1", mixCard!!.id)
        assertEquals("Artist A & more", mixCard.title)
        assertEquals("t1", mixCard.radioEndpoint?.videoId)
        assertEquals(listOf("m1", "m2", "m3"), mixCard.previewTracks?.map { it.id })

        val discover = TasteProfileScorer.buildDailyDiscoverShelf(
            candidateTracks = listOf(
                song("heard", artistId = "UC_a1_00000001", artistName = "Heard"),
                song("new1", artistId = "UC_a2_00000002", artistName = "Alpha"),
                song("new2", artistId = "UC_a3_00000003", artistName = "Beta"),
                song("new3", artistId = "UC_a4_00000004", artistName = "Gamma"),
                song("new4", artistId = "UC_a5_00000005", artistName = "Delta")
            ),
            excludedTrackIds = setOf("heard"),
            allowExplicit = true
        )
        assertNotNull(discover)
        assertEquals("home_daily_discover", discover!!.id)
        assertEquals("hero_cards", discover.type)
        assertEquals("Daily Discover", discover.title)
        assertEquals(listOf("new1", "new2", "new3", "new4"), discover.items.map { it.id })
    }

    @Test
    fun podcastShowsShelfMergesSavedAndVisitedShowsWithoutDuplicates() {
        val saved = listOf(
            PodcastEntity("MPSP_saved", "Saved Tech Show", "Tech Network", artworkUrl = "https://img/saved.jpg", savedAt = 100L),
            PodcastEntity("MPSP_both", "Both Show", "Host", artworkUrl = "https://img/both.jpg", savedAt = 150L)
        )
        val visited = listOf(
            RecentCollectionEntity(
                id = "MPSP_both",
                type = "podcast",
                title = "Both Show",
                subtitle = "Updated Host",
                artworkUrl = "https://img/both_v.jpg",
                previewTracksJson = "json_both",
                lastVisitedAt = 500L
            ),
            RecentCollectionEntity("MPSP_recent", "podcast", "Visited Show", "Host R", "https://img/recent.jpg", lastVisitedAt = 300L),
            RecentCollectionEntity("PL_music", "playlist", "Playlist", "Curator", lastVisitedAt = 900L)
        )
        val decoder: (String) -> List<Track> = { json ->
            if (json == "json_both") {
                listOf(
                    song(id = "ep1", title = "Episode 1", artistName = "Host", type = "podcast_episode", explicit = false),
                    song(id = "ep2", title = "Explicit Ep", artistName = "Host", type = "podcast_episode", explicit = true)
                )
            } else emptyList()
        }

        val shelf = TasteProfileScorer.buildPodcastShowsShelf(
            savedPodcasts = saved,
            recentCollections = visited,
            decodePreviewTracks = decoder,
            allowExplicit = false
        )
        assertNotNull(shelf)
        assertEquals("local_podcast_shows", shelf!!.id)
        assertEquals("Saved and recent podcasts", shelf.title)
        assertEquals("collection_cards", shelf.type)
        assertEquals(listOf("MPSP_both", "MPSP_recent", "MPSP_saved"), shelf.items.map { it.id })
        assertTrue(shelf.items.all { it.trackType == "podcast" })
        val firstShow = shelf.items.first()
        assertEquals("Updated Host", firstShow.artist)
        assertEquals(listOf("ep1"), firstShow.previewTracks?.map { it.id })
        assertEquals("MPSP_both", firstShow.previewTracks?.single()?.albumId)
        assertEquals("Both Show", firstShow.previewTracks?.single()?.album)
    }

    @Test
    fun artistDiscoveryRotatesShelvesAndKeepsSongsAndVideosBehindContainers() {
        val albums = BrowseShelf(
            "alb",
            "Albums",
            items = listOf(
                song("a_visited", type = "album"),
                song("a1", type = "album"),
                song("a2", type = "album"),
                song("a3", type = "album")
            )
        )
        val singles = BrowseShelf(
            "sng",
            "Singles & EPs",
            items = listOf(song("s1", type = "album"), song("s2", type = "album"), song("s3", type = "album"))
        )
        val topSongs = BrowseShelf(
            "songs",
            "Songs",
            items = listOf(song("t1"), song("t2"), song("t3"))
        )
        val videos = BrowseShelf(
            "vids",
            "Videos",
            items = listOf(song("v1", type = "video"), song("v2", type = "video"), song("v3", type = "video"))
        )

        val richProfile = ArtistDetails("Artist R", "", "", shelves = listOf(topSongs, videos, albums, singles))
        val rot0 = TasteProfileScorer.selectArtistDiscoveryShelf(
            "UC_rot000001",
            "Artist R",
            richProfile,
            rotationSeed = 0,
            excludedItemIds = setOf("a_visited")
        )
        assertEquals("Albums", rot0!!.headerSubtitle)
        assertEquals("carousel", rot0.type)
        assertEquals(listOf("a1", "a2", "a3"), rot0.items.map { it.id })

        val rot1 = TasteProfileScorer.selectArtistDiscoveryShelf(
            "UC_rot000001",
            "Artist R",
            richProfile,
            rotationSeed = 1
        )
        assertEquals("Singles & EPs", rot1!!.headerSubtitle)
        assertEquals(listOf("s1", "s2", "s3"), rot1.items.map { it.id })

        val trackVideoProfile = ArtistDetails("Artist TV", "", "", shelves = listOf(topSongs, videos))
        val fallbackSongs = TasteProfileScorer.selectArtistDiscoveryShelf(
            "UC_tv0000001",
            "Artist TV",
            trackVideoProfile,
            rotationSeed = 0
        )
        assertEquals("Songs", fallbackSongs!!.headerSubtitle)
        assertEquals("carousel", fallbackSongs.type)

        val fallbackVideos = TasteProfileScorer.selectArtistDiscoveryShelf(
            "UC_tv0000001",
            "Artist TV",
            trackVideoProfile,
            rotationSeed = 1
        )
        assertEquals("Videos", fallbackVideos!!.headerSubtitle)
        assertEquals("carousel", fallbackVideos.type)
    }

    @Test
    fun trackScoringAppliesCompletionBoostAndSkipPenaltyFlooredAtZero() {
        val now = 1_000_000_000L
        val signals = listOf(
            TrackSignal(song("completed"), playCount = 2, lastPlayedAt = now, totalListenTimeMs = 120_000L, isLiked = false, completeCount = 5),
            TrackSignal(song("baseline"), playCount = 2, lastPlayedAt = now, totalListenTimeMs = 120_000L, isLiked = false),
            TrackSignal(song("skipped"), playCount = 2, lastPlayedAt = now, totalListenTimeMs = 120_000L, isLiked = false, skipCount = 5),
            TrackSignal(song("floored"), playCount = 0, lastPlayedAt = 0L, totalListenTimeMs = 0L, isLiked = false, skipCount = 10)
        )

        val ranked = TasteProfileScorer.scoreTrackSeeds(signals, likedTracks = emptyList(), nowMs = now)
        assertEquals(listOf("completed", "baseline", "skipped", "floored"), ranked.map { it.track.id })

        val byId = ranked.associateBy { it.track.id }
        assertTrue(byId.getValue("completed").score > byId.getValue("baseline").score)
        assertTrue(byId.getValue("skipped").score < byId.getValue("baseline").score)
        assertEquals(0.0, byId.getValue("floored").score, 0.0001)
    }

    @Test
    fun pickMixSeedsRotatesUniqueArtistsWhenOffsetIsNonZero() {
        val seeds = listOf(
            ScoredTrackSeed(song("t1", artistId = "UC_art1_000001", artistName = "Artist A"), 40.0),
            ScoredTrackSeed(song("t2", artistId = "UC_art1_000001", artistName = "Artist A"), 35.0),
            ScoredTrackSeed(song("t3", artistId = "UC_art2_000002", artistName = "Artist B"), 30.0),
            ScoredTrackSeed(song("t4", artistId = "UC_art3_000003", artistName = "Artist C"), 20.0),
            ScoredTrackSeed(song("t5", artistId = "UC_art4_000004", artistName = "Artist D"), 10.0)
        )

        val rot0 = TasteProfileScorer.pickMixSeeds(seeds, limit = 3, rotationOffset = 0)
        val rot1 = TasteProfileScorer.pickMixSeeds(seeds, limit = 3, rotationOffset = 1)
        val rot2 = TasteProfileScorer.pickMixSeeds(seeds, limit = 3, rotationOffset = 2)
        val rotNeg = TasteProfileScorer.pickMixSeeds(seeds, limit = 3, rotationOffset = -1)

        assertEquals(listOf("t1", "t3", "t4"), rot0.map { it.track.id })
        assertEquals(listOf("t3", "t4", "t5"), rot1.map { it.track.id })
        assertEquals(listOf("t4", "t5", "t1"), rot2.map { it.track.id })
        assertEquals(listOf("t5", "t1", "t3"), rotNeg.map { it.track.id })

        listOf(rot0, rot1, rot2, rotNeg).forEach { pick ->
            val artistIds = pick.mapNotNull { it.track.artists?.firstOrNull()?.id }
            assertEquals(artistIds.size, artistIds.toSet().size)
        }
    }
}

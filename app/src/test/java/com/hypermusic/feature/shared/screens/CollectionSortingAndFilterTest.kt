package com.hypermusic.feature.shared.screens

import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.mapper.decodeArtistsJson
import com.hypermusic.core.data.mapper.encodeArtistsJson
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.CollectionDetails
import com.hypermusic.core.model.CollectionSortOption
import com.hypermusic.core.model.Track
import com.hypermusic.feature.shared.components.buildCollectionSecondaryMetadata
import com.hypermusic.feature.shared.components.hasActiveCollectionSort
import com.hypermusic.feature.shared.components.shouldPaginateCollection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionSortingAndFilterTest {

    private fun track(
        id: String,
        title: String = "Title $id",
        artist: String = "Artist $id",
        album: String? = null,
        duration: Long? = null,
        addedAt: Long? = null,
        trackNumber: Int? = null,
        playCountEstimate: Long? = null,
        occurrenceId: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        duration = duration,
        addedAt = addedAt,
        trackNumber = trackNumber,
        playCountEstimate = playCountEstimate,
        occurrenceId = occurrenceId
    )

    @Test
    fun ensureStableOccurrenceKeysPreservesExplicitAndAssignsDeterministicDuplicateKeys() {
        val input = listOf(
            track("a"),
            track("a"),
            track("b", occurrenceId = "SET_B")
        )
        val keyed = CollectionTrackOrganizer.ensureStableOccurrenceKeys(input)
        assertEquals(listOf("a#1", "a#2", "SET_B"), keyed.map { it.occurrenceId })
    }

    @Test
    fun sortOptionsReflectCollectionCapabilitiesAndOfflineFallbacks() {
        val localPlaylist = CollectionDetails("pl1", "Mine", "", "", tracks = emptyList(), isLocal = true)
        assertEquals(
            listOf("DEFAULT", "NEWEST", "OLDEST", "TITLE", "ARTIST", "DURATION_LONG"),
            CollectionTrackOrganizer.availableSortOptions("playlist", localPlaylist).map { it.id }
        )

        val singlePageRemote = CollectionDetails(
            id = "VL1",
            title = "Remote",
            subtitle = "YT",
            artworkUrl = "",
            tracks = emptyList(),
            continuationToken = null,
            sortOptions = listOf(CollectionSortOption("DEFAULT", "Default ordering", isSelected = true))
        )
        assertTrue(CollectionTrackOrganizer.availableSortOptions("playlist", singlePageRemote).any { it.id == "DURATION_LONG" })

        val pagedRemote = singlePageRemote.copy(continuationToken = "cont_2")
        assertFalse(CollectionTrackOrganizer.availableSortOptions("playlist", pagedRemote).any { it.id == "DURATION_LONG" })

        val albumWithCounts = CollectionDetails(
            id = "MPREb_1",
            title = "Album",
            subtitle = "Artist",
            artworkUrl = "",
            tracks = listOf(track("1", playCountEstimate = 5_000_000L))
        )
        assertTrue(CollectionTrackOrganizer.availableSortOptions("album", albumWithCounts).any { it.id == "MOST_PLAYED" })
    }

    @Test
    fun sortTracksLocallyHandlesAlbumIndexAddedTimestampsAndPlayCounts() {
        val tracks = listOf(
            track("t1", title = "Zeta", artist = "Bruno", album = "Zoo", duration = 120L, addedAt = 100L, trackNumber = 2, playCountEstimate = 10_000L),
            track("t2", title = "Alpha", artist = "Adele", album = "After", duration = 300L, addedAt = 300L, trackNumber = 1, playCountEstimate = 50_000L),
            track("t3", title = "Mid", artist = "Coldplay", album = null, duration = 200L, addedAt = 200L, trackNumber = 3, playCountEstimate = 5_000L)
        )

        assertEquals(listOf("t2", "t1", "t3"), CollectionTrackOrganizer.sortTracksLocally(tracks, "DEFAULT", "album").map { it.id })
        assertEquals(listOf("t2", "t3", "t1"), CollectionTrackOrganizer.sortTracksLocally(tracks, "NEWEST", "playlist").map { it.id })
        assertEquals(listOf("t1", "t3", "t2"), CollectionTrackOrganizer.sortTracksLocally(tracks, "OLDEST", "playlist").map { it.id })
        assertEquals(listOf("t2", "t3", "t1"), CollectionTrackOrganizer.sortTracksLocally(tracks, "TITLE", "playlist").map { it.id })
        assertEquals(listOf("t2", "t1", "t3"), CollectionTrackOrganizer.sortTracksLocally(tracks, "ARTIST", "playlist").map { it.id })
        assertEquals(listOf("t2", "t1", "t3"), CollectionTrackOrganizer.sortTracksLocally(tracks, "ALBUM", "playlist").map { it.id })
        assertEquals(listOf("t2", "t1", "t3"), CollectionTrackOrganizer.sortTracksLocally(tracks, "MOST_PLAYED", "album").map { it.id })
        assertEquals(listOf("t2", "t3", "t1"), CollectionTrackOrganizer.sortTracksLocally(tracks, "DURATION_LONG", "playlist").map { it.id })
        assertEquals(listOf("t1", "t3", "t2"), CollectionTrackOrganizer.sortTracksLocally(tracks, "DURATION_SHORT", "podcast").map { it.id })
    }

    @Test
    fun filterPodcastEpisodesClassifiesLocalProgressAndDownloadsAccurately() {
        val episodes = listOf(track("ep_unplayed"), track("ep_progress"), track("ep_done"), track("ep_tail"))
        val progress = mapOf(
            "ep_progress" to EpisodeProgressEntity("ep_progress", null, null, "InProg", "Host", null, positionMs = 45_000L, durationMs = 600_000L, isCompleted = false, updatedAt = 1L),
            "ep_done" to EpisodeProgressEntity("ep_done", null, null, "Done", "Host", null, positionMs = 600_000L, durationMs = 600_000L, isCompleted = true, updatedAt = 2L),
            "ep_tail" to EpisodeProgressEntity("ep_tail", null, null, "Tail", "Host", null, positionMs = 580_000L, durationMs = 600_000L, isCompleted = false, updatedAt = 3L)
        )
        val downloads = setOf("ep_progress", "ep_done")

        assertEquals(listOf("ep_unplayed", "ep_progress", "ep_done", "ep_tail"), CollectionTrackOrganizer.filterPodcastEpisodes(episodes, PodcastEpisodeFilter.ALL, progress, downloads).map { it.id })
        assertEquals(listOf("ep_unplayed"), CollectionTrackOrganizer.filterPodcastEpisodes(episodes, PodcastEpisodeFilter.UNPLAYED, progress, downloads).map { it.id })
        assertEquals(listOf("ep_progress"), CollectionTrackOrganizer.filterPodcastEpisodes(episodes, PodcastEpisodeFilter.IN_PROGRESS, progress, downloads).map { it.id })
        assertEquals(listOf("ep_done", "ep_tail"), CollectionTrackOrganizer.filterPodcastEpisodes(episodes, PodcastEpisodeFilter.PLAYED, progress, downloads).map { it.id })
        assertEquals(listOf("ep_progress", "ep_done"), CollectionTrackOrganizer.filterPodcastEpisodes(episodes, PodcastEpisodeFilter.DOWNLOADED, progress, downloads).map { it.id })
    }

    @Test
    fun artistJsonCodecRoundTripsStructuredCredits() {
        val credits = listOf(
            ArtistInfo("UC1", "Artist One", isUserProfile = false),
            ArtistInfo("UC2", "User Channel", isUserProfile = true)
        )
        val encoded = encodeArtistsJson(credits)
        assertEquals(credits, decodeArtistsJson(encoded))
    }

    @Test
    fun podcastSecondaryMetadataSuppressesBarePodcastLabelWhenExtraInfoMissing() {
        val barePodcast = CollectionDetails(
            id = "MPSP1",
            title = "Quiet Show",
            subtitle = "Unknown Creator",
            artworkUrl = "",
            collectionTypeLabel = "Podcast",
            tracks = emptyList()
        )
        assertEquals("", buildCollectionSecondaryMetadata("podcast", barePodcast))

        val hostOnlyPodcast = barePodcast.copy(subtitle = "Show Host")
        assertEquals("Show Host", buildCollectionSecondaryMetadata("podcast", hostOnlyPodcast, fallbackAuthor = "Show Host"))

        val podcastWithCount = barePodcast.copy(itemCountText = "18 episodes")
        assertEquals("Podcast • 18 episodes", buildCollectionSecondaryMetadata("podcast", podcastWithCount))
    }

    @Test
    fun shouldPaginateCollectionDisablesPagingForFilteredPodcastOrEmptyTracks() {
        assertTrue(
            shouldPaginateCollection(
                type = "podcast",
                podcastFilter = PodcastEpisodeFilter.ALL,
                visibleTracksEmpty = false,
                continuationToken = "cont_1"
            )
        )
        assertFalse(
            shouldPaginateCollection(
                type = "podcast",
                podcastFilter = PodcastEpisodeFilter.ALL,
                visibleTracksEmpty = true,
                continuationToken = "cont_1"
            )
        )
        for (filter in PodcastEpisodeFilter.entries.filterNot { it == PodcastEpisodeFilter.ALL }) {
            assertFalse(
                shouldPaginateCollection(
                    type = "podcast",
                    podcastFilter = filter,
                    visibleTracksEmpty = true,
                    continuationToken = "cont_1"
                )
            )
            assertFalse(
                shouldPaginateCollection(
                    type = "podcast",
                    podcastFilter = filter,
                    visibleTracksEmpty = false,
                    continuationToken = "cont_1"
                )
            )
        }
        assertFalse(
            shouldPaginateCollection(
                type = "playlist",
                podcastFilter = PodcastEpisodeFilter.ALL,
                visibleTracksEmpty = true,
                continuationToken = "cont_1"
            )
        )
        assertFalse(
            shouldPaginateCollection(
                type = "playlist",
                podcastFilter = PodcastEpisodeFilter.ALL,
                visibleTracksEmpty = false,
                continuationToken = null
            )
        )
    }

    @Test
    fun hasActiveCollectionSortDetectsNonDefaultSelection() {
        val defaultSort = listOf(
            CollectionSortOption("DEFAULT", "Track order", isSelected = true),
            CollectionSortOption("TITLE", "Title (A–Z)", isSelected = false)
        )
        val customSort = listOf(
            CollectionSortOption("DEFAULT", "Track order", isSelected = false),
            CollectionSortOption("TITLE", "Title (A–Z)", isSelected = true)
        )

        assertFalse(hasActiveCollectionSort(emptyList()))
        assertFalse(hasActiveCollectionSort(listOf(defaultSort.first())))
        assertFalse(hasActiveCollectionSort(defaultSort))
        assertTrue(hasActiveCollectionSort(customSort))
    }
}

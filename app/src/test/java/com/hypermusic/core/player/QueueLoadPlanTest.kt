package com.hypermusic.core.player

import com.hypermusic.core.model.RadioPage
import com.hypermusic.core.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueLoadPlanTest {
    @Test
    fun offlineRecommendationsAndMixStartupRespectLocalAvailabilityAndFallbacks() = runBlocking {
        val offlineTrack = Track(id = "t_off", title = "Offline", artist = "Artist", trackType = "song")
        val onlineTrack = Track(id = "t_on", title = "Online", artist = "Artist", trackType = "song")
        val isDownloaded: suspend (Track) -> Boolean = { it.id == "t_off" }

        val offlineDiscover = selectCollectionLoadBatch(
            connected = false,
            explicitTracks = listOf(onlineTrack, offlineTrack),
            requireOfflineWhenDisconnected = true,
            localOnly = false,
            localTracks = null,
            fallbackTracks = null,
            eligible = { true },
            isOfflineAvailable = isDownloaded,
            fetchRemote = { error("no network") }
        )
        assertEquals(listOf("t_off"), offlineDiscover.tracks.map { it.id })

        val onlineUnsavedCollection = selectCollectionLoadBatch(
            connected = true,
            explicitTracks = null,
            requireOfflineWhenDisconnected = false,
            localOnly = false,
            localTracks = null,
            fallbackTracks = listOf(offlineTrack),
            eligible = { true },
            isOfflineAvailable = isDownloaded,
            fetchRemote = { Result.success(listOf(onlineTrack, offlineTrack)) }
        )
        assertEquals(listOf("t_on", "t_off"), onlineUnsavedCollection.tracks.map { it.id })

        val offlineUnsavedCollection = selectCollectionLoadBatch(
            connected = false,
            explicitTracks = null,
            requireOfflineWhenDisconnected = false,
            localOnly = false,
            localTracks = null,
            fallbackTracks = listOf(onlineTrack, offlineTrack),
            eligible = { true },
            isOfflineAvailable = isDownloaded,
            fetchRemote = { error("offline") }
        )
        assertEquals(listOf("t_off"), offlineUnsavedCollection.tracks.map { it.id })

        val onlineRadioFallback = resolveMixStartupPlan(
            connected = true,
            fallbackTracks = listOf(onlineTrack, offlineTrack),
            eligible = { true },
            isOfflineAvailable = isDownloaded,
            fetchRadio = { error("radio outage") }
        )
        assertNull(onlineRadioFallback.station)
        assertEquals(listOf("t_on", "t_off"), onlineRadioFallback.batch.map { it.id })

        val offlineMix = resolveMixStartupPlan(
            connected = false,
            fallbackTracks = listOf(onlineTrack, offlineTrack),
            eligible = { true },
            isOfflineAvailable = isDownloaded,
            fetchRadio = { error("offline") }
        )
        assertNull(offlineMix.station)
        assertEquals(listOf("t_off"), offlineMix.batch.map { it.id })

        val blockedOffline = runCatching {
            selectCollectionLoadBatch(
                connected = false,
                explicitTracks = listOf(onlineTrack),
                requireOfflineWhenDisconnected = true,
                localOnly = false,
                localTracks = null,
                fallbackTracks = null,
                eligible = { true },
                isOfflineAvailable = isDownloaded,
                fetchRemote = { error("offline") }
            )
        }
        assertTrue(blockedOffline.isFailure)
    }

    @Test
    fun offlineSavedMetadataCannotHidePlayableHomePreviews() = runBlocking {
        val missing = Track(id = "missing", title = "Missing", artist = "Artist")
        val downloaded = missing.copy(id = "downloaded")
        val plan = selectCollectionLoadBatch(
            connected = false,
            explicitTracks = null,
            requireOfflineWhenDisconnected = true,
            localOnly = true,
            localTracks = listOf(missing),
            fallbackTracks = listOf(downloaded),
            eligible = { true },
            isOfflineAvailable = { it.id == downloaded.id },
            fetchRemote = { error("offline") }
        )
        assertEquals(listOf(downloaded), plan.tracks)
    }

    @Test
    fun offlinePreviewKeepsTheTappedOccurrenceAndRejectsAnUnavailableSelection() = runBlocking {
        val unavailable = Track(id = "missing", title = "Missing", artist = "Artist")
        val available = unavailable.copy(id = "duplicate")
        suspend fun load(index: Int) = selectCollectionLoadBatch(
            connected = false,
            explicitTracks = listOf(unavailable, available, available),
            requireOfflineWhenDisconnected = true,
            localOnly = false,
            localTracks = null,
            fallbackTracks = null,
            eligible = { true },
            isOfflineAvailable = { it.id == available.id },
            fetchRemote = { error("offline") },
            startIndex = index
        )

        assertEquals(QueueLoadBatch(listOf(available, available), startIndex = 1), load(2))
        assertEquals("The selected track is unavailable offline", runCatching { load(0) }.exceptionOrNull()?.message)
    }

    @Test
    fun emptyOrUnusableRadioSuccessUsesCachedHomeMix() = runBlocking {
        val first = Track(id = "first", title = "First", artist = "Artist")
        val second = first.copy(id = "second")
        val explicit = first.copy(id = "explicit", isExplicitContent = true)
        val podcast = first.copy(id = "podcast", trackType = "podcast_episode")
        for (rows in listOf(emptyList(), listOf(first, explicit, podcast))) {
            val plan = resolveMixStartupPlan(
                connected = true,
                fallbackTracks = listOf(first, second),
                eligible = { !it.isExplicitContent },
                isOfflineAvailable = { error("online") },
                fetchRadio = { RadioPage(rows, title = "Mix", cursor = null, chips = null) },
                seed = first
            )
            assertEquals(listOf(first, second), plan.batch)
            assertNull(plan.station)
        }
    }
}

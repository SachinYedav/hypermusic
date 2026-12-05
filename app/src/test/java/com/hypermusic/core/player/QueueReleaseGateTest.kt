package com.hypermusic.core.player

import com.hypermusic.core.data.repository.PlaybackSnapshotCodec
import com.hypermusic.core.data.repository.PlaybackStateSnapshot
import com.hypermusic.core.data.repository.restoreQueue
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class QueueReleaseGateTest {
    @Test
    fun restoreRepairsOldInterleavingWithoutLosingCurrentOccurrenceOrShuffleOrder() {
        val tracks = listOf("e1", "e2", "r1", "r2", "r3").map { id ->
            Track(id = id, title = id, artist = "Artist", queueEntryId = id, isImplicit = id in setOf("r1", "r3"))
        }
        val snapshot = PlaybackStateSnapshot(tracks, 3, 2500, 0, true, 0, false, listOf(1, 0, 4, 3, 2))
        val restored = snapshot.restoreQueue(allowExplicit = true)
        assertEquals(listOf("e1", "e2", "r2", "r1", "r3"), restored.tracks.map { it.id })
        assertEquals("r2", restored.tracks[restored.index].id)
        assertEquals(2500L, restored.positionMs)
        assertEquals(listOf("e2", "e1", "r2", "r3", "r1"), restored.traversal.map { restored.tracks[it].id })
    }

    @Test
    fun legacyQueuePreservesOccurrencesAndRestoresWithFiltering() {
        val legacy = """
            {
              "version": 1, "currentIndex": 2, "playbackPositionMs": 9000,
              "shuffleModeEnabled": true, "traversalOrder": [2, 0, 1],
              "queueTracks": [
                {"id":"song","title":"First","artist":"Artist","queueEntryId":"same"},
                {"id":"explicit","title":"Explicit","artist":"Artist","isExplicitContent":true},
                {"id":"song","title":"Second","artist":"Artist","queueEntryId":"same"}
              ]
            }
        """.trimIndent()
        val legacyState = requireNotNull(PlaybackSnapshotCodec.decode(legacy))
        val restored = legacyState.restoreQueue(allowExplicit = false)
        assertEquals(listOf("song", "song"), restored.tracks.map { it.id })
        assertEquals(2, restored.tracks.map { it.queueEntryId }.toSet().size)
        assertEquals(1, restored.index)
        assertEquals(9000L, restored.positionMs)
        assertEquals(listOf(1, 0), restored.traversal)

        val snapshot = legacyState.copy(queueTracks = restored.tracks, currentIndex = restored.index,
            traversalOrder = restored.traversal, source = PlaybackSource(PlaybackSource.Kind.PLAYLIST, "Library"),
            station = SavedRadioStation(RadioEndpoint.track("song"), cursor = "next", opened = true))
        val encoded = PlaybackSnapshotCodec.encode(snapshot)
        assertTrue(encoded.contains("\"version\":2"))
        assertTrue(encoded.contains("\"currentEntryId\""))
        assertEquals(snapshot, PlaybackSnapshotCodec.decode(encoded))
    }

    @Test
    fun newerStartCancelsSlowStartAndItsEdits() = runBlocking {
        withTimeout(5_000) {
            val lane = QueueCommandLane(this)
            val started = CompletableDeferred<Unit>()
            val slowResult = CompletableDeferred<Unit>()
            val applied = mutableListOf<String>()
            try {
                val slow = lane.start {
                    started.complete(Unit)
                    slowResult.await()
                    applied += "album A"
                    true
                }
                started.await()
                val obsolete = lane.edit { applied += "add to A" }
                lane.replace()
                lane.start { applied += "song B"; true }.join()
                slowResult.complete(Unit)
                slow.join()
                obsolete.join()
                assertEquals(listOf("song B"), applied)
            } finally {
                lane.close()
            }
        }
    }

    @Test
    fun editsWaitForTheirStartAndCommitInSubmissionOrder() = runBlocking {
        withTimeout(5_000) {
            val lane = QueueCommandLane(this)
            val open = CompletableDeferred<Unit>()
            val firstAdd = CompletableDeferred<Unit>()
            val applied = mutableListOf<String>()
            try {
                lane.start { open.await(); applied += "start"; true }
                lane.edit { allowed -> assertTrue(allowed); firstAdd.await(); applied += "first batch" }
                val last = lane.edit { allowed -> assertTrue(allowed); applied += "second batch" }
                open.complete(Unit)
                firstAdd.complete(Unit)
                last.join()
                assertEquals(listOf("start", "first batch", "second batch"), applied)
            } finally {
                lane.close()
            }
        }
    }

    @Test
    fun rejectsLatePagesAndSupersededChipsAndHonorsStationPolicy() {
        val endpoint = RadioEndpoint.track("seed")
        val autoplay = RadioStation(endpoint, intentional = false)
        val mix = RadioStation(endpoint, intentional = true)
        autoplay.advance(null, "page-2", 10)
        assertTrue(autoplay.accepts(1, 1, autoplay, "page-2", false, true, true))
        assertFalse(autoplay.accepts(1, 2, autoplay, null, true, true, true))
        assertFalse(autoplay.accepts(1, 1, null, "page-2", false, true, true))
        assertFalse(autoplay.accepts(1, 1, autoplay, "old", false, true, true))
        assertFalse(autoplay.accepts(1, 1, autoplay, "page-2", false, false, true))
        assertTrue(mix.accepts(1, 1, mix, null, false, false, true))
        assertFalse(mix.accepts(1, 1, mix, null, false, false, false))
    }

    @Test
    fun retuneCandidatesExcludeManualAndRetainedTracksInTheLiveQueue() {
        val radio = RadioStation(RadioEndpoint.track("seed"), intentional = false)
        fun track(id: String, entry: String? = null) = Track(id = id, title = id, artist = "Artist", queueEntryId = entry)
        val live = listOf(track("retained", "current"), track("manual", "request"), track("old", "replace"))
        radio.dismiss("dismissed")
        val page = listOf(track("retained"), track("manual"), track("old"), track("new"), track("new"), track("dismissed"))
        assertEquals(listOf("old", "new"), radio.candidates(page, live, setOf("replace")) { true }.map { it.id })
    }

    @Test
    fun cursorProgressStopsOnRepeatedOrEmptyPages() {
        val radio = RadioStation(RadioEndpoint.track("seed"), intentional = true)
        radio.advance(null, "a", 1)
        radio.advance("a", "b", 0)
        assertEquals("b", radio.cursor)
        radio.advance("b", "a", 1)
        assertNull(radio.cursor)
        val empty = RadioStation(RadioEndpoint.track("seed"), intentional = false)
        empty.advance(null, "a", 0)
        empty.advance("a", "b", 0)
        empty.advance("b", "c", 0)
        assertNull(empty.cursor)
    }

    @Test
    fun startMixBatchFiltersPodcastEpisodesAndDisallowedTracks() {
        val seed = Track(id = "seed", title = "Seed", artist = "Artist", trackType = "song")
        val video = Track(id = "vid", title = "Video", artist = "Artist", trackType = "video")
        val episode = Track(id = "ep", title = "Episode", artist = "Host", trackType = "podcast_episode")
        val explicitSong = Track(id = "exp", title = "Explicit", artist = "Artist", trackType = "song", isExplicitContent = true)
        val duplicateSeed = seed.copy(title = "Seed Duplicate")

        val batch = startMixBatch(seed, listOf(duplicateSeed, video, episode, explicitSong)) { !it.isExplicitContent }
        assertEquals(listOf("seed", "vid"), batch.map { it.id })
    }
}

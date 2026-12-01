package com.hypermusic.core.player

import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastProgressTrackerTest {

    private fun episode(id: String = "ep1", durationSec: Long = 1800L) = Track(
        id = id,
        title = "Episode $id",
        artist = "Host",
        duration = durationSec,
        trackType = "podcast_episode"
    )

    @Test
    fun explicitSeekWhilePausedPersistsZeroAndRewindBelowFifteenSeconds() {
        val tracker = PodcastProgressTracker(initialEpoch = 1L)
        val ep = episode()

        tracker.onPlayingStarted(1L)
        tracker.samplePosition(ep, positionMs = 600_000L, playerDurationMs = 1_800_000L, isPlaying = true, restoring = false)
        assertEquals(600_000L, tracker.lastPositionMs)

        val rewindCmd = tracker.onExplicitSeek(
            track = ep,
            seekPositionMs = 5_000L,
            playerDurationMs = 1_800_000L,
            currentEpoch = 1L,
            restoring = false
        )
        assertNotNull(rewindCmd)
        assertEquals(5_000L, rewindCmd!!.positionMs)
        assertTrue(rewindCmd.forcePersistPosition)
        assertFalse(rewindCmd.completed)

        val zeroCmd = tracker.onExplicitSeek(
            track = ep,
            seekPositionMs = 0L,
            playerDurationMs = 1_800_000L,
            currentEpoch = 1L,
            restoring = false
        )
        assertNotNull(zeroCmd)
        assertEquals(0L, zeroCmd!!.positionMs)
        assertEquals(0L, tracker.lastPositionMs)
        assertTrue(zeroCmd.forcePersistPosition)
    }

    @Test
    fun clearingHistoryWhilePausedSuppressesPreClearProgressUntilNewInteraction() {
        val tracker = PodcastProgressTracker(initialEpoch = 1L)
        val ep = episode()

        tracker.onPlayingStarted(1L)
        tracker.samplePosition(ep, positionMs = 900_000L, playerDurationMs = 1_800_000L, isPlaying = true, restoring = false)
        assertTrue(tracker.canPersist)

        tracker.syncHistoryEpoch(newEpoch = 2L, isPlaying = false)
        assertEquals(0L, tracker.lastPositionMs)
        assertFalse(tracker.canPersist)

        assertNull(tracker.buildFlush(ep, completed = false, currentEpoch = 2L))
        tracker.samplePosition(ep, positionMs = 900_000L, playerDurationMs = 1_800_000L, isPlaying = false, restoring = false)
        assertNull(tracker.buildFlush(ep, completed = false, currentEpoch = 2L))

        tracker.onPlayingStarted(2L)
        tracker.samplePosition(ep, positionMs = 905_000L, playerDurationMs = 1_800_000L, isPlaying = true, restoring = false)
        val flush = tracker.buildFlush(ep, completed = false, currentEpoch = 2L)
        assertNotNull(flush)
        assertEquals(905_000L, flush!!.positionMs)
        assertEquals(2L, flush.generation)
    }

    @Test
    fun explicitSeekReevaluatesCompletionAtWriterThreshold() {
        val tracker = PodcastProgressTracker(initialEpoch = 1L)
        val ep = episode(durationSec = 1200L)

        tracker.onPlayingStarted(1L)
        val endedCmd = tracker.onEnded(ep, playerDurationMs = 1_200_000L, currentEpoch = 1L, restoring = false)
        assertNotNull(endedCmd)
        assertTrue(endedCmd!!.completed)
        assertTrue(tracker.completedThisSession)

        val rewindTo91Cmd = tracker.onExplicitSeek(
            track = ep,
            seekPositionMs = 1_092_000L,
            playerDurationMs = 1_200_000L,
            currentEpoch = 1L,
            restoring = false
        )
        assertNotNull(rewindTo91Cmd)
        assertEquals(1_092_000L, rewindTo91Cmd!!.positionMs)
        assertFalse(rewindTo91Cmd.completed)
        assertFalse(tracker.completedThisSession)

        val seekNearEndCmd = tracker.onExplicitSeek(
            track = ep,
            seekPositionMs = 1_180_000L,
            playerDurationMs = 1_200_000L,
            currentEpoch = 1L,
            restoring = false
        )
        assertNotNull(seekNearEndCmd)
        assertTrue(seekNearEndCmd!!.completed)
        assertTrue(tracker.completedThisSession)
    }
}

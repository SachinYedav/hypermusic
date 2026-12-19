package com.hypermusic.core.player

import androidx.lifecycle.SavedStateHandle
import com.hypermusic.core.data.repository.RecapEventPlanner
import com.hypermusic.core.model.Track
import com.hypermusic.feature.stats.recap.RecapViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPreviewPolicyTest {

    @Test
    fun resolveTrackUri_usesHyperSchemeForRemoteAndDirectUriForDeviceTrack() {
        val remoteTrack = Track(
            id = "dQw4w9WgXcQ",
            title = "Remote Track",
            artist = "Artist"
        )
        val contentUriTrack = Track(
            id = "content://media/external/audio/media/42",
            title = "Device Track",
            artist = "Local Artist"
        )
        val flaggedLocalTrack = Track(
            id = "/storage/emulated/0/Music/song.mp3",
            title = "Local Path Track",
            artist = "Local Artist",
            isDeviceLocal = true
        )

        assertEquals("hyper://dQw4w9WgXcQ/audio", AudioPreviewPlayer.resolveTrackUri(remoteTrack))
        assertEquals(
            "content://media/external/audio/media/42",
            AudioPreviewPlayer.resolveTrackUri(contentUriTrack)
        )
        assertEquals(
            "/storage/emulated/0/Music/song.mp3",
            AudioPreviewPlayer.resolveTrackUri(flaggedLocalTrack)
        )
    }

    @Test
    fun shouldPauseOnMainPlayerEvent_respectsSettleWindowAndState() {
        val ignoreUntil = 1_000L + AudioPreviewPlayer.MAIN_PAUSE_SETTLE_WINDOW_MS

        assertFalse(
            AudioPreviewPlayer.shouldPauseOnMainPlayerEvent(
                mainActive = true,
                nowMs = 1_100L,
                ignoreMainActiveUntilMs = ignoreUntil,
                previewPlayWhenReady = true
            )
        )
        assertFalse(
            AudioPreviewPlayer.shouldPauseOnMainPlayerEvent(
                mainActive = false,
                nowMs = 1_500L,
                ignoreMainActiveUntilMs = ignoreUntil,
                previewPlayWhenReady = true
            )
        )
        assertFalse(
            AudioPreviewPlayer.shouldPauseOnMainPlayerEvent(
                mainActive = true,
                nowMs = 1_500L,
                ignoreMainActiveUntilMs = ignoreUntil,
                previewPlayWhenReady = false
            )
        )
        assertTrue(
            AudioPreviewPlayer.shouldPauseOnMainPlayerEvent(
                mainActive = true,
                nowMs = ignoreUntil,
                ignoreMainActiveUntilMs = ignoreUntil,
                previewPlayWhenReady = true
            )
        )
    }

    @Test
    fun shouldClearPausedMainTrack_and_shouldResumeMainPlayer_enforceGuards() {
        val ignoreUntil = 1_000L + AudioPreviewPlayer.MAIN_PAUSE_SETTLE_WINDOW_MS

        assertFalse(
            AudioPreviewPlayer.shouldClearPausedMainTrack(
                mainActive = true,
                nowMs = 1_100L,
                ignoreMainActiveUntilMs = ignoreUntil
            )
        )
        assertFalse(
            AudioPreviewPlayer.shouldClearPausedMainTrack(
                mainActive = false,
                nowMs = ignoreUntil,
                ignoreMainActiveUntilMs = ignoreUntil
            )
        )
        assertTrue(
            AudioPreviewPlayer.shouldClearPausedMainTrack(
                mainActive = true,
                nowMs = ignoreUntil,
                ignoreMainActiveUntilMs = ignoreUntil
            )
        )

        assertTrue(AudioPreviewPlayer.shouldResumeMainPlayer("track-1", "track-1"))
        assertFalse(AudioPreviewPlayer.shouldResumeMainPlayer("track-1", "track-2"))
        assertFalse(AudioPreviewPlayer.shouldResumeMainPlayer(null, "track-1"))
        assertFalse(AudioPreviewPlayer.shouldResumeMainPlayer("track-1", null))
    }

    @Test
    fun clipSeekOffsetAndClamp_keepPositionsInsideTrimRange() {
        assertEquals(
            0L,
            AudioPreviewPlayer.clipSeekOffsetMs(positionMs = 5_000L, startMs = 10_000L, endMs = 40_000L)
        )
        assertEquals(
            5_500L,
            AudioPreviewPlayer.clipSeekOffsetMs(positionMs = 15_500L, startMs = 10_000L, endMs = 40_000L)
        )
        assertEquals(
            29_999L,
            AudioPreviewPlayer.clipSeekOffsetMs(positionMs = 45_000L, startMs = 10_000L, endMs = 40_000L)
        )
        assertEquals(
            10_000L,
            AudioPreviewPlayer.clampClipSeekTargetMs(positionMs = 9_000L, startMs = 10_000L, endMs = 40_000L)
        )
        assertEquals(
            39_999L,
            AudioPreviewPlayer.clampClipSeekTargetMs(positionMs = 42_000L, startMs = 10_000L, endMs = 40_000L)
        )
        assertEquals(
            0L,
            AudioPreviewPlayer.clipSeekOffsetMs(positionMs = 12_000L, startMs = 10_000L, endMs = 8_000L)
        )
    }

    @Test
    fun recapResolveEvent_parsesRouteArgumentsWithSafeFallback() {
        val byStringYear = RecapViewModel.resolveEvent(SavedStateHandle(mapOf("year" to "2024")))
        assertEquals(RecapEventPlanner.yearEventSpec(2024), byStringYear)

        val byIntYear = RecapViewModel.resolveEvent(SavedStateHandle(mapOf("year" to 2025)))
        assertEquals(RecapEventPlanner.yearEventSpec(2025), byIntYear)

        val fallback = RecapViewModel.resolveEvent(SavedStateHandle())
        assertTrue(fallback.key.startsWith("year_"))
    }
}

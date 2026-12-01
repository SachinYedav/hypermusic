package com.hypermusic.core.ringtone

import org.junit.Assert.*
import org.junit.Test

class RingtonePolicyTest {
    @Test fun mediaKindsExcludePodcastsAndCollections() {
        assertTrue(RingtonePolicy.isMedia("song"))
        assertTrue(RingtonePolicy.isMedia("video"))
        assertTrue(RingtonePolicy.isMedia("device_local"))
        assertTrue(RingtonePolicy.isMedia(null))
        assertFalse(RingtonePolicy.isMedia("podcast_episode"))
        assertFalse(RingtonePolicy.isMedia("episode"))
        assertFalse(RingtonePolicy.isMedia("podcast"))
        assertFalse(RingtonePolicy.isMedia("podcast_show"))
        assertFalse(RingtonePolicy.isMedia("playlist"))
    }

    @Test fun rangeAlwaysRespectsSourceAndExportBudget() {
        assertEquals(0L..40_000L, RingtonePolicy.selection(-500, 300_000, 300_000))
        assertEquals(299_000L..300_000L, RingtonePolicy.selection(400_000, 500_000, 300_000))
        assertEquals(10_000L..11_000L, RingtonePolicy.selection(10_000, 9_000, 300_000))
        assertEquals(0L..1_000L, RingtonePolicy.selection(0, 30_000, 1_000))
    }

    @Test fun exportsHaveStableIdentityWithoutTitleOrWholeSecondCollisions() {
        val original = RingtonePolicy.clipId("content://media/external/audio/media/1", 144_400, 174_400)
        assertEquals(original, RingtonePolicy.clipId("content://media/external/audio/media/1", 144_400, 174_400))
        assertNotEquals(original, RingtonePolicy.clipId("content://media/external/audio/media/2", 144_400, 174_400))
        assertNotEquals(original, RingtonePolicy.clipId("content://media/external/audio/media/1", 144_500, 174_500))
    }
}

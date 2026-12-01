package com.hypermusic.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsecutiveFailurePolicyTest {

    @Test
    fun shouldSkipStopsOnThirdDistinctEntryAndIgnoresDuplicates() {
        val policy = ConsecutiveFailurePolicy()
        assertEquals(0, policy.count)

        assertTrue(policy.shouldSkip("t1", playIntent = true, hasNext = true, repeatOne = false))
        assertEquals(1, policy.count)

        assertFalse(policy.shouldSkip("t1", playIntent = true, hasNext = true, repeatOne = false))
        assertEquals(1, policy.count)

        assertTrue(policy.shouldSkip("t2", playIntent = true, hasNext = true, repeatOne = false))
        assertEquals(2, policy.count)

        assertFalse(policy.shouldSkip("t3", playIntent = true, hasNext = true, repeatOne = false))
        assertEquals(3, policy.count)
    }

    @Test
    fun shouldSkipSkipsPlayIntentFalseWithoutCountingAndRespectsHasNextAndRepeatOne() {
        val policy = ConsecutiveFailurePolicy()

        assertFalse(policy.shouldSkip("t1", playIntent = false, hasNext = true, repeatOne = false))
        assertEquals(0, policy.count)

        assertFalse(policy.shouldSkip("t1", playIntent = true, hasNext = false, repeatOne = false))
        assertEquals(1, policy.count)

        assertFalse(policy.shouldSkip("t2", playIntent = true, hasNext = true, repeatOne = true))
        assertEquals(2, policy.count)
    }

    @Test
    fun onPlayingTimeResetsAfterTenSecondsAndResetClearsCount() {
        val policy = ConsecutiveFailurePolicy()
        assertTrue(policy.shouldSkip("t1", playIntent = true, hasNext = true, repeatOne = false))
        assertTrue(policy.shouldSkip("t2", playIntent = true, hasNext = true, repeatOne = false))
        assertEquals(2, policy.count)

        policy.onPlayingTime(9_999L)
        assertEquals(2, policy.count)

        policy.onPlayingTime(10_000L)
        assertEquals(0, policy.count)

        assertTrue(policy.shouldSkip("t1", playIntent = true, hasNext = true, repeatOne = false))
        assertEquals(1, policy.count)

        policy.reset()
        assertEquals(0, policy.count)
    }
}

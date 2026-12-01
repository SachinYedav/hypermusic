package com.hypermusic.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueOrderTest {

    @Test
    fun acceptsResultRequiresMatchingGenerationEntriesEnabledAndRepeatOff() {
        val entries = listOf("a", "b", "c")

        assertTrue(
            QueueOrder.acceptsResult(
                generation = 4L,
                currentGeneration = 4L,
                requestedEntries = entries,
                currentEntries = entries,
                enabled = true,
                repeatOff = true
            )
        )
        assertFalse(QueueOrder.acceptsResult(3L, 4L, entries, entries, enabled = true, repeatOff = true))
        assertFalse(QueueOrder.acceptsResult(4L, 4L, entries, listOf("a", "b"), enabled = true, repeatOff = true))
        assertFalse(QueueOrder.acceptsResult(4L, 4L, entries, entries, enabled = false, repeatOff = true))
        assertFalse(QueueOrder.acceptsResult(4L, 4L, entries, entries, enabled = true, repeatOff = false))
    }

    @Test
    fun buildShuffledTraversalPreservesPlayedPrefixAndPartitionsImplicitTail() {
        val traversal = listOf("e1", "e2", "e3", "e4", "e5", "i1", "i2", "i3")
        val implicit = setOf("i1", "i2", "i3")

        val shuffled = QueueOrder.buildShuffledTraversal(
            currentTraversal = traversal,
            currentEntryId = "e2",
            implicitIds = implicit,
            seed = 42L
        )

        assertEquals(listOf("e1", "e2"), shuffled.take(2))
        assertEquals(setOf("e3", "e4", "e5"), shuffled.subList(2, 5).toSet())
        assertEquals(listOf("i1", "i2", "i3"), shuffled.takeLast(3))
        assertEquals(traversal.size, shuffled.size)
    }

    @Test
    fun buildShuffledTraversalWhenCurrentEntryMissingShufflesAllExplicitAndKeepsImplicitOrder() {
        val traversal = listOf("e1", "i1", "e2", "e3", "i2")
        val implicit = setOf("i1", "i2")

        val shuffled = QueueOrder.buildShuffledTraversal(
            currentTraversal = traversal,
            currentEntryId = "missing",
            implicitIds = implicit,
            seed = 7L
        )

        assertEquals(setOf("e1", "e2", "e3"), shuffled.take(3).toSet())
        assertEquals(listOf("i1", "i2"), shuffled.takeLast(2))
    }

    @Test
    fun moveInTraversalReordersWithinExplicitAndImplicitSections() {
        val traversal = listOf("e1", "e2", "e3", "i1", "i2")
        val implicit = setOf("i1", "i2")

        val movedExplicitBeforeFirstImplicit = QueueOrder.moveInTraversal(
            currentTraversal = traversal,
            currentEntryId = "e1",
            entryId = "e2",
            beforeEntryId = "i1",
            implicitIds = implicit
        )
        assertEquals(listOf("e1", "e3", "e2", "i1", "i2"), movedExplicitBeforeFirstImplicit)

        val movedExplicitToSectionEnd = QueueOrder.moveInTraversal(
            currentTraversal = traversal,
            currentEntryId = "e1",
            entryId = "e2",
            beforeEntryId = null,
            implicitIds = implicit
        )
        assertEquals(listOf("e1", "e3", "e2", "i1", "i2"), movedExplicitToSectionEnd)

        val movedImplicit = QueueOrder.moveInTraversal(
            currentTraversal = traversal,
            currentEntryId = "e1",
            entryId = "i2",
            beforeEntryId = "i1",
            implicitIds = implicit
        )
        assertEquals(listOf("e1", "e2", "e3", "i2", "i1"), movedImplicit)
    }

    @Test
    fun moveInTraversalRejectsMissingSameOrCrossPartitionMoves() {
        val traversal = listOf("e1", "e2", "i1", "i2")
        val implicit = setOf("i1", "i2")

        assertNull(QueueOrder.moveInTraversal(traversal, "e1", "missing", "e2", implicit))
        assertNull(QueueOrder.moveInTraversal(traversal, "e1", "e2", "e2", implicit))
        assertNull(QueueOrder.moveInTraversal(traversal, "e1", "e2", "i2", implicit))
        assertNull(QueueOrder.moveInTraversal(traversal, "e1", "i1", "e2", implicit))
        assertNotNull(QueueOrder.moveInTraversal(traversal, "e1", "e2", "e1", implicit))
    }
}

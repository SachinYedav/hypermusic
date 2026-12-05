package com.hypermusic.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QueueOrderTest {

    @Test
    fun tappingLaterSuggestionMovesTheOccurrenceAheadOfAllPendingSuggestions() {
        val order = listOf("e1", "e2", "r1", "r2", "r3")
        val pending = setOf("r1", "r2", "r3")
        assertEquals(order, QueueOrder.promoteSuggestion(order, "r1", pending))
        assertEquals(listOf("e1", "e2", "r2", "r1", "r3"), QueueOrder.promoteSuggestion(order, "r2", pending))
        assertEquals(listOf("e1", "e2", "r3", "r1", "r2"), QueueOrder.promoteSuggestion(order, "r3", pending))
    }

    @Test
    fun promotionPreservesBothCanonicalAndShuffledOrderAndSupportsDragAndAppend() {
        val physical = listOf("e1", "e2", "r1", "r2", "r3")
        val shuffled = listOf("e2", "e1", "r3", "r2", "r1")
        val pending = setOf("r1", "r2", "r3")

        val newPhysical = QueueOrder.promoteSuggestion(physical, "r2", pending)
        val active = QueueOrder.promoteSuggestion(shuffled, "r2", pending)
        val remaining = pending - "r2"
        assertEquals(listOf("e1", "e2", "r2", "r1", "r3"), newPhysical)
        assertEquals(listOf("e2", "e1", "r2", "r3", "r1"), active)
        assertEquals(listOf("e2", "r2", "e1", "r3", "r1"),
            QueueOrder.moveInTraversal(active, "r2", "r2", "e1", remaining))
        assertNull(QueueOrder.moveInTraversal(active, "r2", "r2", "r1", remaining))
        val appended = active.toMutableList().apply {
            add(QueueOrder.suggestionBoundary(active, remaining), "manual")
        }
        assertEquals(listOf("e2", "e1", "r2", "manual", "r3", "r1"), appended)
        val reshuffled = QueueOrder.buildShuffledTraversal(appended, "r2", remaining, seed = 7L)
        assertEquals(appended, reshuffled)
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

package com.hypermusic.feature.shared.screens

import com.hypermusic.core.model.CollectionContinuationData
import com.hypermusic.core.model.CollectionDetails
import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CollectionPagingStateTest {
    @Test
    fun failedCursorWaitsForExplicitRetry() {
        val inFlight = requireNotNull(CollectionPagingState().request("A"))
        assertNull(inFlight.request("A"))
        val failed = inFlight.complete(success = false)
        assertEquals("A", failed.failedCursor)
        assertNull(failed.request("A"))
        assertNotNull(failed.request("A", retry = true))
    }

    @Test
    fun appliedCursorsStopCyclesAcrossPages() {
        val first = requireNotNull(CollectionPagingState().request("A")).complete(success = true)
        val details = CollectionDetails("playlist", "Playlist", "", "", tracks = emptyList(), continuationToken = "A")
        val afterFirst = first.merge(details, CollectionContinuationData(emptyList(), continuationToken = "B"), true)
        assertEquals("B", afterFirst.continuationToken)

        val second = requireNotNull(first.request("B")).complete(success = true)
        val afterSecond = second.merge(afterFirst, CollectionContinuationData(emptyList(), continuationToken = "A"), true)
        assertNull(afterSecond.continuationToken)
        assertNull(second.request("A", retry = true))
    }

    @Test
    fun playlistPreservesCrossPageOccurrencesAndTheirOrder() {
        val track = Track("repeat", title = "Repeated track", artist = "Artist")
        val other = track.copy(id = "other")
        val details = CollectionDetails("playlist", "Playlist", "", "", tracks = listOf(track), continuationToken = "A")
        val page = CollectionContinuationData(listOf(other, track, track))
        val state = requireNotNull(CollectionPagingState().request("A")).complete(success = true)

        assertEquals(listOf("repeat", "other", "repeat", "repeat"), state.merge(details, page, true).tracks.map { it.id })
        assertEquals(listOf("repeat", "other"), state.merge(details, page, false).tracks.map { it.id })
    }
}

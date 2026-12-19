package com.hypermusic.feature.home.components

import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedDialGridTest {

    private fun items(count: Int) = (1..count).map { Track(id = "item_$it", title = "Item $it", artist = "Artist") }

    @Test
    fun snapSpeedDialMediaCountAlignsFullRowsAndPagesWithTrailingDiceSlot() {
        assertEquals(5, snapSpeedDialMediaCount(totalMedia = 6, pinnedCount = 0, columns = 3, maxRows = 3))
        assertEquals(8, snapSpeedDialMediaCount(totalMedia = 12, pinnedCount = 0, columns = 3, maxRows = 3))
        assertEquals(17, snapSpeedDialMediaCount(totalMedia = 19, pinnedCount = 0, columns = 3, maxRows = 3))
        assertEquals(26, snapSpeedDialMediaCount(totalMedia = 26, pinnedCount = 19, columns = 3, maxRows = 3))

        assertEquals(4, snapSpeedDialMediaCount(totalMedia = 7, pinnedCount = 0, columns = 5, maxRows = 2))
        assertEquals(9, snapSpeedDialMediaCount(totalMedia = 12, pinnedCount = 0, columns = 5, maxRows = 2))
        assertEquals(19, snapSpeedDialMediaCount(totalMedia = 19, pinnedCount = 0, columns = 5, maxRows = 2))
    }

    @Test
    fun snapSpeedDialMediaCountNeverDropsPinnedItems() {
        assertEquals(1, snapSpeedDialMediaCount(totalMedia = 1, pinnedCount = 1, columns = 3, maxRows = 3))
        assertEquals(2, snapSpeedDialMediaCount(totalMedia = 2, pinnedCount = 2, columns = 3, maxRows = 3))
        assertEquals(14, snapSpeedDialMediaCount(totalMedia = 14, pinnedCount = 10, columns = 3, maxRows = 3))
    }

    @Test
    fun buildSpeedDialPagesPlacesDiceAtEndOfFirstPage() {
        val sixSlotPage = buildSpeedDialPages(items(5), columns = 3, maxRows = 3)
        assertEquals(1, sixSlotPage.size)
        assertEquals(6, sixSlotPage.single().size)
        assertTrue(sixSlotPage.single()[5] is SpeedDialGridSlot.DiceMix)

        val onePage = buildSpeedDialPages(items(8), columns = 3, maxRows = 3)
        assertEquals(1, onePage.size)
        assertEquals(9, onePage.single().size)
        assertTrue(onePage.single().last() is SpeedDialGridSlot.DiceMix)

        val twoPages = buildSpeedDialPages(items(17), columns = 3, maxRows = 3)
        assertEquals(2, twoPages.size)
        assertEquals(9, twoPages[0].size)
        assertEquals(9, twoPages[1].size)
        assertTrue(twoPages[0].last() is SpeedDialGridSlot.DiceMix)
        assertTrue(twoPages[1].all { it is SpeedDialGridSlot.Media })
        assertEquals(17, twoPages.flatten().count { it is SpeedDialGridSlot.Media })
    }
}

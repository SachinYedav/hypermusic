package com.hypermusic.core.utils

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueChipColorTest {
    @Test
    fun whiteLabelsKeepContrastOverBrightArtwork() {
        val artwork = listOf(Color.White, Color.Yellow, Color.Cyan, Color.Green, Color(0xFFF3E3BD), Color.Black)
        artwork.forEach { dominant ->
            val fill = DynamicColors.DEFAULT.copy(dominant = dominant).selectedQueueChip
            assertEquals(1f, fill.alpha, 0f)
            assertTrue("White label contrast over $fill", 1.05f / (fill.luminance() + 0.05f) >= 4.5f)
        }
    }
}

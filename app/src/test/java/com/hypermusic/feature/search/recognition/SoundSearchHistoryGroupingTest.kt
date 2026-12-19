package com.hypermusic.feature.search.recognition

import com.hypermusic.core.data.local.entity.RecognitionHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SoundSearchHistoryGroupingTest {

    private val zone = ZoneId.of("UTC")

    private fun epochAtDaysAgo(now: ZonedDateTime, daysAgo: Long): Long =
        now.minusDays(daysAgo).toInstant().toEpochMilli()

    @Test
    fun `groups recognized songs cleanly into relative and calendar date buckets`() {
        val now = ZonedDateTime.of(2026, 12, 18, 14, 0, 0, 0, zone)
        val nowMs = now.toInstant().toEpochMilli()

        val entries = listOf(
            RecognitionHistoryEntity("k1", "Song 1", "Artist 1", searchQuery = "Song 1", recognizedAt = epochAtDaysAgo(now, 0)),
            RecognitionHistoryEntity("k2", "Song 2", "Artist 2", searchQuery = "Song 2", recognizedAt = epochAtDaysAgo(now, 1)),
            RecognitionHistoryEntity("k3", "Song 3", "Artist 3", searchQuery = "Song 3", recognizedAt = epochAtDaysAgo(now, 4)),
            RecognitionHistoryEntity("k4", "Song 4", "Artist 4", searchQuery = "Song 4", recognizedAt = epochAtDaysAgo(now, 10)),
            RecognitionHistoryEntity("k5", "Song 5", "Artist 5", searchQuery = "Song 5", recognizedAt = ZonedDateTime.of(2026, 10, 5, 12, 0, 0, 0, zone).toInstant().toEpochMilli()),
            RecognitionHistoryEntity("k6", "Song 6", "Artist 6", searchQuery = "Song 6", recognizedAt = ZonedDateTime.of(2025, 11, 15, 12, 0, 0, 0, zone).toInstant().toEpochMilli())
        )

        val sections = groupRecognitionHistoryByDate(entries, nowMillis = nowMs, zoneId = zone)
        val titles = sections.map { it.title }

        assertEquals(listOf("Today", "Yesterday", "Earlier this week", "Earlier this month"), titles.take(4))
        assertEquals(2, sections.drop(4).size)
        assertTrue(sections[5].title.contains("2025"))
    }

    @Test
    fun `returns empty sections list for empty history`() {
        assertTrue(groupRecognitionHistoryByDate(emptyList()).isEmpty())
    }
}

package com.hypermusic.feature.library

import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class HistoryGroupingAndFilterTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun `filters songs and podcast episodes separately while keeping all mode intact`() {
        val now = ZonedDateTime.of(2026, 12, 18, 18, 0, 0, 0, zone)
        val nowMs = now.toInstant().toEpochMilli()

        val song = Track(id = "s1", title = "Track", artist = "Artist", trackType = "song", lastPlayedAt = nowMs)
        val video = Track(id = "v1", title = "Video", artist = "Artist", trackType = "video", lastPlayedAt = nowMs)
        val episode = Track(id = "e1", title = "Episode", artist = "Show", trackType = "podcast_episode", lastPlayedAt = nowMs - 1_000L)

        val tracks = listOf(song, video, episode)

        val allSections = buildHistorySections(tracks, filter = null, nowMillis = nowMs, zoneId = zone)
        assertEquals(listOf("s1", "v1", "e1"), allSections.flatMap { it.items }.map { it.id })

        val songSections = buildHistorySections(tracks, filter = HistoryFilter.SONGS, nowMillis = nowMs, zoneId = zone)
        assertEquals(listOf("s1", "v1"), songSections.flatMap { it.items }.map { it.id })

        val podcastSections = buildHistorySections(tracks, filter = HistoryFilter.PODCASTS, nowMillis = nowMs, zoneId = zone)
        assertEquals(listOf("e1"), podcastSections.flatMap { it.items }.map { it.id })
    }

    @Test
    fun `groups playback history into relative date sections`() {
        val now = ZonedDateTime.of(2026, 12, 18, 14, 0, 0, 0, zone)
        val nowMs = now.toInstant().toEpochMilli()

        val tracks = listOf(
            Track(id = "t1", title = "Today Track", artist = "A", trackType = "song", lastPlayedAt = nowMs),
            Track(id = "t2", title = "Yesterday Track", artist = "A", trackType = "song", lastPlayedAt = now.minusDays(1).toInstant().toEpochMilli()),
            Track(id = "t3", title = "Week Track", artist = "A", trackType = "podcast_episode", lastPlayedAt = now.minusDays(4).toInstant().toEpochMilli())
        )

        val sections = buildHistorySections(tracks, filter = null, nowMillis = nowMs, zoneId = zone)
        assertEquals(listOf("Today", "Yesterday", "Earlier this week"), sections.map { it.title })
        assertTrue(buildHistorySections(emptyList(), filter = null, nowMillis = nowMs, zoneId = zone).isEmpty())
    }
}

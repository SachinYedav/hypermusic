package com.hypermusic.feature.stats

import androidx.lifecycle.SavedStateHandle
import com.hypermusic.core.data.local.dao.ResolvedPlaybackEvent
import com.hypermusic.core.data.repository.ListeningStatsCalculator
import com.hypermusic.core.model.RankedAlbumStat
import com.hypermusic.core.model.RankedArtistStat
import com.hypermusic.core.model.RankedTrackStat
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsSectionType
import com.hypermusic.core.model.StatsSortOrder
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StatsPeriodAndLeaderboardTest {

    @Test
    fun formatPeriodLabelCoversPresetsYearsAndRanges() {
        assertEquals(
            "This month",
            StatsFormatters.formatPeriodLabel(StatsPeriod.Preset(StatsTimeframe.THIS_MONTH), referenceYear = 2026)
        )
        assertEquals(
            "2025",
            StatsFormatters.formatPeriodLabel(StatsPeriod.Year(2025), referenceYear = 2026)
        )
        assertEquals(
            "Nov 2026",
            StatsFormatters.formatPeriodLabel(StatsPeriod.Month(2026, 11), referenceYear = 2026)
        )
        assertEquals(
            "Dec 10",
            StatsFormatters.formatPeriodLabel(
                StatsPeriod.CustomRange(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10)),
                referenceYear = 2026
            )
        )
        assertEquals(
            "Dec 1 – Dec 13",
            StatsFormatters.formatPeriodLabel(
                StatsPeriod.CustomRange(LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 1)),
                referenceYear = 2026
            )
        )
        assertEquals(
            "Dec 20, 2025 – Jan 5, 2026",
            StatsFormatters.formatPeriodLabel(
                StatsPeriod.CustomRange(LocalDate.of(2025, 12, 20), LocalDate.of(2026, 1, 5)),
                referenceYear = 2026
            )
        )
    }

    @Test
    fun computePeriodSummaryFiltersExactCustomDateRangeAndYears() {
        val zone = ZoneOffset.UTC
        val dec1Ms = LocalDate.of(2026, 12, 1).atTime(10, 0).toInstant(zone).toEpochMilli()
        val dec10Ms = LocalDate.of(2026, 12, 10).atTime(23, 30).toInstant(zone).toEpochMilli()
        val nov30Ms = LocalDate.of(2026, 11, 30).atTime(22, 0).toInstant(zone).toEpochMilli()
        val prevYearMs = LocalDate.of(2025, 6, 15).atTime(15, 0).toInstant(zone).toEpochMilli()

        val events = listOf(
            event("s1", dec1Ms, 60_000L),
            event("s2", dec10Ms, 90_000L),
            event("s3", nov30Ms, 120_000L),
            event("s4", prevYearMs, 180_000L)
        )

        val customSummary = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.CustomRange(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1)),
            nowMs = dec10Ms + 60_000L,
            zoneId = zone
        )
        assertEquals(2, customSummary.totalPlays)
        assertEquals(150_000L, customSummary.totalListenTimeMs)

        val year2025Summary = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.Year(2025),
            nowMs = dec10Ms + 60_000L,
            zoneId = zone
        )
        assertEquals(1, year2025Summary.totalPlays)
        assertEquals("s4", year2025Summary.topTracks.single().track.id)

        val nov2026Summary = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.Month(2026, 11),
            nowMs = dec10Ms + 60_000L,
            zoneId = zone
        )
        assertEquals(1, nov2026Summary.totalPlays)
        assertEquals("s3", nov2026Summary.topTracks.single().track.id)

        val last7DaysSummary = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.Preset(StatsTimeframe.LAST_7_DAYS),
            nowMs = dec10Ms + 60_000L,
            zoneId = zone
        )
        assertEquals(1, last7DaysSummary.totalPlays)
        assertEquals("s2", last7DaysSummary.topTracks.single().track.id)

        val last30DaysSummary = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.Preset(StatsTimeframe.LAST_30_DAYS),
            nowMs = dec10Ms + 60_000L,
            zoneId = zone
        )
        assertEquals(3, last30DaysSummary.totalPlays)
    }

    @Test
    fun leaderboardViewModelResolvesPeriodFromSavedStateAndFormatsSubtitle() {
        val customHandle = SavedStateHandle(
            mapOf(
                "startDay" to LocalDate.of(2026, 12, 1).toEpochDay().toString(),
                "endDay" to LocalDate.of(2026, 12, 10).toEpochDay().toString()
            )
        )
        assertEquals(
            StatsPeriod.CustomRange(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10)),
            StatsLeaderboardViewModel.resolvePeriod(customHandle)
        )

        val yearHandle = SavedStateHandle(mapOf("year" to "2025"))
        assertEquals(StatsPeriod.Year(2025), StatsLeaderboardViewModel.resolvePeriod(yearHandle))

        val monthHandle = SavedStateHandle(mapOf("year" to "2026", "month" to "11"))
        assertEquals(StatsPeriod.Month(2026, 11), StatsLeaderboardViewModel.resolvePeriod(monthHandle))

        val presetHandle = SavedStateHandle(mapOf("timeframe" to StatsTimeframe.THIS_WEEK.name))
        assertEquals(
            StatsPeriod.Preset(StatsTimeframe.THIS_WEEK),
            StatsLeaderboardViewModel.resolvePeriod(presetHandle)
        )

        assertEquals(
            StatsPeriod.Preset(StatsTimeframe.ALL_TIME),
            StatsLeaderboardViewModel.resolvePeriod(SavedStateHandle())
        )

        assertEquals(
            "2025 • 14 artists",
            StatsLeaderboardViewModel.buildSubtitle(StatsSectionType.TOP_ARTISTS, StatsPeriod.Year(2025), 14)
        )
        assertEquals(
            "This week • 1 song",
            StatsLeaderboardViewModel.buildSubtitle(
                StatsSectionType.TOP_TRACKS,
                StatsPeriod.Preset(StatsTimeframe.THIS_WEEK),
                1
            )
        )
    }

    @Test
    fun sortTracksArtistsAndAlbumsSupportsPlayCountAndListenTime() {
        val tracks = listOf(
            RankedTrackStat(Track(id = "t1", title = "Short Loop", artist = "A"), playCount = 5, totalListenTimeMs = 60_000L),
            RankedTrackStat(Track(id = "t2", title = "Long Odyssey", artist = "B"), playCount = 2, totalListenTimeMs = 420_000L)
        )
        assertEquals(
            listOf("t1", "t2"),
            StatsLeaderboardViewModel.sortTracks(tracks, StatsSortOrder.PLAYS).map { it.track.id }
        )
        assertEquals(
            listOf("t2", "t1"),
            StatsLeaderboardViewModel.sortTracks(tracks, StatsSortOrder.LISTEN_TIME).map { it.track.id }
        )

        val artists = listOf(
            RankedArtistStat("a1", "a1", "Alpha", null, playCount = 8, totalListenTimeMs = 120_000L),
            RankedArtistStat("a2", "a2", "Beta", null, playCount = 3, totalListenTimeMs = 600_000L)
        )
        assertEquals(
            listOf("a2", "a1"),
            StatsLeaderboardViewModel.sortArtists(artists, StatsSortOrder.LISTEN_TIME).map { it.key }
        )

        val albums = listOf(
            RankedAlbumStat("al1", "al1", "Singles", "Alpha", null, playCount = 6, totalListenTimeMs = 180_000L),
            RankedAlbumStat("al2", "al2", "Suite", "Beta", null, playCount = 3, totalListenTimeMs = 540_000L)
        )
        assertEquals(
            listOf("al2", "al1"),
            StatsLeaderboardViewModel.sortAlbums(albums, StatsSortOrder.LISTEN_TIME).map { it.key }
        )
    }

    private fun event(id: String, startedAt: Long, listenedMs: Long) = ResolvedPlaybackEvent(
        sessionId = "sess_$id",
        trackId = id,
        title = "Title $id",
        artist = "Artist $id",
        trackType = "song",
        startedAt = startedAt,
        endedAt = startedAt + listenedMs,
        listenedMs = listenedMs
    )
}

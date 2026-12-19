package com.hypermusic.feature.stats.recap

import com.hypermusic.core.data.local.dao.PlaybackRecapRow
import com.hypermusic.core.data.local.dao.RecapWindowTotals
import com.hypermusic.core.data.local.dao.ResolvedPlaybackEvent
import com.hypermusic.core.data.mapper.encodeArtistsJson
import com.hypermusic.core.data.repository.ListeningStatsCalculator
import com.hypermusic.core.data.repository.RecapEventPlanner
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.HourlyListenStat
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.RankedArtistStat
import com.hypermusic.core.model.RankedTrackStat
import com.hypermusic.core.model.RecapStoryInsights
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.core.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class RecapLogicTest {

    @Test
    fun activeYearBannerEventAndRoutesWorkAcrossSeasonalWindow() {
        val zone = ZoneOffset.UTC
        val dec1 = LocalDate.of(2026, 12, 1).atTime(12, 0).toInstant(zone).toEpochMilli()
        assertEquals("year_2026", RecapEventPlanner.activeYearBannerEvent(dec1, zone)?.key)

        val jan10 = LocalDate.of(2027, 1, 10).atTime(12, 0).toInstant(zone).toEpochMilli()
        assertEquals("year_2026", RecapEventPlanner.activeYearBannerEvent(jan10, zone)?.key)

        val jan15 = LocalDate.of(2027, 1, 15).atTime(23, 0).toInstant(zone).toEpochMilli()
        assertEquals("year_2026", RecapEventPlanner.activeYearBannerEvent(jan15, zone)?.key)

        val jan16 = LocalDate.of(2027, 1, 16).atTime(12, 0).toInstant(zone).toEpochMilli()
        assertNull(RecapEventPlanner.activeYearBannerEvent(jan16, zone))

        val july4 = LocalDate.of(2026, 7, 4).atTime(12, 0).toInstant(zone).toEpochMilli()
        assertNull(RecapEventPlanner.activeYearBannerEvent(july4, zone))

        val yearSpec = RecapEventPlanner.yearEventSpec(2026)
        assertEquals("recap?year=2026&key=year_2026", RecapEventPlanner.buildRecapRoute(yearSpec))
    }

    @Test
    fun homeBannerRespectsYearlyEligibilityAndCompletionState() {
        val zone = ZoneOffset.UTC
        val novMs = LocalDate.of(2026, 11, 12).atTime(18, 0).toInstant(zone).toEpochMilli()
        val artworkPools = listOf(
            "https://img/a.jpg",
            "https://img/b.jpg",
            "https://img/c.jpg",
            "https://img/d.jpg",
            "https://img/e.jpg"
        )
        val events = (0 until 12).map { idx ->
            val artworkIndex = when {
                idx < 5 -> 0
                idx < 8 -> 1
                idx < 10 -> 2
                idx == 10 -> 3
                else -> 4
            }
            ResolvedPlaybackEvent(
                sessionId = "y_$idx",
                trackId = "yt_${idx % 5}",
                title = "Track $idx",
                artist = "Artist",
                artworkUrl = artworkPools[artworkIndex],
                trackType = "song",
                startedAt = novMs + idx * 300_000L,
                endedAt = novMs + idx * 300_000L + 120_000L,
                listenedMs = 120_000L
            )
        }

        val dec7Ms = LocalDate.of(2026, 12, 7).atTime(10, 0).toInstant(zone).toEpochMilli()
        val activeBanner = RecapEventPlanner.selectActiveHomeBanner(
            events = events,
            nowMs = dec7Ms,
            zoneId = zone,
            allowExplicit = true,
            completedKeys = emptySet()
        )
        assertNotNull(activeBanner)
        assertEquals("year_2026", activeBanner?.event?.key)
        assertEquals(
            listOf(
                "https://img/a.jpg",
                "https://img/b.jpg",
                "https://img/c.jpg",
                "https://img/d.jpg"
            ),
            activeBanner?.topArtworks
        )

        val completedBanner = RecapEventPlanner.selectActiveHomeBanner(
            events = events,
            nowMs = dec7Ms,
            zoneId = zone,
            allowExplicit = true,
            completedKeys = setOf("year_2026")
        )
        assertNull(completedBanner)
    }

    @Test
    fun computeRecapMetadataAndBoundsAggregateSinglePassWithoutFullEvents() {
        val zone = ZoneOffset.UTC
        val dec5Ms = LocalDate.of(2026, 12, 5).atTime(18, 0).toInstant(zone).toEpochMilli()
        val pastYearMs = LocalDate.of(2025, 8, 10).atTime(15, 0).toInstant(zone).toEpochMilli()
        val rows = (0 until 3).map { idx ->
            PlaybackRecapRow(
                trackId = "t_$idx",
                title = "Track $idx",
                artist = "Artist $idx",
                artworkUrl = "https://img/$idx.jpg",
                trackType = "song",
                isExplicit = false,
                startedAt = dec5Ms + idx * 240_000L,
                listenedMs = 200_000L
            )
        } + PlaybackRecapRow(
            trackId = "t_old",
            title = "Archive",
            artist = "Past Artist",
            artworkUrl = null,
            trackType = "song",
            isExplicit = false,
            startedAt = pastYearMs,
            listenedMs = 120_000L
        )

        val dec7Ms = LocalDate.of(2026, 12, 7).atTime(10, 0).toInstant(zone).toEpochMilli()
        val metadata = RecapEventPlanner.computeRecapMetadataFromRows(
            rows = rows,
            nowMs = dec7Ms,
            zoneId = zone,
            allowExplicit = true,
            completedKeys = setOf("year_2025")
        )

        assertEquals(listOf(2025), metadata.availablePastYears)
        assertEquals(2, metadata.availableActiveMonths.size)
        assertEquals(listOf(2026, 2025), metadata.availableRecapYears)
        assertTrue("year_2025" in metadata.completedRecapKeys)

        val candidate = RecapEventPlanner.activeYearBannerEvent(dec7Ms, zone)!!
        var queryCount = 0
        val shortcut = runBlocking {
            RecapEventPlanner.selectQualifyingYearEvent(
                event = candidate,
                zoneId = zone,
                windowTotals = { _, _ ->
                    queryCount += 1
                    RecapWindowTotals(
                        playCount = RecapEventPlanner.MIN_YEARLY_PLAYS,
                        totalListenMs = RecapEventPlanner.MIN_YEARLY_LISTEN_MS
                    )
                },
                topArtworks = { _, _ ->
                    listOf(" https://img/1.jpg ", "", "https://img/1.jpg", "https://img/2.jpg", "https://img/3.jpg", "https://img/4.jpg", "https://img/5.jpg")
                }
            )
        }
        assertEquals("year_2026", shortcut?.event?.key)
        assertEquals(
            listOf("https://img/1.jpg", "https://img/2.jpg", "https://img/3.jpg", "https://img/4.jpg"),
            shortcut?.topArtworks
        )
        assertEquals(1, queryCount)
    }

    @Test
    fun computeRecapInsightsBuildsMonthlyBreakdownForYearlyRecap() {
        val zone = ZoneOffset.UTC
        val oct1Ms = LocalDate.of(2026, 10, 1).atTime(14, 0).toInstant(zone).toEpochMilli()
        val dec11Ms = LocalDate.of(2026, 12, 11).atTime(21, 0).toInstant(zone).toEpochMilli()
        val dec12Ms = LocalDate.of(2026, 12, 12).atTime(22, 0).toInstant(zone).toEpochMilli()

        val artistsOne = encodeArtistsJson(listOf(ArtistInfo("UC1", "Artist One")))
        val artistsTwo = encodeArtistsJson(listOf(ArtistInfo("UC2", "Artist Two")))
        val events = listOf(
            ResolvedPlaybackEvent("e1", "song_a", "Anthem", "Artist One", null, artistsOne, "Album One", "MPRE1", null, "song", false, false, oct1Ms, oct1Ms + 120_000L, 120_000L),
            ResolvedPlaybackEvent("e2", "song_a", "Anthem", "Artist One", null, artistsOne, "Album One", "MPRE1", null, "song", false, false, dec11Ms, dec11Ms + 120_000L, 120_000L),
            ResolvedPlaybackEvent("e3", "song_a", "Anthem", "Artist One", null, artistsOne, "Album One", "MPRE1", null, "song", false, false, dec12Ms, dec12Ms + 240_000L, 240_000L),
            ResolvedPlaybackEvent("e4", "song_b", "Second", "Artist Two", null, artistsTwo, "Album Two", "MPRE2", null, "song", false, false, dec12Ms + 600_000L, dec12Ms + 720_000L, 120_000L)
        )

        val yearEvent = RecapEventPlanner.yearEventSpec(2026)
        val yearlyInsights = ListeningStatsCalculator.computeRecapInsights(
            events = events,
            event = yearEvent,
            nowMs = dec12Ms + 900_000L,
            zoneId = zone
        )

        assertEquals(12, yearlyInsights.breakdown.size)
        assertEquals("DECEMBER", yearlyInsights.peakBucket?.fullLabel)
        assertEquals(80, yearlyInsights.peakBucketPercent)
        assertEquals("song_a", yearlyInsights.topArtistAudioTrack?.id)

        val slides = RecapSlideBuilder.buildSlides(yearlyInsights)
        assertEquals(7, slides.size)
        assertTrue(slides[0] is RecapSlide.Intro)
        assertTrue(slides[1] is RecapSlide.PeakEra)
        assertTrue(slides[6] is RecapSlide.Summary)
        assertEquals("song_b", slides[3].soundtrackTrack?.id)
    }

    @Test
    fun buildSlidesSkipsEmptyOptionalChaptersCleanly() {
        val yearEvent = RecapEventPlanner.yearEventSpec(2026)
        assertTrue(
            RecapSlideBuilder.buildSlides(
                RecapStoryInsights(yearEvent, ListeningStatsSummary(StatsTimeframe.THIS_YEAR))
            ).isEmpty()
        )

        val track = Track(id = "t1", title = "Solo", artist = "Artist")
        val minimalSummary = ListeningStatsSummary(
            timeframe = StatsTimeframe.THIS_YEAR,
            totalPlays = 5,
            totalListenTimeMs = 600_000L,
            uniqueTracksCount = 1,
            uniqueArtistsCount = 1,
            topTracks = listOf(RankedTrackStat(track, 5, 600_000L)),
            topArtists = listOf(RankedArtistStat("UC1", "UC1", "Artist", null, 5, 600_000L)),
            topAlbums = emptyList(),
            peakHour = null,
            longestSessionMs = 0L,
            longestStreakDays = 0,
            biggestDay = null
        )

        val slides = RecapSlideBuilder.buildSlides(RecapStoryInsights(yearEvent, minimalSummary))
        assertTrue(slides.none { it is RecapSlide.PeakEra })
        assertTrue(slides.none { it is RecapSlide.TopRotation })
        assertTrue(slides.none { it is RecapSlide.Milestones })
        assertTrue(slides.any { it is RecapSlide.TopObsession })
        assertTrue(slides.any { it is RecapSlide.ArtistOrbit })
        assertTrue(slides.last() is RecapSlide.Summary)
    }

    @Test
    fun resolveStoryTapPageNavigatesLeftBackAndRightForwardSafely() {
        assertNull(resolveStoryTapPage(currentPage = 0, lastIndex = 6, tapX = 50f, viewportWidth = 1000))
        assertEquals(1, resolveStoryTapPage(currentPage = 0, lastIndex = 6, tapX = 600f, viewportWidth = 1000))
        assertEquals(0, resolveStoryTapPage(currentPage = 1, lastIndex = 6, tapX = 200f, viewportWidth = 1000))
        assertEquals(5, resolveStoryTapPage(currentPage = 6, lastIndex = 6, tapX = 100f, viewportWidth = 1000))
        assertNull(resolveStoryTapPage(currentPage = 6, lastIndex = 6, tapX = 700f, viewportWidth = 1000))
    }

    @Test
    fun resolvePersonaMapsTimeOfDayAndListeningStyleBadges() {
        val midnight = RecapSlideBuilder.resolvePersona(
            ListeningStatsSummary(
                timeframe = StatsTimeframe.THIS_YEAR,
                totalPlays = 10,
                topTracks = listOf(RankedTrackStat(Track(id = "t1", title = "A", artist = "B"), 3, 180_000L)),
                peakHour = HourlyListenStat(2, 4, 300_000L)
            )
        )
        assertEquals("Midnight Loyal", midnight.headline)
        assertEquals("On Repeat", midnight.badge)

        val explorerMorning = RecapSlideBuilder.resolvePersona(
            ListeningStatsSummary(
                timeframe = StatsTimeframe.THIS_YEAR,
                totalPlays = 40,
                uniqueArtistsCount = 30,
                topTracks = listOf(RankedTrackStat(Track(id = "t1", title = "A", artist = "B"), 2, 120_000L)),
                peakHour = HourlyListenStat(8, 12, 900_000L)
            )
        )
        assertEquals("Morning Starter", explorerMorning.headline)
        assertEquals("Explorer", explorerMorning.badge)

        val afternoonDedicated = RecapSlideBuilder.resolvePersona(
            ListeningStatsSummary(
                timeframe = StatsTimeframe.THIS_YEAR,
                totalPlays = 30,
                longestStreakDays = 9,
                topTracks = listOf(RankedTrackStat(Track(id = "t1", title = "A", artist = "B"), 2, 120_000L)),
                peakHour = HourlyListenStat(15, 10, 800_000L)
            )
        )
        assertEquals("Solar Cruiser", afternoonDedicated.headline)
        assertEquals("Dedicated", afternoonDedicated.badge)

        val eveningMix = RecapSlideBuilder.resolvePersona(
            ListeningStatsSummary(
                timeframe = StatsTimeframe.THIS_YEAR,
                totalPlays = 12,
                peakHour = HourlyListenStat(21, 5, 400_000L)
            )
        )
        assertEquals("After Dark", eveningMix.headline)
        assertEquals("Always Tuned", RecapSlideBuilder.resolvePersona(ListeningStatsSummary(StatsTimeframe.THIS_YEAR)).headline)
    }
}

package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.ResolvedPlaybackEvent
import com.hypermusic.core.data.local.dao.TrackSignalRow
import com.hypermusic.core.data.local.entity.TrackEntity
import com.hypermusic.core.data.mapper.decodeArtistsJson
import com.hypermusic.core.data.mapper.encodeArtistsJson
import com.hypermusic.core.data.mapper.toDomainTrack
import com.hypermusic.core.data.mapper.toPlaybackEventEntity
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ListeningStatsCalculatorTest {
    private val zone: ZoneId = ZoneId.of("UTC")

    private fun epochMs(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun event(
        sessionId: String,
        trackId: String = "trk_1",
        title: String = "Track $trackId",
        artist: String = "Artist",
        artists: List<ArtistInfo>? = listOf(ArtistInfo("UC_1", artist)),
        album: String? = "Album $trackId",
        albumId: String? = "MPREb_$trackId",
        trackType: String = "song",
        isDeviceLocal: Boolean = false,
        isExplicit: Boolean = false,
        startedAt: Long,
        durationMs: Long,
        gapToEndMs: Long = durationMs
    ): ResolvedPlaybackEvent = ResolvedPlaybackEvent(
        sessionId = sessionId,
        trackId = trackId,
        title = title,
        artist = artist,
        artistsJson = encodeArtistsJson(artists),
        album = album,
        albumId = albumId,
        artworkUrl = "https://img.example/$trackId.jpg",
        trackType = trackType,
        isDeviceLocal = isDeviceLocal,
        isExplicit = isExplicit,
        startedAt = startedAt,
        endedAt = startedAt + gapToEndMs,
        listenedMs = durationMs
    )

    @Test
    fun mapperPreservesStartTimeMaxDurationAndStoresMetadataOnlyForDeviceTracks() {
        val richTrack = Track(
            id = "trk_1",
            title = "Kalyani",
            artist = "ARJN, KDS",
            artwork = "https://img.example/art.jpg",
            trackType = "song",
            artists = listOf(ArtistInfo("UC_arjn", "ARJN"), ArtistInfo("UC_kds", "KDS")),
            album = "Kalyani EP",
            albumId = "MPREb_kalyani"
        )
        val first = richTrack.toPlaybackEventEntity(
            sessionId = "sess_1",
            startedAt = 100_000L,
            endedAt = 120_000L,
            listenedMs = 20_000L
        )
        assertEquals("", first.title)
        assertEquals("", first.artist)
        assertNull(first.album)
        assertFalse(first.isDeviceLocal)

        val sparseUpdate = Track(
            id = "trk_1",
            title = "Kalyani",
            artist = "ARJN, KDS",
            trackType = null
        )
        val second = sparseUpdate.toPlaybackEventEntity(
            sessionId = "sess_1",
            startedAt = 180_000L,
            endedAt = 240_000L,
            listenedMs = 60_000L,
            existing = first
        )

        assertEquals(100_000L, second.startedAt)
        assertEquals(240_000L, second.endedAt)
        assertEquals(60_000L, second.listenedMs)
        assertEquals("song", second.trackType)

        val localTrack = Track(
            id = "content://media/external/audio/77",
            title = "Local Demo",
            artist = "Local Artist",
            album = "Phone Recordings",
            isDeviceLocal = true
        )
        val localEvent = localTrack.toPlaybackEventEntity("sess_local", 10L, 50L, 40L)
        assertTrue(localEvent.isDeviceLocal)
        assertEquals("Local Demo", localEvent.title)
        assertEquals("Local Artist", localEvent.artist)
        assertEquals("Phone Recordings", localEvent.album)

        val resolved = ResolvedPlaybackEvent(
            sessionId = "sess_1",
            trackId = "trk_1",
            title = "Kalyani",
            artist = "ARJN, KDS",
            artistsJson = encodeArtistsJson(richTrack.artists),
            album = "Kalyani EP",
            albumId = "MPREb_kalyani",
            artworkUrl = "https://img.example/art.jpg",
            startedAt = 100_000L,
            endedAt = 240_000L,
            listenedMs = 60_000L
        )
        assertEquals(2, decodeArtistsJson(resolved.artistsJson)?.size)
        assertEquals("https://img.example/art.jpg", resolved.toDomainTrack().artwork)
    }

    @Test
    fun multiArtistDeviceLocalExplicitAndPodcastFilteringWorkAccurately() {
        val nowMs = epochMs(2026, 12, 13, 22, 30)
        val multiArtists = listOf(
            ArtistInfo("UC_1", "ARJN"),
            ArtistInfo("UC_2", "KDS"),
            ArtistInfo("UC_3", "FIFTY4"),
            ArtistInfo("UC_4", "Shreya Ghoshal")
        )
        val events = listOf(
            event(
                sessionId = "s1",
                trackId = "trk_kalyani",
                title = "KALYANI (Remix)",
                artist = "ARJN, KDS, FIFTY4, Shreya Ghoshal",
                artists = multiArtists,
                album = "KALYANI",
                albumId = "MPREb_kalyani",
                startedAt = epochMs(2026, 12, 13, 22, 0),
                durationMs = 180_000L
            ),
            event(
                sessionId = "s2",
                trackId = "content://media/external/audio/99",
                title = "Local Demo",
                artist = "Local Artist",
                artists = null,
                album = null,
                albumId = null,
                isDeviceLocal = true,
                startedAt = epochMs(2026, 12, 13, 22, 5),
                durationMs = 120_000L
            ),
            event(
                sessionId = "s3",
                trackId = "trk_explicit",
                title = "Explicit Song",
                artist = "Bad Guy",
                artists = listOf(ArtistInfo("UC_exp", "Bad Guy")),
                isExplicit = true,
                startedAt = epochMs(2026, 12, 13, 21, 0),
                durationMs = 200_000L
            ),
            event(
                sessionId = "s4",
                trackId = "ep_1",
                title = "Podcast Episode",
                artist = "Show Host",
                artists = null,
                trackType = "podcast_episode",
                startedAt = epochMs(2026, 12, 13, 20, 0),
                durationMs = 600_000L
            )
        )

        val cleanSummary = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.Preset(StatsTimeframe.THIS_WEEK),
            nowMs = nowMs,
            zoneId = zone,
            allowExplicit = false
        )

        assertEquals(2, cleanSummary.totalPlays)
        assertEquals(300_000L, cleanSummary.totalListenTimeMs)
        assertEquals(2, cleanSummary.uniqueTracksCount)
        assertEquals(5, cleanSummary.uniqueArtistsCount) // 4 from KALYANI + 1 Local Artist
        assertEquals(1, cleanSummary.uniqueAlbumsCount)
        assertFalse(cleanSummary.topTracks.any { it.track.id == "trk_explicit" || it.track.id == "ep_1" })
        assertTrue(cleanSummary.topTracks.any { it.track.isDeviceLocal })
    }

    @Test
    fun peakHourBiggestDayStreaksAndLongestSessionAreComputedCorrectly() {
        // Sunday 2026-12-13 (now)
        val nowMs = epochMs(2026, 12, 13, 23, 0)
        val events = listOf(
            // Streak 1: Dec 1, Dec 2, Dec 3 (3 days)
            event("d1", trackId = "t1", startedAt = epochMs(2026, 12, 1, 9, 0), durationMs = 100_000L),
            event("d2", trackId = "t1", startedAt = epochMs(2026, 12, 2, 9, 0), durationMs = 100_000L),
            event("d3", trackId = "t1", startedAt = epochMs(2026, 12, 3, 9, 0), durationMs = 100_000L),

            // Current streak: Dec 12, Dec 13 (2 days)
            event("d12", trackId = "t2", startedAt = epochMs(2026, 12, 12, 14, 0), durationMs = 150_000L),

            // Dec 13 session at 22:00 (two tracks 2 min apart -> merged into 420_000ms session)
            event("d13a", trackId = "t1", startedAt = epochMs(2026, 12, 13, 22, 0), durationMs = 200_000L, gapToEndMs = 200_000L),
            event("d13b", trackId = "t2", startedAt = epochMs(2026, 12, 13, 22, 5), durationMs = 220_000L, gapToEndMs = 220_000L),
            // Separate session later (> 5 min gap)
            event("d13c", trackId = "t3", startedAt = epochMs(2026, 12, 13, 22, 30), durationMs = 90_000L)
        )

        val summary = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.Preset(StatsTimeframe.THIS_MONTH),
            nowMs = nowMs,
            zoneId = zone
        )

        assertEquals(7, summary.totalPlays)
        assertEquals(22, summary.peakHour?.hour)
        assertEquals(3, summary.peakHour?.playCount)
        assertEquals(LocalDate.of(2026, 12, 13), summary.biggestDay?.date)
        assertEquals(510_000L, summary.biggestDay?.listenTimeMs)
        assertEquals(3, summary.longestStreakDays)
        assertEquals(2, summary.currentStreakDays)
        assertEquals(420_000L, summary.longestSessionMs)
        assertEquals(24, summary.hourlyDistribution.size)
    }

    @Test
    fun timeframeAndYearBoundsIsolateEventsProperly() {
        val nowMs = epochMs(2026, 12, 13, 18, 0) // Sunday Dec 13, 2026 (Monday of this week is Dec 7)
        val events = listOf(
            event("y2025", trackId = "t_old", startedAt = epochMs(2025, 11, 10, 10, 0), durationMs = 120_000L),
            event("m_nov", trackId = "t_nov", startedAt = epochMs(2026, 11, 20, 10, 0), durationMs = 120_000L),
            event("dec_prev_week", trackId = "t_w1", startedAt = epochMs(2026, 12, 6, 10, 0), durationMs = 120_000L),
            event("dec_this_week", trackId = "t_w2", startedAt = epochMs(2026, 12, 8, 10, 0), durationMs = 120_000L)
        )

        assertEquals(1, ListeningStatsCalculator.computePeriodSummary(events, StatsPeriod.Preset(StatsTimeframe.THIS_WEEK), nowMs, zone).totalPlays)
        assertEquals(2, ListeningStatsCalculator.computePeriodSummary(events, StatsPeriod.Preset(StatsTimeframe.THIS_MONTH), nowMs, zone).totalPlays)
        assertEquals(3, ListeningStatsCalculator.computePeriodSummary(events, StatsPeriod.Preset(StatsTimeframe.THIS_YEAR), nowMs, zone).totalPlays)
        assertEquals(4, ListeningStatsCalculator.computePeriodSummary(events, StatsPeriod.Preset(StatsTimeframe.ALL_TIME), nowMs, zone).totalPlays)
        assertEquals(1, ListeningStatsCalculator.computePeriodSummary(events, StatsPeriod.Year(2025), nowMs, zone).totalPlays)
    }

    @Test
    fun legacyAllTimeFallbackAddsOnlyPreTelemetryDeltaWithoutDoubleCounting() {
        val nowMs = epochMs(2026, 12, 13, 20, 0)
        val events = listOf(
            event("e1", trackId = "trk_1", startedAt = epochMs(2026, 12, 13, 18, 0), durationMs = 100_000L),
            event("e2", trackId = "trk_1", startedAt = epochMs(2026, 12, 13, 19, 0), durationMs = 100_000L)
        )
        val legacy = listOf(
            TrackSignalRow(
                track = TrackEntity(
                    id = "trk_1",
                    title = "Track trk_1",
                    artist = "Artist",
                    artistId = "UC_1",
                    album = "Album trk_1",
                    albumId = "MPREb_trk_1"
                ),
                playCount = 5,
                lastPlayedAt = nowMs,
                totalListenTimeMs = 500_000L
            ),
            TrackSignalRow(
                track = TrackEntity(
                    id = "trk_legacy_only",
                    title = "Legacy Only",
                    artist = "Legacy Artist",
                    artistId = "UC_legacy"
                ),
                playCount = 3,
                lastPlayedAt = nowMs - 86_400_000L,
                totalListenTimeMs = 300_000L
            )
        )

        val allTime = ListeningStatsCalculator.computePeriodSummary(
            events = events,
            period = StatsPeriod.Preset(StatsTimeframe.ALL_TIME),
            nowMs = nowMs,
            zoneId = zone,
            legacyTrackSignals = legacy
        )

        assertTrue(allTime.includesLegacyFallback)
        assertEquals(2, allTime.eventBackedPlays)
        assertEquals(8, allTime.totalPlays) // 5 for trk_1 + 3 for trk_legacy_only (NOT 7 + 3)
        assertEquals(800_000L, allTime.totalListenTimeMs)
        val trk1Stat = allTime.topTracks.firstOrNull { it.track.id == "trk_1" }
        assertNotNull(trk1Stat)
        assertEquals(5, trk1Stat!!.playCount)
        assertEquals(500_000L, trk1Stat.totalListenTimeMs)
    }
}

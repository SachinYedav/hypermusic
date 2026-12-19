package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.ResolvedPlaybackEvent
import com.hypermusic.core.data.local.dao.TrackSignalRow
import com.hypermusic.core.data.mapper.toDomain
import com.hypermusic.core.data.mapper.toDomainTrack
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.DailyListenStat
import com.hypermusic.core.model.HourlyListenStat
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.RankedAlbumStat
import com.hypermusic.core.model.RankedArtistStat
import com.hypermusic.core.model.RankedTrackStat
import com.hypermusic.core.model.RecapBucketStat
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.RecapStoryInsights
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.normalizedArtistCredits
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Computes listening statistics and recap insights from local playback events. */
object ListeningStatsCalculator {
    private const val SESSION_GAP_MS = 5L * 60L * 1000L

    private val nonMusicTrackTypes = setOf(
        "podcast", "podcast_show", "podcast_episode", "episode",
        "playlist", "album", "artist", "user_profile", "genre"
    )

    fun isSupportedMusicTrack(trackType: String?): Boolean = trackType !in nonMusicTrackTypes

    fun timeframeBounds(
        timeframe: StatsTimeframe,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        weekStart: DayOfWeek = DayOfWeek.MONDAY
    ): Pair<Long, Long> {
        if (timeframe == StatsTimeframe.ALL_TIME) {
            return Long.MIN_VALUE to Long.MAX_VALUE
        }
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val startDate = when (timeframe) {
            StatsTimeframe.THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(weekStart))
            StatsTimeframe.THIS_MONTH -> today.withDayOfMonth(1)
            StatsTimeframe.THIS_YEAR -> today.withDayOfYear(1)
            StatsTimeframe.LAST_7_DAYS -> today.minusDays(6)
            StatsTimeframe.LAST_30_DAYS -> today.minusDays(29)
            StatsTimeframe.ALL_TIME -> today
        }
        val startMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        return startMs to (nowMs + 1L)
    }

    private fun yearBounds(
        year: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val startMs = LocalDate.of(year, 1, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = LocalDate.of(year + 1, 1, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return startMs to endMs
    }

    private fun monthBounds(
        year: Int,
        month: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val ym = YearMonth.of(year, month.coerceIn(1, 12))
        val startMs = ym.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = ym.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return startMs to endMs
    }

    fun computeRecapSummary(
        events: List<ResolvedPlaybackEvent>,
        event: RecapEventSpec,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        allowExplicit: Boolean = true,
        topLimit: Int = 10
    ): ListeningStatsSummary = computePeriodSummary(
        events = events,
        period = StatsPeriod.CustomRange(event.startDate, event.endDate),
        nowMs = nowMs,
        zoneId = zoneId,
        allowExplicit = allowExplicit,
        legacyTrackSignals = emptyList(),
        topLimit = topLimit
    )

    fun periodBounds(
        period: StatsPeriod,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        weekStart: DayOfWeek = DayOfWeek.MONDAY
    ): Pair<Long, Long> = when (period) {
        is StatsPeriod.Preset -> timeframeBounds(period.timeframe, nowMs, zoneId, weekStart)
        is StatsPeriod.Year -> yearBounds(period.year, zoneId)
        is StatsPeriod.Month -> monthBounds(period.year, period.month, zoneId)
        is StatsPeriod.CustomRange -> {
            val first = minOf(period.startDate, period.endDate)
            val last = maxOf(period.startDate, period.endDate)
            val fromMs = first.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val toMs = last.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            fromMs to toMs
        }
    }

    fun computePeriodSummary(
        events: List<ResolvedPlaybackEvent>,
        period: StatsPeriod,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        allowExplicit: Boolean = true,
        legacyTrackSignals: List<TrackSignalRow> = emptyList(),
        topLimit: Int = 20
    ): ListeningStatsSummary {
        val (fromMs, toMs) = periodBounds(period, nowMs, zoneId)
        val mappedTimeframe = when (period) {
            is StatsPeriod.Preset -> period.timeframe
            is StatsPeriod.Year -> StatsTimeframe.THIS_YEAR
            is StatsPeriod.Month -> StatsTimeframe.THIS_MONTH
            is StatsPeriod.CustomRange -> StatsTimeframe.ALL_TIME
        }
        val includeLegacy = period == StatsPeriod.Preset(StatsTimeframe.ALL_TIME)
        return computeSummary(
            events = events,
            timeframe = mappedTimeframe,
            period = period,
            fromMs = fromMs,
            toMs = toMs,
            nowMs = nowMs,
            zoneId = zoneId,
            allowExplicit = allowExplicit,
            legacyTrackSignals = if (includeLegacy) legacyTrackSignals else emptyList(),
            topLimit = topLimit
        )
    }

    private fun computeSummary(
        events: List<ResolvedPlaybackEvent>,
        timeframe: StatsTimeframe,
        period: StatsPeriod = StatsPeriod.Preset(timeframe),
        fromMs: Long,
        toMs: Long,
        nowMs: Long,
        zoneId: ZoneId,
        allowExplicit: Boolean,
        legacyTrackSignals: List<TrackSignalRow>,
        topLimit: Int
    ): ListeningStatsSummary {
        val eligibleEvents = events.asSequence()
            .filter { event ->
                event.trackId.isNotBlank() &&
                    event.listenedMs > 0L &&
                    event.trackType !in nonMusicTrackTypes &&
                    (allowExplicit || !event.isExplicit) &&
                    event.startedAt in fromMs until toMs
            }
            .toList()

        val trackBuckets = LinkedHashMap<String, MutableTrackBucket>()
        val artistBuckets = LinkedHashMap<String, MutableArtistBucket>()
        val albumBuckets = LinkedHashMap<String, MutableAlbumBucket>()
        val hourCounts = IntArray(24)
        val hourListenMs = LongArray(24)
        val dailyMap = LinkedHashMap<LocalDate, DailyListenStat>()

        var totalPlays = 0
        var totalListenTimeMs = 0L

        for (event in eligibleEvents) {
            totalPlays += 1
            totalListenTimeMs += event.listenedMs

            val domainTrack = event.toDomainTrack()
            recordTrackAttribution(
                trackBuckets = trackBuckets,
                track = domainTrack,
                plays = 1,
                listenMs = event.listenedMs,
                lastAt = event.endedAt
            )
            recordArtistAttribution(
                artistBuckets = artistBuckets,
                artists = domainTrack.artists.orEmpty(),
                fallbackArtistName = event.artist,
                artworkUrl = event.artworkUrl,
                plays = 1,
                listenMs = event.listenedMs
            )
            recordAlbumAttribution(
                albumBuckets = albumBuckets,
                albumId = event.albumId,
                albumTitle = event.album,
                artistName = event.artist,
                artworkUrl = event.artworkUrl,
                plays = 1,
                listenMs = event.listenedMs
            )

            val zonedStart = Instant.ofEpochMilli(event.startedAt).atZone(zoneId)
            val hour = zonedStart.hour.coerceIn(0, 23)
            hourCounts[hour] += 1
            hourListenMs[hour] += event.listenedMs

            val date = zonedStart.toLocalDate()
            val prevDay = dailyMap[date]
            dailyMap[date] = DailyListenStat(
                date = date,
                playCount = (prevDay?.playCount ?: 0) + 1,
                listenTimeMs = (prevDay?.listenTimeMs ?: 0L) + event.listenedMs
            )
        }

        val eventBackedPlays = eligibleEvents.size
        var includesLegacyFallback = false

        if (timeframe == StatsTimeframe.ALL_TIME && legacyTrackSignals.isNotEmpty()) {
            for (signal in legacyTrackSignals) {
                val track = signal.track.toDomain()
                if (track.id.isBlank() || track.trackType in nonMusicTrackTypes) continue
                if (!allowExplicit && track.isExplicitContent) continue

                val existingBucket = trackBuckets[track.id]
                val recordedPlays = existingBucket?.playCount ?: 0
                val recordedMs = existingBucket?.listenTimeMs ?: 0L
                val extraPlays = (signal.playCount - recordedPlays).coerceAtLeast(0)
                val extraMs = (signal.totalListenTimeMs - recordedMs).coerceAtLeast(0L)
                if (extraPlays == 0 && extraMs == 0L) continue

                includesLegacyFallback = true
                totalPlays += extraPlays
                totalListenTimeMs += extraMs

                recordTrackAttribution(
                    trackBuckets = trackBuckets,
                    track = track.copy(lastPlayedAt = signal.lastPlayedAt),
                    plays = extraPlays,
                    listenMs = extraMs,
                    lastAt = signal.lastPlayedAt
                )
                recordArtistAttribution(
                    artistBuckets = artistBuckets,
                    artists = track.artists.orEmpty(),
                    fallbackArtistName = track.artist,
                    artworkUrl = track.artwork,
                    plays = extraPlays,
                    listenMs = extraMs
                )
                recordAlbumAttribution(
                    albumBuckets = albumBuckets,
                    albumId = track.albumId,
                    albumTitle = track.album,
                    artistName = track.artist,
                    artworkUrl = track.artwork,
                    plays = extraPlays,
                    listenMs = extraMs
                )
            }
        }

        val topTracks = trackBuckets.values
            .sortedWith(
                compareByDescending<MutableTrackBucket> { it.playCount }
                    .thenByDescending { it.listenTimeMs }
                    .thenByDescending { it.lastPlayedAt }
                    .thenBy { it.track.id }
            )
            .take(topLimit)
            .map { RankedTrackStat(it.track, it.playCount, it.listenTimeMs) }

        val topArtists = artistBuckets.values
            .sortedWith(
                compareByDescending<MutableArtistBucket> { it.playCount }
                    .thenByDescending { it.listenTimeMs }
                    .thenBy { it.name.lowercase() }
            )
            .take(topLimit)
            .map {
                RankedArtistStat(
                    key = it.key,
                    artistId = it.artistId,
                    name = it.name,
                    artworkUrl = it.artworkUrl,
                    playCount = it.playCount,
                    totalListenTimeMs = it.listenTimeMs,
                    isUserProfile = it.isUserProfile
                )
            }

        val topAlbums = albumBuckets.values
            .sortedWith(
                compareByDescending<MutableAlbumBucket> { it.playCount }
                    .thenByDescending { it.listenTimeMs }
                    .thenBy { it.title.lowercase() }
            )
            .take(topLimit)
            .map {
                RankedAlbumStat(
                    key = it.key,
                    albumId = it.albumId,
                    title = it.title,
                    artistName = it.artistName,
                    artworkUrl = it.artworkUrl,
                    playCount = it.playCount,
                    totalListenTimeMs = it.listenTimeMs
                )
            }

        val hourlyDistribution = (0..23).map { hour ->
            HourlyListenStat(hour = hour, playCount = hourCounts[hour], listenTimeMs = hourListenMs[hour])
        }
        val peakHour = hourlyDistribution
            .filter { it.playCount > 0 || it.listenTimeMs > 0L }
            .maxWithOrNull(
                compareBy<HourlyListenStat> { it.listenTimeMs }
                    .thenBy { it.playCount }
                    .thenByDescending { -it.hour }
            )

        val biggestDay = dailyMap.values.maxWithOrNull(
            compareBy<DailyListenStat> { it.listenTimeMs }
                .thenBy { it.playCount }
                .thenByDescending { it.date }
        )

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val (longestStreak, currentStreak) = computeStreaks(dailyMap.keys, today)
        val longestSessionMs = computeLongestSessionMs(eligibleEvents)

        return ListeningStatsSummary(
            timeframe = timeframe,
            period = period,
            totalPlays = totalPlays,
            totalListenTimeMs = totalListenTimeMs,
            uniqueTracksCount = trackBuckets.size,
            uniqueArtistsCount = artistBuckets.size,
            uniqueAlbumsCount = albumBuckets.size,
            topTracks = topTracks,
            topArtists = topArtists,
            topAlbums = topAlbums,
            hourlyDistribution = hourlyDistribution,
            peakHour = peakHour,
            dailyActivity = dailyMap,
            biggestDay = biggestDay,
            longestStreakDays = longestStreak,
            currentStreakDays = currentStreak,
            longestSessionMs = longestSessionMs,
            eventBackedPlays = eventBackedPlays,
            includesLegacyFallback = includesLegacyFallback
        )
    }

    fun computeRecapInsights(
        events: List<ResolvedPlaybackEvent>,
        event: RecapEventSpec,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        allowExplicit: Boolean = true,
        topLimit: Int = 10
    ): RecapStoryInsights {
        val summary = computeRecapSummary(
            events = events,
            event = event,
            nowMs = nowMs,
            zoneId = zoneId,
            allowExplicit = allowExplicit,
            topLimit = topLimit
        )
        if (summary.totalPlays <= 0) {
            return RecapStoryInsights(event = event, summary = summary)
        }

        val (fromMs, toMs) = periodBounds(StatsPeriod.CustomRange(event.startDate, event.endDate), nowMs, zoneId)
        val eligibleEvents = events.filter { playback ->
            playback.trackId.isNotBlank() &&
                playback.listenedMs > 0L &&
                playback.trackType !in nonMusicTrackTypes &&
                (allowExplicit || !playback.isExplicit) &&
                playback.startedAt in fromMs until toMs
        }

        val breakdown = buildRecapBreakdown(eligibleEvents, zoneId)
        val peakBucket = breakdown
            .filter { it.playCount > 0 || it.listenTimeMs > 0L }
            .maxWithOrNull(compareBy<RecapBucketStat> { it.listenTimeMs }.thenBy { it.playCount })
        val peakBucketPercent = if (peakBucket != null && summary.totalListenTimeMs > 0L) {
            ((peakBucket.listenTimeMs * 100f) / summary.totalListenTimeMs.toFloat()).toInt().coerceIn(1, 100)
        } else 0

        val leadArtist = summary.topArtists.firstOrNull()
        val leadArtistMatchedEvents = if (leadArtist != null) {
            eligibleEvents.filter { playback -> eventMatchesArtist(playback, leadArtist) }
        } else {
            emptyList()
        }
        val topArtistAudioTrack = pickMostPlayedTrack(leadArtistMatchedEvents)
            ?: summary.topTracks.firstOrNull { trackStat ->
                leadArtist != null && trackStat.track.artist.contains(leadArtist.name, ignoreCase = true)
            }?.track

        val leadAlbum = summary.topAlbums.firstOrNull()
        val leadAlbumMatchedEvents = if (leadAlbum != null) {
            eligibleEvents.filter { playback -> eventMatchesAlbum(playback, leadAlbum) }
        } else {
            emptyList()
        }
        val topAlbumAudioTrack = pickMostPlayedTrack(leadAlbumMatchedEvents)
            ?: summary.topTracks.firstOrNull { trackStat ->
                leadAlbum != null && (trackStat.track.albumId == leadAlbum.albumId || trackStat.track.album.equals(leadAlbum.title, ignoreCase = true))
            }?.track

        return RecapStoryInsights(
            event = event,
            summary = summary,
            breakdown = breakdown,
            peakBucket = peakBucket,
            peakBucketPercent = peakBucketPercent,
            topArtistAudioTrack = topArtistAudioTrack,
            topAlbumAudioTrack = topAlbumAudioTrack
        )
    }

    private fun buildRecapBreakdown(
        eligibleEvents: List<ResolvedPlaybackEvent>,
        zoneId: ZoneId
    ): List<RecapBucketStat> {
        val plays = IntArray(12)
        val listenMs = LongArray(12)
        eligibleEvents.forEach { playback ->
            val idx = (Instant.ofEpochMilli(playback.startedAt).atZone(zoneId).monthValue - 1).coerceIn(0, 11)
            plays[idx] += 1
            listenMs[idx] += playback.listenedMs
        }
        return (0..11).map { idx ->
            val month = Month.of(idx + 1)
            RecapBucketStat(
                label = month.getDisplayName(TextStyle.NARROW, Locale.ENGLISH).uppercase(),
                fullLabel = month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).uppercase(),
                playCount = plays[idx],
                listenTimeMs = listenMs[idx]
            )
        }
    }

    private fun eventMatchesArtist(event: ResolvedPlaybackEvent, artist: RankedArtistStat): Boolean {
        val targetId = artist.artistId?.takeIf { it.isNotBlank() }
        val credits = event.toDomainTrack().artists.orEmpty()
        if (targetId != null && credits.any { it.id == targetId }) return true
        return credits.any { it.name.equals(artist.name, ignoreCase = true) } ||
            event.artist.equals(artist.name, ignoreCase = true)
    }

    private fun eventMatchesAlbum(event: ResolvedPlaybackEvent, album: RankedAlbumStat): Boolean {
        val targetId = album.albumId?.takeIf { it.isNotBlank() }
        if (targetId != null && event.albumId == targetId) return true
        return event.album?.trim().equals(album.title, ignoreCase = true) &&
            event.artist.trim().equals(album.artistName, ignoreCase = true)
    }

    private fun pickMostPlayedTrack(events: List<ResolvedPlaybackEvent>): Track? {
        if (events.isEmpty()) return null
        val counts = LinkedHashMap<String, MutableTrackBucket>()
        for (event in events) {
            recordTrackAttribution(counts, event.toDomainTrack(), 1, event.listenedMs, event.endedAt)
        }
        return counts.values
            .maxWithOrNull(compareBy<MutableTrackBucket> { it.playCount }.thenBy { it.listenTimeMs })
            ?.track
    }

    private data class MutableTrackBucket(
        var track: Track,
        var playCount: Int = 0,
        var listenTimeMs: Long = 0L,
        var lastPlayedAt: Long = 0L
    )

    private data class MutableArtistBucket(
        val key: String,
        var artistId: String?,
        var name: String,
        var artworkUrl: String?,
        var playCount: Int = 0,
        var listenTimeMs: Long = 0L,
        var bestArtworkListenMs: Long = -1L,
        var isUserProfile: Boolean = false
    )

    private data class MutableAlbumBucket(
        val key: String,
        var albumId: String?,
        var title: String,
        var artistName: String,
        var artworkUrl: String?,
        var playCount: Int = 0,
        var listenTimeMs: Long = 0L
    )

    private fun recordTrackAttribution(
        trackBuckets: MutableMap<String, MutableTrackBucket>,
        track: Track,
        plays: Int,
        listenMs: Long,
        lastAt: Long
    ) {
        val bucket = trackBuckets.getOrPut(track.id) { MutableTrackBucket(track = track) }
        bucket.playCount += plays
        bucket.listenTimeMs += listenMs
        if (lastAt >= bucket.lastPlayedAt) {
            bucket.lastPlayedAt = lastAt
            bucket.track = mergeRichTrack(bucket.track, track)
        } else {
            bucket.track = mergeRichTrack(track, bucket.track)
        }
    }

    private fun mergeRichTrack(older: Track, newer: Track): Track = newer.copy(
        title = newer.title.ifBlank { older.title },
        artist = newer.artist.ifBlank { older.artist },
        artwork = newer.artwork?.takeIf { it.isNotBlank() } ?: older.artwork,
        artists = newer.artists?.takeIf { it.isNotEmpty() } ?: older.artists,
        album = newer.album?.takeIf { it.isNotBlank() } ?: older.album,
        albumId = newer.albumId?.takeIf { it.isNotBlank() } ?: older.albumId
    )

    private fun recordArtistAttribution(
        artistBuckets: MutableMap<String, MutableArtistBucket>,
        artists: List<ArtistInfo>,
        fallbackArtistName: String,
        artworkUrl: String?,
        plays: Int,
        listenMs: Long
    ) {
        val normalized = artists.normalizedArtistCredits()
        val entries: List<Triple<String, String?, Pair<String, Boolean>>> = if (normalized.isNotEmpty()) {
            val nonProfiles = normalized.filterNot { it.isUserProfile }
            val chosen = nonProfiles.ifEmpty { normalized }
            chosen.map { credit ->
                val id = credit.id.takeIf { it.isNotBlank() }
                val key = id ?: "name:${credit.name.lowercase()}"
                Triple(key, id, credit.name to credit.isUserProfile)
            }
        } else {
            val cleanName = fallbackArtistName.trim()
            if (cleanName.isEmpty() || cleanName.equals("Unknown Artist", ignoreCase = true)) {
                emptyList()
            } else {
                listOf(Triple("name:${cleanName.lowercase()}", null, cleanName to false))
            }
        }

        val seenKeys = mutableSetOf<String>()
        for ((key, id, nameAndRole) in entries) {
            if (!seenKeys.add(key)) continue
            val (name, isProfile) = nameAndRole
            if (name.isBlank()) continue
            val bucket = artistBuckets.getOrPut(key) {
                MutableArtistBucket(
                    key = key,
                    artistId = id,
                    name = name,
                    artworkUrl = artworkUrl?.takeIf { it.isNotBlank() },
                    isUserProfile = isProfile
                )
            }
            if (bucket.artistId == null && id != null) bucket.artistId = id
            bucket.playCount += plays
            bucket.listenTimeMs += listenMs
            if (!artworkUrl.isNullOrBlank() && (bucket.artworkUrl.isNullOrBlank() || listenMs > bucket.bestArtworkListenMs)) {
                bucket.artworkUrl = artworkUrl
                bucket.bestArtworkListenMs = listenMs
            }
        }
    }

    private fun recordAlbumAttribution(
        albumBuckets: MutableMap<String, MutableAlbumBucket>,
        albumId: String?,
        albumTitle: String?,
        artistName: String,
        artworkUrl: String?,
        plays: Int,
        listenMs: Long
    ) {
        val cleanTitle = albumTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val cleanId = albumId?.trim()?.takeIf { it.isNotEmpty() }
        val key = cleanId ?: "title:${cleanTitle.lowercase()}|${artistName.trim().lowercase()}"
        val bucket = albumBuckets.getOrPut(key) {
            MutableAlbumBucket(
                key = key,
                albumId = cleanId,
                title = cleanTitle,
                artistName = artistName.trim(),
                artworkUrl = artworkUrl?.takeIf { it.isNotBlank() }
            )
        }
        if (bucket.albumId == null && cleanId != null) bucket.albumId = cleanId
        if (bucket.artworkUrl.isNullOrBlank() && !artworkUrl.isNullOrBlank()) bucket.artworkUrl = artworkUrl
        bucket.playCount += plays
        bucket.listenTimeMs += listenMs
    }

    private fun computeStreaks(activeDates: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
        if (activeDates.isEmpty()) return 0 to 0
        val sorted = activeDates.sorted()
        var longest = 1
        var run = 1
        for (i in 1 until sorted.size) {
            if (sorted[i - 1].plusDays(1) == sorted[i]) {
                run += 1
                if (run > longest) longest = run
            } else {
                run = 1
            }
        }

        var current = 0
        var cursor = when {
            today in activeDates -> today
            today.minusDays(1) in activeDates -> today.minusDays(1)
            else -> null
        }
        while (cursor != null && cursor in activeDates) {
            current += 1
            cursor = cursor.minusDays(1)
        }
        return longest to current
    }

    private fun computeLongestSessionMs(events: List<ResolvedPlaybackEvent>): Long {
        if (events.isEmpty()) return 0L
        val sorted = events.sortedWith(compareBy<ResolvedPlaybackEvent> { it.startedAt }.thenBy { it.endedAt })
        var longest = 0L
        var sessionMs = 0L
        var sessionEnd = Long.MIN_VALUE

        for (event in sorted) {
            val dur = event.listenedMs.coerceAtLeast(0L)
            if (dur == 0L) continue
            if (sessionEnd == Long.MIN_VALUE || event.startedAt - sessionEnd <= SESSION_GAP_MS) {
                sessionMs += dur
                sessionEnd = maxOf(sessionEnd, event.endedAt)
            } else {
                if (sessionMs > longest) longest = sessionMs
                sessionMs = dur
                sessionEnd = event.endedAt
            }
        }
        return maxOf(longest, sessionMs)
    }
}

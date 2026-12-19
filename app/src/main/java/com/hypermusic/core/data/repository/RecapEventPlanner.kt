package com.hypermusic.core.data.repository

import androidx.compose.runtime.Immutable
import com.hypermusic.core.data.local.dao.PlaybackRecapRow
import com.hypermusic.core.data.local.dao.RecapWindowTotals
import com.hypermusic.core.data.local.dao.ResolvedPlaybackEvent
import com.hypermusic.core.model.HomeRecapBanner
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.StatsPeriod
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Immutable
data class StatsRecapMetadata(
    val availablePastYears: List<Int> = emptyList(),
    val availableActiveMonths: List<YearMonth> = emptyList(),
    val availableRecapYears: List<Int> = emptyList(),
    val completedRecapKeys: Set<String> = emptySet()
)

/** Resolves single-year recap windows and stats calendar metadata. */
object RecapEventPlanner {

    const val MIN_YEARLY_PLAYS = 10
    const val MIN_YEARLY_LISTEN_MS = 15L * 60_000L

    fun yearEventSpec(year: Int): RecapEventSpec {
        val start = LocalDate.of(year, 1, 1)
        val end = LocalDate.of(year, 12, 31)
        return RecapEventSpec(
            key = "year_$year",
            year = year,
            startDate = start,
            endDate = end,
            title = "$year in Sound",
            shortBadge = "$year",
            periodLabel = "$year"
        )
    }

    fun activeYearBannerEvent(
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecapEventSpec? {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return when {
            today.monthValue == 12 -> yearEventSpec(today.year)
            today.monthValue == 1 && today.dayOfMonth <= 15 -> yearEventSpec(today.year - 1)
            else -> null
        }
    }

    fun meetsTriggerThreshold(
        totalPlays: Int,
        totalListenTimeMs: Long
    ): Boolean = totalPlays >= MIN_YEARLY_PLAYS && totalListenTimeMs >= MIN_YEARLY_LISTEN_MS

    private fun isSupportedMusicRow(row: PlaybackRecapRow): Boolean =
        row.trackId.isNotBlank() &&
            row.listenedMs > 0L &&
            ListeningStatsCalculator.isSupportedMusicTrack(row.trackType)

    suspend fun selectQualifyingYearEvent(
        event: RecapEventSpec,
        zoneId: ZoneId,
        windowTotals: suspend (fromMs: Long, toMs: Long) -> RecapWindowTotals,
        topArtworks: suspend (fromMs: Long, toMs: Long) -> List<String> = { _, _ -> emptyList() }
    ): HomeRecapBanner? {
        val (fromMs, toMs) = ListeningStatsCalculator.periodBounds(
            period = StatsPeriod.CustomRange(event.startDate, event.endDate),
            nowMs = 0L,
            zoneId = zoneId
        )
        val totals = windowTotals(fromMs, toMs)
        if (!meetsTriggerThreshold(totals.playCount, totals.totalListenMs)) return null
        val artworks = topArtworks(fromMs, toMs)
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .take(4)
            .toList()
        return HomeRecapBanner(event = event, topArtworks = artworks)
    }

    fun selectActiveHomeBanner(
        events: List<ResolvedPlaybackEvent>,
        nowMs: Long,
        zoneId: ZoneId,
        allowExplicit: Boolean,
        completedKeys: Set<String>
    ): HomeRecapBanner? {
        if (events.isEmpty()) return null
        val candidate = activeYearBannerEvent(nowMs, zoneId)
            ?.takeIf { it.key !in completedKeys }
            ?: return null
        val (fromMs, toMs) = ListeningStatsCalculator.periodBounds(
            period = StatsPeriod.CustomRange(candidate.startDate, candidate.endDate),
            nowMs = nowMs,
            zoneId = zoneId
        )
        var plays = 0
        var listenMs = 0L
        val listenByArtwork = LinkedHashMap<String, Long>()
        for (event in events) {
            if (event.startedAt !in fromMs until toMs) continue
            if (event.trackId.isBlank() || event.listenedMs <= 0L) continue
            if (!ListeningStatsCalculator.isSupportedMusicTrack(event.trackType)) continue
            if (!allowExplicit && event.isExplicit) continue
            plays += 1
            listenMs += event.listenedMs
            val artwork = event.artworkUrl?.trim()?.takeIf(String::isNotEmpty) ?: continue
            listenByArtwork[artwork] = (listenByArtwork[artwork] ?: 0L) + event.listenedMs
        }
        if (!meetsTriggerThreshold(plays, listenMs)) return null
        val artworks = listenByArtwork.entries
            .sortedByDescending { it.value }
            .take(4)
            .map { it.key }
        return HomeRecapBanner(event = candidate, topArtworks = artworks)
    }

    /** Computes past years, active months, and recap-eligible years in one pass over [rows]. */
    fun computeRecapMetadataFromRows(
        rows: List<PlaybackRecapRow>,
        nowMs: Long,
        zoneId: ZoneId,
        allowExplicit: Boolean,
        completedKeys: Set<String>
    ): StatsRecapMetadata {
        if (rows.isEmpty()) return StatsRecapMetadata(completedRecapKeys = completedKeys)

        val currentYear = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().year
        val pastYears = HashSet<Int>()
        val activeMonths = HashSet<YearMonth>()
        val recapYears = HashSet<Int>()

        for (row in rows) {
            if (!isSupportedMusicRow(row)) continue
            val date = Instant.ofEpochMilli(row.startedAt).atZone(zoneId).toLocalDate()
            activeMonths.add(YearMonth.of(date.year, date.monthValue))
            if (date.year < currentYear) {
                pastYears.add(date.year)
            }
            if (!allowExplicit && row.isExplicit) continue
            recapYears.add(date.year)
        }

        return StatsRecapMetadata(
            availablePastYears = pastYears.sortedDescending(),
            availableActiveMonths = activeMonths.sortedDescending(),
            availableRecapYears = recapYears.sortedDescending(),
            completedRecapKeys = completedKeys
        )
    }

    fun buildRecapRoute(event: RecapEventSpec): String =
        "recap?year=${event.year}&key=${event.key}"
}

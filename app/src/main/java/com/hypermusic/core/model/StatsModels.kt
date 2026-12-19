package com.hypermusic.core.model

import androidx.compose.runtime.Immutable
import java.time.LocalDate

enum class StatsTimeframe(val label: String) {
    ALL_TIME("All time"),
    THIS_YEAR("This year"),
    THIS_MONTH("This month"),
    THIS_WEEK("This week"),
    LAST_7_DAYS("Last 7 days"),
    LAST_30_DAYS("Last 30 days")
}

enum class StatsSectionType(val routeId: String, val defaultTitle: String) {
    TOP_TRACKS("top_tracks", "Top songs"),
    TOP_ARTISTS("top_artists", "Top artists"),
    TOP_ALBUMS("top_albums", "Top albums");

    companion object {
        fun fromRouteId(routeId: String): StatsSectionType? =
            entries.firstOrNull { it.routeId == routeId }
    }
}

enum class StatsSortOrder(val label: String) {
    PLAYS("By plays"),
    LISTEN_TIME("By time")
}

@Immutable
data class RecapEventSpec(
    val key: String,
    val year: Int,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val title: String,
    val shortBadge: String,
    val periodLabel: String
)

@Immutable
data class RankedTrackStat(
    val track: Track,
    val playCount: Int,
    val totalListenTimeMs: Long
)

@Immutable
data class RankedArtistStat(
    val key: String,
    val artistId: String?,
    val name: String,
    val artworkUrl: String?,
    val playCount: Int,
    val totalListenTimeMs: Long,
    val isUserProfile: Boolean = false
)

@Immutable
data class RankedAlbumStat(
    val key: String,
    val albumId: String?,
    val title: String,
    val artistName: String,
    val artworkUrl: String?,
    val playCount: Int,
    val totalListenTimeMs: Long
)

@Immutable
data class HourlyListenStat(
    val hour: Int,
    val playCount: Int,
    val listenTimeMs: Long
)

@Immutable
data class DailyListenStat(
    val date: LocalDate,
    val playCount: Int,
    val listenTimeMs: Long
)

@Immutable
sealed interface StatsPeriod {
    data class Preset(val timeframe: StatsTimeframe) : StatsPeriod
    data class Year(val year: Int) : StatsPeriod
    data class Month(val year: Int, val month: Int) : StatsPeriod
    data class CustomRange(val startDate: LocalDate, val endDate: LocalDate) : StatsPeriod
}

@Immutable
data class ListeningStatsSummary(
    val timeframe: StatsTimeframe,
    val period: StatsPeriod = StatsPeriod.Preset(timeframe),
    val totalPlays: Int = 0,
    val totalListenTimeMs: Long = 0L,
    val uniqueTracksCount: Int = 0,
    val uniqueArtistsCount: Int = 0,
    val uniqueAlbumsCount: Int = 0,
    val topTracks: List<RankedTrackStat> = emptyList(),
    val topArtists: List<RankedArtistStat> = emptyList(),
    val topAlbums: List<RankedAlbumStat> = emptyList(),
    val hourlyDistribution: List<HourlyListenStat> = emptyList(),
    val peakHour: HourlyListenStat? = null,
    val dailyActivity: Map<LocalDate, DailyListenStat> = emptyMap(),
    val biggestDay: DailyListenStat? = null,
    val longestStreakDays: Int = 0,
    val currentStreakDays: Int = 0,
    val longestSessionMs: Long = 0L,
    val eventBackedPlays: Int = 0,
    val includesLegacyFallback: Boolean = false
)

@Immutable
data class RecapBucketStat(
    val label: String,
    val fullLabel: String,
    val playCount: Int,
    val listenTimeMs: Long
)

@Immutable
data class RecapStoryInsights(
    val event: RecapEventSpec,
    val summary: ListeningStatsSummary,
    val breakdown: List<RecapBucketStat> = emptyList(),
    val peakBucket: RecapBucketStat? = null,
    val peakBucketPercent: Int = 0,
    val topArtistAudioTrack: Track? = null,
    val topAlbumAudioTrack: Track? = null
)

@Immutable
data class HomeRecapBanner(
    val event: RecapEventSpec,
    val topArtworks: List<String> = emptyList()
)

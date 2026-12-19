package com.hypermusic.feature.stats.recap

import androidx.compose.runtime.Immutable
import com.hypermusic.core.model.DailyListenStat
import com.hypermusic.core.model.HourlyListenStat
import com.hypermusic.core.model.ListeningStatsSummary
import com.hypermusic.core.model.RankedAlbumStat
import com.hypermusic.core.model.RankedArtistStat
import com.hypermusic.core.model.RankedTrackStat
import com.hypermusic.core.model.RecapBucketStat
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.RecapStoryInsights
import com.hypermusic.core.model.Track

@Immutable
data class ListeningPersona(
    val badge: String,
    val headline: String,
    val description: String
)

@Immutable
sealed interface RecapSlide {
    val key: String
    val event: RecapEventSpec
    val soundtrackTrack: Track?

    @Immutable
    data class Intro(
        override val event: RecapEventSpec,
        val totalListenTimeMs: Long,
        val totalPlays: Int,
        val uniqueTracksCount: Int,
        val activeDaysCount: Int,
        val heroArtworkUrl: String?,
        override val soundtrackTrack: Track?
    ) : RecapSlide {
        override val key: String = "intro_${event.key}"
    }

    @Immutable
    data class PeakEra(
        override val event: RecapEventSpec,
        val breakdown: List<RecapBucketStat>,
        val peakBucket: RecapBucketStat?,
        val peakBucketPercent: Int,
        val peakHour: HourlyListenStat?,
        override val soundtrackTrack: Track?
    ) : RecapSlide {
        override val key: String = "peak_era_${event.key}"
    }

    @Immutable
    data class TopObsession(
        override val event: RecapEventSpec,
        val leadTrack: RankedTrackStat,
        override val soundtrackTrack: Track?
    ) : RecapSlide {
        override val key: String = "top_obsession_${event.key}"
    }

    @Immutable
    data class TopRotation(
        override val event: RecapEventSpec,
        val tracks: List<RankedTrackStat>,
        override val soundtrackTrack: Track?
    ) : RecapSlide {
        override val key: String = "top_rotation_${event.key}"
    }

    @Immutable
    data class ArtistOrbit(
        override val event: RecapEventSpec,
        val leadArtist: RankedArtistStat,
        val orbitArtists: List<RankedArtistStat>,
        override val soundtrackTrack: Track?
    ) : RecapSlide {
        override val key: String = "artist_orbit_${event.key}"
    }

    @Immutable
    data class Milestones(
        override val event: RecapEventSpec,
        val leadAlbum: RankedAlbumStat?,
        val longestSessionMs: Long,
        val longestStreakDays: Int,
        val biggestDay: DailyListenStat?,
        val uniqueTracksCount: Int,
        val uniqueArtistsCount: Int,
        val activeDaysCount: Int,
        override val soundtrackTrack: Track?
    ) : RecapSlide {
        override val key: String = "milestones_${event.key}"
    }

    @Immutable
    data class Summary(
        override val event: RecapEventSpec,
        val summary: ListeningStatsSummary,
        val persona: ListeningPersona,
        override val soundtrackTrack: Track?
    ) : RecapSlide {
        override val key: String = "summary_${event.key}"
    }
}

internal object RecapSlideBuilder {

    fun buildSlides(insights: RecapStoryInsights): List<RecapSlide> {
        val summary = insights.summary
        val event = insights.event
        if (summary.totalPlays <= 0) return emptyList()

        val persona = resolvePersona(summary)
        val primaryTrack = summary.topTracks.firstOrNull()?.track
        val secondTrack = summary.topTracks.getOrNull(1)?.track ?: primaryTrack
        val thirdTrack = summary.topTracks.getOrNull(2)?.track ?: secondTrack
        val heroArt = primaryTrack?.artwork
            ?: summary.topArtists.firstOrNull()?.artworkUrl
            ?: summary.topAlbums.firstOrNull()?.artworkUrl

        return buildList {
            add(
                RecapSlide.Intro(
                    event = event,
                    totalListenTimeMs = summary.totalListenTimeMs,
                    totalPlays = summary.totalPlays,
                    uniqueTracksCount = summary.uniqueTracksCount,
                    activeDaysCount = summary.dailyActivity.size,
                    heroArtworkUrl = heroArt,
                    soundtrackTrack = primaryTrack
                )
            )

            if (insights.peakBucket != null || summary.peakHour != null) {
                add(
                    RecapSlide.PeakEra(
                        event = event,
                        breakdown = insights.breakdown,
                        peakBucket = insights.peakBucket,
                        peakBucketPercent = insights.peakBucketPercent,
                        peakHour = summary.peakHour,
                        soundtrackTrack = primaryTrack
                    )
                )
            }

            summary.topTracks.firstOrNull()?.let { lead ->
                add(
                    RecapSlide.TopObsession(
                        event = event,
                        leadTrack = lead,
                        soundtrackTrack = lead.track
                    )
                )
            }

            if (summary.topTracks.size >= 2) {
                add(
                    RecapSlide.TopRotation(
                        event = event,
                        tracks = summary.topTracks.take(5),
                        soundtrackTrack = secondTrack
                    )
                )
            }

            summary.topArtists.firstOrNull()?.let { leadArtist ->
                add(
                    RecapSlide.ArtistOrbit(
                        event = event,
                        leadArtist = leadArtist,
                        orbitArtists = summary.topArtists.drop(1).take(4),
                        soundtrackTrack = insights.topArtistAudioTrack ?: primaryTrack
                    )
                )
            }

            if (summary.topAlbums.isNotEmpty() || summary.longestSessionMs > 0L || summary.longestStreakDays > 0 || summary.biggestDay != null) {
                add(
                    RecapSlide.Milestones(
                        event = event,
                        leadAlbum = summary.topAlbums.firstOrNull(),
                        longestSessionMs = summary.longestSessionMs,
                        longestStreakDays = summary.longestStreakDays,
                        biggestDay = summary.biggestDay,
                        uniqueTracksCount = summary.uniqueTracksCount,
                        uniqueArtistsCount = summary.uniqueArtistsCount,
                        activeDaysCount = summary.dailyActivity.size,
                        soundtrackTrack = insights.topAlbumAudioTrack ?: thirdTrack
                    )
                )
            }

            add(
                RecapSlide.Summary(
                    event = event,
                    summary = summary,
                    persona = persona,
                    soundtrackTrack = primaryTrack
                )
            )
        }
    }

    fun resolvePersona(summary: ListeningStatsSummary): ListeningPersona {
        val peakHour = summary.peakHour?.hour
        val topTrackShare = summary.topTracks.firstOrNull()?.let { top ->
            if (summary.totalPlays > 0) top.playCount.toFloat() / summary.totalPlays.toFloat() else 0f
        } ?: 0f

        val badge = when {
            topTrackShare >= 0.20f && summary.totalPlays >= 5 -> "On Repeat"
            summary.uniqueArtistsCount >= 25 -> "Explorer"
            summary.longestStreakDays >= 7 -> "Dedicated"
            else -> "Your Mix"
        }

        return when (peakHour) {
            in 0..5 -> ListeningPersona(
                badge = badge,
                headline = "Midnight Loyal",
                description = "Your speakers come alive after midnight when the rest of the world clocks out."
            )
            in 6..11 -> ListeningPersona(
                badge = badge,
                headline = "Morning Starter",
                description = "You kick off every sunrise with fresh rhythm before the day hits full speed."
            )
            in 12..17 -> ListeningPersona(
                badge = badge,
                headline = "Solar Cruiser",
                description = "Afternoons powered your longest focus runs and nonstop queues."
            )
            in 18..23 -> ListeningPersona(
                badge = badge,
                headline = "After Dark",
                description = "Evenings owned your rotation — golden hour and late nights belonged to your queue."
            )
            else -> ListeningPersona(
                badge = badge,
                headline = "Always Tuned",
                description = "Your rotation never settled for a single hour — your soundtrack ran round the clock."
            )
        }
    }
}

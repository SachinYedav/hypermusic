package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.TrackSignalRow
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.local.entity.RecentCollectionEntity
import com.hypermusic.core.data.mapper.toDomain
import com.hypermusic.core.model.ArtistDetails
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import com.hypermusic.core.player.PodcastProgressTracker
import kotlin.math.min

data class TrackSignal(
    val track: Track,
    val primaryArtistId: String?,
    val playCount: Int,
    val lastPlayedAt: Long,
    val totalListenTimeMs: Long,
    val isLiked: Boolean
)

data class ScoredTrackSeed(
    val track: Track,
    val score: Double
)

data class ScoredArtistSeed(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val score: Double
)

fun TrackSignalRow.toTrackSignal(): TrackSignal = TrackSignal(
    track = track.toDomain().copy(lastPlayedAt = lastPlayedAt),
    primaryArtistId = track.artistId,
    playCount = playCount,
    lastPlayedAt = lastPlayedAt,
    totalListenTimeMs = totalListenTimeMs,
    isLiked = track.isLiked
)

/** Ranks songs and artists from local listening activity and selects shelves for Home. */
object TasteProfileScorer {
    private const val HOURS_48_MS = 48L * 3600L * 1000L
    private const val DAYS_7_MS = 7L * 24L * 3600L * 1000L
    private const val DAYS_30_MS = 30L * 24L * 3600L * 1000L

    private val excludedMediaTypes = setOf(
        "podcast", "podcast_show", "podcast_episode", "episode",
        "playlist", "album", "artist", "genre", "device_local"
    )
    private val trackSeedTypes = setOf(null, "song", "video")
    private val artistSeedAllowedTypes = setOf(null, "song", "video", "album", "playlist", "artist")

    fun isMusicSeedCandidate(track: Track): Boolean {
        if (track.id.isBlank() || track.isDeviceOrigin()) return false
        if (track.trackType in excludedMediaTypes) return false
        return !track.id.startsWith("MPSP") &&
            !track.id.startsWith("MPP") &&
            !track.id.startsWith("MPED")
    }

    fun isValidChannelId(id: String?): Boolean =
        !id.isNullOrBlank() && id.startsWith("UC") && id.length >= 12

    fun scoreTrackSeeds(
        signals: List<TrackSignal>,
        likedTracks: List<Track>,
        nowMs: Long,
        limit: Int = 10
    ): List<ScoredTrackSeed> {
        val likedIds = likedTracks.asSequence()
            .filter(::isMusicSeedCandidate)
            .map { it.id }
            .toSet()

        val byId = LinkedHashMap<String, ScoredTrackSeed>()
        for (signal in signals) {
            val track = signal.track
            if (!isMusicSeedCandidate(track)) continue
            val isLiked = signal.isLiked || track.id in likedIds
            val score = computeTrackScore(
                playCount = signal.playCount,
                totalListenTimeMs = signal.totalListenTimeMs,
                lastPlayedAt = signal.lastPlayedAt,
                isLiked = isLiked,
                nowMs = nowMs
            )
            byId[track.id] = ScoredTrackSeed(track, score)
        }

        for (liked in likedTracks) {
            if (!isMusicSeedCandidate(liked) || liked.id in byId) continue
            byId[liked.id] = ScoredTrackSeed(liked, 10.0)
        }

        return byId.values
            .sortedWith(
                compareByDescending<ScoredTrackSeed> { it.score }
                    .thenByDescending { it.track.lastPlayedAt ?: 0L }
                    .thenBy { it.track.id }
            )
            .take(limit)
    }

    private fun computeTrackScore(
        playCount: Int,
        totalListenTimeMs: Long,
        lastPlayedAt: Long,
        isLiked: Boolean,
        nowMs: Long
    ): Double {
        val plays = min(playCount.coerceAtLeast(0), 20) * 1.5
        val minutes = min((totalListenTimeMs.coerceAtLeast(0L) / 60_000.0), 45.0) * 0.8
        val ageMs = (nowMs - lastPlayedAt).coerceAtLeast(0L)
        val recency = when {
            lastPlayedAt <= 0L -> 0.0
            ageMs < HOURS_48_MS -> 12.0
            ageMs < DAYS_7_MS -> 6.0
            ageMs < DAYS_30_MS -> 2.0
            else -> 0.0
        }
        val likeBoost = if (isLiked) 10.0 else 0.0
        return plays + minutes + recency + likeBoost
    }

    fun scoreArtistSeeds(
        signals: List<TrackSignal>,
        followedArtists: List<ArtistEntity>,
        recentCollections: List<RecentCollectionEntity>,
        nowMs: Long,
        limit: Int = 10
    ): List<ScoredArtistSeed> {
        data class MutableArtistAffinity(
            var name: String,
            var avatarUrl: String?,
            var followAndVisitScore: Double = 0.0,
            var listenEngagementScore: Double = 0.0,
            var likedTrackCount: Int = 0,
            val distinctTrackIds: MutableSet<String> = mutableSetOf(),
            var latestActivityAt: Long = 0L
        )

        val candidates = mutableMapOf<String, MutableArtistAffinity>()

        for (artist in followedArtists) {
            if (artist.artistId.isBlank()) continue
            val entry = candidates.getOrPut(artist.artistId) {
                MutableArtistAffinity(artist.name, artist.avatarUrl)
            }
            entry.name = artist.name.ifBlank { entry.name }
            entry.avatarUrl = artist.avatarUrl ?: entry.avatarUrl
            entry.followAndVisitScore += 10.0 + recencyTier(artist.savedAt, nowMs)
            entry.latestActivityAt = maxOf(entry.latestActivityAt, artist.savedAt)
        }

        for (visited in recentCollections) {
            if (visited.type != "artist" || visited.id.isBlank()) continue
            val entry = candidates.getOrPut(visited.id) {
                MutableArtistAffinity(visited.title, visited.artworkUrl)
            }
            if (entry.name.isBlank()) entry.name = visited.title
            if (entry.avatarUrl.isNullOrBlank()) entry.avatarUrl = visited.artworkUrl
            entry.followAndVisitScore += min(visited.visitCount.coerceAtLeast(0), 15) * 2.0 +
                recencyTier(visited.lastVisitedAt, nowMs)
            entry.latestActivityAt = maxOf(entry.latestActivityAt, visited.lastVisitedAt)
        }

        for (signal in signals) {
            val track = signal.track
            if (!isMusicSeedCandidate(track)) continue

            val artistPairs = collectTrackArtists(track, signal.primaryArtistId)
            if (artistPairs.isEmpty()) continue

            val trackListenValue = min(signal.playCount.coerceAtLeast(0), 10) * 1.0 +
                min((signal.totalListenTimeMs.coerceAtLeast(0L) / 60_000.0), 30.0) * 0.5 +
                recencyTier(signal.lastPlayedAt, nowMs) * 0.4

            for ((artistId, artistName) in artistPairs) {
                val validForDiscovery = isValidChannelId(artistId) || artistId in candidates
                if (!validForDiscovery) continue
                val entry = candidates.getOrPut(artistId) {
                    MutableArtistAffinity(artistName.ifBlank { "Artist" }, null)
                }
                if (entry.name.isBlank() && artistName.isNotBlank()) entry.name = artistName
                if (entry.distinctTrackIds.add(track.id)) {
                    entry.listenEngagementScore = min(entry.listenEngagementScore + trackListenValue, 24.0)
                    if (signal.isLiked) entry.likedTrackCount++
                }
                entry.latestActivityAt = maxOf(entry.latestActivityAt, signal.lastPlayedAt)
            }
        }

        return candidates.entries
            .filter { (id, _) -> isValidChannelId(id) }
            .map { (id, entry) ->
                val varietyBonus = min(entry.distinctTrackIds.size, 4) * 2.5
                val likeBonus = min(entry.likedTrackCount, 2) * 4.0
                ScoredArtistSeed(
                    id = id,
                    name = entry.name.ifBlank { "Artist" },
                    avatarUrl = entry.avatarUrl,
                    score = entry.followAndVisitScore + entry.listenEngagementScore + varietyBonus + likeBonus
                )
            }
            .filter { it.score > 0.0 }
            .sortedWith(
                compareByDescending<ScoredArtistSeed> { it.score }
                    .thenBy { it.id }
            )
            .take(limit)
    }

    private fun collectTrackArtists(track: Track, fallbackArtistId: String?): List<Pair<String, String>> {
        val structured = track.artists.orEmpty()
            .filter { it.id.isNotBlank() }
            .map { it.id to it.name }
        if (structured.isNotEmpty()) return structured
        if (!fallbackArtistId.isNullOrBlank()) {
            return listOf(fallbackArtistId to track.artist)
        }
        return emptyList()
    }

    private fun recencyTier(timestampMs: Long, nowMs: Long): Double {
        if (timestampMs <= 0L) return 0.0
        val age = (nowMs - timestampMs).coerceAtLeast(0L)
        return when {
            age < HOURS_48_MS -> 5.0
            age < DAYS_7_MS -> 2.0
            else -> 0.0
        }
    }

    fun selectTrackDiscoveryShelf(
        seed: Track,
        rawShelves: List<BrowseShelf>,
        playAgainIds: Set<String> = emptySet(),
        allowExplicit: Boolean = true
    ): BrowseShelf? {
        val candidates = rawShelves
            .filter { it.type != "artist_bio" && it.items.isNotEmpty() }
            .mapNotNull { shelf ->
                val filtered = filterMusicItems(
                    items = shelf.items,
                    excludedId = seed.id,
                    allowExplicit = allowExplicit
                )
                if (filtered.isEmpty()) null else shelf to filtered
            }

        val label = seed.title.ifBlank { "your picks" }

        for ((_, validItems) in candidates) {
            val tracksOnly = validItems.filter { it.trackType in trackSeedTypes }
            if (tracksOnly.size < 4) continue
            val deduped = softExcludeRecent(tracksOnly, playAgainIds, minRemaining = 4)
            val diversified = applySoftArtistDiversity(deduped, maxPerArtist = 2, targetCount = 12)
            if (diversified.size >= 4) {
                return BrowseShelf(
                    id = "home_seed_track:${seed.id}",
                    title = "More like $label",
                    type = "carousel",
                    items = diversified
                )
            }
        }

        for ((sourceShelf, validItems) in candidates) {
            val playlistsOnly = validItems.filter { it.trackType == "playlist" }
            if (playlistsOnly.size >= 3) {
                return BrowseShelf(
                    id = "home_seed_track:${seed.id}",
                    title = "Playlists for $label",
                    type = sourceShelf.type.takeUnless { it == "artist_bio" } ?: "carousel",
                    items = playlistsOnly.take(10)
                )
            }
            val albumsOnly = validItems.filter { it.trackType == "album" }
            if (albumsOnly.size >= 3) {
                return BrowseShelf(
                    id = "home_seed_track:${seed.id}",
                    title = "Albums for $label",
                    type = sourceShelf.type.takeUnless { it == "artist_bio" } ?: "carousel",
                    items = albumsOnly.take(10)
                )
            }
        }

        return null
    }

    fun selectArtistDiscoveryShelf(
        artistId: String,
        artistTitle: String,
        profile: ArtistDetails,
        allowExplicit: Boolean = true,
        preferPlaylists: Boolean = false,
        shelfIdPrefix: String = "home_seed_artist",
        fallbackAvatarUrl: String? = null
    ): BrowseShelf? {
        val artistName = profile.title.ifBlank { artistTitle }.ifBlank { "this artist" }
        val filteredShelves = profile.shelves.mapNotNull { shelf ->
            if (shelf.type == "artist_bio" || shelf.items.isEmpty()) return@mapNotNull null
            val validItems = filterMusicItems(
                items = shelf.items,
                excludedId = artistId,
                allowExplicit = allowExplicit
            )
            if (validItems.isEmpty()) null else shelf to validItems
        }

        val candidates = filteredShelves.filter { (_, items) -> items.size >= 3 }
        val shelfId = "$shelfIdPrefix:$artistId"
        val artistHeader = ArtistInfo(id = artistId, name = artistName)
        val resolvedArtwork = profile.artworkUrl.ifBlank { fallbackAvatarUrl.orEmpty() }.takeIf { it.isNotBlank() }

        fun buildArtistShelf(
            rawTitle: String,
            fallbackLabel: String,
            items: List<Track>,
            moreEndpoint: String? = null
        ) = BrowseShelf(
            id = shelfId,
            title = artistName,
            type = "carousel",
            items = items,
            moreEndpoint = moreEndpoint,
            headerArtist = artistHeader,
            headerArtworkUrl = resolvedArtwork,
            headerSubtitle = cleanArtistShelfSubtitle(rawTitle, fallbackLabel, artistName)
        )

        val releasesTier: Pair<(List<Track>) -> Boolean, (BrowseShelf, List<Track>) -> BrowseShelf> =
            { items: List<Track> -> hasMajority(items) { it.trackType == "album" } } to { shelf, items ->
                buildArtistShelf(shelf.title, "Releases", items.take(10), shelf.moreEndpoint)
            }

        val playlistsTier: Pair<(List<Track>) -> Boolean, (BrowseShelf, List<Track>) -> BrowseShelf> =
            { items: List<Track> -> hasMajority(items) { it.trackType == "playlist" } } to { shelf, items ->
                buildArtistShelf(shelf.title, "Playlists", items.take(10), shelf.moreEndpoint)
            }

        val songsTier: Pair<(List<Track>) -> Boolean, (BrowseShelf, List<Track>) -> BrowseShelf> =
            { items: List<Track> -> hasMajority(items) { it.trackType == "song" || it.trackType == null } } to { shelf, items ->
                buildArtistShelf(shelf.title, "Top songs", items.take(12), shelf.moreEndpoint)
            }

        val videosTier: Pair<(List<Track>) -> Boolean, (BrowseShelf, List<Track>) -> BrowseShelf> =
            { items: List<Track> -> hasMajority(items) { it.trackType == "video" } } to { shelf, items ->
                buildArtistShelf(shelf.title, "Videos", items.take(10), shelf.moreEndpoint)
            }

        val tiers = if (preferPlaylists) {
            listOf(playlistsTier, releasesTier, songsTier, videosTier)
        } else {
            listOf(releasesTier, playlistsTier, songsTier, videosTier)
        }

        for ((predicate, builder) in tiers) {
            val match = candidates.firstOrNull { (_, items) -> predicate(items) }
            if (match != null) return builder(match.first, match.second)
        }

        if (preferPlaylists) {
            val combinedPlaylists = filteredShelves
                .filter { (_, items) -> hasMajority(items) { it.trackType == "playlist" } }
                .flatMap { it.second }
                .distinctBy { it.id }
            if (combinedPlaylists.size >= 3) {
                return buildArtistShelf("", "Playlists", combinedPlaylists.take(10))
            }
        }

        val combinedAlbums = filteredShelves
            .filter { (_, items) -> hasMajority(items) { it.trackType == "album" } }
            .flatMap { it.second }
            .distinctBy { it.id }
        if (combinedAlbums.size >= 3) {
            return buildArtistShelf("", "Releases", combinedAlbums.take(10))
        }

        val relatedArtists = candidates.firstOrNull { (_, items) ->
            items.all { it.trackType == "artist" }
        } ?: return null

        return BrowseShelf(
            id = shelfId,
            title = "Similar to $artistName",
            type = "carousel",
            items = relatedArtists.second.take(10),
            moreEndpoint = relatedArtists.first.moreEndpoint
        )
    }

    fun buildKeepListeningShelf(
        episodes: List<EpisodeProgressEntity>,
        allowExplicit: Boolean = true
    ): BrowseShelf? {
        val tracks = episodes
            .asSequence()
            .filter { ep ->
                ep.episodeId.isNotBlank() &&
                    !ep.isCompleted &&
                    (allowExplicit || !ep.isExplicit) &&
                    ep.positionMs >= 15_000L &&
                    !PodcastProgressTracker.isNearEndPosition(ep.positionMs, ep.durationMs)
            }
            .sortedByDescending { it.updatedAt }
            .distinctBy { it.episodeId }
            .take(10)
            .map { ep ->
                val cleanShow = ep.showTitle?.takeIf { it.isNotBlank() }
                    ?: ep.artist.takeIf { it.isNotBlank() }
                val remainingLabel = formatRemainingTime(ep.positionMs, ep.durationMs)
                val subtitle = listOfNotNull(remainingLabel, cleanShow).joinToString(" • ")
                val safeArtist = ep.artist.takeIf { it.isNotBlank() } ?: cleanShow ?: "Podcast"
                Track(
                    id = ep.episodeId,
                    title = ep.title,
                    artist = safeArtist,
                    artwork = ep.artworkUrl,
                    duration = (ep.durationMs / 1000L).takeIf { it > 0L },
                    trackType = "podcast_episode",
                    isExplicitContent = ep.isExplicit,
                    album = ep.showTitle,
                    albumId = ep.showId,
                    lastPlayedAt = ep.updatedAt,
                    subtitleOverride = subtitle.takeIf { it.isNotBlank() },
                    resumePositionMs = ep.positionMs
                )
            }
            .toList()

        if (tracks.isEmpty()) return null
        return BrowseShelf(
            id = "local_keep_listening",
            title = "Keep listening",
            type = "carousel",
            items = tracks
        )
    }

    private fun formatRemainingTime(positionMs: Long, durationMs: Long): String {
        if (durationMs <= 0L || durationMs <= positionMs) return "Resume"
        val remainingMinutes = ((durationMs - positionMs + 30_000L) / 60_000L).coerceAtLeast(1L)
        val hours = remainingMinutes / 60L
        val mins = remainingMinutes % 60L
        return when {
            hours > 0L && mins > 0L -> "${hours}h ${mins}m left"
            hours > 0L -> "${hours}h left"
            else -> "${mins}m left"
        }
    }

    private inline fun hasMajority(items: List<Track>, predicate: (Track) -> Boolean): Boolean =
        items.isNotEmpty() && items.count(predicate) >= (items.size + 1) / 2

    private fun cleanArtistShelfSubtitle(rawTitle: String, fallbackLabel: String, artistName: String): String {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isBlank() ||
            cleanTitle.equals("Shelf", ignoreCase = true) ||
            cleanTitle.equals("Explore", ignoreCase = true) ||
            cleanTitle.equals(artistName, ignoreCase = true)
        ) {
            return fallbackLabel
        }
        if (cleanTitle.equals("Playlists by $artistName", ignoreCase = true)) {
            return "Playlists"
        }
        return cleanTitle
    }

    private fun filterMusicItems(
        items: List<Track>,
        excludedId: String,
        allowExplicit: Boolean
    ): List<Track> = items
        .asSequence()
        .filter { item ->
            item.id.isNotBlank() &&
                item.id != excludedId &&
                !item.isDeviceOrigin() &&
                item.trackType in artistSeedAllowedTypes &&
                !item.id.startsWith("MPSP") &&
                !item.id.startsWith("MPP") &&
                !item.id.startsWith("MPED") &&
                (allowExplicit || !item.isExplicitContent)
        }
        .distinctBy { it.id }
        .toList()

    private fun softExcludeRecent(
        items: List<Track>,
        recentIds: Set<String>,
        minRemaining: Int
    ): List<Track> {
        if (recentIds.isEmpty()) return items
        val fresh = items.filterNot { it.id in recentIds }
        return if (fresh.size >= minRemaining) fresh else items
    }

    fun applySoftArtistDiversity(
        items: List<Track>,
        maxPerArtist: Int = 2,
        targetCount: Int = 12
    ): List<Track> {
        if (items.size <= targetCount && items.all { it.artists.isNullOrEmpty() }) {
            return items.take(targetCount)
        }
        val primary = mutableListOf<Track>()
        val overflow = mutableListOf<Track>()
        val artistCounts = mutableMapOf<String, Int>()

        for (item in items) {
            val key = item.artists?.firstOrNull()?.id?.takeIf { it.isNotBlank() }
            if (key == null) {
                primary.add(item)
            } else {
                val current = artistCounts.getOrDefault(key, 0)
                if (current < maxPerArtist) {
                    artistCounts[key] = current + 1
                    primary.add(item)
                } else {
                    overflow.add(item)
                }
            }
        }

        if (primary.size >= targetCount) return primary.take(targetCount)
        return (primary + overflow).take(targetCount)
    }
}

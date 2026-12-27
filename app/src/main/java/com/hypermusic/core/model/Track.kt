package com.hypermusic.core.model

import androidx.compose.runtime.Immutable

@Immutable
@kotlinx.serialization.Serializable
data class Track(
    val id: String,
    val url: String = "",
    val title: String,
    val artist: String,
    val artwork: String? = null,
    val duration: Long? = null,
    val isExtracted: Boolean? = false,
    val extractedAt: Long? = null,
    val trackType: String? = "song", // Media kind used for rendering and routing, including collection and podcast types.
    val isImplicit: Boolean = false, // Defines if track is from Autoplay (Radio) or Explicit (User)
    val isExplicitContent: Boolean = false,
    val isDeviceLocal: Boolean = false,
    val artists: List<ArtistInfo>? = null,
    val album: String? = null,
    val albumId: String? = null,
    val lastPlayedAt: Long? = null,
    val queueEntryId: String? = null,
    val description: String? = null,
    val releaseDate: String? = null,
    val previewTracks: List<Track>? = null,
    val chartRank: String? = null,
    val chartTrend: String? = null,
    val subtitleOverride: String? = null,
    val resumePositionMs: Long? = null,
    val radioEndpoint: RadioEndpoint? = null,
    val creatorAvatarUrl: String? = null,
    val isAudioTypeConfirmed: Boolean = false,
    val occurrenceId: String? = null,
    val trackNumber: Int? = null,
    val playCountText: String? = null,
    val playCountEstimate: Long? = null,
    val addedAt: Long? = null,
    val publishedAtText: String? = null,
    val hasSongCredits: Boolean? = null,
    val accentColor: Long? = null
)

@Immutable
@kotlinx.serialization.Serializable
data class ArtistInfo(val id: String, val name: String, val isUserProfile: Boolean = false)

internal fun List<ArtistInfo>?.normalizedArtistCredits(): List<ArtistInfo> {
    val credits = linkedMapOf<String, ArtistInfo>()
    for (artist in orEmpty()) {
        val id = artist.id.trim()
        if (id.isEmpty()) continue
        val name = artist.name.trim()
        val existing = credits[id]
        credits[id] = ArtistInfo(
            id = id,
            name = existing?.name?.takeIf { it.isNotEmpty() } ?: name,
            isUserProfile = artist.isUserProfile || existing?.isUserProfile == true
        )
    }
    return credits.values.toList()
}

fun isDeviceUri(id: String?): Boolean =
    !id.isNullOrBlank() && (id.startsWith("content://") || id.startsWith("file://"))

fun Track.isDeviceOrigin(): Boolean = isDeviceLocal || isDeviceUri(id)

private val VIDEO_CAPABLE_TRACK_TYPES = setOf("video", "podcast", "podcast_episode")

fun Track.isVideoCapable(): Boolean = !isDeviceOrigin() && trackType in VIDEO_CAPABLE_TRACK_TYPES

private val PODCAST_TRACK_TYPES = setOf("podcast", "podcast_episode")

fun Track.canOpenAlbum(): Boolean {
    if (isDeviceOrigin() || trackType in PODCAST_TRACK_TYPES) return false
    val aid = albumId?.trim()
    return !aid.isNullOrEmpty() && !aid.startsWith("MPSP")
}

fun Track.canOpenArtist(): Boolean = artists.normalizedArtistCredits().isNotEmpty()

fun Track.canViewSongCredits(): Boolean {
    if (isDeviceOrigin() || id.isBlank() || trackType in PODCAST_TRACK_TYPES) return false
    return hasSongCredits ?: (trackType == "song")
}

@Immutable
@kotlinx.serialization.Serializable
data class TextRun(
    val text: String,
    val url: String? = null
)

@Immutable
@kotlinx.serialization.Serializable
data class BrowseShelf(
    val id: String,
    val title: String,
    val type: String = "carousel", // Layout types include speed_dial, grid, carousel, list, description, chart_artists, and collection_cards.
    val items: List<Track>,
    val description: String? = null,
    val descriptionRuns: List<TextRun>? = null,
    val footer: String? = null,
    val moreEndpoint: String? = null,
    val headerArtist: ArtistInfo? = null,
    val headerArtworkUrl: String? = null,
    val headerSubtitle: String? = null
)

@Immutable
data class FilterChip(
    val title: String,
    val params: String
)

@Immutable
data class HomeData(
    val shelves: List<BrowseShelf>,
    val chips: List<FilterChip>,
    val continuationToken: String? = null,
    val visitorData: String? = null,
    val backgroundImageUrl: String? = null
)

@Immutable
data class HomeContinuationData(
    val shelves: List<BrowseShelf>,
    val continuationToken: String? = null
)

@Immutable
data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long? = null
)

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translatedText: String? = null,
    val endTimeMs: Long? = null,
    val words: List<LyricWord> = emptyList()
)

@Immutable
data class Lyrics(
    val text: String,
    val source: String? = null,
    val lines: List<LyricLine> = emptyList(),
    val isSynced: Boolean = false,
    val translatedPlainText: String? = null,
    val translatedLang: String? = null,
    val hasWordSync: Boolean = false,
    val offsetMs: Long? = null,
    val wordSyncCheckedAt: Long? = null
)

@Immutable
data class SearchSuggestions(
    val queries: List<String> = emptyList(),
    val richItems: List<Track> = emptyList()
)


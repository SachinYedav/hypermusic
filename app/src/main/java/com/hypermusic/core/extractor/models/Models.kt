package com.hypermusic.core.extractor.models

import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.model.RadioEndpoint

data class ExtractedEntity(val id: String, val name: String, val isUserProfile: Boolean = false)

data class ExtractedTextRun(val text: String, val url: String? = null)

data class ExtractedSortOption(
    val id: String,
    val label: String,
    val isSelected: Boolean = false,
    val reloadToken: String? = null
)

data class ExtractedTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val albumId: String? = null,
    val duration: Double,
    val artworkUrl: String,
    val isExplicit: Boolean = false,
    val artists: Array<ExtractedEntity>? = null,
    val description: String? = null,
    val releaseDate: String? = null,
    val trackType: String? = null,
    val occurrenceId: String? = null,
    val trackNumber: Int? = null,
    val playCountText: String? = null,
    val playCountEstimate: Long? = null,
    val voteSortValue: Long? = null,
    val publishedAtText: String? = null,
    val hasSongCredits: Boolean? = null
)

data class BrowseItem(
    val id: String,
    val type: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val isExplicit: Boolean = false,
    val album: String? = null,
    val albumId: String? = null,
    val artists: Array<ExtractedEntity>? = null,
    val chartRank: String? = null,
    val chartTrend: String? = null,
    val radioEndpoint: RadioEndpoint? = null,
    val creatorAvatarUrl: String? = null,
    val previewTracks: Array<BrowseItem>? = null,
    val isAudioTypeConfirmed: Boolean = false,
    val hasSongCredits: Boolean? = null,
    val accentColor: Long? = null
)

data class BrowseShelf(
    val title: String,
    val type: String? = null,
    val items: Array<BrowseItem>,
    val description: String? = null,
    val descriptionRuns: List<ExtractedTextRun>? = null,
    val footer: String? = null,
    val moreEndpoint: String? = null
)

data class FilterChip(
    val title: String,
    val params: String
)

data class HomeFeed(
    val shelves: Array<BrowseShelf>,
    val chips: Array<FilterChip>? = null,
    val continuationToken: String? = null,
    val visitorData: String? = null,
    val backgroundImageUrl: String? = null
)

data class AlbumDetails(
    val title: String,
    val artist: String,
    val year: String,
    val artworkUrl: String,
    val tracks: Array<ExtractedTrack>,
    val artists: Array<ExtractedEntity>? = null,
    val shelves: Array<BrowseShelf>? = null,
    val radioEndpoint: RadioEndpoint? = null,
    val collectionTypeLabel: String? = null,
    val itemCountText: String? = null,
    val totalDurationText: String? = null,
    val description: String? = null
)

data class PlaylistDetails(
    val title: String,
    val creator: String,
    val creatorId: String? = null,
    val trackCount: String,
    val artworkUrl: String,
    val tracks: Array<ExtractedTrack>,
    val shelves: Array<BrowseShelf>? = null,
    val radioEndpoint: RadioEndpoint? = null,
    val creatorAvatarUrl: String? = null,
    val creatorIsUserProfile: Boolean = false,
    val continuationToken: String? = null,
    val collectionTypeLabel: String? = null,
    val year: String? = null,
    val itemCountText: String? = null,
    val totalDurationText: String? = null,
    val description: String? = null,
    val sortOptions: List<ExtractedSortOption> = emptyList()
)

data class PodcastShowDetails(
    val title: String,
    val creator: String,
    val creatorId: String? = null,
    val artworkUrl: String,
    val episodes: Array<ExtractedTrack>,
    val creatorIsUserProfile: Boolean = false,
    val continuationToken: String? = null,
    val description: String? = null,
    val sortOptions: List<ExtractedSortOption> = emptyList(),
    val collectionTypeLabel: String? = null,
    val year: String? = null,
    val itemCountText: String? = null,
    val totalDurationText: String? = null
)

data class CollectionContinuation(
    val tracks: Array<ExtractedTrack>,
    val shelves: Array<BrowseShelf> = emptyArray(),
    val continuationToken: String? = null,
    val sortOptions: List<ExtractedSortOption>? = null
)

data class ArtistProfile(
    val name: String,
    val subtitle: String,
    val artworkUrl: String,
    val shelves: Array<BrowseShelf>,
    val description: String? = null,
    val descriptionRuns: List<ExtractedTextRun>? = null,
    val radioEndpoint: RadioEndpoint? = null
)

data class ExtractedLyrics(
    val text: String,
    val source: String? = null
)

data class WatchNextResult(
    val tracks: Array<ExtractedTrack>,
    val lyricsBrowseId: String? = null,
    val relatedBrowseId: String? = null,
    val queueTitle: String? = null,
    val cursor: String? = null,
    val chips: List<RadioChip>? = null
)

data class ExtractedSearchSuggestions(
    val queries: Array<String>,
    val richItems: Array<BrowseItem> = emptyArray()
)


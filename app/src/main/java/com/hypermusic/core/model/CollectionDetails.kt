package com.hypermusic.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class CollectionDetails(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val year: String? = null,
    val artistId: String? = null,
    val artists: List<ArtistInfo>? = null,
    val tracks: List<Track>,
    val shelves: List<BrowseShelf> = emptyList(),
    val radioEndpoint: RadioEndpoint? = null,
    val creatorAvatarUrl: String? = null,
    val creatorIsUserProfile: Boolean = false,
    val isLocal: Boolean = false,
    val continuationToken: String? = null
)

@Immutable
data class CollectionContinuationData(
    val tracks: List<Track>,
    val shelves: List<BrowseShelf> = emptyList(),
    val continuationToken: String? = null
)

@Immutable
data class ArtistDetails(
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val shelves: List<BrowseShelf>,
    val description: String? = null,
    val descriptionRuns: List<TextRun>? = null,
    val radioEndpoint: RadioEndpoint? = null
)

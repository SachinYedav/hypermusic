package com.hypermusic.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class CollectionCreator(
    val id: String? = null,
    val name: String,
    val avatarUrl: String? = null,
    val isUserProfile: Boolean = false
)

@Immutable
data class CollectionSortOption(
    val id: String,
    val label: String,
    val isSelected: Boolean = false,
    val reloadToken: String? = null
)

@Immutable
data class CollectionFilterOption(
    val id: String,
    val label: String,
    val isSelected: Boolean = false
)

@Immutable
data class CollectionDetails(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val year: String? = null,
    val collectionTypeLabel: String? = null,
    val itemCountText: String? = null,
    val totalDurationText: String? = null,
    val description: String? = null,
    val artists: List<ArtistInfo>? = null,
    val creator: CollectionCreator? = null,
    val tracks: List<Track>,
    val shelves: List<BrowseShelf> = emptyList(),
    val radioEndpoint: RadioEndpoint? = null,
    val creatorAvatarUrl: String? = null,
    val creatorIsUserProfile: Boolean = false,
    val isLocal: Boolean = false,
    val continuationToken: String? = null,
    val sortOptions: List<CollectionSortOption> = emptyList()
)

@Immutable
data class CollectionContinuationData(
    val tracks: List<Track>,
    val shelves: List<BrowseShelf> = emptyList(),
    val continuationToken: String? = null,
    val sortOptions: List<CollectionSortOption>? = null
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

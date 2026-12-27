package com.hypermusic.feature.shared.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import com.hypermusic.core.designsystem.theme.ShapeXs
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.designsystem.components.AppDropdownMenu
import com.hypermusic.core.designsystem.components.AppDropdownMenuItem
import com.hypermusic.core.designsystem.components.AppFilterChipsRow
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ErrorStateView
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.model.CollectionCreator
import com.hypermusic.core.model.CollectionDetails
import com.hypermusic.core.model.CollectionSortOption
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.normalizedArtistCredits
import com.hypermusic.core.utils.rememberDominantColor
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.feature.shared.screens.PodcastEpisodeFilter

@Immutable
data class CollectionDownloadUiState(
    val isComplete: Boolean = false,
    val status: String? = null,
    val progress: Float? = null,
    val label: String? = null
)

private const val CONTINUATION_FOOTER_KEY = "collection_continuation"
private val PODCAST_EPISODE_FILTER_CHIPS =
    PodcastEpisodeFilter.entries.filter { it != PodcastEpisodeFilter.ALL }

internal fun hasActiveCollectionSort(sortOptions: List<CollectionSortOption>): Boolean =
    sortOptions.size > 1 &&
        sortOptions.firstOrNull { it.isSelected }?.let { it.id != sortOptions.first().id } == true

private fun collectionTrackKey(index: Int, track: Track): String =
    track.occurrenceId?.takeIf { it.isNotBlank() } ?: "${track.id}_$index"

internal fun shouldPaginateCollection(
    type: String,
    podcastFilter: PodcastEpisodeFilter,
    visibleTracksEmpty: Boolean,
    continuationToken: String?
): Boolean =
    continuationToken != null &&
        !visibleTracksEmpty &&
        !(type == "podcast" && podcastFilter != PodcastEpisodeFilter.ALL)

internal fun buildCollectionSecondaryMetadata(
    type: String,
    details: CollectionDetails,
    fallbackAuthor: String? = null
): String {
    val hasExtraMetadata = !details.year.isNullOrBlank() ||
        !details.itemCountText.isNullOrBlank() ||
        !details.totalDurationText.isNullOrBlank()
    val effectiveTypeLabel = details.collectionTypeLabel?.takeIf {
        it.isNotBlank() && (type != "podcast" || hasExtraMetadata)
    }
    val parts = buildList {
        fallbackAuthor?.takeIf { it.isNotBlank() }?.let(::add)
        effectiveTypeLabel?.let(::add)
        details.year?.takeIf { it.isNotBlank() }?.let(::add)
        details.itemCountText?.takeIf { it.isNotBlank() }?.let(::add)
        details.totalDurationText?.takeIf { it.isNotBlank() }?.let(::add)
    }
    return linkedMapOf<String, String>().apply {
        parts.forEach { putIfAbsent(it.lowercase(), it) }
    }.values.joinToString(" • ")
}

@Composable
fun CollectionDetailsTemplate(
    collectionDetails: CollectionDetails?,
    isLoading: Boolean,
    error: String?,
    friendlyError: com.hypermusic.core.utils.FriendlyError? = null,
    onRetry: () -> Unit,
    onNavigateBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onMoreOptions: () -> Unit,
    onDownloadAll: () -> Unit,
    isSaved: Boolean = false,
    onToggleSave: () -> Unit = {},
    type: String = "playlist",
    downloadState: CollectionDownloadUiState = CollectionDownloadUiState(),
    isDownloadEnqueuing: Boolean = false,
    onNavigateToCollection: ((type: String, id: String, title: String?, subtitle: String?, artworkUrl: String?) -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
    onCreatorClick: ((CollectionCreator) -> Unit)? = null,
    visibleTracks: List<Track> = collectionDetails?.tracks.orEmpty(),
    sortOptions: List<CollectionSortOption> = collectionDetails?.sortOptions.orEmpty(),
    isSorting: Boolean = false,
    onSelectSort: ((String) -> Unit)? = null,
    podcastFilter: PodcastEpisodeFilter = PodcastEpisodeFilter.ALL,
    onSelectPodcastFilter: ((PodcastEpisodeFilter) -> Unit)? = null,
    onShelfTrackClick: ((Track) -> Unit)? = null,
    onShelfMoreClick: ((Track) -> Unit)? = null,
    onShelfPlayAll: ((List<Track>) -> Unit)? = null,
    isLoadingMore: Boolean = false,
    continuationFailed: Boolean = false,
    onRetryContinuation: () -> Unit = {},
    onLoadMore: (() -> Unit)? = null,
    itemContent: @Composable (index: Int, track: Track) -> Unit
) {
    val listState = rememberLazyListState()

    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val topSafeArea = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val minHeaderHeight = topSafeArea + 56.dp
    val isCompactHeight = configuration.screenHeightDp < 500
    val isWideOrLandscape = configuration.screenWidthDp >= 600 || isCompactHeight

    val screenWidth = configuration.screenWidthDp.dp
    val isPodcast = type == "podcast"
    val podcastHeroHeight = topSafeArea + 280.dp
    val artworkSize = when {
        isCompactHeight -> 152.dp
        isWideOrLandscape -> 220.dp
        else -> minOf(screenWidth * 0.56f, 230.dp)
    }

    val context = LocalContext.current
    val highResUrl = collectionDetails?.artworkUrl
    val dominantColor = rememberDominantColor(context, highResUrl, MaterialTheme.colorScheme.surfaceVariant)
    val backgroundColor = MaterialTheme.colorScheme.background

    val collapseThresholdPx = with(density) {
        when {
            isWideOrLandscape -> 120.dp.toPx()
            isPodcast -> (topSafeArea + 190.dp).toPx().coerceAtLeast(1f)
            else -> (minHeaderHeight + artworkSize + 32.dp).toPx().coerceAtLeast(1f)
        }
    }

    val titleAlpha by remember(collapseThresholdPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                val fraction = (listState.firstVisibleItemScrollOffset / collapseThresholdPx).coerceIn(0f, 1f)
                if (fraction <= 0.60f) 0f
                else ((fraction - 0.60f) / 0.40f).coerceIn(0f, 1f)
            }
        }
    }

    val displayFriendlyError = friendlyError ?: error?.let { com.hypermusic.core.utils.ErrorClassifier.classify(it) }
    var showSortMenu by remember(collectionDetails?.id) { mutableStateOf(false) }
    val hasSortOptions = sortOptions.size > 1 && onSelectSort != null
    val hasPodcastFilter = type == "podcast" && onSelectPodcastFilter != null
    val canSortCollection = collectionDetails != null &&
        (collectionDetails.tracks.isNotEmpty() || isSorting) &&
        hasSortOptions
    val hasActiveSort = hasActiveCollectionSort(sortOptions)

    val continuationToken = collectionDetails?.continuationToken
    val tracks = visibleTracks
    val showContinuation = shouldPaginateCollection(
        type = type,
        podcastFilter = podcastFilter,
        visibleTracksEmpty = tracks.isEmpty(),
        continuationToken = continuationToken
    )
    val prefetchKeys = remember(tracks, showContinuation) {
        if (!showContinuation) {
            emptySet()
        } else {
            (maxOf(0, tracks.size - 3) until tracks.size)
                .mapTo(mutableSetOf(CONTINUATION_FOOTER_KEY)) { collectionTrackKey(it, tracks[it]) }
        }
    }
    val canLoadMore = showContinuation && !isLoading && !isLoadingMore &&
        !continuationFailed && !isSorting && onLoadMore != null
    val nearTrackEnd by remember(listState, prefetchKeys) {
        derivedStateOf {
            prefetchKeys.isNotEmpty() &&
                listState.layoutInfo.visibleItemsInfo.any { it.key in prefetchKeys }
        }
    }
    LaunchedEffect(canLoadMore, nearTrackEnd, continuationToken) {
        if (canLoadMore && nearTrackEnd) onLoadMore?.invoke()
    }

    ScreenWrapper(disableSafeAreaTop = true) {
        Box(modifier = Modifier.fillMaxSize()) {
            
            if (isLoading && collectionDetails == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    WaveLoader()
                }
            } else if (displayFriendlyError != null && collectionDetails == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ErrorStateView(
                        error = displayFriendlyError,
                        onRetry = onRetry
                    )
                }
            } else if (collectionDetails != null) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                ) {
                    item(key = "collection_header") {
                        if (isWideOrLandscape) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            0.0f to dominantColor.copy(alpha = 0.46f),
                                            0.65f to dominantColor.copy(alpha = 0.16f),
                                            1.0f to backgroundColor
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    modifier = Modifier
                                        .widthIn(max = 960.dp)
                                        .fillMaxWidth()
                                        .padding(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = minHeaderHeight + 12.dp,
                                            bottom = 20.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MediaArtwork(
                                        imageUrl = highResUrl,
                                        contentDescription = collectionDetails.title,
                                        trackType = type,
                                        contentScale = ContentScale.Crop,
                                        quality = ArtworkQuality.HERO,
                                        modifier = Modifier
                                            .size(artworkSize)
                                            .clip(ShapeMd)
                                    )

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Box(modifier = Modifier.weight(1f)) {
                                        CollectionInfoSection(
                                            details = collectionDetails,
                                            onPlayAll = onPlayAll,
                                            onShufflePlay = onShufflePlay,
                                            onDownloadAll = onDownloadAll,
                                            isSaved = isSaved,
                                            onToggleSave = onToggleSave,
                                            type = type,
                                            downloadState = downloadState,
                                            isDownloadEnqueuing = isDownloadEnqueuing,
                                            onNavigateToCollection = onNavigateToCollection,
                                            onArtistClick = onArtistClick,
                                            onCreatorClick = onCreatorClick
                                        )
                                    }
                                }
                            }
                        } else if (isPodcast) {
                            Column(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(podcastHeroHeight)
                                ) {
                                    MediaArtwork(
                                        imageUrl = highResUrl,
                                        contentDescription = collectionDetails.title,
                                        trackType = "podcast",
                                        contentScale = ContentScale.Crop,
                                        quality = ArtworkQuality.HERO,
                                        modifier = Modifier.fillMaxSize()
                                    )

                                    // Top status bar protection gradient
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(minHeaderHeight + 24.dp)
                                            .background(
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.Black.copy(alpha = 0.55f),
                                                        Color.Black.copy(alpha = 0.20f),
                                                        Color.Transparent
                                                    )
                                                )
                                            )
                                    )

                                    // Blend the artwork into the theme background.
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                brush = Brush.verticalGradient(
                                                    0.0f to Color.Transparent,
                                                    0.30f to Color.Transparent,
                                                    0.55f to dominantColor.copy(alpha = 0.35f),
                                                    0.80f to backgroundColor.copy(alpha = 0.85f),
                                                    1.0f to backgroundColor
                                                )
                                            )
                                    )
                                }

                                CollectionInfoSection(
                                    details = collectionDetails,
                                    onPlayAll = onPlayAll,
                                    onShufflePlay = onShufflePlay,
                                    onDownloadAll = onDownloadAll,
                                    isSaved = isSaved,
                                    onToggleSave = onToggleSave,
                                    type = type,
                                    downloadState = downloadState,
                                    isDownloadEnqueuing = isDownloadEnqueuing,
                                    onNavigateToCollection = onNavigateToCollection,
                                    onArtistClick = onArtistClick,
                                    onCreatorClick = onCreatorClick
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                dominantColor.copy(alpha = 0.50f),
                                                dominantColor.copy(alpha = 0.18f),
                                                backgroundColor
                                            )
                                        )
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Spacer(modifier = Modifier.height(minHeaderHeight + 8.dp))

                                MediaArtwork(
                                    imageUrl = highResUrl,
                                    contentDescription = collectionDetails.title,
                                    trackType = type,
                                    contentScale = ContentScale.Crop,
                                    quality = ArtworkQuality.HERO,
                                    modifier = Modifier
                                        .size(artworkSize)
                                        .shadow(12.dp, MaterialTheme.shapes.medium)
                                        .clip(MaterialTheme.shapes.medium)
                                )

                                Spacer(modifier = Modifier.height(16.dp))

                                CollectionInfoSection(
                                    details = collectionDetails,
                                    onPlayAll = onPlayAll,
                                    onShufflePlay = onShufflePlay,
                                    onDownloadAll = onDownloadAll,
                                    isSaved = isSaved,
                                    onToggleSave = onToggleSave,
                                    type = type,
                                    downloadState = downloadState,
                                    isDownloadEnqueuing = isDownloadEnqueuing,
                                    onNavigateToCollection = onNavigateToCollection,
                                    onArtistClick = onArtistClick,
                                    onCreatorClick = onCreatorClick
                                )
                            }
                        }
                    }

                    if (hasPodcastFilter && (collectionDetails.tracks.isNotEmpty() || podcastFilter != PodcastEpisodeFilter.ALL)) {
                        item(key = "podcast_filter_chips", contentType = "filter_chips") {
                            AppFilterChipsRow(
                                chips = PODCAST_EPISODE_FILTER_CHIPS,
                                activeChip = podcastFilter.takeIf { it != PodcastEpisodeFilter.ALL },
                                onChipSelect = { selected ->
                                    onSelectPodcastFilter?.invoke(selected ?: PodcastEpisodeFilter.ALL)
                                },
                                titleProvider = { it.label },
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                    }

                    if (isSorting || (isLoading && collectionDetails.tracks.isEmpty())) {
                        item(key = "collection_tracks_loading") {
                            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                WaveLoader()
                            }
                        }
                    } else if (displayFriendlyError != null && collectionDetails.tracks.isEmpty()) {
                        item {
                            ErrorStateView(
                                error = displayFriendlyError,
                                onRetry = onRetry,
                                modifier = Modifier.padding(top = 24.dp)
                            )
                        }
                    } else if (collectionDetails.tracks.isEmpty()) {
                        item {
                            EmptyStateView(
                                icon = AppIcons.Music,
                                title = "No tracks found",
                                subtitle = "This collection doesn't contain any tracks.",
                                modifier = Modifier.padding(top = 24.dp)
                            )
                        }
                    } else if (tracks.isEmpty() && type == "podcast" && podcastFilter != PodcastEpisodeFilter.ALL) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                EmptyStateView(
                                    icon = AppIcons.Podcast,
                                    title = "No ${podcastFilter.label.lowercase()} episodes",
                                    subtitle = "Episodes matching this filter in your loaded history will appear here."
                                )
                                if (onSelectPodcastFilter != null) {
                                    TextButton(onClick = { onSelectPodcastFilter(PodcastEpisodeFilter.ALL) }) {
                                        Text("Show all episodes")
                                    }
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = tracks,
                            key = ::collectionTrackKey,
                            contentType = { _, _ -> "track" }
                        ) { index, track ->
                            if (isWideOrLandscape) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 960.dp)
                                            .fillMaxWidth()
                                    ) {
                                        itemContent(index, track)
                                    }
                                }
                            } else {
                                itemContent(index, track)
                            }
                        }
                    }

                    if (showContinuation && !isSorting) {
                        item(key = CONTINUATION_FOOTER_KEY, contentType = "continuation") {
                            when {
                                isLoadingMore -> Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                }
                                continuationFailed -> Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Couldn't load more",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    TextButton(onClick = onRetryContinuation) { Text("Retry") }
                                }
                                else -> Spacer(Modifier.height(1.dp))
                            }
                        }
                    }

                    if (collectionDetails.shelves.isNotEmpty()) {
                        item(key = "shelves_spacer", contentType = "spacer") {
                            Spacer(modifier = Modifier.height(28.dp))
                        }
                        itemsIndexed(
                            items = collectionDetails.shelves,
                            key = { index, shelf -> "${shelf.title.ifBlank { shelf.id }}_$index" },
                            contentType = { _, _ -> "shelf" }
                        ) { _, shelf ->
                            FeedCarousel(
                                shelf = shelf,
                                onTrackClick = { track ->
                                    when {
                                        com.hypermusic.feature.shared.utils.MediaActionHandler.isPodcastShow(track) ->
                                            onNavigateToCollection?.invoke("podcast", track.id, track.title, track.artist, track.artwork)
                                        com.hypermusic.feature.shared.utils.MediaActionHandler.isArtist(track) ->
                                            onNavigateToCollection?.invoke("artist", track.id, track.title, null, track.artwork)
                                        com.hypermusic.feature.shared.utils.MediaActionHandler.isUserProfile(track) ->
                                            onNavigateToCollection?.invoke("user_profile", track.id, track.title, null, track.artwork)
                                        com.hypermusic.feature.shared.utils.MediaActionHandler.isPlaylist(track) ->
                                            onNavigateToCollection?.invoke("playlist", track.id, track.title, track.artist, track.artwork)
                                        com.hypermusic.feature.shared.utils.MediaActionHandler.isAlbum(track) ->
                                            onNavigateToCollection?.invoke("album", track.id, track.title, track.artist, track.artwork)
                                        else ->
                                            onShelfTrackClick?.invoke(track)
                                    }
                                },
                                onMoreClick = onShelfMoreClick,
                                onPlayAll = onShelfPlayAll ?: { tracks ->
                                    val playableTracks = com.hypermusic.feature.shared.utils.MediaActionHandler.filterPlayableTracks(tracks)
                                    if (playableTracks.isNotEmpty()) {
                                        playableTracks.firstOrNull()?.let { onShelfTrackClick?.invoke(it) }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            
            val hasArtwork = !collectionDetails?.artworkUrl.isNullOrBlank() && !isLoading && error == null
            val targetOnBackground = MaterialTheme.colorScheme.onBackground
            val usePodcastPortraitScrim = isPodcast && !isWideOrLandscape && hasArtwork
            val topBarTint = if (usePodcastPortraitScrim) {
                androidx.compose.ui.graphics.lerp(
                    start = Color.White,
                    stop = targetOnBackground,
                    fraction = (titleAlpha * 2f).coerceIn(0f, 1f)
                )
            } else {
                targetOnBackground
            }

            if (usePodcastPortraitScrim) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(minHeaderHeight + 20.dp)
                        .graphicsLayer { alpha = 1f - titleAlpha }
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.65f),
                                    Color.Black.copy(alpha = 0.35f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(minHeaderHeight)
                    .graphicsLayer { alpha = titleAlpha }
                    .background(MaterialTheme.colorScheme.background)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(minHeaderHeight)
                    .padding(top = topSafeArea, start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(imageVector = AppIcons.ArrowLeft, contentDescription = "Back", tint = topBarTint)
                }
                
                Text(
                    text = collectionDetails?.title ?: "",
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = topBarTint,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .weight(1f)
                        .graphicsLayer { alpha = titleAlpha },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (canSortCollection) {
                    Box {
                        IconButton(onClick = { if (!isSorting) showSortMenu = true }) {
                            if (isSorting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = topBarTint
                                )
                            } else {
                                Box(
                                    modifier = Modifier.size(28.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = AppIcons.ArrowUpDown,
                                        contentDescription = "Sort",
                                        tint = topBarTint
                                    )
                                    if (hasActiveSort) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                }
                            }
                        }

                        CollectionSortDropdownMenu(
                            expanded = showSortMenu && !isSorting,
                            sortOptions = sortOptions,
                            onSelectSort = { optionId ->
                                showSortMenu = false
                                onSelectSort?.invoke(optionId)
                            },
                            onDismiss = { showSortMenu = false }
                        )
                    }
                }

                IconButton(onClick = onMoreOptions) {
                    Icon(imageVector = AppIcons.MoreVertical, contentDescription = "More", tint = topBarTint)
                }
            }

            HorizontalDivider(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = minHeaderHeight)
                    .graphicsLayer { alpha = titleAlpha },
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            )
        }
    }
}

@Composable
private fun CollectionSortDropdownMenu(
    expanded: Boolean,
    sortOptions: List<CollectionSortOption>,
    onSelectSort: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AppDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        sortOptions.forEach { option ->
            AppDropdownMenuItem(
                label = option.label,
                isSelected = option.isSelected,
                onClick = { onSelectSort(option.id) }
            )
        }
    }
}

@Composable
fun CollectionInfoSection(
    details: CollectionDetails, 
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onDownloadAll: () -> Unit,
    isSaved: Boolean = false,
    onToggleSave: () -> Unit = {},
    type: String = "playlist",
    downloadState: CollectionDownloadUiState = CollectionDownloadUiState(),
    isDownloadEnqueuing: Boolean = false,
    onNavigateToCollection: ((type: String, id: String, title: String?, subtitle: String?, artworkUrl: String?) -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
    onCreatorClick: ((CollectionCreator) -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 0.dp, bottom = 16.dp)
    ) {
        Text(
            text = details.title,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )

        val albumArtists = details.artists.normalizedArtistCredits()
        val creator = details.creator
        val navigableCreator = creator?.takeIf { !it.id.isNullOrBlank() }

        val navigableAuthorName = when {
            albumArtists.isNotEmpty() -> albumArtists.joinToString(", ") { it.name }
            navigableCreator != null -> navigableCreator.name
            else -> null
        }
        val rawNavigableAvatarUrl = when {
            albumArtists.size == 1 -> details.creatorAvatarUrl?.takeIf { it.isNotBlank() }
            navigableCreator != null -> navigableCreator.avatarUrl?.takeIf { it.isNotBlank() }
            else -> null
        }
        val navigableAvatarArtistId = when {
            albumArtists.size == 1 -> albumArtists.first().id
            navigableCreator != null -> navigableCreator.id
            else -> null
        }
        val navigableAvatarUrl = rememberResolvedArtistAvatarUrl(
            artistId = navigableAvatarArtistId,
            fallbackUrl = rawNavigableAvatarUrl,
            preferRemoteArtistAvatar = false
        )
        val navigableIsUserProfile = when {
            albumArtists.size == 1 -> albumArtists.first().isUserProfile
            navigableCreator != null -> navigableCreator.isUserProfile
            else -> details.creatorIsUserProfile
        }

        if (navigableAuthorName != null) {
            Row(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clip(ShapeSm)
                    .clickable(enabled = onArtistClick != null || onCreatorClick != null) {
                        if (navigableCreator != null && albumArtists.isEmpty()) {
                            onCreatorClick?.invoke(navigableCreator) ?: onArtistClick?.invoke()
                        } else {
                            onArtistClick?.invoke()
                        }
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (navigableAvatarUrl != null) {
                    MediaArtwork(
                        imageUrl = navigableAvatarUrl,
                        contentDescription = navigableAuthorName,
                        trackType = if (navigableIsUserProfile) "user_profile" else "artist",
                        contentScale = ContentScale.Crop,
                        quality = ArtworkQuality.THUMBNAIL,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                    )
                }
                Text(
                    text = navigableAuthorName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = AppIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            val metadataSummary = buildCollectionSecondaryMetadata(type = type, details = details)

            if (metadataSummary.isNotBlank()) {
                Text(
                    text = metadataSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        } else {
            val rawFallbackAuthor = creator?.name?.takeIf { it.isNotBlank() } ?: details.subtitle.takeIf { it.isNotBlank() }
            val cleanFallbackAuthor = rawFallbackAuthor?.trim()?.takeUnless { label ->
                label.equals("Unknown", ignoreCase = true) ||
                    label.equals("Unknown Artist", ignoreCase = true) ||
                    label.equals("Unknown Creator", ignoreCase = true)
            }
            val mergedSummary = buildCollectionSecondaryMetadata(
                type = type,
                details = details,
                fallbackAuthor = cleanFallbackAuthor
            )

            if (mergedSummary.isNotBlank()) {
                val fallbackAvatarUrl = (creator?.avatarUrl ?: details.creatorAvatarUrl)?.takeIf { it.isNotBlank() }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (fallbackAvatarUrl != null) {
                        MediaArtwork(
                            imageUrl = fallbackAvatarUrl,
                            contentDescription = cleanFallbackAuthor ?: details.title,
                            trackType = if (details.creatorIsUserProfile) "user_profile" else "artist",
                            contentScale = ContentScale.Crop,
                            quality = ArtworkQuality.THUMBNAIL,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                        )
                    }
                    Text(
                        text = mergedSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        details.description?.takeIf { it.isNotBlank() }?.let { desc ->
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(
                onClick = onPlayAll,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = ShapeFull,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onBackground)
            ) {
                Icon(imageVector = AppIcons.Play, contentDescription = "Play", tint = MaterialTheme.colorScheme.background)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Play", color = MaterialTheme.colorScheme.background, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            
            IconButton(
                onClick = onShufflePlay,
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Icon(imageVector = AppIcons.Shuffle, contentDescription = "Shuffle", tint = MaterialTheme.colorScheme.onBackground)
            }

            IconButton(
                onClick = onToggleSave,
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Icon(
                    imageVector = if (isSaved) AppIcons.BookmarkFilled else AppIcons.Bookmark,
                    contentDescription = "Save",
                    tint = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                )
            }

            IconButton(
                onClick = onDownloadAll,
                enabled = details.tracks.isNotEmpty() && !isDownloadEnqueuing,
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .semantics {
                        contentDescription = "Collection downloads"
                        stateDescription = if (isDownloadEnqueuing) "Preparing downloads" else downloadState.label ?: "Not downloaded"
                    }
            ) {
                if (isDownloadEnqueuing) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                } else if (downloadState.status == "DOWNLOADING") {
                    val progress = downloadState.progress ?: 0f
                    if (progress > 0f) {
                        CircularProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                } else {
                    Icon(
                        imageVector = when {
                            downloadState.isComplete -> AppIcons.Check
                            downloadState.status == "PAUSED" -> AppIcons.Pause
                            downloadState.status == "FAILED" -> AppIcons.AlertCircle
                            else -> AppIcons.ArrowDownToLine
                        },
                        contentDescription = when {
                            downloadState.isComplete -> "Downloaded"
                            downloadState.status == "PAUSED" -> "Resume downloads"
                            downloadState.status == "FAILED" -> "Retry downloads"
                            downloadState.status == "PENDING" -> "Downloads queued"
                            else -> "Download"
                        },
                        tint = when {
                            downloadState.isComplete -> MaterialTheme.colorScheme.primary
                            downloadState.status == "FAILED" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onBackground
                        }
                    )
                }
            }
        }
        val downloadLabel = if (isDownloadEnqueuing) "Preparing downloads" else downloadState.label
        downloadLabel?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = if (downloadState.status == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}


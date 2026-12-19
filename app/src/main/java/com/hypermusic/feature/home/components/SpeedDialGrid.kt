package com.hypermusic.feature.home.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.components.AnimatedEQ
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.Pin
import com.hypermusic.core.designsystem.icon.Play
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.rememberCardBackdropColors
import com.hypermusic.feature.shared.components.ShelfSectionHeader
import com.hypermusic.feature.shared.utils.MediaActionHandler

private val SpeedDialBottomScrim = Brush.verticalGradient(
    0.38f to Color.Transparent,
    0.68f to Color.Black.copy(alpha = 0.54f),
    1.00f to Color.Black.copy(alpha = 0.86f)
)

private val ArtistBackdropFallback = Color(0xFF282020)

internal sealed interface SpeedDialGridSlot {
    data class Media(val item: Track) : SpeedDialGridSlot
    data object DiceMix : SpeedDialGridSlot
}

internal fun speedDialColumnsForWidth(screenWidth: Dp): Int = if (screenWidth < 600.dp) 3 else 5

internal fun speedDialMaxRowsForWidth(screenWidth: Dp): Int = if (screenWidth < 600.dp) 3 else 2

internal fun snapSpeedDialMediaCount(
    totalMedia: Int,
    pinnedCount: Int,
    columns: Int,
    maxRows: Int,
    maxItems: Int = 26
): Int {
    if (totalMedia <= 0 || columns <= 0 || maxRows <= 0 || maxItems <= 0) return 0
    val safePins = pinnedCount.coerceIn(0, maxItems)
    val pageCapacity = columns * maxRows
    val maxAutoDisplay = (2 * pageCapacity - 1).coerceAtMost(maxItems)
    val poolCap = if (safePins > maxAutoDisplay) {
        minOf(maxItems, totalMedia)
    } else {
        minOf(maxAutoDisplay, totalMedia)
    }
    if (poolCap <= safePins) return poolCap

    val maxPages = (poolCap + 1) / pageCapacity
    for (pages in maxPages downTo 1) {
        val fullPageMedia = pages * pageCapacity - 1
        if (fullPageMedia in safePins..poolCap) {
            return fullPageMedia
        }
    }

    val maxSlots = poolCap + 1
    val snappedRowMedia = maxSlots - (maxSlots % columns) - 1
    if (snappedRowMedia >= maxOf(1, safePins) && snappedRowMedia <= poolCap) {
        return snappedRowMedia
    }

    return poolCap
}

internal fun buildSpeedDialPages(
    mediaItems: List<Track>,
    columns: Int,
    maxRows: Int
): List<List<SpeedDialGridSlot>> {
    if (mediaItems.isEmpty() || columns <= 0 || maxRows <= 0) return emptyList()
    val pageCapacity = columns * maxRows
    val firstPageMediaLimit = (pageCapacity - 1).coerceAtLeast(1)
    val firstPage = buildList(minOf(mediaItems.size, firstPageMediaLimit) + 1) {
        mediaItems.take(firstPageMediaLimit).forEach { add(SpeedDialGridSlot.Media(it)) }
        add(SpeedDialGridSlot.DiceMix)
    }
    val remaining = mediaItems.drop(firstPageMediaLimit)
    if (remaining.isEmpty()) return listOf(firstPage)

    return buildList {
        add(firstPage)
        remaining.chunked(pageCapacity).forEach { chunk ->
            add(chunk.map { SpeedDialGridSlot.Media(it) })
        }
    }
}

@Composable
internal fun SpeedDialSection(
    shelf: BrowseShelf,
    pinnedIds: Set<String>,
    playerRepository: PlayerRepository,
    onTrackClick: (Track) -> Unit,
    onPlayClick: (Track) -> Unit,
    onMoreClick: (Track) -> Unit,
    onDiceClick: (List<Track>) -> Unit,
    modifier: Modifier = Modifier
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val displayItems = remember(shelf.items) { shelf.items.distinctBy { it.id } }
    val columns = remember(screenWidth) { speedDialColumnsForWidth(screenWidth) }
    val maxRows = remember(screenWidth) { speedDialMaxRowsForWidth(screenWidth) }
    val mediaItems = remember(displayItems, pinnedIds, columns, maxRows) {
        val pinnedCount = displayItems.count { it.id in pinnedIds }
        val snappedCount = snapSpeedDialMediaCount(
            totalMedia = displayItems.size,
            pinnedCount = pinnedCount,
            columns = columns,
            maxRows = maxRows
        )
        displayItems.take(snappedCount)
    }
    val pages = remember(mediaItems, columns, maxRows) {
        buildSpeedDialPages(mediaItems = mediaItems, columns = columns, maxRows = maxRows)
    }
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })

    Column(modifier = modifier.padding(bottom = 16.dp)) {
        ShelfSectionHeader(
            title = shelf.title,
            trailingContent = if (pages.size > 1) {
                {
                    SpeedDialPageIndicator(
                        pageCount = pages.size,
                        currentPageProvider = { pagerState.currentPage }
                    )
                }
            } else null
        )

        SpeedDialGrid(
            pages = pages,
            columns = columns,
            pagerState = pagerState,
            pinnedIds = pinnedIds,
            playerRepository = playerRepository,
            onTileClick = onTrackClick,
            onTilePlayClick = onPlayClick,
            onTileLongClick = onMoreClick,
            onDiceClick = { onDiceClick(mediaItems) }
        )
    }
}

@Composable
internal fun SpeedDialGrid(
    pages: List<List<SpeedDialGridSlot>>,
    columns: Int,
    pagerState: PagerState,
    pinnedIds: Set<String>,
    playerRepository: PlayerRepository,
    onTileClick: (Track) -> Unit,
    onTilePlayClick: ((Track) -> Unit)?,
    onTileLongClick: ((Track) -> Unit)?,
    onDiceClick: () -> Unit
) {
    if (pages.isEmpty()) return

    LaunchedEffect(pages.size) {
        if (pagerState.currentPage >= pages.size) {
            pagerState.scrollToPage(pages.lastIndex)
        }
    }

    // Collect without delegating in this scope so only affected tiles recompose on playback updates.
    val currentTrackState = playerRepository.currentTrack.collectAsState()
    val isPlayingState = playerRepository.isPlaying.collectAsState()
    val currentTrackIdProvider = remember(currentTrackState) { { currentTrackState.value?.id } }
    val isPlayingProvider = remember(isPlayingState) { { isPlayingState.value } }

    val maxRowsInPager = remember(pages, columns) {
        pages.maxOfOrNull { pageItems -> (pageItems.size + columns - 1) / columns } ?: 1
    }

    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 1,
        key = { pageIndex -> "speed_dial_page_$pageIndex" },
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) { pageIndex ->
        val pageItems = pages.getOrElse(pageIndex) { emptyList() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (rowIndex in 0 until maxRowsInPager) {
                val rowStart = rowIndex * columns
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    for (colIndex in 0 until columns) {
                        val itemIndex = rowStart + colIndex
                        when (val slot = pageItems.getOrNull(itemIndex)) {
                            is SpeedDialGridSlot.Media -> {
                                val item = slot.item
                                key(item.id) {
                                    SpeedDialTile(
                                        item = item,
                                        isPinned = item.id in pinnedIds,
                                        currentTrackIdProvider = currentTrackIdProvider,
                                        isPlayingProvider = isPlayingProvider,
                                        onClick = { onTileClick(item) },
                                        onPlayClick = onTilePlayClick?.let { handler -> { handler(item) } },
                                        onLongClick = onTileLongClick?.let { handler -> { handler(item) } },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            SpeedDialGridSlot.DiceMix -> {
                                key("speed_dial_dice") {
                                    SpeedDialQuickMixTile(
                                        onClick = onDiceClick,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            null -> {
                                Spacer(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SpeedDialPageIndicator(
    pageCount: Int,
    currentPageProvider: () -> Int,
    modifier: Modifier = Modifier
) {
    if (pageCount <= 1) return
    val currentPage = currentPageProvider()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(pageCount) { index ->
            val isSelected = index == currentPage
            val dotScale by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0.72f,
                animationSpec = tween(durationMillis = 180),
                label = "SpeedDialIndicatorScale"
            )
            Box(
                modifier = Modifier
                    .size(width = if (isSelected) 16.dp else 6.dp, height = 6.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    )
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                        alpha = dotScale
                    }
            )
        }
    }
}

@Composable
private fun SpeedDialQuickMixTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val backdropColors = remember(
        colorScheme.primaryContainer,
        colorScheme.surfaceVariant,
        colorScheme.tertiaryContainer
    ) {
        listOf(colorScheme.primaryContainer, colorScheme.surfaceVariant, colorScheme.tertiaryContainer)
    }
    val pipColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(ShapeSm)
            .drawWithCache {
                val backdropBrush = Brush.linearGradient(
                    colors = backdropColors,
                    start = Offset(size.width, 0f),
                    end = Offset(0f, size.height)
                )
                onDrawBehind { drawRect(brush = backdropBrush) }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                role = Role.Button,
                onClickLabel = "Quick mix",
                onClick = onClick
            )
    ) {
        Canvas(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = (-6).dp)
                .fillMaxSize(0.56f)
        ) {
            val center = size.minDimension / 2f
            val spacing = size.minDimension * 0.27f
            val pipRadius = size.minDimension * 0.085f
            drawCircle(pipColor, pipRadius, Offset(center - spacing, center - spacing))
            drawCircle(pipColor, pipRadius, Offset(center, center))
            drawCircle(pipColor, pipRadius, Offset(center + spacing, center + spacing))
        }

        Text(
            text = "Quick mix",
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 7.dp, end = 7.dp, bottom = 6.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeedDialTile(
    item: Track,
    isPinned: Boolean,
    currentTrackIdProvider: () -> String?,
    isPlayingProvider: () -> Boolean,
    onClick: () -> Unit,
    onPlayClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val isArtist = MediaActionHandler.isArtist(item) || MediaActionHandler.isUserProfile(item)
    val isCollection = MediaActionHandler.isAlbum(item) ||
        MediaActionHandler.isPlaylist(item) ||
        MediaActionHandler.isPodcastShow(item)
    val showQuickPlay = onPlayClick != null && (isCollection || (isArtist && item.radioEndpoint != null))

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(ShapeSm)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .semantics {
                if (currentTrackIdProvider() == item.id) {
                    stateDescription = if (isPlayingProvider()) "Playing" else "Current track, paused"
                }
            }
    ) {
        if (isArtist) {
            val context = LocalContext.current
            val backdropColors = rememberCardBackdropColors(
                context = context,
                imageUrl = item.artwork,
                defaultBackground = ArtistBackdropFallback
            )
            val backdropBrush = remember(backdropColors.selectedQueueChip, backdropColors.gradientDark) {
                Brush.verticalGradient(
                    listOf(backdropColors.selectedQueueChip, backdropColors.gradientDark)
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind { drawRect(brush = backdropBrush) }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = SpeedDialBottomScrim)
                    }
            ) {
                MediaArtwork(
                    imageUrl = item.artwork,
                    contentDescription = item.title,
                    trackType = if (item.trackType == "user_profile") "user_profile" else "artist",
                    isDeviceLocal = item.isDeviceLocal,
                    contentScale = ContentScale.Crop,
                    quality = ArtworkQuality.CARD,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .fillMaxWidth(0.56f)
                        .aspectRatio(1f)
                        .clip(CircleShape)
                )
            }
        } else {
            MediaArtwork(
                imageUrl = item.artwork,
                contentDescription = item.title,
                trackType = item.trackType,
                isDeviceLocal = item.isDeviceLocal,
                contentScale = ContentScale.Crop,
                quality = ArtworkQuality.CARD,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = SpeedDialBottomScrim)
                    }
            )
        }

        SpeedDialActiveStateOverlay(
            itemId = item.id,
            currentTrackIdProvider = currentTrackIdProvider,
            isPlayingProvider = isPlayingProvider,
            modifier = Modifier.matchParentSize()
        )

        if (isPinned) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.Pin,
                    contentDescription = "Pinned",
                    tint = Color.White,
                    modifier = Modifier.size(11.dp)
                )
            }
        }

        Text(
            text = item.title,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(
                    start = 7.dp,
                    bottom = 6.dp,
                    end = if (showQuickPlay) 36.dp else 7.dp
                )
        )

        if (showQuickPlay) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(38.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = false, radius = 19.dp),
                        role = Role.Button,
                        onClick = { onPlayClick?.invoke() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.48f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.Play,
                        contentDescription = "Play ${item.title}",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedDialActiveStateOverlay(
    itemId: String,
    currentTrackIdProvider: () -> String?,
    isPlayingProvider: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val isCurrentTrack by remember(itemId, currentTrackIdProvider) {
        derivedStateOf { currentTrackIdProvider() == itemId }
    }
    if (!isCurrentTrack) return

    val isPlaying by remember(isPlayingProvider) {
        derivedStateOf { isPlayingProvider() }
    }
    Box(
        modifier = modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, ShapeSm)
    ) {
        AnimatedEQ(
            isPlaying = isPlaying,
            color = Color.White,
            modifier = Modifier.matchParentSize()
        )
    }
}

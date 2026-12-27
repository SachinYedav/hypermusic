package com.hypermusic.feature.shared.components

import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.QueuePlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.data.local.entity.DownloadQueueEntity
import com.hypermusic.core.designsystem.components.AnimatedEQ
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.MediaMoreButton
import com.hypermusic.core.designsystem.components.MediaSubtitleText
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.*
import com.hypermusic.core.designsystem.theme.DarkGreen
import com.hypermusic.core.designsystem.theme.LightGreen
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.designsystem.theme.ShapeXs
import com.hypermusic.core.model.AUTO_MIX_ID_PREFIX
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.feature.shared.utils.MediaActionHandler
import org.koin.compose.koinInject

@Composable
fun FeedCarousel(
    shelf: BrowseShelf,
    onTrackClick: (Track) -> Unit,
    modifier: Modifier = Modifier,
    onMoreClick: ((Track) -> Unit)? = null,
    onPlayAll: ((List<Track>) -> Unit)? = null,
    onBannerPlayClick: ((Track) -> Unit)? = null,
    onShelfMoreClick: ((BrowseShelf) -> Unit)? = null,
    onArtistHeaderClick: ((BrowseShelf) -> Unit)? = null,
    onAutoMixClick: ((seedTrackId: String) -> Unit)? = null,
    onAutoMixLongClick: ((seedTrackId: String) -> Unit)? = null,
    playerRepository: PlayerRepository = koinInject(),
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository = koinInject()
) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.dp

    val isArtistCarousel = remember(shelf.items) {
        shelf.items.isNotEmpty() && shelf.items.all { MediaActionHandler.isArtist(it) || MediaActionHandler.isUserProfile(it) }
    }

    val isCompactGrid = remember(shelf.type, shelf.items, isArtistCarousel) {
        shelf.type != "chart_artists" &&
            shelf.type != "hero_cards" &&
            !isArtistCarousel &&
            shelf.items.isNotEmpty() &&
            shelf.items.all {
                it.trackType in listOf("song", "video", "podcast_episode", "device_local", null)
            } &&
            shelf.items.none {
                MediaActionHandler.isPodcastShow(it) ||
                    MediaActionHandler.isUserProfile(it) ||
                    it.trackType == "playlist" ||
                    it.trackType == "album" ||
                    MediaActionHandler.isGenre(it)
            } &&
            (shelf.items.any { it.trackType == "song" || it.trackType == null || it.trackType == "device_local" } || shelf.type == "grid")
    }

    val isPlayableShelf = remember(shelf.id, shelf.type, shelf.items) {
        shelf.id != "local_keep_listening" &&
        shelf.type != "collection_cards" &&
        shelf.type != "banner_cards" &&
        shelf.type != "chart_artists" &&
        shelf.items.isNotEmpty() && shelf.items.all {
            it.trackType == "song" || it.trackType == "video" || MediaActionHandler.isPodcastEpisode(it) || it.trackType == "device_local" || it.trackType == null
        } && shelf.items.none { MediaActionHandler.isGenre(it) || MediaActionHandler.isUserProfile(it) }
    }

    val displayItems = remember(shelf.items) {
        shelf.items.distinctBy { it.id }
    }

    Column(modifier = modifier.padding(bottom = 16.dp)) {
        FeedCarouselHeader(
            title = shelf.title,
            moreEndpoint = shelf.moreEndpoint,
            isPlayableShelf = isPlayableShelf,
            shelf = shelf,
            onShelfMoreClick = onShelfMoreClick,
            onArtistHeaderClick = onArtistHeaderClick,
            onPlayAll = onPlayAll
        )

        when {
            shelf.type == "collection_cards" -> {
                CollectionCardsCarousel(
                    shelfId = shelf.id,
                    displayItems = displayItems,
                    screenWidth = screenWidth,
                    onTrackClick = onTrackClick,
                    onMoreClick = onMoreClick,
                    onAutoMixClick = onAutoMixClick,
                    onAutoMixLongClick = onAutoMixLongClick,
                    playerRepository = playerRepository,
                    downloadRepository = downloadRepository
                )
            }
            shelf.type == "hero_cards" -> {
                HeroCardsCarousel(
                    displayItems = displayItems,
                    screenWidth = screenWidth,
                    playerRepository = playerRepository,
                    downloadRepository = downloadRepository,
                    onTrackClick = onTrackClick,
                    onMoreClick = onMoreClick
                )
            }
            shelf.type == "banner_cards" -> {
                BannerCardsCarousel(
                    displayItems = displayItems,
                    screenWidth = screenWidth,
                    onCardClick = onTrackClick,
                    onPlayClick = { item ->
                        if (onBannerPlayClick != null) {
                            onBannerPlayClick(item)
                        } else {
                            val playable = MediaActionHandler.filterPlayableTracks(item.previewTracks.orEmpty())
                            if (playable.isNotEmpty()) {
                                playerRepository.playTracks(
                                    playable,
                                    source = PlaybackSource(PlaybackSource.Kind.SHELF, item.title, item.id),
                                    requireOfflineWhenDisconnected = true
                                )
                            }
                        }
                    }
                )
            }
            shelf.type == "chart_artists" -> {
                ChartArtistsGrid(
                    displayItems = displayItems,
                    screenWidth = screenWidth,
                    onTrackClick = onTrackClick,
                    onMoreClick = onMoreClick
                )
            }
            isCompactGrid -> {
                CompactTracksGrid(
                    displayItems = displayItems,
                    screenWidth = screenWidth,
                    playerRepository = playerRepository,
                    downloadRepository = downloadRepository,
                    onTrackClick = onTrackClick,
                    onMoreClick = onMoreClick
                )
            }
            else -> {
                StandardTracksCarousel(
                    displayItems = displayItems,
                    playerRepository = playerRepository,
                    downloadRepository = downloadRepository,
                    onTrackClick = onTrackClick,
                    onMoreClick = onMoreClick
                )
            }
        }
    }
}

@Composable
internal fun ShelfSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            ),
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        trailingContent?.invoke()
    }
}

@Composable
private fun FeedCarouselHeader(
    title: String,
    moreEndpoint: String?,
    isPlayableShelf: Boolean,
    shelf: BrowseShelf,
    onShelfMoreClick: ((BrowseShelf) -> Unit)?,
    onArtistHeaderClick: ((BrowseShelf) -> Unit)?,
    onPlayAll: ((List<Track>) -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (shelf.headerArtist != null) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(ShapeSm)
                    .clickable(enabled = onArtistHeaderClick != null) {
                        onArtistHeaderClick?.invoke(shelf)
                    }
                    .padding(end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                ) {
                    MediaArtwork(
                        imageUrl = shelf.headerArtworkUrl,
                        contentDescription = title,
                        trackType = "artist",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    shelf.headerSubtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                ),
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val showAllAction: (() -> Unit)? = when {
                !moreEndpoint.isNullOrEmpty() && onShelfMoreClick != null -> ({ onShelfMoreClick(shelf) })
                shelf.headerArtist != null && onArtistHeaderClick != null -> ({ onArtistHeaderClick(shelf) })
                else -> null
            }

            if (showAllAction != null) {
                TextButton(
                    onClick = showAllAction,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = "Show all",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (isPlayableShelf && onPlayAll != null) {
                TextButton(
                    onClick = {
                        val playableTracks = shelf.items.filter {
                            MediaActionHandler.isPlayable(it)
                        }
                        if (playableTracks.isNotEmpty()) {
                            onPlayAll(playableTracks)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = "Play all",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    }
}

private val SINGLE_SHELF_CARD_MAX_WIDTH = 480.dp

@Composable
private fun SingleShelfCardBox(
    content: @Composable (Modifier) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        content(
            Modifier
                .widthIn(max = SINGLE_SHELF_CARD_MAX_WIDTH)
                .fillMaxWidth()
        )
    }
}

@Composable
private fun CollectionCardsCarousel(
    shelfId: String,
    displayItems: List<Track>,
    screenWidth: Dp,
    onTrackClick: (Track) -> Unit,
    onMoreClick: ((Track) -> Unit)?,
    onAutoMixClick: ((seedTrackId: String) -> Unit)?,
    onAutoMixLongClick: ((seedTrackId: String) -> Unit)?,
    playerRepository: PlayerRepository,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository
) {
    val isMixShelf = shelfId == "home_mixed_for_you"

    fun playMixCard(mixTrack: Track) {
        val endpoint = mixTrack.radioEndpoint
        val tracks = MediaActionHandler.filterPlayableTracks(mixTrack.previewTracks.orEmpty())
        if (tracks.isNotEmpty()) {
            playerRepository.playTracks(
                tracks,
                source = PlaybackSource(PlaybackSource.Kind.MIX, mixTrack.title, mixTrack.id),
                requireOfflineWhenDisconnected = true
            )
        } else if (endpoint != null) {
            playerRepository.startMix(mixTrack.title, endpoint, null, fallbackTracks = tracks)
        }
    }

    if (displayItems.size == 1) {
        val item = displayItems.first()
        SingleShelfCardBox { cardModifier ->
            CollectionCarouselCardItem(
                collectionTrack = item,
                isMixShelf = isMixShelf,
                onPlayMixCard = ::playMixCard,
                onAutoMixClick = onAutoMixClick,
                onAutoMixLongClick = onAutoMixLongClick,
                onTrackClick = onTrackClick,
                onMoreClick = onMoreClick,
                playerRepository = playerRepository,
                downloadRepository = downloadRepository,
                modifier = cardModifier
            )
        }
    } else {
        val cardWidth = minOf(screenWidth * 0.82f, 320.dp)
        val reservedPreviewSlots = remember(displayItems) {
            displayItems.maxOf { (it.previewTracks?.size ?: 0).coerceAtMost(3) }
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = displayItems,
                key = { "collection_card_${it.id}" }
            ) { collectionTrack ->
                CollectionCarouselCardItem(
                    collectionTrack = collectionTrack,
                    isMixShelf = isMixShelf,
                    reservedPreviewSlots = reservedPreviewSlots,
                    onPlayMixCard = ::playMixCard,
                    onAutoMixClick = onAutoMixClick,
                    onAutoMixLongClick = onAutoMixLongClick,
                    onTrackClick = onTrackClick,
                    onMoreClick = onMoreClick,
                    playerRepository = playerRepository,
                    downloadRepository = downloadRepository,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    }
}

@Composable
private fun CollectionCarouselCardItem(
    collectionTrack: Track,
    isMixShelf: Boolean,
    onPlayMixCard: (Track) -> Unit,
    onAutoMixClick: ((seedTrackId: String) -> Unit)?,
    onAutoMixLongClick: ((seedTrackId: String) -> Unit)?,
    onTrackClick: (Track) -> Unit,
    onMoreClick: ((Track) -> Unit)?,
    playerRepository: PlayerRepository,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository,
    modifier: Modifier = Modifier,
    reservedPreviewSlots: Int = 0
) {
    CollectionPreviewCard(
        collection = collectionTrack,
        modifier = modifier,
        reservedPreviewSlots = reservedPreviewSlots,
        onCardClick = {
            when {
                isMixShelf && collectionTrack.id.startsWith(AUTO_MIX_ID_PREFIX) -> {
                    onAutoMixClick?.invoke(collectionTrack.id.removePrefix(AUTO_MIX_ID_PREFIX))
                        ?: onPlayMixCard(collectionTrack)
                }
                isMixShelf -> onPlayMixCard(collectionTrack)
                else -> onTrackClick(collectionTrack)
            }
        },
        onCardLongClick = when {
            isMixShelf && collectionTrack.id.startsWith(AUTO_MIX_ID_PREFIX) && onAutoMixLongClick != null -> {
                { onAutoMixLongClick.invoke(collectionTrack.id.removePrefix(AUTO_MIX_ID_PREFIX)) }
            }
            !isMixShelf && onMoreClick != null -> {
                { onMoreClick.invoke(collectionTrack) }
            }
            else -> null
        },
        onPlayAllClick = {
            if (isMixShelf) {
                onPlayMixCard(collectionTrack)
            } else {
                val kind = when {
                    MediaActionHandler.isPodcastShow(collectionTrack) -> PlaybackSource.Kind.SHOW
                    collectionTrack.trackType == "album" -> PlaybackSource.Kind.ALBUM
                    else -> PlaybackSource.Kind.PLAYLIST
                }
                val previewFallback = MediaActionHandler.filterPlayableTracks(collectionTrack.previewTracks.orEmpty())
                    .takeIf { it.isNotEmpty() }
                playerRepository.queueCollection(
                    source = PlaybackSource(kind, collectionTrack.title, collectionTrack.id),
                    placement = QueuePlacement.PLAY,
                    fallbackTracks = previewFallback,
                    requireOfflineWhenDisconnected = true
                )
            }
        },
        onTrackClick = { track, list ->
            val playable = MediaActionHandler.filterPlayableTracks(
                if (isMixShelf) (collectionTrack.previewTracks ?: list) else list
            )
            val index = playable.indexOfFirst { it === track }
            val source = if (isMixShelf) {
                PlaybackSource(PlaybackSource.Kind.MIX, collectionTrack.title, collectionTrack.id)
            } else {
                PlaybackSource(PlaybackSource.Kind.PREVIEW, collectionTrack.title, collectionTrack.id)
            }
            if (index != -1) {
                playerRepository.playTracks(playable, index, source, requireOfflineWhenDisconnected = true)
            } else if (MediaActionHandler.isPlayable(track)) {
                playerRepository.playTracks(listOf(track), source = source, requireOfflineWhenDisconnected = true)
            }
        },
        onTrackMoreClick = { track ->
            onMoreClick?.invoke(track)
        },
        resolveTrackState = { track ->
            val isCurrentTrack by rememberIsCurrentTrack(track.id, playerRepository)
            val entry by rememberDownloadEntry(track.id, downloadRepository)
            val isPlaying = if (isCurrentTrack) {
                val playing by playerRepository.isPlaying.collectAsState()
                playing
            } else false
            PreviewTrackUiState(
                isCurrentTrack = isCurrentTrack,
                isPlaying = isPlaying,
                downloadProgress = entry?.progress?.div(100f),
                downloadStatus = entry?.status
            )
        }
    )
}

@Composable
private fun BannerCardsCarousel(
    displayItems: List<Track>,
    screenWidth: Dp,
    onCardClick: (Track) -> Unit,
    onPlayClick: (Track) -> Unit
) {
    if (displayItems.size == 1) {
        val item = displayItems.first()
        SingleShelfCardBox { cardModifier ->
            BannerCard(
                item = item,
                onCardClick = { onCardClick(item) },
                onPlayClick = { onPlayClick(item) },
                modifier = cardModifier
            )
        }
    } else {
        val cardWidth = minOf(screenWidth * 0.86f, 340.dp)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = displayItems,
                key = { "banner_card_${it.id}" }
            ) { item ->
                BannerCard(
                    item = item,
                    onCardClick = { onCardClick(item) },
                    onPlayClick = { onPlayClick(item) },
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    }
}

@Composable
private fun BannerCard(
    item: Track,
    onCardClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artworkUrls = remember(item.previewTracks, item.artwork) {
        item.previewTracks.orEmpty()
            .mapNotNull { it.artwork?.takeIf(String::isNotBlank) }
            .distinct()
            .take(4)
    }
    val heroArtwork = item.artwork?.takeIf { it.isNotBlank() } ?: artworkUrls.firstOrNull()
    FeatureBannerCard(
        title = item.title,
        subtitle = item.artist,
        artworkUrls = artworkUrls,
        heroArtwork = heroArtwork,
        onCardClick = onCardClick,
        onActionClick = onPlayClick,
        modifier = modifier,
        fallbackTrackType = item.trackType,
        clickLabel = "Open ${item.title}",
        actionContentDescription = "Play ${item.title}"
    )
}

private val HeroCardTopScrim = Brush.verticalGradient(
    0.00f to Color.Black.copy(alpha = 0.72f),
    0.28f to Color.Black.copy(alpha = 0.42f),
    0.54f to Color.Transparent
)

@Composable
private fun HeroCardsCarousel(
    displayItems: List<Track>,
    screenWidth: Dp,
    playerRepository: PlayerRepository,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository,
    onTrackClick: (Track) -> Unit,
    onMoreClick: ((Track) -> Unit)?
) {
    if (displayItems.size == 1) {
        val item = displayItems.first()
        SingleShelfCardBox { cardModifier ->
            HeroTrackCard(
                track = item,
                playerRepository = playerRepository,
                downloadRepository = downloadRepository,
                onClick = { onTrackClick(item) },
                onMoreClick = onMoreClick,
                modifier = cardModifier
            )
        }
    } else {
        val cardWidth = minOf(screenWidth * 0.86f, 340.dp)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = displayItems,
                key = { "hero_card_${it.id}" }
            ) { track ->
                HeroTrackCard(
                    track = track,
                    playerRepository = playerRepository,
                    downloadRepository = downloadRepository,
                    onClick = { onTrackClick(track) },
                    onMoreClick = onMoreClick,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HeroTrackCard(
    track: Track,
    playerRepository: PlayerRepository,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository,
    onClick: () -> Unit,
    onMoreClick: ((Track) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val isCurrentTrack by rememberIsCurrentTrack(track.id, playerRepository)
    val isPlaying = if (isCurrentTrack) {
        val playing by playerRepository.isPlaying.collectAsState()
        playing
    } else false
    val subtitleText = track.subtitleOverride?.takeIf { it.isNotBlank() } ?: track.artist

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(ShapeLg)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                onClick = onClick,
                onLongClick = onMoreClick?.let { callback -> { callback(track) } }
            )
            .then(
                if (isCurrentTrack) {
                    Modifier.semantics {
                        stateDescription = if (isPlaying) "Playing" else "Current track, paused"
                    }
                } else {
                    Modifier
                }
            )
    ) {
        MediaArtwork(
            imageUrl = track.artwork,
            contentDescription = track.title,
            trackType = track.trackType,
            isDeviceLocal = track.isDeviceLocal,
            contentScale = ContentScale.Crop,
            quality = ArtworkQuality.HERO,
            modifier = Modifier.fillMaxSize()
        )

        if (isCurrentTrack) {
            AnimatedEQ(
                isPlaying = isPlaying,
                color = Color.White,
                modifier = Modifier.matchParentSize()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HeroCardTopScrim)
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        lineHeight = 23.sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitleText.isNotBlank() || track.isExplicitContent) {
                    Spacer(modifier = Modifier.height(2.dp))
                    MediaSubtitleText(
                        text = subtitleText,
                        isExplicit = track.isExplicitContent,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.84f)
                    )
                }
            }
            if (onMoreClick != null) {
                FeedTrackMoreButton(
                    trackId = track.id,
                    downloadRepository = downloadRepository,
                    onClick = { onMoreClick(track) },
                    tint = Color.White.copy(alpha = 0.90f),
                    modifier = Modifier.size(36.dp)
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChartArtistsGrid(
    displayItems: List<Track>,
    screenWidth: Dp,
    onTrackClick: (Track) -> Unit,
    onMoreClick: ((Track) -> Unit)?
) {
    val rowCount = minOf(displayItems.size.coerceAtLeast(1), 4)
    val gridHeight = (rowCount * 64 + (rowCount - 1) * 4).dp

    LazyHorizontalGrid(
        rows = GridCells.Fixed(rowCount),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.height(gridHeight)
    ) {
        itemsIndexed(
            items = displayItems,
            key = { _, it -> it.id }
        ) { index, track ->
            val isSingleColumn = displayItems.size <= rowCount
            val cardWidth = if (screenWidth < 600.dp) {
                if (isSingleColumn) screenWidth - 32.dp else screenWidth * 0.82f
            } else {
                if (isSingleColumn) androidx.compose.ui.unit.min(screenWidth - 32.dp, 400.dp) else 340.dp
            }

            Row(
                modifier = Modifier
                    .width(cardWidth)
                    .clip(ShapeSm)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(),
                        onClick = { onTrackClick(track) },
                        onLongClick = { onMoreClick?.invoke(track) }
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.width(36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val rankText = track.chartRank ?: "${index + 1}"
                    Text(
                        text = rankText,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        maxLines = 1
                    )
                    val isDarkSurface = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
                    when (track.chartTrend) {
                        "UP" -> {
                            Icon(
                                imageVector = AppIcons.ArrowDropUp,
                                contentDescription = "Rank up",
                                tint = if (isDarkSurface) LightGreen else DarkGreen,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        "DOWN" -> {
                            Icon(
                                imageVector = AppIcons.ArrowDropDown,
                                contentDescription = "Rank down",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        "NEUTRAL" -> {
                            Text(
                                text = "—",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            )
                        }
                        else -> {
                            // No movement data
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                ) {
                    MediaArtwork(
                        imageUrl = track.artwork,
                        contentDescription = track.title,
                        trackType = "artist",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitleText = if (!track.artist.isNullOrBlank()) {
                        track.artist
                    } else {
                        "Artist"
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (onMoreClick != null) {
                    MediaMoreButton(
                        onClick = { onMoreClick.invoke(track) },
                        iconSize = 20.dp,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CompactTracksGrid(
    displayItems: List<Track>,
    screenWidth: Dp,
    playerRepository: PlayerRepository,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository,
    onTrackClick: (Track) -> Unit,
    onMoreClick: ((Track) -> Unit)?
) {
    val rowCount = minOf(displayItems.size.coerceAtLeast(1), 5)
    val gridHeight = (rowCount * 64 + (rowCount - 1) * 4).dp

    LazyHorizontalGrid(
        rows = GridCells.Fixed(rowCount),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.height(gridHeight)
    ) {
        itemsIndexed(
            items = displayItems,
            key = { _, it -> it.id }
        ) { _, track ->
            val isSingleColumn = displayItems.size <= rowCount
            val cardWidth = if (screenWidth < 600.dp) {
                if (isSingleColumn) screenWidth - 32.dp else screenWidth * 0.85f
            } else {
                if (isSingleColumn) androidx.compose.ui.unit.min(screenWidth - 32.dp, 400.dp) else 350.dp
            }
            val isArtist = MediaActionHandler.isArtist(track)
            val isUserProfile = MediaActionHandler.isUserProfile(track)
            val isCircularProfile = isArtist || isUserProfile

            Row(
                modifier = Modifier
                    .width(cardWidth)
                    .clip(ShapeSm)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(),
                        onClick = { onTrackClick(track) },
                        onLongClick = { onMoreClick?.invoke(track) }
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val shape = if (isCircularProfile) CircleShape else ShapeXs
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(shape)
                ) {
                    MediaArtwork(
                        imageUrl = track.artwork,
                        contentDescription = track.title,
                        trackType = if (isUserProfile) "user_profile" else if (isArtist) "artist" else track.trackType,
                        isDeviceLocal = track.isDeviceLocal,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!isCircularProfile) {
                        FeedTrackPlaybackIndicator(
                            trackId = track.id,
                            playerRepository = playerRepository,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val subtitleText = if (!track.subtitleOverride.isNullOrBlank()) {
                        track.subtitleOverride
                    } else if (!track.artist.isNullOrBlank()) {
                        track.artist
                    } else if (isArtist) {
                        "Artist"
                    } else if (isUserProfile) {
                        "Profile"
                    } else {
                        ""
                    }
                    val showExplicitBadge = track.isExplicitContent && !isCircularProfile
                    if (subtitleText.isNotBlank() || showExplicitBadge) {
                        MediaSubtitleText(
                            text = subtitleText,
                            isExplicit = showExplicitBadge,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (onMoreClick != null) {
                    FeedTrackMoreButton(
                        trackId = track.id,
                        downloadRepository = downloadRepository,
                        onClick = { onMoreClick.invoke(track) },
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StandardTracksCarousel(
    displayItems: List<Track>,
    playerRepository: PlayerRepository,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository,
    onTrackClick: (Track) -> Unit,
    onMoreClick: ((Track) -> Unit)?
) {
    val hasVideoItems = remember(displayItems) {
        displayItems.any { it.trackType == "video" || MediaActionHandler.isPodcastEpisode(it) }
    }
    val minRowHeight = if (hasVideoItems) 260.dp else 226.dp
    LazyRow(
        modifier = Modifier.defaultMinSize(minHeight = minRowHeight),
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        items(
            items = displayItems,
            key = { it.id }
        ) { track ->
            FeedTrackCard(
                track = track,
                playerRepository = playerRepository,
                downloadRepository = downloadRepository,
                onClick = onTrackClick,
                onMoreClick = onMoreClick
            )
        }
    }
}

@Composable
private fun rememberIsCurrentTrack(trackId: String, playerRepository: PlayerRepository): State<Boolean> {
    val currentTrack = playerRepository.currentTrack.collectAsState()
    return remember(trackId, playerRepository) {
        derivedStateOf(structuralEqualityPolicy()) { currentTrack.value?.id == trackId }
    }
}

@Composable
private fun rememberDownloadEntry(
    trackId: String,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository
): State<DownloadQueueEntity?> {
    val queue = downloadRepository.downloadQueue.collectAsState()
    return remember(trackId, downloadRepository) {
        derivedStateOf(structuralEqualityPolicy()) { queue.value[trackId] }
    }
}

@Composable
private fun FeedTrackPlaybackIndicator(
    trackId: String,
    playerRepository: PlayerRepository,
    modifier: Modifier
) {
    val isCurrentTrack by rememberIsCurrentTrack(trackId, playerRepository)
    if (isCurrentTrack) {
        val isPlaying by playerRepository.isPlaying.collectAsState()
        AnimatedEQ(
            isPlaying = isPlaying,
            color = Color.White,
            modifier = modifier.semantics {
                stateDescription = if (isPlaying) "Playing" else "Current track, paused"
            }
        )
    }
}

@Composable
private fun FeedTrackMoreButton(
    trackId: String,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository,
    onClick: () -> Unit,
    modifier: Modifier,
    tint: Color = MaterialTheme.colorScheme.onBackground
) {
    val entry by rememberDownloadEntry(trackId, downloadRepository)
    MediaMoreButton(
        onClick = onClick,
        downloadProgress = entry?.progress?.div(100f),
        downloadStatus = entry?.status,
        iconSize = 20.dp,
        tint = tint,
        modifier = modifier
    )
}

@Composable
private fun FeedTrackCard(
    track: Track,
    playerRepository: PlayerRepository,
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository,
    onClick: (Track) -> Unit,
    onMoreClick: ((Track) -> Unit)?
) {
    val isCurrentTrack by rememberIsCurrentTrack(track.id, playerRepository)
    val showDownloadStatus = onMoreClick != null &&
        (track.trackType == "video" || MediaActionHandler.isPodcastEpisode(track))
    val entry = if (showDownloadStatus) rememberDownloadEntry(track.id, downloadRepository).value else null
    val isPlaying = if (isCurrentTrack) {
        val playing by playerRepository.isPlaying.collectAsState()
        playing
    } else false
    TrackCard(
        track = track,
        onClick = onClick,
        onMoreClick = onMoreClick,
        downloadProgress = entry?.progress?.div(100f),
        downloadStatus = entry?.status,
        isCurrentTrack = isCurrentTrack,
        isPlaying = isPlaying,
    )
}

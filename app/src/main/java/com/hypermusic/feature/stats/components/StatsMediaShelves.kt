package com.hypermusic.feature.stats.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.designsystem.components.AnimatedEQ
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.MediaMoreButton
import com.hypermusic.core.designsystem.components.MediaSubtitleText
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.designsystem.theme.ShapeXs
import com.hypermusic.core.model.RankedAlbumStat
import com.hypermusic.core.model.RankedArtistStat
import com.hypermusic.core.model.RankedTrackStat
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.feature.shared.components.rememberResolvedArtistAvatarUrl
import com.hypermusic.feature.stats.StatsFormatters
import org.koin.compose.koinInject

@Composable
internal fun StatsShelfHeader(
    title: String,
    showAllVisible: Boolean,
    onShowAllClick: () -> Unit,
    modifier: Modifier = Modifier,
    onPlayAllClick: (() -> Unit)? = null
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
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (showAllVisible) {
                TextButton(
                    onClick = onShowAllClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = "Show all",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (onPlayAllClick != null) {
                TextButton(
                    onClick = onPlayAllClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = "Play all",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StatsTopSongsShelf(
    tracks: List<RankedTrackStat>,
    totalUniqueCount: Int,
    onTrackClick: (Int) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    onShowAllClick: () -> Unit,
    onPlayAllClick: () -> Unit,
    modifier: Modifier = Modifier,
    playerRepository: PlayerRepository = koinInject(),
    downloadRepository: DownloadRepository = koinInject()
) {
    if (tracks.isEmpty()) return

    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val rowCount = minOf(tracks.size.coerceAtLeast(1), 5)
    val gridHeight = (rowCount * 64 + (rowCount - 1) * 4).dp
    val isSingleColumn = tracks.size <= rowCount
    val cardWidth = if (screenWidth < 600.dp) {
        if (isSingleColumn) screenWidth - 32.dp else screenWidth * 0.85f
    } else {
        if (isSingleColumn) min(screenWidth - 32.dp, 400.dp) else 350.dp
    }

    val currentTrack by playerRepository.currentTrack.collectAsState()
    val playingState by playerRepository.isPlaying.collectAsState()
    val downloadQueue by downloadRepository.downloadQueue.collectAsState()

    Column(modifier = modifier.fillMaxWidth()) {
        StatsShelfHeader(
            title = "Top songs",
            showAllVisible = totalUniqueCount > 5,
            onShowAllClick = onShowAllClick,
            onPlayAllClick = onPlayAllClick
        )

        LazyHorizontalGrid(
            rows = GridCells.Fixed(rowCount),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.height(gridHeight)
        ) {
            itemsIndexed(
                items = tracks,
                key = { _, stat -> "shelf_song_${stat.track.id}" }
            ) { index, stat ->
                val track = stat.track
                val isCurrentTrack = currentTrack?.id == track.id
                val isPlaying = isCurrentTrack && playingState
                val downloadEntry = downloadQueue[track.id]

                Row(
                    modifier = Modifier
                        .animateItem()
                        .width(cardWidth)
                        .clip(ShapeSm)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(),
                            onClick = { onTrackClick(index) },
                            onLongClick = { onTrackMoreClick(track) }
                        )
                        .then(
                            if (isCurrentTrack) {
                                Modifier.semantics {
                                    stateDescription = if (isPlaying) "Playing" else "Current track, paused"
                                }
                            } else Modifier
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (index < 3) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (index < 3) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(ShapeXs)
                    ) {
                        MediaArtwork(
                            imageUrl = track.artwork,
                            contentDescription = track.title,
                            trackType = track.trackType,
                            isDeviceLocal = track.isDeviceLocal,
                            contentScale = ContentScale.Crop,
                            quality = ArtworkQuality.THUMBNAIL,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isCurrentTrack) {
                            AnimatedEQ(
                                isPlaying = isPlaying,
                                color = Color.White,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        MediaSubtitleText(
                            text = track.artist,
                            isExplicit = track.isExplicitContent,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = "${stat.playCount}x",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                        maxLines = 1
                    )

                    MediaMoreButton(
                        onClick = { onTrackMoreClick(track) },
                        downloadProgress = downloadEntry?.progress?.div(100f),
                        downloadStatus = downloadEntry?.status,
                        iconSize = 20.dp,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StatsTopArtistsShelf(
    artists: List<RankedArtistStat>,
    totalUniqueCount: Int,
    onArtistClick: (RankedArtistStat) -> Unit,
    onArtistLongClick: (RankedArtistStat) -> Unit,
    onShowAllClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (artists.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        StatsShelfHeader(
            title = "Top artists",
            showAllVisible = totalUniqueCount > 3,
            onShowAllClick = onShowAllClick
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(
                items = artists,
                key = { _, stat -> "shelf_artist_${stat.key}" }
            ) { index, stat ->
                Column(
                    modifier = Modifier
                        .animateItem()
                        .width(148.dp)
                        .clip(ShapeSm)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(),
                            onClick = { onArtistClick(stat) },
                            onLongClick = { onArtistLongClick(stat) }
                        )
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                    ) {
                        val resolvedArtworkUrl = rememberResolvedArtistAvatarUrl(
                            artistId = stat.artistId,
                            fallbackUrl = stat.artworkUrl,
                            preferRemoteArtistAvatar = true
                        )
                        MediaArtwork(
                            imageUrl = resolvedArtworkUrl,
                            contentDescription = stat.name,
                            trackType = if (stat.isUserProfile) "user_profile" else "artist",
                            contentScale = ContentScale.Crop,
                            quality = ArtworkQuality.CARD,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(ShapeFull)
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "#${index + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stat.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = "${StatsFormatters.formatPlayCount(stat.playCount)} • ${StatsFormatters.formatDuration(stat.totalListenTimeMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StatsTopAlbumsShelf(
    albums: List<RankedAlbumStat>,
    totalUniqueCount: Int,
    onAlbumClick: (RankedAlbumStat) -> Unit,
    onAlbumLongClick: (RankedAlbumStat) -> Unit,
    onShowAllClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (albums.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        StatsShelfHeader(
            title = "Top albums",
            showAllVisible = totalUniqueCount > 2,
            onShowAllClick = onShowAllClick
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(
                items = albums,
                key = { _, stat -> "shelf_album_${stat.key}" }
            ) { index, stat ->
                Column(
                    modifier = Modifier
                        .animateItem()
                        .width(148.dp)
                        .clip(ShapeSm)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(),
                            onClick = { onAlbumClick(stat) },
                            onLongClick = { onAlbumLongClick(stat) }
                        )
                        .padding(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(ShapeXs)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        MediaArtwork(
                            imageUrl = stat.artworkUrl,
                            contentDescription = stat.title,
                            trackType = "album",
                            contentScale = ContentScale.Crop,
                            quality = ArtworkQuality.CARD,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .clip(ShapeXs)
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "#${index + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stat.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = stat.artistName.ifBlank { "Album" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = "${StatsFormatters.formatPlayCount(stat.playCount)} • ${StatsFormatters.formatDuration(stat.totalListenTimeMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

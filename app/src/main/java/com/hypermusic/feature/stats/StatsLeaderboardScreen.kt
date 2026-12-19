package com.hypermusic.feature.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.designsystem.components.AppDropdownMenu
import com.hypermusic.core.designsystem.components.AppDropdownMenuItem
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.MediaListItem
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.ArrowUpDown
import com.hypermusic.core.designsystem.icon.BarChart2
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.model.StatsSectionType
import com.hypermusic.core.model.StatsSortOrder
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import com.hypermusic.feature.shared.utils.MediaActionHandler
import com.hypermusic.feature.stats.components.RankNumber
import com.hypermusic.feature.stats.components.RankedGridCard
import com.hypermusic.feature.stats.components.TrackStatsTrailing
import com.hypermusic.feature.stats.components.navigableAlbumId
import com.hypermusic.feature.stats.components.navigableArtistId
import com.hypermusic.feature.stats.components.rememberRankedArtistArtwork
import com.hypermusic.navigation.artistRouteType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun StatsLeaderboardScreen(
    onNavigateBack: () -> Unit,
    onNavigateToCollection: (String, String, String?, String?, String?) -> Unit = { _, _, _, _, _ -> },
    viewModel: StatsLeaderboardViewModel = koinViewModel(),
    playerRepository: PlayerRepository = koinInject(),
    actionSheetViewModel: ActionSheetViewModel = koinInject(),
    downloadRepository: DownloadRepository = koinInject()
) {
    val uiState by viewModel.uiState.collectAsState()
    val currentTrack by playerRepository.currentTrack.collectAsState()
    val isPlaying by playerRepository.isPlaying.collectAsState()
    val downloadQueue by downloadRepository.downloadQueue.collectAsState()
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val isScrolled by remember(uiState.sectionType) {
        derivedStateOf {
            when (uiState.sectionType) {
                StatsSectionType.TOP_TRACKS ->
                    listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
                StatsSectionType.TOP_ARTISTS,
                StatsSectionType.TOP_ALBUMS ->
                    gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0
            }
        }
    }
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "leaderboardDividerAlpha"
    )

    ScreenWrapper {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = AppIcons.ArrowLeft,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = uiState.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (uiState.subtitle.isNotBlank()) {
                        Text(
                            text = uiState.subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!uiState.isLoading && !uiState.isEmpty) {
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(ShapeFull)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .clickable { sortMenuExpanded = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.ArrowUpDown,
                                contentDescription = "Sort",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = uiState.sortOrder.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                maxLines = 1
                            )
                        }

                        AppDropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false },
                            minWidth = 160.dp
                        ) {
                            StatsSortOrder.entries.forEach { order ->
                                val isSelected = uiState.sortOrder == order
                                AppDropdownMenuItem(
                                    label = order.label,
                                    isSelected = isSelected,
                                    onClick = {
                                        sortMenuExpanded = false
                                        viewModel.setSortOrder(order)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = dividerAlpha },
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            )

            when {
                uiState.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WaveLoader()
                    }
                }
                uiState.isEmpty -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyStateView(
                            icon = AppIcons.BarChart2,
                            title = "No listening stats yet",
                            subtitle = "No recorded plays for ${StatsFormatters.formatPeriodLabel(uiState.period)}."
                        )
                    }
                }
                uiState.sectionType == StatsSectionType.TOP_TRACKS -> {
                    val playableList = remember(uiState.rankedTracks) {
                        uiState.rankedTracks.map { it.track }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = 4.dp,
                            bottom = LocalBottomContentPadding.current
                        )
                    ) {
                        itemsIndexed(
                            items = uiState.rankedTracks,
                            key = { _, stat -> "leaderboard_song_${stat.track.id}" },
                            contentType = { _, _ -> "ranked_track" }
                        ) { index, stat ->
                            val track = stat.track
                            val downloadEntry = downloadQueue[track.id]
                            MediaListItem(
                                title = track.title,
                                subtitle = track.artist,
                                imageUrl = track.artwork,
                                trackType = track.trackType,
                                isDeviceLocal = track.isDeviceLocal,
                                isExplicit = track.isExplicitContent,
                                isCurrentTrack = track.id == currentTrack?.id,
                                isPlaying = isPlaying,
                                downloadProgress = downloadEntry?.progress?.div(100f),
                                downloadStatus = downloadEntry?.status,
                                leadingContent = { RankNumber(rank = index + 1) },
                                trailingContent = {
                                    TrackStatsTrailing(
                                        stat = stat,
                                        downloadProgress = downloadEntry?.progress?.div(100f),
                                        downloadStatus = downloadEntry?.status,
                                        onMoreClick = {
                                            MediaActionHandler.handleTrackMoreClick(track, actionSheetViewModel)
                                        }
                                    )
                                },
                                onClick = {
                                    playerRepository.playTracks(
                                        tracks = playableList,
                                        startIndex = index,
                                        source = PlaybackSource(PlaybackSource.Kind.LIBRARY, uiState.title),
                                        requireOfflineWhenDisconnected = true
                                    )
                                },
                                onLongClick = {
                                    MediaActionHandler.handleTrackMoreClick(track, actionSheetViewModel)
                                }
                            )
                        }
                    }
                }
                uiState.sectionType == StatsSectionType.TOP_ARTISTS -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 150.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = LocalBottomContentPadding.current
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(
                            items = uiState.rankedArtists,
                            key = { _, stat -> "leaderboard_artist_${stat.key}" },
                            contentType = { _, _ -> "ranked_artist" }
                        ) { index, stat ->
                            val navigableArtistId = stat.navigableArtistId()
                            val artworkUrl = rememberRankedArtistArtwork(stat)
                            RankedGridCard(
                                rank = index + 1,
                                title = stat.name,
                                subtitle = null,
                                statsLine = "${StatsFormatters.formatPlayCount(stat.playCount)} • ${StatsFormatters.formatDuration(stat.totalListenTimeMs)}",
                                imageUrl = artworkUrl,
                                trackType = if (stat.isUserProfile) "user_profile" else "artist",
                                isCircular = true,
                                enabled = navigableArtistId != null,
                                onClick = {
                                    if (navigableArtistId != null) {
                                        onNavigateToCollection(
                                            artistRouteType(stat.isUserProfile),
                                            navigableArtistId,
                                            stat.name,
                                            null,
                                            artworkUrl
                                        )
                                    }
                                },
                                onLongClick = navigableArtistId?.let { id ->
                                    {
                                        MediaActionHandler.handleTrackMoreClick(
                                            Track(
                                                id = id,
                                                title = stat.name,
                                                artist = stat.name,
                                                artwork = artworkUrl,
                                                trackType = artistRouteType(stat.isUserProfile)
                                            ),
                                            actionSheetViewModel
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
                uiState.sectionType == StatsSectionType.TOP_ALBUMS -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 150.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = LocalBottomContentPadding.current
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(
                            items = uiState.rankedAlbums,
                            key = { _, stat -> "leaderboard_album_${stat.key}" },
                            contentType = { _, _ -> "ranked_album" }
                        ) { index, stat ->
                            val navigableAlbumId = stat.navigableAlbumId()
                            RankedGridCard(
                                rank = index + 1,
                                title = stat.title,
                                subtitle = stat.artistName.ifBlank { null },
                                statsLine = "${StatsFormatters.formatPlayCount(stat.playCount)} • ${StatsFormatters.formatDuration(stat.totalListenTimeMs)}",
                                imageUrl = stat.artworkUrl,
                                trackType = "album",
                                isCircular = false,
                                enabled = navigableAlbumId != null,
                                onClick = {
                                    if (navigableAlbumId != null) {
                                        onNavigateToCollection(
                                            "album",
                                            navigableAlbumId,
                                            stat.title,
                                            stat.artistName,
                                            stat.artworkUrl
                                        )
                                    }
                                },
                                onLongClick = navigableAlbumId?.let { id ->
                                    {
                                        MediaActionHandler.handleTrackMoreClick(
                                            Track(
                                                id = id,
                                                title = stat.title,
                                                artist = stat.artistName,
                                                artwork = stat.artworkUrl,
                                                trackType = "album"
                                            ),
                                            actionSheetViewModel
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

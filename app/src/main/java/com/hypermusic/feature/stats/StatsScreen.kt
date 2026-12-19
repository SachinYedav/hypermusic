package com.hypermusic.feature.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.data.repository.RecapEventPlanner
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.BarChart2
import com.hypermusic.core.designsystem.icon.ChevronRight
import com.hypermusic.core.designsystem.icon.Disc3
import com.hypermusic.core.designsystem.icon.Info
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsSectionType
import com.hypermusic.core.model.StatsTimeframe
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastType
import com.hypermusic.feature.shared.utils.MediaActionHandler
import com.hypermusic.feature.stats.components.ActivityHeatmapCard
import com.hypermusic.feature.stats.components.ListeningClockCard
import com.hypermusic.feature.stats.components.StatsOverviewGrid
import com.hypermusic.feature.stats.components.StatsPeriodFilterRow
import com.hypermusic.feature.stats.components.StatsTopAlbumsShelf
import com.hypermusic.feature.stats.components.StatsTopArtistsShelf
import com.hypermusic.feature.stats.components.StatsTopSongsShelf
import com.hypermusic.feature.stats.components.navigableAlbumId
import com.hypermusic.feature.stats.components.navigableArtistId
import com.hypermusic.navigation.artistRouteType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun StatsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToCollection: (String, String, String?, String?, String?) -> Unit = { _, _, _, _, _ -> },
    onNavigateToStatsLeaderboard: (StatsSectionType, StatsPeriod, String) -> Unit = { _, _, _ -> },
    onNavigateToRecap: (RecapEventSpec) -> Unit = {},
    viewModel: StatsViewModel = koinViewModel(),
    playerRepository: PlayerRepository = koinInject(),
    actionSheetViewModel: ActionSheetViewModel = koinInject(),
    toastViewModel: GlobalToastViewModel = koinInject()
) {
    val uiState by viewModel.uiState.collectAsState()
    val summary = uiState.summary
    val listState = rememberLazyListState()

    val density = LocalDensity.current
    val topSafeArea = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val minHeaderHeight = topSafeArea + 56.dp
    val collapseThresholdPx = with(density) { 90.dp.toPx() }

    val titleAlpha by remember(collapseThresholdPx) {
        derivedStateOf {
            val offset = if (listState.firstVisibleItemIndex > 0) collapseThresholdPx
            else listState.firstVisibleItemScrollOffset.toFloat().coerceAtMost(collapseThresholdPx)
            val fraction = (offset / collapseThresholdPx).coerceIn(0f, 1f)
            if (fraction <= 0.40f) 0f else ((fraction - 0.40f) / 0.60f).coerceIn(0f, 1f)
        }
    }

    ScreenWrapper(disableSafeAreaTop = true) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                uiState.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WaveLoader()
                    }
                }
                else -> {
                    val topPlayableTracks = remember(summary.topTracks) {
                        summary.topTracks.map { it.track }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                    ) {
                        item(key = "stats_header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = minHeaderHeight + 12.dp)
                            ) {
                                Text(
                                    text = "Statistics",
                                    fontSize = 32.sp,
                                    lineHeight = 38.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )

                                StatsPeriodFilterRow(
                                    selectedPeriod = uiState.selectedPeriod,
                                    availablePastYears = uiState.availablePastYears,
                                    availableActiveMonths = uiState.availableActiveMonths,
                                    onSelectPeriod = viewModel::selectPeriod
                                )

                                if (summary.totalPlays > 0) {
                                    StatsOverviewGrid(
                                        summary = summary,
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp)
                                            .padding(top = 4.dp, bottom = 14.dp)
                                    )
                                }
                            }
                        }

                        if (summary.totalPlays == 0) {
                            item(key = "stats_empty") {
                                val emptySubtitle = if (uiState.selectedPeriod == StatsPeriod.Preset(StatsTimeframe.ALL_TIME)) {
                                    "Play songs in HyperMusic to track listening time, top music, activity, and peak hours."
                                } else {
                                    "No recorded plays for ${StatsFormatters.formatPeriodLabel(uiState.selectedPeriod)}. Try another timeframe above."
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 36.dp, bottom = 36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    EmptyStateView(
                                        icon = AppIcons.BarChart2,
                                        title = "No listening stats yet",
                                        subtitle = emptySubtitle
                                    )
                                }
                            }
                        } else {
                            if (summary.includesLegacyFallback && summary.eventBackedPlays == 0) {
                                item(key = "legacy_notice") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp)
                                            .padding(bottom = 14.dp)
                                            .clip(ShapeMd)
                                            .background(MaterialTheme.colorScheme.surface)
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onBackground,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = "Showing lifetime totals from existing history. Hourly peaks, streaks, and date filters populate automatically on new plays.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (summary.topTracks.isNotEmpty()) {
                                item(key = "stats_top_songs") {
                                    StatsTopSongsShelf(
                                        tracks = summary.topTracks,
                                        totalUniqueCount = summary.uniqueTracksCount,
                                        onTrackClick = { startIndex ->
                                            if (topPlayableTracks.isNotEmpty()) {
                                                playerRepository.playTracks(
                                                    tracks = topPlayableTracks,
                                                    startIndex = startIndex,
                                                    source = PlaybackSource(PlaybackSource.Kind.LIBRARY, "Top Songs"),
                                                    requireOfflineWhenDisconnected = true
                                                )
                                            }
                                        },
                                        onTrackMoreClick = { track ->
                                            MediaActionHandler.handleTrackMoreClick(track, actionSheetViewModel)
                                        },
                                        onShowAllClick = {
                                            onNavigateToStatsLeaderboard(
                                                StatsSectionType.TOP_TRACKS,
                                                uiState.selectedPeriod,
                                                "Top songs"
                                            )
                                        },
                                        onPlayAllClick = {
                                            if (topPlayableTracks.isNotEmpty()) {
                                                playerRepository.playTracks(
                                                    tracks = topPlayableTracks,
                                                    source = PlaybackSource(PlaybackSource.Kind.LIBRARY, "Top Songs"),
                                                    requireOfflineWhenDisconnected = true
                                                )
                                            }
                                        },
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                            }

                            if (summary.topArtists.isNotEmpty()) {
                                item(key = "stats_top_artists") {
                                    StatsTopArtistsShelf(
                                        artists = summary.topArtists,
                                        totalUniqueCount = summary.uniqueArtistsCount,
                                        onArtistClick = { stat ->
                                            val artistId = stat.navigableArtistId()
                                            if (artistId != null) {
                                                onNavigateToCollection(
                                                    artistRouteType(stat.isUserProfile),
                                                    artistId,
                                                    stat.name,
                                                    null,
                                                    stat.artworkUrl
                                                )
                                            } else {
                                                toastViewModel.showToast("Artist page unavailable for local tracks", ToastType.INFO)
                                            }
                                        },
                                        onArtistLongClick = { stat ->
                                            val artistId = stat.navigableArtistId()
                                            if (artistId != null) {
                                                MediaActionHandler.handleTrackMoreClick(
                                                    Track(
                                                        id = artistId,
                                                        title = stat.name,
                                                        artist = stat.name,
                                                        artwork = stat.artworkUrl,
                                                        trackType = artistRouteType(stat.isUserProfile)
                                                    ),
                                                    actionSheetViewModel
                                                )
                                            } else {
                                                toastViewModel.showToast("Artist page unavailable for local tracks", ToastType.INFO)
                                            }
                                        },
                                        onShowAllClick = {
                                            onNavigateToStatsLeaderboard(
                                                StatsSectionType.TOP_ARTISTS,
                                                uiState.selectedPeriod,
                                                "Top artists"
                                            )
                                        },
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                            }

                            if (summary.topAlbums.isNotEmpty()) {
                                item(key = "stats_top_albums") {
                                    StatsTopAlbumsShelf(
                                        albums = summary.topAlbums,
                                        totalUniqueCount = summary.uniqueAlbumsCount,
                                        onAlbumClick = { stat ->
                                            val albumId = stat.navigableAlbumId()
                                            if (albumId != null) {
                                                onNavigateToCollection(
                                                    "album",
                                                    albumId,
                                                    stat.title,
                                                    stat.artistName,
                                                    stat.artworkUrl
                                                )
                                            } else {
                                                toastViewModel.showToast("Album page unavailable for local tracks", ToastType.INFO)
                                            }
                                        },
                                        onAlbumLongClick = { stat ->
                                            val albumId = stat.navigableAlbumId()
                                            if (albumId != null) {
                                                MediaActionHandler.handleTrackMoreClick(
                                                    Track(
                                                        id = albumId,
                                                        title = stat.title,
                                                        artist = stat.artistName,
                                                        artwork = stat.artworkUrl,
                                                        trackType = "album"
                                                    ),
                                                    actionSheetViewModel
                                                )
                                            } else {
                                                toastViewModel.showToast("Album page unavailable for local tracks", ToastType.INFO)
                                            }
                                        },
                                        onShowAllClick = {
                                            onNavigateToStatsLeaderboard(
                                                StatsSectionType.TOP_ALBUMS,
                                                uiState.selectedPeriod,
                                                "Top albums"
                                            )
                                        },
                                        modifier = Modifier.padding(bottom = 16.dp)
                                    )
                                }
                            }

                            if (summary.dailyActivity.isNotEmpty()) {
                                item(key = "activity_heatmap") {
                                    ActivityHeatmapCard(
                                        dailyActivity = summary.dailyActivity,
                                        biggestDay = summary.biggestDay,
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp)
                                            .padding(bottom = 14.dp)
                                    )
                                }
                            }

                            if (summary.eventBackedPlays > 0) {
                                item(key = "listening_clock") {
                                    ListeningClockCard(
                                        hourlyDistribution = summary.hourlyDistribution,
                                        peakHour = summary.peakHour,
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp)
                                            .padding(bottom = 14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val topBarContentColor = MaterialTheme.colorScheme.onBackground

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
                    .padding(top = topSafeArea, start = 8.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = AppIcons.ArrowLeft,
                        contentDescription = "Back",
                        tint = topBarContentColor
                    )
                }

                Text(
                    text = "Statistics",
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = topBarContentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .weight(1f)
                        .graphicsLayer { alpha = titleAlpha }
                )

                val recapYear = (uiState.selectedPeriod as? StatsPeriod.Year)?.year
                    ?.takeIf { it in uiState.availableRecapYears }
                    ?: uiState.availableRecapYears.firstOrNull()
                if (recapYear != null) {
                    val recapEvent = remember(recapYear) { RecapEventPlanner.yearEventSpec(recapYear) }
                    val hasUnseen = recapEvent.key !in uiState.completedRecapKeys
                    Row(
                        modifier = Modifier
                            .clip(ShapeFull)
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onNavigateToRecap(recapEvent) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Disc3,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${recapEvent.shortBadge} Recap",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1
                        )
                        if (hasUnseen) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        Icon(
                            imageVector = AppIcons.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(14.dp)
                        )
                    }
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

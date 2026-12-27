package com.hypermusic.feature.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.components.AppConfirmationModal
import com.hypermusic.core.designsystem.components.AppFilterChipsRow
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.formatCompactTrackDuration
import com.hypermusic.core.designsystem.components.stickyDateSectionHeader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.History
import com.hypermusic.core.designsystem.icon.Music
import com.hypermusic.core.designsystem.icon.Podcast
import com.hypermusic.core.designsystem.icon.Trash2
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isVideoCapable
import com.hypermusic.feature.search.components.TrackResultCard
import com.hypermusic.feature.settings.StorageManagementViewModel
import com.hypermusic.feature.shared.state.ActionContext
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun HistoryScreen(
    onNavigateBack: () -> Unit,
    viewModel: HistoryViewModel = koinViewModel(),
    storageViewModel: StorageManagementViewModel = koinViewModel(),
    actionSheetViewModel: ActionSheetViewModel = koinInject()
) {
    val uiState by viewModel.uiState.collectAsState()
    val currentTrack by viewModel.currentTrack.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val downloadQueue by viewModel.downloadQueue.collectAsState()
    var showClearConfirm by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.activeFilter) {
        listState.scrollToItem(0)
    }

    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "historyDividerAlpha"
    )

    ScreenWrapper(disableSafeAreaTop = false) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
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
                Text(
                    text = "History",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (uiState.hasAnyHistory) {
                    IconButton(onClick = { showClearConfirm = true }) {
                        Icon(
                            imageVector = AppIcons.Trash2,
                            contentDescription = "Clear history",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            if (uiState.hasAnyHistory || uiState.activeFilter != null) {
                AppFilterChipsRow(
                    chips = HistoryFilter.entries,
                    activeChip = uiState.activeFilter,
                    onChipSelect = viewModel::setFilter,
                    titleProvider = { it.label },
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            if (dividerAlpha > 0f) {
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = dividerAlpha },
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                )
            }

            if (uiState.sections.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val (emptyIcon, emptyTitle, emptySubtitle) = when (uiState.activeFilter) {
                        HistoryFilter.SONGS -> Triple(
                            AppIcons.Music,
                            "No songs in history",
                            "Songs and music videos you play will appear here."
                        )
                        HistoryFilter.PODCASTS -> Triple(
                            AppIcons.Podcast,
                            "No podcast episodes in history",
                            "Podcast episodes you listen to will appear here."
                        )
                        null -> Triple(
                            AppIcons.History,
                            "No listening history yet",
                            "Tracks and podcast episodes you play will appear here."
                        )
                    }
                    EmptyStateView(
                        icon = emptyIcon,
                        title = emptyTitle,
                        subtitle = emptySubtitle
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                ) {
                    uiState.sections.forEach { section ->
                        stickyDateSectionHeader(section.title)
                        items(
                            items = section.items,
                            key = { it.id },
                            contentType = { "history_track" }
                        ) { track ->
                            val displayTrack = remember(track) {
                                val durationLabel = track.duration?.takeIf { it > 0L }?.let(::formatCompactTrackDuration)
                                val subtitle = listOfNotNull(
                                    track.artist.takeIf { it.isNotBlank() },
                                    durationLabel
                                ).joinToString(" • ").takeIf { it.isNotEmpty() }
                                if (subtitle != null) track.copy(subtitleOverride = subtitle) else track
                            }
                            val openTrackActions = {
                                actionSheetViewModel.openSheet(ActionContext.HistoryTrackContext(track))
                            }
                            TrackResultCard(
                                track = displayTrack,
                                landscapeArtwork = track.isVideoCapable(),
                                downloadProgress = downloadQueue[track.id]?.progress?.div(100f),
                                downloadStatus = downloadQueue[track.id]?.status,
                                isCurrentTrack = currentTrack?.id == track.id,
                                isPlaying = isPlaying,
                                onClick = { viewModel.playTrack(track) },
                                onLongClick = openTrackActions,
                                onMoreClick = openTrackActions
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AppConfirmationModal(
            title = "Clear history?",
            message = "Your listening history, stats, and episode progress will be permanently cleared.",
            confirmText = "Clear history",
            isDestructive = true,
            onConfirm = {
                storageViewModel.clearHistory()
                showClearConfirm = false
            },
            onDismiss = { showClearConfirm = false }
        )
    }
}

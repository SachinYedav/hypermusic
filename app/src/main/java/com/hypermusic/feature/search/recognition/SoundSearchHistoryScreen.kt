package com.hypermusic.feature.search.recognition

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
import com.hypermusic.core.data.local.entity.RecognitionHistoryEntity
import com.hypermusic.core.data.repository.toDomainTrack
import com.hypermusic.core.designsystem.components.AppConfirmationModal
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.stickyDateSectionHeader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.History
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.model.isVideoCapable
import com.hypermusic.feature.search.components.TrackResultCard
import com.hypermusic.feature.shared.state.ActionContext
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SoundSearchHistoryScreen(
    onNavigateBack: () -> Unit,
    onOpenInSearch: (String) -> Unit,
    viewModel: SoundSearchHistoryViewModel = koinViewModel(),
    actionSheetViewModel: ActionSheetViewModel = koinInject()
) {
    val sections by viewModel.sections.collectAsState()
    val currentTrack by viewModel.currentTrack.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()

    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "soundHistoryDividerAlpha"
    )

    var pendingRemoveEntry by remember { mutableStateOf<RecognitionHistoryEntity?>(null) }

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
                    text = "Sound search history",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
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

            if (sections.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStateView(
                        icon = AppIcons.History,
                        title = "No sound searches yet",
                        subtitle = "Songs you identify will appear here."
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
                    sections.forEach { section ->
                        stickyDateSectionHeader(section.title)
                        items(
                            items = section.items,
                            key = { it.trackKey },
                            contentType = { "recognized_track" }
                        ) { entry ->
                            val track = remember(entry) { entry.toDomainTrack() }
                            val isPlayable = !entry.matchedTrackId.isNullOrBlank()
                            TrackResultCard(
                                track = track,
                                landscapeArtwork = isPlayable && track.isVideoCapable(),
                                isCurrentTrack = isPlayable && currentTrack?.id == track.id,
                                isPlaying = isPlayable && isPlaying,
                                onClick = {
                                    if (!viewModel.playRecognizedTrack(entry)) {
                                        onOpenInSearch(entry.searchQuery)
                                    }
                                },
                                onLongClick = { pendingRemoveEntry = entry },
                                onMoreClick = if (isPlayable) {
                                    { actionSheetViewModel.openSheet(ActionContext.TrackContext(track)) }
                                } else null
                            )
                        }
                    }
                }
            }
        }
    }

    pendingRemoveEntry?.let { entry ->
        AppConfirmationModal(
            title = "Remove from history?",
            message = "\"${entry.title}\" will be removed from your sound search history.",
            confirmText = "Remove",
            onConfirm = {
                viewModel.removeEntry(entry.trackKey)
                pendingRemoveEntry = null
            },
            onDismiss = { pendingRemoveEntry = null }
        )
    }
}

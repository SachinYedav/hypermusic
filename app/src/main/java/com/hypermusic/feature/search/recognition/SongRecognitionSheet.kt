package com.hypermusic.feature.search.recognition

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.icon.AddToPlaylist
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.AudioLines
import com.hypermusic.core.designsystem.icon.History
import com.hypermusic.core.designsystem.icon.Search
import com.hypermusic.core.designsystem.icon.ThumbsUp
import com.hypermusic.core.designsystem.icon.ThumbsUpFilled
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.model.SongRecognitionError
import com.hypermusic.core.model.SongRecognitionMatch
import com.hypermusic.core.model.Track
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.feature.search.components.AnimatedListeningPrompt
import com.hypermusic.feature.search.components.AtmosphericPulseOrb
import com.hypermusic.feature.search.components.FlushListeningSheetScaffold
import com.hypermusic.feature.search.components.ListeningWaveBars
import com.hypermusic.feature.search.components.OrbCoralTint
import com.hypermusic.feature.search.components.RetryCharcoalCircle
import com.hypermusic.feature.search.components.RetryListeningContent
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SongRecognitionSheet(
    onDismiss: () -> Unit,
    onOpenInSearch: (String) -> Unit,
    onOpenHistory: () -> Unit = {},
    viewModel: SongRecognitionViewModel = koinViewModel(),
    actionSheetViewModel: ActionSheetViewModel = koinInject()
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.startListening()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.stopListening()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.reset()
        }
    }

    FlushListeningSheetScaffold(
        isListeningStage = uiState is SongRecognitionUiState.Listening,
        onBeforeDismiss = { viewModel.finishSessionAndResume() },
        onDismiss = onDismiss,
        headerStartAction = { iconTint, dismissWith ->
            IconButton(onClick = { dismissWith(onOpenHistory) }) {
                Icon(
                    imageVector = AppIcons.History,
                    contentDescription = "Sound search history",
                    tint = iconTint
                )
            }
        }
    ) {
        AnimatedContent(
            targetState = uiState,
            contentKey = { stage -> stage::class },
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
            label = "recognition_sheet_stage"
        ) { stage ->
            when (stage) {
                is SongRecognitionUiState.Listening -> ListeningStageContent(
                    state = stage,
                    onStopListening = { viewModel.stopListening() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageMinHeight)
                )
                is SongRecognitionUiState.Matched -> MatchedResultContent(
                    match = stage.match,
                    isDarkTheme = isDarkTheme,
                    actionSheetViewModel = actionSheetViewModel,
                    onPlayTrack = { track ->
                        viewModel.playTrack(track)
                        dismissWith(onDismiss)
                    },
                    onOpenInSearch = { query ->
                        dismissWith { onOpenInSearch(query) }
                    },
                    onRetry = viewModel::startListening,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = stageMinHeight)
                )
                is SongRecognitionUiState.Idle -> RetryListeningContent(
                    headline = "Try playing a song to search",
                    detail = null,
                    retryIcon = AppIcons.AudioLines,
                    retryContentDescription = "Listen for song",
                    retryLabel = "Search for another song",
                    onRetry = viewModel::startListening,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageMinHeight)
                )
                is SongRecognitionUiState.Error -> {
                    val (headline, detail) = errorCopyFor(stage.reason, stage.retryAfterSeconds)
                    RetryListeningContent(
                        headline = headline,
                        detail = detail,
                        retryIcon = AppIcons.AudioLines,
                        retryContentDescription = "Listen for song",
                        retryLabel = "Search for another song",
                        onRetry = viewModel::startListening,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(stageMinHeight)
                    )
                }
            }
        }
    }
}

@Composable
private fun ListeningStageContent(
    state: SongRecognitionUiState.Listening,
    onStopListening: () -> Unit,
    modifier: Modifier = Modifier
) {
    val promptText = if (state.isMatching) {
        "Checking..."
    } else {
        when {
            state.elapsedMs < 2_500L -> "Play a song to search"
            state.elapsedMs < 5_800L -> "Listening..."
            state.elapsedMs < 9_200L -> "Keep going..."
            else -> "Almost there..."
        }
    }

    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 80.dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedListeningPrompt(
                text = promptText,
                fontWeight = FontWeight.Medium
            )
        }

        AtmosphericPulseOrb(
            amplitude = state.amplitude,
            onClick = onStopListening,
            useChromaticAura = true,
            modifier = Modifier.padding(bottom = 28.dp)
        ) { smoothedAmplitude ->
            ListeningWaveBars(
                amplitude = smoothedAmplitude,
                barColor = OrbCoralTint
            )
        }
    }
}

@Composable
private fun MatchedResultContent(
    match: SongRecognitionMatch,
    isDarkTheme: Boolean,
    actionSheetViewModel: ActionSheetViewModel,
    onPlayTrack: (Track) -> Unit,
    onOpenInSearch: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metadata = match.metadata
    val matchedTrack = match.matchedTrack
    val artworkUrl = matchedTrack?.artwork ?: metadata.artworkUrl
    val albumLine = remember(metadata) {
        listOfNotNull(metadata.album, metadata.releaseYear)
            .filter { it.isNotBlank() }
            .joinToString(" • ")
    }
    val retryCircleBg = if (isDarkTheme) RetryCharcoalCircle else MaterialTheme.colorScheme.surfaceVariant
    val onSheetColor = if (isDarkTheme) Color.White else MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShapeLg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple()
                    ) {
                        if (matchedTrack != null) {
                            onPlayTrack(matchedTrack)
                        } else {
                            onOpenInSearch(match.searchQuery)
                        }
                    }
            ) {
                MediaArtwork(
                    imageUrl = artworkUrl,
                    contentDescription = metadata.title,
                    trackType = matchedTrack?.trackType ?: "song",
                    quality = ArtworkQuality.HERO,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(ShapeLg)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = metadata.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = onSheetColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (metadata.artist.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = metadata.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (albumLine.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = albumLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = mutedColor.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (matchedTrack != null) {
                val isLiked by actionSheetViewModel
                    .isTrackLikedFlow(matchedTrack.id)
                    .collectAsState(initial = false)

                Button(
                    onClick = {
                        actionSheetViewModel.toggleLike(matchedTrack, isLiked, showToast = false)
                    },
                    shape = ShapeFull,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDarkTheme) Color.White else MaterialTheme.colorScheme.primary,
                        contentColor = if (isDarkTheme) Color.Black else MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = if (isLiked) AppIcons.ThumbsUpFilled else AppIcons.ThumbsUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isLiked) "Liked" else "Like",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = { actionSheetViewModel.openPlaylistSelector(listOf(matchedTrack)) },
                    shape = ShapeFull,
                    border = BorderStroke(1.dp, onSheetColor.copy(alpha = 0.25f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onSheetColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.AddToPlaylist,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            } else {
                Button(
                    onClick = { onOpenInSearch(match.searchQuery) },
                    shape = ShapeFull,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDarkTheme) Color.White else MaterialTheme.colorScheme.primary,
                        contentColor = if (isDarkTheme) Color.Black else MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Search in HyperMusic",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(top = 16.dp, bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = retryCircleBg,
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple()
                    ) { onRetry() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = AppIcons.AudioLines,
                        contentDescription = "Search for another song",
                        tint = onSheetColor,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Search for another song",
                style = MaterialTheme.typography.bodyMedium,
                color = mutedColor
            )
        }
    }
}

private fun errorCopyFor(
    reason: SongRecognitionError,
    retryAfterSeconds: Long? = null
): Pair<String, String?> = when (reason) {
    SongRecognitionError.NO_MATCH ->
        "Couldn't find a match" to "Try playing another part of the song or move closer."
    SongRecognitionError.NO_SIGNAL ->
        "Couldn't hear a song" to "Turn up the volume or hold your phone closer."
    SongRecognitionError.NOISY_AUDIO ->
        "Too noisy to match" to "Move closer to the speaker or reduce background noise."
    SongRecognitionError.AUDIO_CLIPPED ->
        "Audio is distorting" to "Step back slightly from the speaker and try again."
    SongRecognitionError.OFFLINE ->
        "You're offline" to "Connect to the internet and try again."
    SongRecognitionError.MICROPHONE_BUSY_OR_UNAVAILABLE ->
        "Microphone unavailable" to "Close other apps using the mic and try again."
    SongRecognitionError.RATE_LIMITED -> {
        val detail = if (retryAfterSeconds != null && retryAfterSeconds > 0L) {
            "Wait ${retryAfterSeconds}s before trying again."
        } else {
            "Wait a moment before trying again."
        }
        "Too many requests" to detail
    }
    SongRecognitionError.NETWORK_ERROR ->
        "Connection problem" to "Couldn't reach the recognition service."
    SongRecognitionError.SERVICE_ERROR ->
        "Recognition unavailable" to "The recognition service returned an unexpected error. Try again shortly."
    SongRecognitionError.PERMISSION_DENIED ->
        "Microphone access required" to "Allow microphone permission in App Settings to listen."
}

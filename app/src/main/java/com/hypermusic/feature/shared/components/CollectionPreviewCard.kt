package com.hypermusic.feature.shared.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.MediaListItem
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.Play
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.model.Track
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.DynamicColors
import com.hypermusic.core.utils.rememberDynamicColors

@Immutable
data class PreviewTrackUiState(
    val isCurrentTrack: Boolean = false,
    val isPlaying: Boolean = false,
    val downloadProgress: Float? = null,
    val downloadStatus: String? = null
)

@Composable
fun CollectionPreviewCard(
    collection: Track,
    onCardClick: () -> Unit,
    onPlayAllClick: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onTrackMoreClick: (Track) -> Unit,
    modifier: Modifier = Modifier,
    resolveTrackState: @Composable (Track) -> PreviewTrackUiState = { PreviewTrackUiState() }
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val cardWidth = minOf(configuration.screenWidthDp.dp * 0.82f, 320.dp)
    val previewTracks = (collection.previewTracks ?: emptyList()).take(3)

    val hasArtwork = !collection.artwork.isNullOrBlank()
    val fallbackColor = MaterialTheme.colorScheme.surfaceVariant
    val dynamicColors = rememberDynamicColors(
        context = context,
        imageUrl = collection.artwork,
        defaultBackground = fallbackColor
    )
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val dominantColor = dynamicColors.dominant
    val playButtonColor = when {
        !hasArtwork -> DynamicColors.DEFAULT.dominant
        dominantColor.luminance() <= 0.18f -> dominantColor
        else -> dynamicColors.gradientTop
    }

    val topBgColor = if (isDarkTheme) {
        if (hasArtwork) dynamicColors.gradientTop else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    } else {
        lerp(MaterialTheme.colorScheme.surface, dominantColor, if (hasArtwork) 0.28f else 0.08f)
    }
    val bottomBgColor = if (isDarkTheme) {
        if (hasArtwork) dynamicColors.gradientMid else MaterialTheme.colorScheme.surface
    } else {
        lerp(MaterialTheme.colorScheme.background, dominantColor, if (hasArtwork) 0.14f else 0.04f)
    }
    val primaryTextColor = if (isDarkTheme) Color.White else MaterialTheme.colorScheme.onBackground
    val secondaryTextColor = primaryTextColor.copy(alpha = 0.72f)

    Card(
        modifier = modifier
            .width(cardWidth)
            .clip(ShapeLg),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        shape = ShapeLg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to topBgColor, 1f to bottomBgColor))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onCardClick)
                    .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MediaArtwork(
                    imageUrl = collection.artwork,
                    contentDescription = collection.title,
                    trackType = collection.trackType,
                    quality = ArtworkQuality.CARD,
                    modifier = Modifier
                        .size(136.dp)
                        .shadow(8.dp, ShapeMd, clip = false)
                        .clip(ShapeMd)
                        .border(0.5.dp, primaryTextColor.copy(alpha = 0.14f), ShapeMd)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = collection.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            ),
                            color = primaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        val subtitleText = collection.artist.ifBlank {
                            collection.trackType?.replaceFirstChar { it.uppercase() } ?: "Collection"
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = secondaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    FilledIconButton(
                        onClick = onPlayAllClick,
                        modifier = Modifier.size(42.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = playButtonColor,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = AppIcons.Play,
                            contentDescription = "Play preview",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (previewTracks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    previewTracks.forEach { track ->
                        CollectionPreviewTrackRow(
                            track = track,
                            fallbackArtwork = collection.artwork,
                            titleColor = primaryTextColor,
                            subtitleColor = secondaryTextColor,
                            resolveTrackState = resolveTrackState,
                            onClick = { onTrackClick(track, previewTracks) },
                            onMoreClick = { onTrackMoreClick(track) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionPreviewTrackRow(
    track: Track,
    fallbackArtwork: String?,
    titleColor: Color,
    subtitleColor: Color,
    resolveTrackState: @Composable (Track) -> PreviewTrackUiState,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val trackState = resolveTrackState(track)
    MediaListItem(
        title = track.title,
        subtitle = track.artist.takeIf { it.isNotBlank() },
        imageUrl = track.artwork?.takeIf { it.isNotBlank() } ?: fallbackArtwork,
        onClick = onClick,
        onLongClick = onMoreClick,
        onMoreClick = onMoreClick,
        trackId = track.id,
        trackType = track.trackType,
        isDeviceLocal = track.isDeviceLocal,
        imageSize = 44.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        isCurrentTrack = trackState.isCurrentTrack,
        isPlaying = trackState.isPlaying,
        downloadProgress = trackState.downloadProgress,
        downloadStatus = trackState.downloadStatus,
        isCompact = true,
        titleColor = titleColor,
        subtitleColor = subtitleColor
    )
}

package com.hypermusic.feature.search.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.model.Track
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.rememberDominantColor
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.MediaDownloadIndicator
import com.hypermusic.core.designsystem.components.MediaListItem
import com.hypermusic.core.designsystem.components.MediaSubtitleText
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.Play
import com.hypermusic.core.designsystem.icon.Radio
import com.hypermusic.feature.shared.utils.MediaActionHandler
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.designsystem.theme.ShapeXs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchSpotlightCard(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onMoreClick: (() -> Unit)? = null,
    onPlayClick: (() -> Unit)? = null,
    onMixClick: (() -> Unit)? = null,
    onPreviewItemClick: ((Track) -> Unit)? = null,
    onPreviewItemMoreClick: ((Track) -> Unit)? = null,
    currentTrackId: String? = null,
    isPlaying: Boolean = false,
    downloadProgress: Float? = null,
    downloadStatus: String? = null
) {
    val context = LocalContext.current
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val dominantColor = rememberDominantColor(
        context = context,
        imageUrl = track.artwork,
        defaultColor = surfaceVariantColor
    )

    val cardBackgroundBrush = remember(dominantColor, isDark, surfaceVariantColor) {
        val startTint = dominantColor.copy(alpha = if (isDark) 0.35f else 0.20f)
        val endTint = surfaceVariantColor.copy(alpha = if (isDark) 0.55f else 0.40f)
        Brush.horizontalGradient(
            0.0f to startTint,
            0.55f to endTint.copy(alpha = if (isDark) 0.70f else 0.50f),
            1.0f to endTint
        )
    }

    val isPodcast = MediaActionHandler.isPodcastShow(track)
    val isUserProfile = MediaActionHandler.isUserProfile(track)
    val isArtist = !isUserProfile && (track.trackType == "artist" || track.id.startsWith("UC") || track.id.startsWith("HC"))
    val isCircularProfile = isArtist || isUserProfile
    val isPlaylist = track.trackType == "playlist" || track.id.startsWith("VL") || track.id.startsWith("PL") || track.id.startsWith("RD")
    val isPlayable = track.trackType in listOf("song", "video", "podcast_episode") || track.id.startsWith("MPED")
    val displayType = when {
        isPodcast -> "Podcast"
        isUserProfile -> "Profile"
        isArtist -> "Artist"
        isPlaylist -> "Playlist"
        isPlayable -> if (track.trackType == "video") "Video" else if (track.trackType == "podcast_episode" || track.id.startsWith("MPED")) "Episode" else "Song"
        track.trackType == "album" -> "Album"
        else -> "Top Result"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = "TOP RESULT",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            ),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp, start = 4.dp)
        )

        val progress = downloadProgress?.takeIf { it in 0f..1f }
        val isDownloading = downloadStatus == "DOWNLOADING" || (downloadStatus == null && progress != null)
        val hasPrimaryActions = !isUserProfile && !isPodcast && (onPlayClick != null || onMixClick != null)

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ShapeLg)
                .background(cardBackgroundBrush),
            colors = CardDefaults.cardColors(
                containerColor = Color.Transparent
            ),
            shape = ShapeLg
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isCompactWidth = maxWidth < 460.dp

                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = onClick,
                                onLongClick = onMoreClick,
                                onLongClickLabel = if (onMoreClick != null) "More options" else null
                            )
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(76.dp)) {
                                MediaArtwork(
                                    imageUrl = track.artwork,
                                    contentDescription = track.title,
                                    trackType = if (isPodcast) "podcast" else if (isUserProfile) "user_profile" else if (isArtist) "artist" else if (isPlaylist) "playlist" else track.trackType,
                                    contentScale = ContentScale.Crop,
                                    quality = ArtworkQuality.CARD,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(if (isCircularProfile) CircleShape else ShapeMd)
                                )
                                if (isDownloading) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .size(22.dp)
                                    ) {
                                        MediaDownloadIndicator(
                                            downloadProgress = downloadProgress,
                                            downloadStatus = downloadStatus,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(3.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Surface(
                                    shape = ShapeXs,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.75f else 0.85f),
                                    modifier = Modifier.padding(bottom = 6.dp)
                                ) {
                                    Text(
                                        text = displayType,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }

                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                val showExplicitBadge = track.isExplicitContent && !isCircularProfile
                                if (track.artist.isNotBlank() || showExplicitBadge) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    MediaSubtitleText(
                                        text = track.artist.orEmpty(),
                                        isExplicit = showExplicitBadge,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                            }

                            if (!isCompactWidth && hasPrimaryActions) {
                                Spacer(modifier = Modifier.width(12.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SpotlightActionButtons(
                                        onPlayClick = onPlayClick,
                                        onMixClick = onMixClick,
                                        isDark = isDark,
                                        fillWidth = false
                                    )
                                }
                            }
                        }

                        if (isCompactWidth && hasPrimaryActions) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SpotlightActionButtons(
                                    onPlayClick = onPlayClick,
                                    onMixClick = onMixClick,
                                    isDark = isDark,
                                    fillWidth = true
                                )
                            }
                        }
                    }

                    val previewTracks = remember(track.previewTracks) {
                        (track.previewTracks ?: emptyList()).take(3)
                    }
                    if (previewTracks.isNotEmpty() && !isUserProfile && !isPodcast) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            previewTracks.forEach { preview ->
                                val previewIsCircular = MediaActionHandler.isArtist(preview) || MediaActionHandler.isUserProfile(preview)
                                MediaListItem(
                                    title = preview.title,
                                    subtitle = preview.artist.takeIf { it.isNotBlank() },
                                    imageUrl = preview.artwork?.takeIf { it.isNotBlank() } ?: track.artwork,
                                    onClick = { onPreviewItemClick?.invoke(preview) ?: onClick() },
                                    onLongClick = onPreviewItemMoreClick?.let { cb -> { cb(preview) } },
                                    onMoreClick = onPreviewItemMoreClick?.let { cb -> { cb(preview) } },
                                    trackId = preview.id,
                                    trackType = preview.trackType,
                                    isCircular = previewIsCircular,
                                    isDeviceLocal = preview.isDeviceLocal,
                                    isExplicit = preview.isExplicitContent,
                                    isCurrentTrack = preview.id == currentTrackId,
                                    isPlaying = preview.id == currentTrackId && isPlaying,
                                    imageSize = 44.dp,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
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
private fun RowScope.SpotlightActionButtons(
    onPlayClick: (() -> Unit)?,
    onMixClick: (() -> Unit)?,
    isDark: Boolean,
    fillWidth: Boolean
) {
    val itemModifier = if (fillWidth) Modifier.weight(1f) else Modifier
    if (onPlayClick != null) {
        SpotlightActionButton(
            label = "Play",
            icon = AppIcons.Play,
            onClick = onPlayClick,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = itemModifier
        )
    }
    if (onMixClick != null) {
        SpotlightActionButton(
            label = "Mix",
            icon = AppIcons.Radio,
            onClick = onMixClick,
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.82f else 0.92f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            iconTint = MaterialTheme.colorScheme.primary,
            modifier = itemModifier
        )
    }
}

@Composable
private fun SpotlightActionButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    iconTint: Color = contentColor
) {
    Surface(
        onClick = onClick,
        shape = ShapeFull,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.height(38.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

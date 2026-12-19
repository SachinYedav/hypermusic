package com.hypermusic.core.designsystem.components

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.*
import com.hypermusic.core.designsystem.theme.ShapeXs
import com.hypermusic.core.utils.ArtworkQuality

/** Media row with artwork and playback/download status. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaListItem(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
    trackId: String? = null,
    trackType: String? = null,
    isCircular: Boolean = false,
    isDeviceLocal: Boolean = false,
    imageSize: Dp = 56.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    rippleColor: Color = Color.Unspecified,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    isCurrentTrack: Boolean = false,
    isPlaying: Boolean = false,
    downloadProgress: Float? = null,
    downloadStatus: String? = null,
    isCompact: Boolean = false,
    isExplicit: Boolean = false,
    titleColor: Color = MaterialTheme.colorScheme.onBackground,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    landscapeArtwork: Boolean = false
) {
    val indication = if (rippleColor != Color.Unspecified) ripple(color = rippleColor) else ripple()
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = indication,
            onClick = onClick,
            onLongClick = onLongClick
        )
    } else {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = indication,
            onClick = onClick
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickModifier)
            .then(
                if (isCurrentTrack) {
                    Modifier.semantics {
                        stateDescription = if (isPlaying) "Playing" else "Current track, paused"
                    }
                } else {
                    Modifier
                }
            )
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingContent != null) {
            leadingContent()
            Spacer(modifier = Modifier.width(12.dp))
        }

        val artworkShape = if (isCircular) CircleShape else ShapeXs
        val artworkFrame = if (landscapeArtwork) Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            else Modifier.fillMaxSize()
        Box(
            modifier = Modifier.size(imageSize),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = artworkFrame.clip(artworkShape)) {
                MediaArtwork(
                    imageUrl = imageUrl,
                    contentDescription = title,
                    trackType = trackType,
                    isDeviceLocal = isDeviceLocal,
                    contentScale = ContentScale.Crop,
                    quality = if (landscapeArtwork) ArtworkQuality.VIDEO_THUMBNAIL else ArtworkQuality.THUMBNAIL,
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
        }

        Spacer(modifier = Modifier.width(if (isCompact) 12.dp else 16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = (if (isCompact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge).copy(
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (!subtitle.isNullOrBlank() || isExplicit) {
                Spacer(modifier = Modifier.height(2.dp))
                MediaSubtitleText(
                    text = subtitle.orEmpty(),
                    isExplicit = isExplicit,
                    style = if (isCompact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = subtitleColor,
                    badgeSize = if (isCompact) 13.dp else 14.dp
                )
            }
        }

        if (trailingContent != null) {
            trailingContent()
        } else if (onMoreClick != null) {
            MediaMoreButton(
                onClick = onMoreClick,
                tint = subtitleColor,
                iconSize = if (isCompact) 18.dp else 24.dp,
                downloadProgress = downloadProgress,
                downloadStatus = downloadStatus,
                modifier = if (isCompact) Modifier.size(32.dp) else Modifier
            )
        }
    }
}

/** Keeps the explicit badge visible when the subtitle is empty. */
@Composable
fun MediaSubtitleText(
    text: String,
    modifier: Modifier = Modifier,
    isExplicit: Boolean = false,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign: TextAlign? = null,
    maxLines: Int = 1,
    badgeSize: Dp = 14.dp,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = horizontalArrangement
    ) {
        if (isExplicit) {
            Icon(
                imageVector = AppIcons.ExplicitBadge,
                contentDescription = "Explicit",
                tint = color,
                modifier = Modifier
                    .padding(end = if (text.isNotBlank()) 4.dp else 0.dp)
                    .size(badgeSize)
            )
        }
        if (text.isNotBlank()) {
            Text(
                text = text,
                style = style.copy(color = color, textAlign = textAlign ?: style.textAlign),
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Keeps More available while displaying the shared per-track download state. */
@Composable
fun MediaMoreButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    downloadProgress: Float? = null,
    downloadStatus: String? = null
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = "More options" }
    ) {
        MediaDownloadIndicator(downloadProgress, downloadStatus, Modifier.size(iconSize), tint)
    }
}

@Composable
fun MediaDownloadIndicator(
    downloadProgress: Float?,
    downloadStatus: String?,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val progress = downloadProgress?.takeIf { it in 0f..1f }
    val isDownloading = downloadStatus == "DOWNLOADING" || (downloadStatus == null && progress != null)

    if (isDownloading) {
        val statusDescription = if (progress == null || progress == 0f) {
            "Preparing download"
        } else {
            "Downloading ${(progress * 100).toInt()} percent"
        }
        val statusModifier = modifier.semantics {
            stateDescription = statusDescription
        }
        if (progress == null || progress == 0f) {
            CircularProgressIndicator(
                modifier = statusModifier,
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        } else {
            CircularProgressIndicator(
                progress = { progress },
                modifier = statusModifier,
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    } else {
        Icon(
            imageVector = AppIcons.MoreVertical,
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )
    }
}

/** Formats positive seconds as `M:SS` or `H:MM:SS` for track subtitles. */
fun formatCompactTrackDuration(seconds: Long): String {
    val safeSeconds = seconds.coerceAtLeast(0L)
    val hours = safeSeconds / 3600L
    val mins = (safeSeconds % 3600L) / 60L
    val secs = safeSeconds % 60L
    val secStr = secs.toString().padStart(2, '0')
    return if (hours > 0L) {
        "$hours:${mins.toString().padStart(2, '0')}:$secStr"
    } else {
        "$mins:$secStr"
    }
}

/** Pins each chronological bucket header below the screen top bar while rows scroll underneath. */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.stickyDateSectionHeader(title: String) {
    stickyHeader(key = "hdr_$title", contentType = "header") {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

package com.hypermusic.feature.stats.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.MediaMoreButton
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.designsystem.theme.ShapeXs
import com.hypermusic.core.model.RankedAlbumStat
import com.hypermusic.core.model.RankedArtistStat
import com.hypermusic.core.model.RankedTrackStat
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.feature.shared.components.rememberResolvedArtistAvatarUrl
import com.hypermusic.feature.stats.StatsFormatters

@Composable
internal fun RankNumber(rank: Int) {
    val isTopThree = rank in 1..3
    Text(
        text = "$rank",
        style = MaterialTheme.typography.bodyMedium.copy(
            fontWeight = if (isTopThree) FontWeight.Bold else FontWeight.SemiBold
        ),
        color = if (isTopThree) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.widthIn(min = 28.dp)
    )
}

@Composable
internal fun TrackStatsTrailing(
    stat: RankedTrackStat,
    downloadProgress: Float?,
    downloadStatus: String?,
    onMoreClick: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.padding(start = 10.dp)
        ) {
            Text(
                text = StatsFormatters.formatPlayCount(stat.playCount),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = StatsFormatters.formatDuration(stat.totalListenTimeMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
        MediaMoreButton(
            onClick = onMoreClick,
            downloadProgress = downloadProgress,
            downloadStatus = downloadStatus,
            iconSize = 20.dp,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RankedGridCard(
    rank: Int,
    title: String,
    subtitle: String?,
    statsLine: String,
    imageUrl: String?,
    trackType: String,
    isCircular: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null
) {
    val artworkShape = if (isCircular) CircleShape else ShapeXs
    val textAlign = if (isCircular) TextAlign.Center else TextAlign.Start
    val horizontalAlignment = if (isCircular) Alignment.CenterHorizontally else Alignment.Start

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(ShapeSm)
            .combinedClickable(
                enabled = enabled || onLongClick != null,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                onClick = { if (enabled) onClick() else onLongClick?.invoke() },
                onLongClick = onLongClick
            )
            .padding(4.dp),
        horizontalAlignment = horizontalAlignment
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            MediaArtwork(
                imageUrl = imageUrl,
                contentDescription = title,
                trackType = trackType,
                contentScale = ContentScale.Crop,
                quality = ArtworkQuality.CARD,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(artworkShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            Box(
                modifier = Modifier
                    .align(if (isCircular) Alignment.BottomEnd else Alignment.TopStart)
                    .padding(if (isCircular) 4.dp else 6.dp)
                    .clip(if (isCircular) ShapeFull else ShapeXs)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = if (isCircular) 7.dp else 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign
        )

        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = statsLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = textAlign
        )
    }
}

@Composable
internal fun rememberRankedArtistArtwork(stat: RankedArtistStat): String? =
    rememberResolvedArtistAvatarUrl(
        artistId = stat.artistId,
        fallbackUrl = stat.artworkUrl,
        preferRemoteArtistAvatar = true
    )

internal fun RankedArtistStat.navigableArtistId(): String? =
    artistId?.takeIf { it.isNotBlank() && (it.startsWith("UC") || it.startsWith("HC")) }

internal fun RankedAlbumStat.navigableAlbumId(): String? =
    albumId?.takeIf { it.isNotBlank() }

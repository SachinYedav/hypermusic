package com.hypermusic.feature.shared.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.Play
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.rememberDynamicColors

@Composable
fun FeatureBannerCard(
    title: String,
    subtitle: String,
    artworkUrls: List<String>,
    heroArtwork: String?,
    onCardClick: () -> Unit,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
    fallbackTrackType: String? = "playlist",
    clickLabel: String = "Open $title",
    actionContentDescription: String = "Play $title",
    actionIcon: ImageVector = AppIcons.Play,
    artworkOverlay: (@Composable BoxScope.(primaryTextColor: Color) -> Unit)? = null,
    fallbackVisual: (@Composable BoxScope.(primaryTextColor: Color) -> Unit)? = null
) {
    val context = LocalContext.current
    val resolvedHeroArtwork = heroArtwork?.takeIf(String::isNotBlank) ?: artworkUrls.firstOrNull()
    val hasArtwork = !resolvedHeroArtwork.isNullOrBlank()
    val fallbackColor = MaterialTheme.colorScheme.surfaceVariant
    val dynamicColors = rememberDynamicColors(
        context = context,
        imageUrl = resolvedHeroArtwork,
        defaultBackground = fallbackColor
    )
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val startBgColor = if (isDarkTheme) {
        if (hasArtwork) dynamicColors.gradientTop else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    } else {
        lerp(MaterialTheme.colorScheme.surface, dynamicColors.dominant, if (hasArtwork) 0.24f else 0.08f)
    }
    val endBgColor = if (isDarkTheme) {
        if (hasArtwork) dynamicColors.gradientMid else MaterialTheme.colorScheme.surface
    } else {
        lerp(MaterialTheme.colorScheme.background, dynamicColors.dominant, if (hasArtwork) 0.12f else 0.04f)
    }
    val primaryTextColor = if (isDarkTheme) Color.White else MaterialTheme.colorScheme.onBackground
    val secondaryTextColor = primaryTextColor.copy(alpha = 0.72f)

    Card(
        modifier = modifier.clip(ShapeLg),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        shape = ShapeLg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .defaultMinSize(minHeight = 136.dp)
                .background(Brush.horizontalGradient(0f to startBgColor, 1f to endBgColor))
                .clickable(
                    onClickLabel = clickLabel,
                    onClick = onCardClick
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 16.dp, top = 16.dp, bottom = 14.dp, end = 12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = primaryTextColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = secondaryTextColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.weight(1f).defaultMinSize(minHeight = 8.dp))
                FilledIconButton(
                    onClick = onActionClick,
                    modifier = Modifier.size(40.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = primaryTextColor.copy(alpha = 0.18f),
                        contentColor = primaryTextColor
                    )
                ) {
                    Icon(
                        imageVector = actionIcon,
                        contentDescription = actionContentDescription,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Box(modifier = Modifier.width(136.dp).fillMaxHeight()) {
                when {
                    artworkUrls.size >= 4 -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            for (rowIndex in 0..1) {
                                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    for (colIndex in 0..1) {
                                        MediaArtwork(
                                            imageUrl = artworkUrls[rowIndex * 2 + colIndex],
                                            contentDescription = null,
                                            quality = ArtworkQuality.CARD,
                                            modifier = Modifier.weight(1f).fillMaxHeight()
                                        )
                                    }
                                }
                            }
                        }
                    }
                    hasArtwork || fallbackVisual == null -> {
                        MediaArtwork(
                            imageUrl = resolvedHeroArtwork,
                            contentDescription = title,
                            trackType = fallbackTrackType,
                            quality = ArtworkQuality.CARD,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        fallbackVisual(primaryTextColor)
                    }
                }
                artworkOverlay?.invoke(this, primaryTextColor)
            }
        }
    }
}

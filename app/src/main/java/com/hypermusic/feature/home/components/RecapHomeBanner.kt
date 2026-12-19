package com.hypermusic.feature.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.model.HomeRecapBanner
import com.hypermusic.feature.shared.components.FeatureBannerCard

private val RECAP_BANNER_MAX_WIDTH = 480.dp

@Composable
internal fun RecapHomeBanner(
    banner: HomeRecapBanner,
    onOpenRecap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artworkUrls = remember(banner.topArtworks) {
        banner.topArtworks.asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .take(4)
            .toList()
    }
    val heroArtwork = artworkUrls.firstOrNull()
    val hasArtwork = heroArtwork != null
    val yearLabel = banner.event.shortBadge

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart
    ) {
        FeatureBannerCard(
            title = "$yearLabel Recap",
            subtitle = "Top songs, artists & moments",
            artworkUrls = artworkUrls,
            heroArtwork = heroArtwork,
            onCardClick = onOpenRecap,
            onActionClick = onOpenRecap,
            modifier = Modifier
                .widthIn(max = RECAP_BANNER_MAX_WIDTH)
                .fillMaxWidth(),
            clickLabel = "Open $yearLabel Recap",
            actionContentDescription = "Open $yearLabel Recap",
            artworkOverlay = if (hasArtwork) {
                { RecapArtworkYearOverlay(yearLabel = yearLabel) }
            } else {
                null
            },
            fallbackVisual = { primaryTextColor ->
                RecapTypographicFallback(
                    yearLabel = yearLabel,
                    primaryTextColor = primaryTextColor
                )
            }
        )
    }
}

@Composable
private fun RecapArtworkYearOverlay(yearLabel: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.62f)
                )
            )
            .padding(10.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        Text(
            text = yearLabel,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            ),
            color = Color.White
        )
    }
}

@Composable
private fun RecapTypographicFallback(
    yearLabel: String,
    primaryTextColor: Color
) {
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val panelColor = if (isDarkTheme) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(panelColor)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "RECAP",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            ),
            color = primaryTextColor.copy(alpha = 0.62f)
        )
        Text(
            text = yearLabel,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.8).sp
            ),
            color = primaryTextColor
        )
    }
}

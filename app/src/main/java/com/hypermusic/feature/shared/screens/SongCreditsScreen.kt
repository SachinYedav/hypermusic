package com.hypermusic.feature.shared.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ErrorStateView
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.ChevronRight
import com.hypermusic.core.designsystem.icon.Users
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.model.SongCreditSection
import com.hypermusic.core.model.normalizedArtistCredits
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.rememberDominantColor
import com.hypermusic.feature.shared.components.rememberResolvedArtistAvatarUrl
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SongCreditsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToArtist: (id: String, isUserProfile: Boolean) -> Unit,
    viewModel: SongCreditsViewModel = koinViewModel(),
    actionSheetViewModel: ActionSheetViewModel = koinInject()
) {
    val uiState by viewModel.uiState.collectAsState()
    val header = uiState.header
    val listState = rememberLazyListState()

    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val topSafeArea = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val minHeaderHeight = topSafeArea + 56.dp
    val isCompactHeight = configuration.screenHeightDp < 500
    val screenWidth = configuration.screenWidthDp.dp
    val artworkSize = if (isCompactHeight) 130.dp else minOf(screenWidth * 0.56f, 230.dp)

    val context = LocalContext.current
    val dominantColor = rememberDominantColor(context, header.artworkUrl, MaterialTheme.colorScheme.surfaceVariant)
    val backgroundColor = MaterialTheme.colorScheme.background

    val collapseThresholdPx = with(density) {
        (minHeaderHeight + artworkSize + 32.dp).toPx().coerceAtLeast(1f)
    }

    val titleAlpha by remember(collapseThresholdPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                val fraction = (listState.firstVisibleItemScrollOffset / collapseThresholdPx).coerceIn(0f, 1f)
                if (fraction <= 0.60f) 0f
                else ((fraction - 0.60f) / 0.40f).coerceIn(0f, 1f)
            }
        }
    }

    val hasHeaderContent = header.title.isNotBlank() ||
        uiState is SongCreditsUiState.Ready ||
        uiState is SongCreditsUiState.Empty
    val topBarTint = MaterialTheme.colorScheme.onBackground

    ScreenWrapper(disableSafeAreaTop = true) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                uiState is SongCreditsUiState.Loading && !hasHeaderContent -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WaveLoader()
                    }
                }
                uiState is SongCreditsUiState.Error && !hasHeaderContent -> {
                    val errorState = uiState as SongCreditsUiState.Error
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ErrorStateView(
                            error = errorState.error,
                            onRetry = viewModel::retry
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                    ) {
                        item(key = "song_credits_header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                dominantColor.copy(alpha = 0.50f),
                                                dominantColor.copy(alpha = 0.18f),
                                                backgroundColor
                                            )
                                        )
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Spacer(modifier = Modifier.height(minHeaderHeight + 8.dp))

                                MediaArtwork(
                                    imageUrl = header.artworkUrl,
                                    contentDescription = header.title,
                                    trackType = header.trackType,
                                    contentScale = ContentScale.Crop,
                                    quality = ArtworkQuality.HERO,
                                    modifier = Modifier
                                        .size(artworkSize)
                                        .shadow(12.dp, MaterialTheme.shapes.medium)
                                        .clip(MaterialTheme.shapes.medium)
                                )

                                Spacer(modifier = Modifier.height(16.dp))

                                SongCreditsInfoSection(
                                    header = header,
                                    onArtistClick = {
                                        val artists = header.artists.normalizedArtistCredits()
                                        val single = artists.singleOrNull()
                                        if (single != null) {
                                            onNavigateToArtist(single.id, single.isUserProfile)
                                        } else if (artists.isNotEmpty()) {
                                            actionSheetViewModel.openArtistSelector(artists)
                                        }
                                    }
                                )
                            }
                        }

                        when (val state = uiState) {
                            is SongCreditsUiState.Loading -> {
                                item(key = "song_credits_loading") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 48.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        WaveLoader()
                                    }
                                }
                            }
                            is SongCreditsUiState.Error -> {
                                item(key = "song_credits_error") {
                                    ErrorStateView(
                                        error = state.error,
                                        onRetry = viewModel::retry,
                                        modifier = Modifier.padding(top = 24.dp)
                                    )
                                }
                            }
                            is SongCreditsUiState.Empty -> {
                                item(key = "song_credits_empty") {
                                    EmptyStateView(
                                        icon = AppIcons.Users,
                                        title = "No credits available",
                                        subtitle = if (header.trackType == "video") {
                                            "Song credits aren't available for this video."
                                        } else {
                                            "Song credits aren't available for this track."
                                        },
                                        modifier = Modifier.padding(top = 24.dp)
                                    )
                                }
                            }
                            is SongCreditsUiState.Ready -> {
                                item(key = "song_credits_section_heading") {
                                    Text(
                                        text = "Credits",
                                        fontSize = 18.sp,
                                        lineHeight = 24.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp)
                                    )
                                }
                                itemsIndexed(
                                    items = state.credits.sections,
                                    key = { index, section -> "${index}_${section.role}" },
                                    contentType = { _, _ -> "credit_section" }
                                ) { _, section ->
                                    SongCreditSectionItem(section = section)
                                }
                            }
                        }
                    }
                }
            }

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
                    .padding(top = topSafeArea, start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(imageVector = AppIcons.ArrowLeft, contentDescription = "Back", tint = topBarTint)
                }

                Text(
                    text = header.title.ifBlank { "Song credits" },
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = topBarTint,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .weight(1f)
                        .graphicsLayer { alpha = titleAlpha },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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

@Composable
private fun SongCreditsInfoSection(
    header: SongCreditsHeader,
    onArtistClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 0.dp, bottom = 16.dp)
    ) {
        if (header.title.isNotBlank()) {
            Text(
                text = header.title,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        val navigableArtists = header.artists.normalizedArtistCredits()
        val navigableAuthorName = navigableArtists.takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { it.name }
            ?.ifBlank { header.artist }

        if (!navigableAuthorName.isNullOrBlank()) {
            val singleArtist = navigableArtists.singleOrNull()
            val avatarUrl = rememberResolvedArtistAvatarUrl(
                artistId = singleArtist?.id,
                fallbackUrl = null,
                preferRemoteArtistAvatar = false
            )
            Row(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clip(ShapeSm)
                    .clickable(onClick = onArtistClick)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (avatarUrl != null) {
                    MediaArtwork(
                        imageUrl = avatarUrl,
                        contentDescription = navigableAuthorName,
                        trackType = if (singleArtist?.isUserProfile == true) "user_profile" else "artist",
                        contentScale = ContentScale.Crop,
                        quality = ArtworkQuality.THUMBNAIL,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                    )
                }
                Text(
                    text = navigableAuthorName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = AppIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else if (header.artist.isNotBlank()) {
            Text(
                text = header.artist,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        val secondarySummary = remember(header.album, header.metadataLine) {
            mergeSongCreditsMetadata(album = header.album, metadataLine = header.metadataLine)
        }
        if (!secondarySummary.isNullOrBlank()) {
            Text(
                text = secondarySummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun SongCreditSectionItem(section: SongCreditSection) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = section.role,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        section.names.forEach { contributor ->
            Text(
                text = contributor,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

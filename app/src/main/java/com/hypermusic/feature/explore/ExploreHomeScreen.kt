package com.hypermusic.feature.explore

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ErrorStateView
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.BarChart2
import com.hypermusic.core.designsystem.icon.Disc3
import com.hypermusic.core.designsystem.icon.Flame
import com.hypermusic.core.designsystem.icon.LayoutTemplate
import com.hypermusic.core.designsystem.icon.Music
import com.hypermusic.core.designsystem.icon.Podcast
import com.hypermusic.core.designsystem.icon.Search
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.feature.shared.components.CategoryIconTile
import com.hypermusic.feature.shared.components.CategoryTile
import com.hypermusic.feature.shared.components.FeedCarousel
import com.hypermusic.feature.shared.components.ShelfSectionHeader
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import com.hypermusic.feature.shared.utils.MediaActionHandler
import com.hypermusic.feature.shared.utils.ShortcutChartsColor
import com.hypermusic.feature.shared.utils.ShortcutMoodsColor
import com.hypermusic.feature.shared.utils.ShortcutNewColor
import com.hypermusic.feature.shared.utils.ShortcutPodcastsColor
import com.hypermusic.feature.shared.utils.fallbackCategoryColor
import com.hypermusic.feature.shared.utils.resolveCategoryColor
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

private const val DEFAULT_MOODS_AND_GENRES_ID = "FEmusic_moods_and_genres"
private const val DEFAULT_MOODS_AND_GENRES_TITLE = "Moods & genres"
private val MOODS_GRID_HEIGHT = 204.dp
private val MOODS_TILE_WIDTH = 168.dp
private val EXPLORE_HUB_BROWSE_IDS = setOf(
    "FEmusic_moods_and_genres",
    "FEmusic_charts",
    "FEmusic_new_releases",
    "FEmusic_non_music_audio",
    "FEmusic_podcasts"
)

@Composable
fun ExploreHomeScreen(
    onNavigateToCollection: (type: String, id: String, title: String?, subtitle: String?, artworkUrl: String?) -> Unit,
    onNavigateToCatalog: (endpoint: String, title: String?, subtitle: String?) -> Unit,
    onNavigateToCategory: (categoryId: String, title: String) -> Unit,
    onNavigateToSearch: () -> Unit = {},
    viewModel: ExploreHomeViewModel = koinViewModel()
) {
    val playerRepository: PlayerRepository = koinInject()
    val actionSheetViewModel: ActionSheetViewModel = koinInject()
    val uiState by viewModel.uiState.collectAsState()
    val listState = rememberLazyListState()

    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "exploreDividerAlpha"
    )

    ScreenWrapper(disableSafeAreaTop = false) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Explore",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                IconButton(onClick = onNavigateToSearch) {
                    Icon(
                        imageVector = AppIcons.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = dividerAlpha },
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            )

            when (val state = uiState) {
                is ExploreHomeUiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WaveLoader()
                    }
                }
                is ExploreHomeUiState.Error -> {
                    val friendly = state.friendlyError ?: ErrorClassifier.classify(state.message)
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ErrorStateView(
                            error = friendly,
                            onRetry = { viewModel.loadExplore() }
                        )
                    }
                }
                is ExploreHomeUiState.Success -> {
                    if (state.shortcuts.isEmpty() && state.genreShelves.isEmpty() && state.shelves.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyStateView(
                                icon = AppIcons.Music,
                                title = "No content available",
                                subtitle = "There are no explore sections available right now."
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                top = 8.dp,
                                bottom = LocalBottomContentPadding.current
                            )
                        ) {
                            if (state.shortcuts.isNotEmpty()) {
                                item(key = "explore_shortcuts", contentType = "shortcuts") {
                                    ExploreShortcutGrid(
                                        shortcuts = state.shortcuts,
                                        onShortcutClick = onNavigateToCategory
                                    )
                                }
                            }

                            state.shelves.forEachIndexed { index, shelf ->
                                item(
                                    key = "explore_shelf_${shelf.title.ifBlank { shelf.id }}_$index",
                                    contentType = shelf.type
                                ) {
                                    FeedCarousel(
                                        shelf = shelf,
                                        onTrackClick = { track ->
                                            MediaActionHandler.handleTrackClick(
                                                track = track,
                                                onNavigateToCollection = onNavigateToCollection,
                                                playerRepository = playerRepository,
                                                shelfItems = shelf.items,
                                                shelfSource = PlaybackSource(PlaybackSource.Kind.SHELF, shelf.title, shelf.id),
                                                onNavigateToCatalog = onNavigateToCatalog
                                            )
                                        },
                                        onMoreClick = { track ->
                                            MediaActionHandler.handleTrackMoreClick(
                                                track = track,
                                                actionSheetViewModel = actionSheetViewModel
                                            )
                                        },
                                        onShelfMoreClick = { targetShelf ->
                                            handleShelfMoreClick(
                                                shelf = targetShelf,
                                                onNavigateToCollection = onNavigateToCollection,
                                                onNavigateToCatalog = onNavigateToCatalog,
                                                onNavigateToCategory = onNavigateToCategory
                                            )
                                        },
                                        onPlayAll = { tracks ->
                                            val playableTracks = MediaActionHandler.filterPlayableTracks(tracks)
                                            if (playableTracks.isNotEmpty()) {
                                                playerRepository.playTracks(
                                                    playableTracks,
                                                    source = PlaybackSource(PlaybackSource.Kind.SHELF, shelf.title, shelf.id)
                                                )
                                            }
                                        }
                                    )
                                }

                                if (index == 0) {
                                    genreShelfItems(state.genreShelves, onNavigateToCategory)
                                }
                            }

                            if (state.shelves.isEmpty()) {
                                genreShelfItems(state.genreShelves, onNavigateToCategory)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.genreShelfItems(
    shelves: List<BrowseShelf>,
    onNavigateToCategory: (categoryId: String, title: String) -> Unit
) {
    shelves.forEachIndexed { index, shelf ->
        item(key = "explore_genre_${shelf.id}_$index", contentType = "moods_and_genres") {
            MoodsAndGenresPreview(
                shelf = shelf,
                onSeeAll = {
                    val endpoint = shelf.moreEndpoint?.takeIf { it.isNotBlank() } ?: DEFAULT_MOODS_AND_GENRES_ID
                    onNavigateToCategory(endpoint, shelf.title.ifBlank { DEFAULT_MOODS_AND_GENRES_TITLE })
                },
                onCategoryClick = onNavigateToCategory
            )
        }
    }
}

private fun handleShelfMoreClick(
    shelf: BrowseShelf,
    onNavigateToCollection: (type: String, id: String, title: String?, subtitle: String?, artworkUrl: String?) -> Unit,
    onNavigateToCatalog: (endpoint: String, title: String?, subtitle: String?) -> Unit,
    onNavigateToCategory: (categoryId: String, title: String) -> Unit
) {
    val endpoint = shelf.moreEndpoint?.takeIf { it.isNotBlank() } ?: return
    val cleanId = MediaActionHandler.extractBrowseId(endpoint)
    when {
        cleanId.startsWith("VL") || cleanId.startsWith("PL") -> {
            onNavigateToCollection("playlist", cleanId.removePrefix("VL"), shelf.title, null, null)
        }
        cleanId in EXPLORE_HUB_BROWSE_IDS -> {
            onNavigateToCategory(cleanId, shelf.title)
        }
        else -> {
            onNavigateToCatalog(endpoint, shelf.title, null)
        }
    }
}

@Composable
private fun ExploreShortcutGrid(
    shortcuts: List<Track>,
    onShortcutClick: (categoryId: String, title: String) -> Unit
) {
    val columns = if (LocalConfiguration.current.screenWidthDp >= 600) 4 else 2
    val rows = remember(shortcuts, columns) { shortcuts.chunked(columns) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        rows.forEachIndexed { rowIndex, rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowItems.forEachIndexed { colIndex, shortcut ->
                    val fallbackIndex = rowIndex * columns + colIndex
                    val baseId = shortcut.id.substringBefore("|||")
                    CategoryIconTile(
                        title = shortcut.title,
                        icon = shortcutIcon(baseId),
                        color = shortcut.accentColor?.let { Color(it) }
                            ?: shortcutColor(baseId, fallbackIndex),
                        modifier = Modifier.weight(1f),
                        onClick = { onShortcutClick(baseId, shortcut.title) }
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private fun shortcutIcon(id: String): ImageVector = when (id) {
    "FEmusic_new_releases", "new" -> AppIcons.Flame
    "FEmusic_charts", "charts" -> AppIcons.BarChart2
    "FEmusic_moods_and_genres", "moods", "moods_and_genres" -> AppIcons.LayoutTemplate
    "FEmusic_non_music_audio", "FEmusic_podcasts", "podcasts" -> AppIcons.Podcast
    else -> AppIcons.Disc3
}

private fun shortcutColor(id: String, fallbackIndex: Int): Color = when (id) {
    "FEmusic_new_releases", "new" -> ShortcutNewColor
    "FEmusic_charts", "charts" -> ShortcutChartsColor
    "FEmusic_moods_and_genres", "moods", "moods_and_genres" -> ShortcutMoodsColor
    "FEmusic_non_music_audio", "FEmusic_podcasts", "podcasts" -> ShortcutPodcastsColor
    else -> fallbackCategoryColor(fallbackIndex)
}

@Composable
private fun MoodsAndGenresPreview(
    shelf: BrowseShelf,
    onSeeAll: () -> Unit,
    onCategoryClick: (id: String, title: String) -> Unit
) {
    Column(modifier = Modifier.padding(bottom = 16.dp)) {
        ShelfSectionHeader(
            title = shelf.title.ifBlank { DEFAULT_MOODS_AND_GENRES_TITLE },
            trailingContent = {
                TextButton(
                    onClick = onSeeAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = "Show all",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        )

        LazyHorizontalGrid(
            rows = GridCells.Fixed(2),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(MOODS_GRID_HEIGHT)
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { index, item -> "${item.id}_$index" },
                contentType = { _, _ -> "category_tile" }
            ) { index, item ->
                CategoryTile(
                    title = item.title,
                    color = resolveCategoryColor(item.accentColor, index),
                    modifier = Modifier.width(MOODS_TILE_WIDTH),
                    onClick = { onCategoryClick(item.id, item.title) }
                )
            }
        }
    }
}

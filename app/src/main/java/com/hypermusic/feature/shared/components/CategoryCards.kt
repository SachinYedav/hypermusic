package com.hypermusic.feature.shared.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.feature.shared.utils.categoryGradientColors
import com.hypermusic.feature.shared.utils.extractCategoryMonogram
import com.hypermusic.feature.shared.utils.isCompactCategoryMonogram
import com.hypermusic.feature.shared.utils.resolveCategoryColor

private val CATEGORY_CARD_HEIGHT = 96.dp
private val CATEGORY_ICON_TILE_HEIGHT = 76.dp

@Composable
private fun CategoryCardSurface(
    title: String,
    color: Color,
    titleStyle: TextStyle,
    titleEndPadding: Dp,
    maxLines: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = CATEGORY_CARD_HEIGHT,
    decoration: @Composable BoxScope.() -> Unit
) {
    val gradientColors = remember(color) { categoryGradientColors(color) }

    Box(
        modifier = modifier
            .height(height)
            .clip(ShapeSm)
            .drawWithCache {
                val brush = Brush.linearGradient(
                    colors = gradientColors,
                    start = Offset(size.width, 0f),
                    end = Offset(0f, size.height)
                )
                onDrawBehind { drawRect(brush = brush) }
            }
            .clickable(onClick = onClick)
    ) {
        decoration()
        Text(
            text = title,
            style = titleStyle,
            color = Color.White,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 12.dp, end = titleEndPadding)
        )
    }
}

@Composable
fun CategoryTile(
    title: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val monogram = remember(title) { extractCategoryMonogram(title) }
    val monogramSize = if (isCompactCategoryMonogram(monogram)) 62.sp else 78.sp

    CategoryCardSurface(
        title = title,
        color = color,
        titleStyle = MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.Bold,
            lineHeight = 20.sp
        ),
        titleEndPadding = 40.dp,
        maxLines = 2,
        onClick = onClick,
        modifier = modifier.fillMaxWidth()
    ) {
        if (monogram.isNotEmpty()) {
            Text(
                text = monogram,
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.26f),
                    fontSize = monogramSize,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-3).sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clearAndSetSemantics {}
                    .graphicsLayer {
                        rotationZ = 18f
                        translationX = 8.dp.toPx()
                        translationY = 18.dp.toPx()
                    }
            )
        }
    }
}

@Composable
fun CategoryCards(
    shelves: List<BrowseShelf>,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    gridState: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(
        start = 16.dp,
        top = 16.dp,
        end = 16.dp,
        bottom = LocalBottomContentPadding.current
    ),
    topContent: (LazyGridScope.() -> Unit)? = null,
    onCategoryPress: (String, String) -> Unit
) {
    val allItems = remember(shelves) {
        shelves.flatMap { it.items }.distinctBy { it.id }
    }

    val hasMultipleNamedShelves = remember(shelves) {
        shelves.count { it.title.isNotBlank() && !it.title.equals("Moods & Genres", ignoreCase = true) } > 1
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 156.dp),
        state = gridState,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize()
    ) {
        topContent?.invoke(this)

        if (isLoading) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    WaveLoader()
                }
            }
        } else if (hasMultipleNamedShelves) {
            var colorOffset = 0
            shelves.forEachIndexed { shelfIndex, shelf ->
                if (shelf.items.isNotEmpty()) {
                    if (shelf.title.isNotBlank()) {
                        categoryShelfHeader(
                            key = "shelf_hdr_${shelf.id}_$shelfIndex",
                            title = shelf.title,
                            topPadding = if (shelfIndex > 0) 12.dp else 0.dp
                        )
                    }
                    categoryGridItems(
                        items = shelf.items,
                        keyPrefix = "s${shelfIndex}_",
                        colorOffset = colorOffset,
                        onCategoryPress = onCategoryPress
                    )
                    colorOffset += shelf.items.size
                }
            }
        } else {
            val singleTitle = shelves.firstOrNull()?.title?.takeIf { it.isNotBlank() }
            if (singleTitle != null) {
                categoryShelfHeader(
                    key = "shelf_single_hdr",
                    title = singleTitle,
                    topPadding = 0.dp
                )
            }
            categoryGridItems(
                items = allItems,
                keyPrefix = "",
                colorOffset = 0,
                onCategoryPress = onCategoryPress
            )
        }
    }
}

private fun LazyGridScope.categoryShelfHeader(
    key: String,
    title: String,
    topPadding: Dp
) {
    item(span = { GridItemSpan(maxLineSpan) }, key = key) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = topPadding, bottom = 2.dp)
        )
    }
}

private fun LazyGridScope.categoryGridItems(
    items: List<Track>,
    keyPrefix: String,
    colorOffset: Int,
    onCategoryPress: (String, String) -> Unit
) {
    itemsIndexed(
        items = items,
        key = { index, item -> "${keyPrefix}${item.id}_$index" },
        contentType = { _, _ -> "category" }
    ) { index, item ->
        CategoryTile(
            title = item.title,
            color = resolveCategoryColor(item.accentColor, colorOffset + index),
            onClick = { onCategoryPress(item.id, item.title) }
        )
    }
}

@Composable
fun CategoryIconTile(
    title: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = CATEGORY_ICON_TILE_HEIGHT,
    onClick: () -> Unit
) {
    CategoryCardSurface(
        title = title,
        color = color,
        titleStyle = MaterialTheme.typography.titleSmall.copy(
            fontWeight = FontWeight.Bold,
            lineHeight = 18.sp
        ),
        titleEndPadding = 34.dp,
        maxLines = 2,
        onClick = onClick,
        modifier = modifier,
        height = height
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.24f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(56.dp)
                .graphicsLayer {
                    rotationZ = 16f
                    translationX = 10.dp.toPx()
                    translationY = 12.dp.toPx()
                }
        )
    }
}

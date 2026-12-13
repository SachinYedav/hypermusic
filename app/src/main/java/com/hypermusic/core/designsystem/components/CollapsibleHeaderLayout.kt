package com.hypermusic.core.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

@Stable
class CollapsibleHeaderState {
    var headerHeightPx by mutableFloatStateOf(0f)
        internal set

    var headerOffset by mutableFloatStateOf(0f)
        internal set

    val headerFraction: Float
        get() = if (headerHeightPx > 0f) (-headerOffset / headerHeightPx).coerceIn(0f, 1f) else 0f

    internal fun snapOffset(newOffset: Float) {
        headerOffset = newOffset.coerceIn(-headerHeightPx, 0f)
    }

    fun snapToExpanded() {
        headerOffset = 0f
    }

}

@Composable
fun rememberCollapsibleHeaderState(): CollapsibleHeaderState {
    return remember { CollapsibleHeaderState() }
}

@Composable
fun CollapsibleHeaderLayout(
    state: CollapsibleHeaderState,
    modifier: Modifier = Modifier,
    headerBackground: Color = MaterialTheme.colorScheme.background,
    headerBrush: Brush? = null,
    scrollAlpha: () -> Float = { if (state.headerFraction > 0f) 1f else 0f },
    header: @Composable () -> Unit,
    content: @Composable (contentPadding: PaddingValues) -> Unit
) {
    val density = LocalDensity.current
    val statusBarHeightDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val statusBarHeightPx = with(density) { statusBarHeightDp.toPx() }

    val nestedScrollConnection = remember(state) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                // Move the header by the scroll distance consumed by the child.
                if (consumed.y != 0f) state.snapOffset(state.headerOffset + consumed.y)
                return Offset.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection)
    ) {
        val totalRestingHeaderDp = with(density) {
            (statusBarHeightPx + state.headerHeightPx).toDp()
        }

        content(PaddingValues(top = totalRestingHeaderDp))

        // Status bar background that transitions to solid when list items scroll behind it
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(statusBarHeightDp)
                .zIndex(5f)
                .drawBehind {
                    val alpha = scrollAlpha()
                    if (alpha > 0f) {
                        drawRect(headerBackground.copy(alpha = alpha))
                    }
                }
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = statusBarHeightDp)
                .clipToBounds()
                .zIndex(4f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, state.headerOffset.roundToInt()) }
                    .onSizeChanged {
                        state.headerHeightPx = it.height.toFloat()
                        state.snapOffset(state.headerOffset)
                    }
                    .drawBehind {
                        val alpha = scrollAlpha()
                        if (alpha > 0f) {
                            if (headerBrush != null) {
                                drawRect(brush = headerBrush)
                            } else {
                                drawRect(headerBackground.copy(alpha = alpha))
                            }
                        }
                    }
            ) {
                header()
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .graphicsLayer { alpha = scrollAlpha() },
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                )
            }
        }
    }
}

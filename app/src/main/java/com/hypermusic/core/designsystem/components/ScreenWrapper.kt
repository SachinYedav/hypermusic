package com.hypermusic.core.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun ScreenWrapper(
    modifier: Modifier = Modifier,
    backgroundColor: Color = MaterialTheme.colorScheme.background,
    disableSafeAreaTop: Boolean = false,
    disableSafeAreaBottom: Boolean = true,
    content: @Composable () -> Unit
) {
    val insets = WindowInsets.systemBars.asPaddingValues()
    val topPadding = if (disableSafeAreaTop) 0.dp else insets.calculateTopPadding()
    val bottomPadding = if (disableSafeAreaBottom) 0.dp else insets.calculateBottomPadding()

    val contentColor = if (backgroundColor == MaterialTheme.colorScheme.background) {
        MaterialTheme.colorScheme.onBackground
    } else {
        MaterialTheme.colorScheme.contentColorFor(backgroundColor)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor)
            .padding(top = topPadding, bottom = bottomPadding)
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor
        ) {
            content()
        }
    }
}

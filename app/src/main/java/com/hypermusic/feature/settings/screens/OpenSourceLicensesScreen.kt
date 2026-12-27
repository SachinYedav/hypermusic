package com.hypermusic.feature.settings.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.feature.settings.components.SettingsScaffold
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer

@Composable
fun OpenSourceLicensesScreen(
    onNavigateBack: () -> Unit
) {
    val listState = rememberLazyListState()
    val isScrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }

    SettingsScaffold(
        title = "Open Source Licenses",
        onNavigateBack = onNavigateBack,
        isScrolled = isScrolled
    ) {
        LibrariesContainer(
            modifier = Modifier.fillMaxSize(),
            lazyListState = listState,
            contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
        )
    }
}

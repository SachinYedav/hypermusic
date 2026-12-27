package com.hypermusic.feature.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.hypermusic.BuildConfig
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.feature.settings.SettingsViewModel
import com.hypermusic.feature.settings.components.SettingsOptions
import com.hypermusic.feature.settings.components.SettingsRow
import com.hypermusic.feature.settings.components.SettingsRowAction
import com.hypermusic.feature.settings.components.SettingsScaffold
import com.hypermusic.feature.settings.components.SettingsSelectionSheet
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit = {},
    onNavigateToPlayback: () -> Unit = {},
    onNavigateToAudio: () -> Unit = {},
    onNavigateToDownloads: () -> Unit = {},
    onNavigateToContent: () -> Unit = {},
    onNavigateToWidgets: () -> Unit = {},
    onNavigateToAppUpdates: () -> Unit = {},
    onNavigateToAbout: () -> Unit = {},
    viewModel: SettingsViewModel = koinViewModel()
) {
    val userSettings by viewModel.userSettings.collectAsState()
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    var showThemeSheet by remember { mutableStateOf(false) }

    SettingsScaffold(
        title = "Settings",
        onNavigateBack = onNavigateBack,
        isScrolled = isScrolled
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scrollState)
                .padding(bottom = LocalBottomContentPadding.current)
        ) {
            SettingsRow(
                title = "Theme Mode",
                valueLabel = SettingsOptions.themeLabel(userSettings.themeMode),
                action = SettingsRowAction.Picker,
                onClick = { showThemeSheet = true }
            )
            SettingsRow(
                title = "Widgets",
                onClick = onNavigateToWidgets
            )
            SettingsRow(
                title = "Playback",
                onClick = onNavigateToPlayback
            )
            SettingsRow(
                title = "Audio & Quality",
                onClick = onNavigateToAudio
            )
            SettingsRow(
                title = "Downloads & Storage",
                onClick = onNavigateToDownloads
            )
            SettingsRow(
                title = "Content & Privacy",
                onClick = onNavigateToContent
            )
            SettingsRow(
                title = "App Updates",
                valueLabel = "v${BuildConfig.VERSION_NAME}",
                onClick = onNavigateToAppUpdates
            )
            SettingsRow(
                title = "About",
                onClick = onNavigateToAbout
            )
        }
    }

    SettingsSelectionSheet(
        visible = showThemeSheet,
        onClose = { showThemeSheet = false },
        title = "Theme Mode",
        options = SettingsOptions.themeModes,
        selectedValue = userSettings.themeMode,
        onSelect = viewModel::setThemeMode
    )
}

package com.hypermusic.feature.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.feature.settings.SettingsViewModel
import com.hypermusic.feature.settings.components.SettingsDivider
import com.hypermusic.feature.settings.components.SettingsGroupHeader
import com.hypermusic.feature.settings.components.SettingsOptions
import com.hypermusic.feature.settings.components.SettingsRow
import com.hypermusic.feature.settings.components.SettingsRowAction
import com.hypermusic.feature.settings.components.SettingsScaffold
import com.hypermusic.feature.settings.components.SettingsSelectionSheet
import com.hypermusic.feature.settings.components.SettingsToggleRow
import org.koin.androidx.compose.koinViewModel

@Composable
fun PlaybackSettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val userSettings by viewModel.userSettings.collectAsState()
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    var showPodcastSpeedSheet by remember { mutableStateOf(false) }

    SettingsScaffold(
        title = "Playback",
        onNavigateBack = onNavigateBack,
        isScrolled = isScrolled
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = LocalBottomContentPadding.current)
        ) {
            SettingsGroupHeader(title = "Queue & Playback")
            SettingsToggleRow(
                title = "Autoplay",
                subtitle = "Keep playing similar music when queue ends",
                checked = userSettings.isAutoplayEnabled,
                onCheckedChange = viewModel::toggleAutoplay
            )
            SettingsToggleRow(
                title = "Persistent Playback Queue",
                subtitle = "Remember playing queue, active track, and position after closing the app",
                checked = userSettings.isPersistentQueueEnabled,
                onCheckedChange = viewModel::togglePersistentQueue
            )
            SettingsToggleRow(
                title = "Skip Silence",
                subtitle = "Automatically trim silent gaps at the start and end of tracks",
                checked = userSettings.isSkipSilenceEnabled,
                onCheckedChange = viewModel::toggleSkipSilence
            )

            SettingsDivider()

            SettingsGroupHeader(title = "Podcasts & Video")
            SettingsRow(
                title = "Default Podcast Speed",
                valueLabel = SettingsOptions.podcastSpeedLabel(userSettings.podcastPlaybackSpeed),
                action = SettingsRowAction.Picker,
                onClick = { showPodcastSpeedSheet = true }
            )
            SettingsToggleRow(
                title = "Keep Screen Awake for Videos",
                subtitle = "Prevent display from sleeping while watching videos or video podcasts in full player",
                checked = userSettings.keepScreenAwakeInVideo,
                onCheckedChange = viewModel::toggleKeepScreenAwakeInVideo
            )
        }
    }

    val selectedSpeedId = SettingsOptions.podcastSpeeds
        .find { it.id.toFloatOrNull() == userSettings.podcastPlaybackSpeed }
        ?.id
        ?: userSettings.podcastPlaybackSpeed.toString()

    SettingsSelectionSheet(
        visible = showPodcastSpeedSheet,
        onClose = { showPodcastSpeedSheet = false },
        title = "Default Podcast Speed",
        options = SettingsOptions.podcastSpeeds,
        selectedValue = selectedSpeedId,
        onSelect = { id ->
            id.toFloatOrNull()?.let(viewModel::setPodcastPlaybackSpeed)
        }
    )
}

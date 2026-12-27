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

private enum class AudioSheet {
    StreamQuality,
    CellularQuality,
    LoudnessLevel
}

@Composable
fun AudioSettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToEqualizer: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val userSettings by viewModel.userSettings.collectAsState()
    val loudnessSupported by viewModel.loudnessSupported.collectAsState()
    val loudnessEnabled by viewModel.loudnessEnabled.collectAsState()
    val loudnessGain by viewModel.loudnessGain.collectAsState()

    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    var activeSheet by remember { mutableStateOf<AudioSheet?>(null) }

    SettingsScaffold(
        title = "Audio & Quality",
        onNavigateBack = onNavigateBack,
        isScrolled = isScrolled
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = LocalBottomContentPadding.current)
        ) {
            SettingsGroupHeader(title = "Streaming Quality")
            SettingsToggleRow(
                title = "Data Saver Mode",
                subtitle = "Forces low quality on all networks",
                checked = userSettings.dataSaverEnabled,
                onCheckedChange = viewModel::toggleDataSaver
            )
            SettingsRow(
                title = "Wi-Fi & Default Quality",
                valueLabel = if (userSettings.dataSaverEnabled) "Low (Data Saver)" else SettingsOptions.qualityLabel(userSettings.streamQuality),
                action = SettingsRowAction.Picker,
                enabled = !userSettings.dataSaverEnabled,
                onClick = { activeSheet = AudioSheet.StreamQuality }
            )
            SettingsRow(
                title = "Cellular Quality",
                valueLabel = if (userSettings.dataSaverEnabled) "Low (Data Saver)" else SettingsOptions.qualityLabel(userSettings.cellularStreamQuality),
                action = SettingsRowAction.Picker,
                enabled = !userSettings.dataSaverEnabled,
                onClick = { activeSheet = AudioSheet.CellularQuality }
            )

            SettingsDivider()

            SettingsGroupHeader(title = "Sound & Effects")
            SettingsRow(
                title = "Equalizer",
                subtitle = "Presets, manual bands, bass & immersive audio",
                onClick = onNavigateToEqualizer
            )
            SettingsToggleRow(
                title = "Loudness Boost",
                subtitle = if (loudnessSupported) {
                    "Boost playback volume using hardware DSP"
                } else {
                    "Not supported on this device or audio session"
                },
                checked = loudnessEnabled && loudnessSupported,
                onCheckedChange = viewModel::toggleLoudnessBoost,
                enabled = loudnessSupported
            )
            SettingsRow(
                title = "Loudness Boost Level",
                valueLabel = SettingsOptions.loudnessLevelLabel(loudnessGain),
                action = SettingsRowAction.Picker,
                enabled = loudnessSupported && loudnessEnabled,
                onClick = { activeSheet = AudioSheet.LoudnessLevel }
            )
        }
    }

    val sheet = activeSheet
    if (sheet != null) {
        SettingsSelectionSheet(
            visible = true,
            onClose = { activeSheet = null },
            title = when (sheet) {
                AudioSheet.StreamQuality -> "Wi-Fi & Default Quality"
                AudioSheet.CellularQuality -> "Cellular Quality"
                AudioSheet.LoudnessLevel -> "Loudness Boost Level"
            },
            options = when (sheet) {
                AudioSheet.StreamQuality -> SettingsOptions.streamQualities
                AudioSheet.CellularQuality -> SettingsOptions.cellularStreamQualities
                AudioSheet.LoudnessLevel -> SettingsOptions.loudnessLevels
            },
            selectedValue = when (sheet) {
                AudioSheet.StreamQuality -> userSettings.streamQuality
                AudioSheet.CellularQuality -> userSettings.cellularStreamQuality
                AudioSheet.LoudnessLevel -> SettingsOptions.loudnessOptionId(loudnessGain)
            },
            onSelect = { id ->
                when (sheet) {
                    AudioSheet.StreamQuality -> viewModel.setStreamQuality(id)
                    AudioSheet.CellularQuality -> viewModel.setCellularStreamQuality(id)
                    AudioSheet.LoudnessLevel -> id.toIntOrNull()?.let(viewModel::setLoudnessGain)
                }
            }
        )
    }
}

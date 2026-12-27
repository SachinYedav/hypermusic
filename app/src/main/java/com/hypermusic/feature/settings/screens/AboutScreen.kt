package com.hypermusic.feature.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.hypermusic.BuildConfig
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.feature.settings.components.SettingsDivider
import com.hypermusic.feature.settings.components.SettingsGroupHeader
import com.hypermusic.feature.settings.components.SettingsRow
import com.hypermusic.feature.settings.components.SettingsRowAction
import com.hypermusic.feature.settings.components.SettingsScaffold
import com.hypermusic.feature.settings.components.openExternalUrl

@Composable
fun AboutScreen(
    onNavigateBack: () -> Unit,
    onNavigateToLegal: () -> Unit,
    onNavigateToOpenSource: () -> Unit
) {
    val context = LocalContext.current

    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }

    SettingsScaffold(
        title = "About",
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
            SettingsGroupHeader(title = "App Info")
            SettingsRow(
                title = "App Version",
                valueLabel = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                action = SettingsRowAction.None
            )
            SettingsRow(
                title = "Legal & Privacy",
                onClick = onNavigateToLegal
            )
            SettingsRow(
                title = "Open Source Licenses",
                onClick = onNavigateToOpenSource
            )

            SettingsDivider()
            SettingsGroupHeader(title = "Community")
            SettingsRow(
                title = "Source Code (GitHub)",
                action = SettingsRowAction.External,
                onClick = { openExternalUrl(context, BuildConfig.PROJECT_REPOSITORY_URL) }
            )
            SettingsRow(
                title = "Report a Bug",
                action = SettingsRowAction.External,
                onClick = { openExternalUrl(context, "${BuildConfig.PROJECT_REPOSITORY_URL}/issues") }
            )
        }
    }
}

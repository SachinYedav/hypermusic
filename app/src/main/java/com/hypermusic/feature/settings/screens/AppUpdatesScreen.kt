package com.hypermusic.feature.settings.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermusic.BuildConfig
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowUpCircle
import com.hypermusic.core.designsystem.icon.ExternalLink
import com.hypermusic.core.designsystem.theme.AccentBlue
import com.hypermusic.core.designsystem.theme.DarkGreen
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.model.ChangelogItem
import com.hypermusic.feature.settings.AppUpdateViewModel
import com.hypermusic.feature.settings.SettingsViewModel
import com.hypermusic.feature.settings.UpdateUiState
import com.hypermusic.feature.settings.components.SettingsDivider
import com.hypermusic.feature.settings.components.SettingsGroupHeader
import com.hypermusic.feature.settings.components.SettingsRow
import com.hypermusic.feature.settings.components.SettingsRowAction
import com.hypermusic.feature.settings.components.SettingsScaffold
import com.hypermusic.feature.settings.components.SettingsToggleRow
import com.hypermusic.feature.settings.components.openExternalUrl
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun AppUpdatesScreen(
    onNavigateBack: () -> Unit,
    viewModel: AppUpdateViewModel = koinViewModel(),
    settingsViewModel: SettingsViewModel = koinViewModel(),
    toastViewModel: GlobalToastViewModel = koinInject()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val userSettings by settingsViewModel.userSettings.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.errorEvents.collect { message ->
            toastViewModel.showToast(
                message = message,
                type = ToastType.ERROR
            )
        }
    }

    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }

    SettingsScaffold(
        title = "App Updates",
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
            SettingsGroupHeader(title = "Version")
            SettingsRow(
                title = "Installed Version",
                valueLabel = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                action = SettingsRowAction.None
            )
            SettingsToggleRow(
                title = "Check Automatically",
                subtitle = "Check for updates on app launch",
                checked = userSettings.autoCheckUpdates,
                onCheckedChange = settingsViewModel::toggleAutoCheckUpdates
            )

            SettingsDivider()

            when (val state = uiState) {
                is UpdateUiState.Checking -> {
                    SettingsRow(
                        title = "Checking for updates...",
                        action = SettingsRowAction.None
                    )
                }
                is UpdateUiState.UpToDate -> {
                    SettingsRow(
                        title = "App is Up to Date",
                        valueLabel = "Latest",
                        action = SettingsRowAction.None
                    )
                    SettingsRow(
                        title = "Check Again",
                        action = SettingsRowAction.None,
                        onClick = { viewModel.checkForUpdates() }
                    )
                }
                is UpdateUiState.NoPublishedRelease -> {
                    SettingsRow(
                        title = "Development / Preview Build",
                        valueLabel = "No public releases",
                        action = SettingsRowAction.None
                    )
                    SettingsRow(
                        title = "Check Again",
                        action = SettingsRowAction.None,
                        onClick = { viewModel.checkForUpdates() }
                    )
                }
                is UpdateUiState.Error -> {
                    SettingsRow(
                        title = "Check Failed",
                        subtitle = state.message,
                        valueLabel = "Tap to retry",
                        action = SettingsRowAction.None,
                        onClick = { viewModel.checkForUpdates() }
                    )
                }
                is UpdateUiState.UpdateAvailable -> {
                    val updateData = state.updateData
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AppIcons.ArrowUpCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update Available",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Version ${updateData.latestVersion} is ready to download.",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                if (updateData.downloadUrl.isNotBlank()) {
                                    openExternalUrl(context, updateData.downloadUrl)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = ShapeMd,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(
                                text = "Download Update",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = AppIcons.ExternalLink,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    updateData.advisory?.let { advisory ->
                        SettingsDivider()
                        SettingsGroupHeader(title = advisory.badge ?: "Release Advisory")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary)
                                )
                                Text(
                                    text = advisory.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            if (advisory.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = advisory.description,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (updateData.changelog.isNotEmpty()) {
                        SettingsDivider()
                        SettingsGroupHeader(title = "What's New in v${updateData.latestVersion}")
                        UpdateChangelog(updateData.changelog)
                    }
                }
                is UpdateUiState.Idle -> {}
            }
        }
    }
}

@Composable
private fun UpdateChangelog(items: List<ChangelogItem>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        items.forEachIndexed { index, item ->
            val dotColor = when (item.type) {
                "feature" -> DarkGreen
                "improvement" -> AccentBlue
                "fix" -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (index == items.lastIndex) 0.dp else 12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 7.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = item.text,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

package com.hypermusic.feature.settings.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hypermusic.core.designsystem.components.AppConfirmationModal
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.feature.settings.SettingsViewModel
import com.hypermusic.feature.settings.StorageManagementViewModel
import com.hypermusic.feature.settings.components.SettingsDivider
import com.hypermusic.feature.settings.components.SettingsGroupHeader
import com.hypermusic.feature.settings.components.SettingsInlineActionRow
import com.hypermusic.feature.settings.components.SettingsOptions
import com.hypermusic.feature.settings.components.SettingsRow
import com.hypermusic.feature.settings.components.SettingsRowAction
import com.hypermusic.feature.settings.components.SettingsScaffold
import com.hypermusic.feature.settings.components.SettingsSelectionSheet
import com.hypermusic.feature.settings.components.SettingsToggleRow
import com.hypermusic.feature.settings.components.openAppSettings
import org.koin.androidx.compose.koinViewModel

private enum class ClearHistoryTarget {
    Listening,
    Search
}

private enum class ContentSheet {
    Language,
    Region
}

@Composable
fun ContentPrivacySettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel(),
    storageViewModel: StorageManagementViewModel = koinViewModel()
) {
    val userSettings by viewModel.userSettings.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    var activeSheet by remember { mutableStateOf<ContentSheet?>(null) }
    var clearHistoryTarget by remember { mutableStateOf<ClearHistoryTarget?>(null) }

    var hasMicPermission by remember(context) { mutableStateOf(hasMicPermission(context)) }
    var hasNotificationPermission by remember(context) { mutableStateOf(hasNotificationPermission(context)) }
    var hasLocalMediaPermission by remember(context) { mutableStateOf(hasLocalMediaPermission(context)) }
    val allowedPermissionCount = listOf(
        hasNotificationPermission,
        hasMicPermission,
        hasLocalMediaPermission
    ).count { it }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMicPermission = hasMicPermission(context)
                hasNotificationPermission = hasNotificationPermission(context)
                hasLocalMediaPermission = hasLocalMediaPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    SettingsScaffold(
        title = "Content & Privacy",
        onNavigateBack = onNavigateBack,
        isScrolled = isScrolled
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = LocalBottomContentPadding.current)
        ) {
            SettingsGroupHeader(title = "Content Preferences")
            SettingsRow(
                title = "Content Language",
                subtitle = "Used for music discovery and song recognition.",
                valueLabel = SettingsOptions.languageLabel(userSettings.contentLanguage),
                action = SettingsRowAction.Picker,
                onClick = { activeSheet = ContentSheet.Language }
            )
            SettingsRow(
                title = "Content Region",
                subtitle = "Sets the region used for discovery and recognition results.",
                valueLabel = SettingsOptions.regionLabel(userSettings.contentRegion),
                action = SettingsRowAction.Picker,
                onClick = { activeSheet = ContentSheet.Region }
            )
            SettingsToggleRow(
                title = "Allow Explicit Content",
                subtitle = "Include tracks marked explicit in discovery and playback.",
                checked = userSettings.allowExplicitContent,
                onCheckedChange = viewModel::toggleExplicitContent
            )

            SettingsDivider()

            SettingsGroupHeader(title = "Privacy & Data")
            SettingsInlineActionRow(
                title = "Clear listening history",
                subtitle = "Remove listening history, stats and podcast progress",
                buttonText = "Clear",
                onClick = { clearHistoryTarget = ClearHistoryTarget.Listening }
            )
            SettingsInlineActionRow(
                title = "Clear search history",
                subtitle = "Remove recent searches and sound search history",
                buttonText = "Clear",
                onClick = { clearHistoryTarget = ClearHistoryTarget.Search }
            )

            SettingsDivider()

            SettingsGroupHeader(title = "App Permissions")
            SettingsRow(
                title = "Manage app permissions",
                subtitle = "Notifications, microphone and local media access.",
                valueLabel = "$allowedPermissionCount of 3 allowed",
                action = SettingsRowAction.External,
                onClick = { openAppSettings(context) }
            )
        }
    }

    val sheet = activeSheet
    if (sheet != null) {
        SettingsSelectionSheet(
            visible = true,
            onClose = { activeSheet = null },
            title = when (sheet) {
                ContentSheet.Language -> "Content Language"
                ContentSheet.Region -> "Content Region"
            },
            options = when (sheet) {
                ContentSheet.Language -> SettingsOptions.languages
                ContentSheet.Region -> SettingsOptions.regions
            },
            selectedValue = when (sheet) {
                ContentSheet.Language -> userSettings.contentLanguage
                ContentSheet.Region -> userSettings.contentRegion
            },
            onSelect = { id ->
                when (sheet) {
                    ContentSheet.Language -> viewModel.setContentLanguage(id)
                    ContentSheet.Region -> viewModel.setContentRegion(id)
                }
            }
        )
    }

    when (clearHistoryTarget) {
        ClearHistoryTarget.Listening -> AppConfirmationModal(
            title = "Clear history?",
            message = "Your listening history, stats, and episode progress will be permanently cleared.",
            confirmText = "Clear history",
            isDestructive = true,
            onConfirm = {
                storageViewModel.clearHistory()
                clearHistoryTarget = null
            },
            onDismiss = { clearHistoryTarget = null }
        )
        ClearHistoryTarget.Search -> AppConfirmationModal(
            title = "Clear search history?",
            message = "Your saved searches and sound search history will be permanently cleared.",
            confirmText = "Clear search history",
            isDestructive = true,
            onConfirm = {
                storageViewModel.clearSearchHistory()
                clearHistoryTarget = null
            },
            onDismiss = { clearHistoryTarget = null }
        )
        null -> Unit
    }
}

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun hasNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

private fun hasLocalMediaPermission(context: Context): Boolean {
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

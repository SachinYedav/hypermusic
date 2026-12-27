package com.hypermusic.feature.settings.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.components.AppConfirmationModal
import com.hypermusic.core.designsystem.theme.AccentBlue
import com.hypermusic.core.designsystem.theme.DarkGreen
import com.hypermusic.core.designsystem.theme.LightBlue
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.designsystem.theme.ShapeSm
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
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt

private enum class ClearTarget {
    Cache,
    Downloads
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsSettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel(),
    storageViewModel: StorageManagementViewModel = koinViewModel()
) {
    val userSettings by viewModel.userSettings.collectAsState()
    val storageState by storageViewModel.uiState.collectAsState()
    LaunchedEffect(storageViewModel) {
        storageViewModel.loadStorageIfNeeded()
    }
    val scrollState = rememberScrollState()
    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    var clearTarget by remember { mutableStateOf<ClearTarget?>(null) }
    var showQualitySheet by remember { mutableStateOf(false) }
    val cacheLimits = SettingsOptions.cacheLimits
    var cacheLimitIndex by remember(userSettings.mediaCacheLimitMb) {
        mutableIntStateOf(
            cacheLimits.indexOfFirst { it.id.toIntOrNull() == userSettings.mediaCacheLimitMb }
                .coerceAtLeast(0)
        )
    }

    SettingsScaffold(
        title = "Downloads & Storage",
        onNavigateBack = onNavigateBack,
        isScrolled = isScrolled
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = LocalBottomContentPadding.current)
        ) {
            SettingsGroupHeader(title = "Downloads and streaming")
            SettingsRow(
                title = "Download quality",
                subtitle = "Choose the audio quality used for downloads.",
                valueLabel = SettingsOptions.qualityLabel(userSettings.downloadQuality),
                action = SettingsRowAction.Picker,
                onClick = { showQualitySheet = true }
            )
            SettingsToggleRow(
                title = "Download over Wi-Fi only",
                subtitle = "Only download when connected to Wi-Fi.",
                checked = userSettings.downloadOverWifiOnly,
                onCheckedChange = viewModel::toggleWifiOnly
            )
            SettingsToggleRow(
                title = "Download video podcasts",
                subtitle = "Save video with podcast downloads. Turn off to save space.",
                checked = userSettings.downloadPodcastsAsVideo,
                onCheckedChange = viewModel::toggleDownloadPodcastsAsVideo
            )

            SettingsDivider()
            SettingsGroupHeader(title = "Storage")
            if (storageState.isLoading) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.width(18.dp), strokeWidth = 2.dp)
                    Text("Calculating storage…", style = MaterialTheme.typography.bodySmall)
                }
            } else if (storageState.errorMessage != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = storageState.errorMessage.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = storageViewModel::recalculateStorage) { Text("Retry") }
                }
            } else {
                val segments = listOf(
                    StorageSegment("System & other", storageState.otherStorageRaw, storageState.otherStorage, LightBlue),
                    StorageSegment("Downloads", storageState.downloadsSizeRaw, storageState.downloadsSize, DarkGreen),
                    StorageSegment("Cache", storageState.cacheSizeRaw, storageState.cacheSize, AccentBlue),
                    StorageSegment("App data", storageState.databaseSizeRaw, storageState.databaseSize, MaterialTheme.colorScheme.outline),
                    StorageSegment("Free", storageState.freeDeviceStorageRaw, storageState.freeDeviceStorage, MaterialTheme.colorScheme.surfaceVariant)
                )
                val breakdownTotal = segments.sumOf { it.bytes }.coerceAtLeast(1L)

                Text(
                    text = "Storage breakdown",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(8.dp)
                        .clip(ShapeSm)
                ) {
                    segments.filter { it.bytes > 0L }.forEach { segment ->
                        Box(
                            modifier = Modifier
                                .weight(segment.bytes.toFloat() / breakdownTotal.toFloat())
                                .fillMaxSize()
                                .background(segment.color)
                        )
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    segments.forEach { segment ->
                        StorageBreakdownRow(segment = segment)
                    }
                }

                SettingsInlineActionRow(
                    title = "Remove all downloads",
                    subtitle = "Remove downloaded HyperMusic content to free up space.",
                    buttonText = "Remove",
                    enabled = storageState.downloadsSizeRaw > 0L,
                    onClick = { clearTarget = ClearTarget.Downloads }
                )
                SettingsInlineActionRow(
                    title = "Clear cache",
                    subtitle = "Free up space by clearing cached content. Your downloads won’t be removed.",
                    buttonText = "Clear",
                    enabled = storageState.cacheSizeRaw > 0L,
                    onClick = { clearTarget = ClearTarget.Cache }
                )
            }

            SettingsDivider()
            Text(
                text = "Cache limit",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)
            )
            Text(
                text = "Manage how much space HyperMusic uses for cached content.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Text(
                text = "${cacheLimits[cacheLimitIndex].label} · applies after restarting the app",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            val sliderInteractionSource = remember { MutableInteractionSource() }
            val isThumbActive by sliderInteractionSource.collectIsDraggedAsState()
            val thumbSize by animateDpAsState(
                targetValue = if (isThumbActive) 16.dp else 11.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "cacheLimitThumbSize"
            )

            Slider(
                value = cacheLimitIndex.toFloat(),
                onValueChange = { cacheLimitIndex = it.roundToInt() },
                onValueChangeFinished = {
                    cacheLimits.getOrNull(cacheLimitIndex)?.id?.toIntOrNull()?.let(viewModel::setMediaCacheLimitMb)
                },
                valueRange = 0f..(cacheLimits.lastIndex).toFloat(),
                steps = (cacheLimits.size - 2).coerceAtLeast(0),
                interactionSource = sliderInteractionSource,
                thumb = {
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(thumbSize)
                                .shadow(if (isThumbActive) 4.dp else 1.dp, CircleShape)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onBackground)
                        )
                    }
                },
                track = { sliderState ->
                    val fraction = (sliderState.value / cacheLimits.lastIndex).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .clip(ShapeSm)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .fillMaxSize()
                                .clip(ShapeSm)
                                .background(MaterialTheme.colorScheme.onBackground)
                        )
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                cacheLimits.forEach { option ->
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    when (clearTarget) {
        ClearTarget.Cache -> AppConfirmationModal(
            title = "Clear cache?",
            message = "Cached images, audio streams, and discovery feeds will be removed.",
            confirmText = "Clear cache",
            onConfirm = {
                storageViewModel.clearCache()
                clearTarget = null
            },
            onDismiss = { clearTarget = null }
        )
        ClearTarget.Downloads -> AppConfirmationModal(
            title = "Remove all downloads?",
            message = "All downloaded audio and video files will be deleted from this device.",
            confirmText = "Remove all",
            isDestructive = true,
            onConfirm = {
                storageViewModel.clearDownloads()
                clearTarget = null
            },
            onDismiss = { clearTarget = null }
        )
        null -> Unit
    }

    SettingsSelectionSheet(
        visible = showQualitySheet,
        onClose = { showQualitySheet = false },
        title = "Download quality",
        options = SettingsOptions.downloadQualities,
        selectedValue = userSettings.downloadQuality,
        onSelect = viewModel::setDownloadQuality
    )
}

@Composable
private fun StorageBreakdownRow(segment: StorageSegment) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(segment.color)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = segment.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Text(
            text = segment.size,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private data class StorageSegment(
    val label: String,
    val bytes: Long,
    val size: String,
    val color: Color
)

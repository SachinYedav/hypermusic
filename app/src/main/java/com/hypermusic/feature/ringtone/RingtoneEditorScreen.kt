package com.hypermusic.feature.ringtone

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hypermusic.core.designsystem.icon.*
import com.hypermusic.core.designsystem.theme.ShapeLg
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.designsystem.components.AppFloatingBottomSheet
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.ringtone.RingtonePolicy
import com.hypermusic.core.ringtone.RingtoneApplyResult
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlinx.coroutines.flow.StateFlow

@Composable
fun RingtoneEditorScreen(onNavigateBack: () -> Unit, viewModel: RingtoneEditorViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val toast: GlobalToastViewModel = koinInject()
    val ready = state.phase == RingtoneEditorPhase.Ready
    val back = { viewModel.cancelExport(); onNavigateBack() }
    BackHandler(onBack = back)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.onLifecycleStop()
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onLifecycleResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); viewModel.onLifecycleStop() }
    }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), viewModel::onLegacyStoragePermissionResult)
    LaunchedEffect(state.requestLegacyStoragePermission) {
        if (state.requestLegacyStoragePermission) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    LaunchedEffect(state.applyResult) {
        when (val result = state.applyResult) {
            is RingtoneApplyResult.AppliedAsDefault -> {
                viewModel.dismissApplyResult()
                toast.showToast(
                    message = "Clip set as your phone ringtone",
                    type = ToastType.SUCCESS
                )
                onNavigateBack()
            }
            is RingtoneApplyResult.SavedOnly -> if (!result.needsManualSelection) {
                viewModel.dismissApplyResult()
                toast.showToast(
                    message = "Audio clip saved to Ringtones/HyperMusic",
                    type = ToastType.SUCCESS
                )
            }
            is RingtoneApplyResult.Failed -> {
                viewModel.dismissApplyResult()
                toast.showToast(result.message, type = ToastType.ERROR)
            }
            else -> Unit
        }
    }
    if (state.showWriteSettingsRationale) RingtonePermissionSheet(
        onDismiss = viewModel::dismissWriteSettingsRationale,
        onSaveInstead = {
            viewModel.dismissWriteSettingsRationale()
            viewModel.onSaveToRingtonesOnlyClicked()
        },
        onOpenSettings = {
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:${context.packageName}".toUri())) }
                .onFailure { viewModel.dismissWriteSettingsRationale(); toast.showToast("Open HyperMusic’s system settings to allow ringtone changes.") }
        })
    (state.applyResult as? RingtoneApplyResult.SavedOnly)?.takeIf { it.needsManualSelection }?.let { result ->
        RingtonePromptSheet(
            icon = AppIcons.CheckCircle2,
            title = "Ringtone saved",
            dismissDescription = "Close saved ringtone prompt",
            message = result.reason,
            cueTitle = "Saved in Ringtones/HyperMusic",
            cueText = result.displayName,
            showSwitchCue = false,
            secondaryLabel = "Done",
            onSecondaryClick = viewModel::dismissApplyResult,
            primaryLabel = "Sound settings",
            onPrimaryClick = {
                viewModel.dismissApplyResult()
                runCatching { context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }
                    .onFailure { toast.showToast("Open Sound settings to choose the saved ringtone.") }
            },
            onDismiss = viewModel::dismissApplyResult
        )
    }

    RingtoneEditorLayout(state, viewModel.previewPositionMs, back, viewModel::updateTrimRange, viewModel::moveSelection,
        viewModel::seekPreview, viewModel::requestWaveformWindow, viewModel::onApplyRingtoneClicked,
        viewModel::cancelExport, viewModel::prepareEditor) { PreviewTransport(viewModel, ready) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RingtoneEditorLayout(
    state: RingtoneEditorUiState, previewPosition: StateFlow<Long>, onBack: () -> Unit,
    onRangeChange: (Long, Long) -> Unit, onMoveSelection: (Long) -> Unit, onSeek: (Long) -> Unit,
    onWindowChanged: (Long, Long) -> Unit, onSetRingtone: () -> Unit, onCancelExport: () -> Unit,
    onRetry: () -> Unit, previewControl: @Composable () -> Unit
) {
    val ready = state.phase == RingtoneEditorPhase.Ready
    val exporting = state.phase is RingtoneEditorPhase.Exporting
    ScreenWrapper(disableSafeAreaTop = true, disableSafeAreaBottom = true) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Scaffold(
                modifier = Modifier.widthIn(max = 800.dp).fillMaxSize(),
                containerColor = Color.Transparent,
                topBar = {
                    TopAppBar(
                        title = { Text("Select a clip", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground,
                            navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        navigationIcon = { IconButton(onClick = onBack) { Icon(AppIcons.ArrowLeft, "Back") } }
                    )
                },
                bottomBar = {
                    if (ready || exporting) {
                        Column(
                            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 28.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (exporting) {
                                LinearProgressIndicator(
                                    progress = { (state.phase as RingtoneEditorPhase.Exporting).progress },
                                    modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth()
                                )
                                Spacer(Modifier.height(12.dp))
                                Text("Creating ringtone…", style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = onCancelExport) { Text("Cancel") }
                            } else {
                                TextButton(onClick = onSetRingtone, shape = ShapeLg,
                                    modifier = Modifier.widthIn(min = 200.dp).heightIn(min = 88.dp)) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(AppIcons.Bell, null, Modifier.size(30.dp))
                                        Text("Set as ringtone", style = MaterialTheme.typography.titleSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                    val timelineTopSpace = (maxHeight * 0.16f).coerceIn(24.dp, 112.dp)
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.height(20.dp))
                        Text(state.track.title, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(timelineTopSpace))
                        when (val phase = state.phase) {
                            RingtoneEditorPhase.PreparingSource -> Column(Modifier.fillMaxWidth().heightIn(min = 240.dp),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.height(16.dp))
                                Text("Preparing audio…", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            is RingtoneEditorPhase.Error -> Column(Modifier.fillMaxWidth().heightIn(min = 240.dp),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(phase.message, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                TextButton(onClick = onRetry) { Text("Try again") }
                            }
                            else -> {
                                WaveformTrimView(state.windowAmplitudes, state.windowStartMs, state.windowEndMs, state.totalDurationMs,
                                    state.trimStartMs, state.trimEndMs, previewPosition, ready,
                                    onRangeChange, onMoveSelection, onSeek, onWindowChanged)
                                Box(Modifier.fillMaxWidth().heightIn(min = 36.dp), contentAlignment = Alignment.Center) {
                                    val hint = when {
                                        state.waveformLoading -> "Loading waveform…"
                                        state.waveformError != null -> state.waveformError
                                        state.totalDurationMs > RingtonePolicy.MAX_WAVEFORM_MS -> "Swipe through the song · Up to 40 seconds"
                                        else -> "Drag the handles · Up to 40 seconds"
                                    }
                                    Text(hint.orEmpty(), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                }
                                Spacer(Modifier.height(32.dp))
                                previewControl()
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewTransport(viewModel: RingtoneEditorViewModel, enabled: Boolean) {
    val playing by viewModel.isPreviewPlaying.collectAsState()
    val error by viewModel.previewError.collectAsState()
    RingtonePreviewControl(playing, error, enabled, viewModel::togglePreviewPlayback)
}

@Composable
private fun RingtonePreviewControl(playing: Boolean, error: String?, enabled: Boolean, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        OutlinedButton(onClick = onToggle, enabled = enabled, shape = CircleShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.widthIn(min = 152.dp).height(52.dp)) {
            Icon(if (playing) AppIcons.Pause else AppIcons.Play, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(if (playing) "Pause" else "Preview", style = MaterialTheme.typography.titleMedium)
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)) }
    }
}

@Composable
private fun RingtonePermissionSheet(onDismiss: () -> Unit, onOpenSettings: () -> Unit, onSaveInstead: () -> Unit) {
    RingtonePromptSheet(
        icon = AppIcons.Bell,
        title = "Allow ringtone changes",
        dismissDescription = "Close permission prompt",
        message = "Android requires system settings access before HyperMusic can set your default ringtone.",
        cueTitle = "Toggle on next screen",
        cueText = "Allow modifying system settings",
        showSwitchCue = true,
        secondaryLabel = "Save audio",
        onSecondaryClick = onSaveInstead,
        primaryLabel = "Open settings",
        onPrimaryClick = onOpenSettings,
        onDismiss = onDismiss
    )
}

@Composable
private fun RingtonePromptSheet(
    icon: ImageVector,
    title: String,
    dismissDescription: String,
    message: String,
    cueTitle: String,
    cueText: String,
    showSwitchCue: Boolean,
    secondaryLabel: String,
    onSecondaryClick: () -> Unit,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AppFloatingBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp).verticalScroll(rememberScrollState())) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(AppIcons.X, dismissDescription, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                Surface(
                    shape = ShapeMd,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = cueTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = cueText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (showSwitchCue) {
                            Spacer(Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .size(width = 34.dp, height = 20.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                                    .padding(3.dp),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Box(Modifier.size(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        shape = ShapeSm,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                    ) {
                        Text(
                            text = secondaryLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                    Button(
                        onClick = onPrimaryClick,
                        shape = ShapeSm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                    ) {
                        Text(
                            text = primaryLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

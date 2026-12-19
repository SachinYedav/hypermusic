package com.hypermusic.feature.search.voice

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.Mic
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.feature.search.components.AnimatedListeningPrompt
import com.hypermusic.feature.search.components.AtmosphericPulseOrb
import com.hypermusic.feature.search.components.FlushListeningSheetScaffold
import com.hypermusic.feature.search.components.RetryListeningContent
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

@Composable
fun VoiceSearchSheet(
    onDismiss: () -> Unit,
    onSubmitQuery: (String) -> Unit,
    onFallbackToSystemVoice: () -> Unit = {},
    viewModel: VoiceSearchViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsState()

    val hasSystemVoiceActivity = remember(context) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .resolveActivity(context.packageManager) != null
    }

    LaunchedEffect(Unit) {
        viewModel.startListening()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.stopListening()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.reset()
        }
    }

    FlushListeningSheetScaffold(
        isListeningStage = uiState is VoiceSearchUiState.Listening || uiState is VoiceSearchUiState.Recognized,
        showGradientBackdrop = false,
        onBeforeDismiss = { viewModel.finishSessionAndResume() },
        onDismiss = onDismiss
    ) {
        val orbBackground = Color(0xFFFF1744)
        val orbIconTint = Color.White
        val haloColor = MaterialTheme.colorScheme.primary

        LaunchedEffect(uiState) {
            val recognized = uiState as? VoiceSearchUiState.Recognized ?: return@LaunchedEffect
            delay(250L)
            dismissWith { onSubmitQuery(recognized.query) }
        }

        AnimatedContent(
            targetState = uiState,
            contentKey = { stage -> stage::class },
            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
            label = "voice_search_sheet_stage"
        ) { stage ->
            when (stage) {
                is VoiceSearchUiState.Listening -> VoiceListeningStageContent(
                    partialText = stage.partialText,
                    amplitude = stage.amplitude,
                    textColor = contentColor,
                    orbColor = orbBackground,
                    orbIconTint = orbIconTint,
                    haloColor = haloColor,
                    onStopListening = viewModel::stopListening,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageMinHeight)
                )
                is VoiceSearchUiState.Recognized -> VoiceListeningStageContent(
                    partialText = stage.query,
                    amplitude = 0f,
                    textColor = contentColor,
                    orbColor = orbBackground,
                    orbIconTint = orbIconTint,
                    haloColor = haloColor,
                    onStopListening = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageMinHeight)
                )
                is VoiceSearchUiState.Idle -> RetryListeningContent(
                    headline = "Tap mic to speak",
                    detail = null,
                    retryIcon = AppIcons.Mic,
                    retryContentDescription = "Start voice search",
                    retryLabel = "Tap to try again",
                    orbBrush = SolidColor(orbBackground),
                    orbIconTint = orbIconTint,
                    onRetry = viewModel::startListening,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageMinHeight)
                )
                is VoiceSearchUiState.Error -> {
                    val (headline, detail) = errorCopyFor(stage.reason)
                    RetryListeningContent(
                        headline = headline,
                        detail = detail,
                        retryIcon = AppIcons.Mic,
                        retryContentDescription = "Retry voice search",
                        retryLabel = "Tap to try again",
                        orbBrush = SolidColor(orbBackground),
                        orbIconTint = orbIconTint,
                        onRetry = viewModel::startListening,
                        secondaryAction = if (stage.reason == VoiceSearchError.SERVICE_UNAVAILABLE && hasSystemVoiceActivity) {
                            {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.clearPendingResume()
                                        dismissWith(onFallbackToSystemVoice)
                                    },
                                    shape = ShapeFull,
                                    border = BorderStroke(1.dp, contentColor.copy(alpha = 0.25f))
                                ) {
                                    Text(
                                        text = "Use device voice input",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = contentColor
                                    )
                                }
                            }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(stageMinHeight)
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceListeningStageContent(
    partialText: String,
    amplitude: Float,
    textColor: Color,
    orbColor: Color,
    orbIconTint: Color,
    haloColor: Color,
    onStopListening: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 72.dp),
            contentAlignment = Alignment.Center
        ) {
            if (partialText.isBlank()) {
                AnimatedListeningPrompt(
                    text = "Speak now",
                    color = textColor
                )
            } else {
                Text(
                    text = partialText,
                    color = textColor,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        AtmosphericPulseOrb(
            amplitude = amplitude,
            onClick = onStopListening,
            orbColor = orbColor,
            haloColor = haloColor,
            modifier = Modifier.padding(bottom = 28.dp)
        ) {
            Icon(
                imageVector = AppIcons.Mic,
                contentDescription = "Stop voice search",
                tint = orbIconTint,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

private fun errorCopyFor(reason: VoiceSearchError): Pair<String, String?> = when (reason) {
    VoiceSearchError.NO_SPEECH ->
        "Didn't catch that" to "Try speaking a song, artist, or album."
    VoiceSearchError.NETWORK ->
        "You're offline" to "Connect to the internet and try again."
    VoiceSearchError.AUDIO_UNAVAILABLE ->
        "Microphone unavailable" to "Close other apps using the mic and try again."
    VoiceSearchError.SERVICE_UNAVAILABLE ->
        "Voice search unavailable" to "No active on-device speech service found."
    VoiceSearchError.PERMISSION_DENIED ->
        "Microphone access required" to "Allow microphone permission in App Settings to speak."
    VoiceSearchError.UNKNOWN ->
        "Something went wrong" to "Try speaking again."
}

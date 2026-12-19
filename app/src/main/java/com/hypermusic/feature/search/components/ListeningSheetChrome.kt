package com.hypermusic.feature.search.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.theme.ShapeFull
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal val SheetCharcoalSurface = Color(0xFF212121)
internal val RetryCharcoalCircle = Color(0xFF2C2C2C)
internal val AmbientIndigo = Color(0xFF5452DE)
internal val AmbientPlum = Color(0xFF7D3E84)
internal val AmbientOrchid = Color(0xFFA84282)
internal val AmbientCrimson = Color(0xFFD14558)
internal val AuraIndigo = Color(0xFF5A42EB)
internal val AuraCoral = Color(0xFFE04562)
internal val AuraBloomTint = Color(0xFFF2D6E6)
internal val OrbGradientStart = Color(0xFF6B5CE7)
internal val OrbGradientEnd = Color(0xFFD45B7A)
internal val OrbCoralTint = Color(0xFFE06374)

@Immutable
class ListeningSheetScope(
    val stageMinHeight: Dp,
    val isDarkTheme: Boolean,
    val contentColor: Color,
    val headerIconTint: Color,
    val dismissWith: (() -> Unit) -> Unit
)

@Composable
fun FlushListeningSheetScaffold(
    isListeningStage: Boolean,
    onBeforeDismiss: () -> Unit,
    onDismiss: () -> Unit,
    showGradientBackdrop: Boolean = true,
    headerStartAction: @Composable (iconTint: Color, dismissWith: (() -> Unit) -> Unit) -> Unit = { _, _ -> },
    content: @Composable ListeningSheetScope.() -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentOnBeforeDismiss by rememberUpdatedState(onBeforeDismiss)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sheetBackground = if (isDarkTheme) SheetCharcoalSurface else MaterialTheme.colorScheme.surface
    val sheetContentColor = if (isDarkTheme) Color.White else MaterialTheme.colorScheme.onSurface
    val useGradientNow = showGradientBackdrop && isListeningStage
    val headerIconTint = if (useGradientNow) Color.White else sheetContentColor

    val gradientAlpha by animateFloatAsState(
        targetValue = if (useGradientNow) 1f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "listening_gradient_alpha"
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val fullHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val dismissThresholdPx = with(density) { 120.dp.toPx() }
        val offsetY = remember { Animatable(fullHeightPx) }
        var isDismissing by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            offsetY.animateTo(0f, tween(durationMillis = 300, easing = FastOutSlowInEasing))
        }

        val dismissSheet: (() -> Unit) -> Unit = remember(offsetY, fullHeightPx, scope) {
            { afterDismiss ->
                if (!isDismissing) {
                    isDismissing = true
                    currentOnBeforeDismiss()
                    scope.launch {
                        offsetY.animateTo(fullHeightPx, tween(durationMillis = 220, easing = FastOutSlowInEasing))
                        afterDismiss()
                    }
                }
            }
        }

        BackHandler(enabled = !isDismissing) {
            dismissSheet(currentOnDismiss)
        }

        val settleOrDismiss: (Float) -> Unit = { velocityY ->
            if (!isDismissing) {
                if (velocityY > 900f || offsetY.value > dismissThresholdPx) {
                    dismissSheet(currentOnDismiss)
                } else {
                    scope.launch {
                        offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                    }
                }
            }
        }

        val sheetNestedScroll = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val delta = available.y
                    return if (delta < 0f && offsetY.value > 0f && !isDismissing) {
                        val next = (offsetY.value + delta).coerceAtLeast(0f)
                        val consumedY = next - offsetY.value
                        scope.launch { offsetY.snapTo(next) }
                        Offset(0f, consumedY)
                    } else {
                        Offset.Zero
                    }
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    val delta = available.y
                    return if (delta > 0f && source == NestedScrollSource.UserInput && !isDismissing) {
                        val next = (offsetY.value + delta).coerceAtLeast(0f)
                        scope.launch { offsetY.snapTo(next) }
                        Offset(0f, delta)
                    } else {
                        Offset.Zero
                    }
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    return if (offsetY.value > 0f) {
                        settleOrDismiss(available.y)
                        available
                    } else {
                        Velocity.Zero
                    }
                }
            }
        }

        val revealFraction = (1f - (offsetY.value / fullHeightPx)).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f * revealFraction))
                .pointerInput(Unit) {
                    detectTapGestures { dismissSheet(onDismiss) }
                }
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 14.dp)
                .offset { IntOffset(0, offsetY.value.roundToInt()) }
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = sheetBackground,
                contentColor = sheetContentColor,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(sheetNestedScroll)
                    .pointerInput(Unit) {
                        detectTapGestures {}
                    }
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (gradientAlpha > 0.005f) {
                        AtmosphericListeningBackdrop(
                            alpha = gradientAlpha,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .draggable(
                                    orientation = Orientation.Vertical,
                                    state = rememberDraggableState { delta ->
                                        if (!isDismissing) {
                                            scope.launch {
                                                offsetY.snapTo((offsetY.value + delta).coerceAtLeast(0f))
                                            }
                                        }
                                    },
                                    onDragStopped = { velocity -> settleOrDismiss(velocity) }
                                )
                                .padding(start = 8.dp, top = 10.dp, end = 8.dp, bottom = 4.dp)
                                .heightIn(min = 48.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .size(width = 40.dp, height = 4.dp)
                                    .clip(ShapeFull)
                                    .background(
                                        if (useGradientNow) Color.White.copy(alpha = 0.45f)
                                        else sheetContentColor.copy(alpha = 0.28f)
                                    )
                            )

                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(top = 4.dp)
                            ) {
                                headerStartAction(headerIconTint, dismissSheet)
                            }
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            val stageMinHeight = maxHeight
                            val stageScrollState = rememberScrollState()
                            val sheetScope = remember(
                                stageMinHeight,
                                isDarkTheme,
                                sheetContentColor,
                                headerIconTint,
                                dismissSheet
                            ) {
                                ListeningSheetScope(
                                    stageMinHeight = stageMinHeight,
                                    isDarkTheme = isDarkTheme,
                                    contentColor = sheetContentColor,
                                    headerIconTint = headerIconTint,
                                    dismissWith = dismissSheet
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(stageScrollState)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = stageMinHeight)
                                ) {
                                    sheetScope.content()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AtmosphericListeningBackdrop(
    alpha: Float,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "ambient_flow")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "flow_phase"
    )

    Canvas(
        modifier = modifier.graphicsLayer { this.alpha = alpha }
    ) {
        val angle = phase * (2f * PI.toFloat())
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val rx = size.width * 0.46f
        val ry = size.height * 0.42f
        val bloomRadius = maxOf(size.width, size.height) * 0.92f

        drawRect(color = AmbientPlum)

        drawAmbientBloom(
            color = AmbientIndigo,
            center = Offset(
                x = cx + cos(angle - 2.3f) * rx,
                y = cy + sin(angle - 2.3f) * ry
            ),
            radius = bloomRadius
        )
        drawAmbientBloom(
            color = AmbientOrchid,
            center = Offset(
                x = cx + cos(angle - 0.35f) * rx,
                y = cy + sin(angle - 0.35f) * ry
            ),
            radius = bloomRadius
        )
        drawAmbientBloom(
            color = AmbientCrimson,
            center = Offset(
                x = cx + cos(angle + 0.85f) * rx,
                y = cy + sin(angle + 0.85f) * ry
            ),
            radius = bloomRadius
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAmbientBloom(
    color: Color,
    center: Offset,
    radius: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to color.copy(alpha = 0.92f),
                0.55f to color.copy(alpha = 0.44f),
                1.0f to Color.Transparent
            ),
            center = center,
            radius = radius
        ),
        center = center,
        radius = radius
    )
}

@Composable
fun AtmosphericPulseOrb(
    amplitude: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbColor: Color = Color.White,
    haloColor: Color = Color.White,
    useChromaticAura: Boolean = false,
    centerContent: @Composable (smoothedAmplitude: Float) -> Unit
) {
    val smoothedAmplitude by animateFloatAsState(
        targetValue = amplitude,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "mic_amplitude"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "radial_pulse")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (useChromaticAura) 1650 else 1400,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val auraPhase = if (useChromaticAura) {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 6000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "aura_phase"
        )
    } else {
        null
    }

    Box(
        modifier = modifier.size(248.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val buttonRadius = 38.dp.toPx()

            if (useChromaticAura) {
                val auraAngle = (auraPhase?.value ?: 0f) * (2f * PI.toFloat()) - 2.3f
                val auraOffset = 9.dp.toPx() + (6.dp.toPx() * smoothedAmplitude)
                val innerRadius = buttonRadius + 24.dp.toPx() + (22.dp.toPx() * smoothedAmplitude)
                val innerAlpha = 0.60f + (0.24f * smoothedAmplitude)

                val indigoCenter = Offset(
                    x = center.x + cos(auraAngle) * auraOffset,
                    y = center.y + sin(auraAngle) * auraOffset
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to AuraIndigo.copy(alpha = innerAlpha),
                            0.58f to AuraIndigo.copy(alpha = innerAlpha * 0.42f),
                            1.0f to Color.Transparent
                        ),
                        center = indigoCenter,
                        radius = innerRadius
                    ),
                    center = indigoCenter,
                    radius = innerRadius
                )

                val coralCenter = Offset(
                    x = center.x - cos(auraAngle) * auraOffset,
                    y = center.y - sin(auraAngle) * auraOffset
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to AuraCoral.copy(alpha = innerAlpha),
                            0.58f to AuraCoral.copy(alpha = innerAlpha * 0.40f),
                            1.0f to Color.Transparent
                        ),
                        center = coralCenter,
                        radius = innerRadius
                    ),
                    center = coralCenter,
                    radius = innerRadius
                )

                val midBloomRadius = buttonRadius + 50.dp.toPx() + (64.dp.toPx() * smoothedAmplitude)
                val midAlpha = 0.20f + (0.20f * smoothedAmplitude)
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to AuraBloomTint.copy(alpha = midAlpha),
                            0.60f to AuraBloomTint.copy(alpha = midAlpha * 0.42f),
                            1.0f to Color.Transparent
                        ),
                        center = center,
                        radius = midBloomRadius
                    ),
                    center = center,
                    radius = midBloomRadius
                )

                val pulseReach = buttonRadius + 70.dp.toPx() + (76.dp.toPx() * smoothedAmplitude)
                val startRadius = buttonRadius + 16.dp.toPx()
                val currentWaveRadius = startRadius + (pulseReach - startRadius) * wavePhase
                val waveAlpha = (1f - wavePhase) * (0.18f + 0.28f * smoothedAmplitude)
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.50f to Color.Transparent,
                            0.78f to Color.White.copy(alpha = waveAlpha),
                            1.0f to Color.Transparent
                        ),
                        center = center,
                        radius = currentWaveRadius
                    ),
                    center = center,
                    radius = currentWaveRadius
                )
            } else {
                val maxRadius = size.minDimension / 2f

                val reactiveHaloRadius = (buttonRadius + 14.dp.toPx() + (62.dp.toPx() * smoothedAmplitude))
                    .coerceAtMost(maxRadius)
                val haloAlpha = 0.22f + (0.34f * smoothedAmplitude)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            haloColor.copy(alpha = haloAlpha),
                            haloColor.copy(alpha = haloAlpha * 0.36f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = reactiveHaloRadius
                    ),
                    radius = reactiveHaloRadius
                )

                val pulseReach = (buttonRadius + 22.dp.toPx() + (74.dp.toPx() * smoothedAmplitude))
                    .coerceAtMost(maxRadius)
                val currentWaveRadius = buttonRadius + (pulseReach - buttonRadius) * wavePhase
                val waveAlpha = (1f - wavePhase) * (0.20f + 0.45f * smoothedAmplitude)
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.62f to Color.Transparent,
                            0.80f to haloColor.copy(alpha = waveAlpha),
                            1.0f to Color.Transparent
                        ),
                        center = center,
                        radius = currentWaveRadius
                    ),
                    radius = currentWaveRadius
                )
            }
        }

        Surface(
            shape = CircleShape,
            color = orbColor,
            shadowElevation = if (useChromaticAura) 0.dp else 6.dp,
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple()
                ) { onClick() }
        ) {
            Box(contentAlignment = Alignment.Center) {
                centerContent(smoothedAmplitude)
            }
        }
    }
}

@Composable
fun ListeningWaveBars(
    amplitude: Float,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "listening_bars")
    val bar0 = rememberWaveBarPhase(infiniteTransition, minScale = 0.28f, maxScale = 0.72f, durationMillis = 420, delayMillis = 0, label = "bar0")
    val bar1 = rememberWaveBarPhase(infiniteTransition, minScale = 0.44f, maxScale = 1.00f, durationMillis = 340, delayMillis = 110, label = "bar1")
    val bar2 = rememberWaveBarPhase(infiniteTransition, minScale = 0.34f, maxScale = 0.88f, durationMillis = 390, delayMillis = 220, label = "bar2")
    val bar3 = rememberWaveBarPhase(infiniteTransition, minScale = 0.26f, maxScale = 0.66f, durationMillis = 450, delayMillis = 70, label = "bar3")
    val amplitudeBoost = 0.90f + (0.42f * amplitude)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WaveBar(phase = bar0, amplitudeBoost = amplitudeBoost, color = barColor)
        WaveBar(phase = bar1, amplitudeBoost = amplitudeBoost, color = barColor)
        WaveBar(phase = bar2, amplitudeBoost = amplitudeBoost, color = barColor)
        WaveBar(phase = bar3, amplitudeBoost = amplitudeBoost, color = barColor)
    }
}

@Composable
private fun rememberWaveBarPhase(
    transition: InfiniteTransition,
    minScale: Float,
    maxScale: Float,
    durationMillis: Int,
    delayMillis: Int,
    label: String
): State<Float> = transition.animateFloat(
    initialValue = minScale,
    targetValue = maxScale,
    animationSpec = infiniteRepeatable(
        animation = tween(
            durationMillis = durationMillis,
            delayMillis = delayMillis,
            easing = FastOutSlowInEasing
        ),
        repeatMode = RepeatMode.Reverse
    ),
    label = label
)

@Composable
private fun WaveBar(
    phase: State<Float>,
    amplitudeBoost: Float,
    color: Color
) {
    Box(
        modifier = Modifier
            .width(3.dp)
            .height(22.dp)
            .graphicsLayer {
                scaleY = (phase.value * amplitudeBoost).coerceIn(0.24f, 1.38f)
            }
            .background(color = color, shape = ShapeFull)
    )
}

@Composable
fun RetryListeningContent(
    headline: String,
    detail: String?,
    retryIcon: ImageVector,
    retryContentDescription: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    orbBrush: Brush = Brush.linearGradient(listOf(OrbGradientStart, OrbGradientEnd)),
    orbIconTint: Color = Color.White,
    secondaryAction: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = headline,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                textAlign = TextAlign.Center
            )
            if (!detail.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 280.dp)
                )
            }
            if (secondaryAction != null) {
                Spacer(modifier = Modifier.height(18.dp))
                secondaryAction()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp)
                .height(248.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(orbBrush)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple()
                    ) { onRetry() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = retryIcon,
                    contentDescription = retryContentDescription,
                    tint = orbIconTint,
                    modifier = Modifier.size(30.dp)
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Text(
                    text = retryLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AnimatedListeningPrompt(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    fontWeight: FontWeight = FontWeight.SemiBold
) {
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(220)) },
        label = "listening_prompt",
        modifier = modifier
    ) { label ->
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = fontWeight
            ),
            textAlign = TextAlign.Center
        )
    }
}

package com.hypermusic.feature.player.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.*
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.player.PlaybackMode
import com.hypermusic.core.player.PlaybackModeState
import com.hypermusic.core.player.VideoAvailability
import kotlin.math.roundToInt

@Composable
fun PlayerTopBar(
    topBarAlpha: Float,
    currentX: Int = 0,
    width: Dp? = null,
    currentY: Int = 0,
    titleText: Color,
    playbackMode: PlaybackModeState? = null,
    onCollapse: () -> Unit,
    onEqualizerClick: () -> Unit = {},
    onModeClick: (PlaybackMode) -> Unit = {},
    onMoreClick: () -> Unit
) {
    if (topBarAlpha > 0f) {
        Box(
            modifier = Modifier
                .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
                .offset { IntOffset(currentX, currentY) }
                .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                .alpha(topBarAlpha)
        ) {
            IconButton(
                onClick = onCollapse,
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Icon(
                    imageVector = AppIcons.ChevronDown,
                    contentDescription = "Collapse",
                    modifier = Modifier.size(32.dp),
                    tint = titleText
                )
            }

            if (playbackMode != null) {
                Box(modifier = Modifier.align(Alignment.Center)) {
                    ModeSwitchPill(
                        mode = playbackMode,
                        color = titleText,
                        onModeClick = onModeClick
                    )
                }
            }

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onEqualizerClick) {
                    Icon(
                        imageVector = AppIcons.Sliders,
                        contentDescription = "Equalizer",
                        modifier = Modifier.size(22.dp),
                        tint = titleText
                    )
                }
                IconButton(onClick = onMoreClick) {
                    Icon(
                        imageVector = AppIcons.MoreVertical,
                        contentDescription = "More",
                        modifier = Modifier.size(22.dp),
                        tint = titleText
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeSwitchPill(
    mode: PlaybackModeState,
    color: Color,
    onModeClick: (PlaybackMode) -> Unit
) {
    val density = LocalDensity.current
    val segmentWidth = 46.dp
    val segmentHeight = 34.dp
    val segmentGap = 2.dp
    val stepPx = with(density) { (segmentWidth + segmentGap).toPx() }
    val swipeTriggerPx = with(density) { 14.dp.toPx() }
    val selectedIndex = if (mode.effective == PlaybackMode.VIDEO) 1 else 0
    val canTryVideo = mode.video in setOf(
        VideoAvailability.UNKNOWN,
        VideoAvailability.AVAILABLE,
        VideoAvailability.FAILED
    )

    var isDragging by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val animatedX by animateFloatAsState(
        targetValue = if (selectedIndex == 1) stepPx else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "modePillX"
    )
    val currentMode by rememberUpdatedState(mode)
    val currentCanTryVideo by rememberUpdatedState(canTryVideo)
    val currentOnModeClick by rememberUpdatedState(onModeClick)

    Box(
        modifier = Modifier
            .clip(ShapeFull)
            .background(color.copy(alpha = 0.08f))
            .selectableGroup()
            .pointerInput(stepPx, swipeTriggerPx) {
                var startIndex = 0
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        startIndex = if (currentMode.effective == PlaybackMode.VIDEO) 1 else 0
                        totalDrag = 0f
                        dragX = if (startIndex == 1) stepPx else 0f
                        isDragging = true
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        totalDrag += dragAmount
                        val startX = if (startIndex == 1) stepPx else 0f
                        val rawTarget = startX + totalDrag
                        dragX = if (startIndex == 0 && !currentCanTryVideo && totalDrag > 0f) {
                            (totalDrag * 0.18f).coerceIn(0f, stepPx * 0.16f)
                        } else {
                            rawTarget.coerceIn(0f, stepPx)
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        if (startIndex == 0 && totalDrag > swipeTriggerPx) {
                            currentOnModeClick(PlaybackMode.VIDEO)
                        } else if (startIndex == 1 && totalDrag < -swipeTriggerPx) {
                            currentOnModeClick(PlaybackMode.AUDIO)
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                    }
                )
            }
            .padding(3.dp)
    ) {
        val indicatorX = (if (isDragging) dragX else animatedX).roundToInt()
        Box(
            modifier = Modifier
                .offset { IntOffset(indicatorX, 0) }
                .size(width = segmentWidth, height = segmentHeight)
                .clip(ShapeFull)
                .background(color.copy(alpha = 0.22f))
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeSegment(
                mode = mode,
                target = PlaybackMode.AUDIO,
                color = color,
                width = segmentWidth,
                height = segmentHeight,
                onClick = onModeClick
            )
            Spacer(modifier = Modifier.width(segmentGap))
            ModeSegment(
                mode = mode,
                target = PlaybackMode.VIDEO,
                color = color,
                width = segmentWidth,
                height = segmentHeight,
                onClick = onModeClick
            )
        }
    }
}

@Composable
private fun ModeSegment(
    mode: PlaybackModeState,
    target: PlaybackMode,
    color: Color,
    width: Dp,
    height: Dp,
    onClick: (PlaybackMode) -> Unit
) {
    val selected = mode.effective == target
    val pending = mode.switchingTo == target
    val label = if (target == PlaybackMode.AUDIO) "Audio" else "Video"
    val canSwitchVideo = mode.video in setOf(
        VideoAvailability.UNKNOWN,
        VideoAvailability.AVAILABLE,
        VideoAvailability.FAILED
    )
    val status = when {
        pending -> "Switching to $label"
        target == PlaybackMode.AUDIO -> null
        else -> when (mode.video) {
            VideoAvailability.UNKNOWN -> "Check video availability"
            VideoAvailability.CHECKING -> "Checking video availability"
            VideoAvailability.AVAILABLE -> null
            VideoAvailability.NO_VIDEO -> "Video is unavailable for this track"
            VideoAvailability.UNSUPPORTED -> "Video format is unsupported"
            VideoAvailability.OFFLINE -> "Video is unavailable offline"
            VideoAvailability.FAILED -> "Couldn't load video · Retry"
        }
    }
    val showSpinner = pending || (!selected && target == PlaybackMode.VIDEO && mode.video == VideoAvailability.CHECKING)
    val clickable = !pending && (
        !selected ||
            (target == PlaybackMode.AUDIO && mode.switchingTo == PlaybackMode.VIDEO) ||
            (target == PlaybackMode.VIDEO && mode.video == VideoAvailability.FAILED)
        )
    val iconAlpha = when {
        selected -> 1f
        target == PlaybackMode.AUDIO || canSwitchVideo -> 0.50f
        else -> 0.30f
    }
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(ShapeFull)
            .selectable(
                selected = selected,
                enabled = clickable,
                role = Role.RadioButton,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onClick(target) }
            )
            .semantics {
                contentDescription = label
                if (status != null) stateDescription = status
            },
        contentAlignment = Alignment.Center
    ) {
        if (showSpinner) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = color, strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = if (target == PlaybackMode.AUDIO) AppIcons.Headphones else AppIcons.Video,
                contentDescription = null,
                tint = color.copy(alpha = iconAlpha),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

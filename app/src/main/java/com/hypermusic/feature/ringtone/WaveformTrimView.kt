package com.hypermusic.feature.ringtone

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.hypermusic.core.ringtone.RingtonePolicy
import com.hypermusic.core.ringtone.RingtoneTimeline
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs

@Composable
fun WaveformTrimView(
    amplitudes: List<Float>, windowStartMs: Long, windowEndMs: Long,
    totalDurationMs: Long, trimStartMs: Long, trimEndMs: Long,
    previewPosition: StateFlow<Long>, enabled: Boolean,
    onRangeChange: (Long, Long) -> Unit, onMoveSelection: (Long) -> Unit,
    onSeekPreview: (Long) -> Unit, onVisibleWindowChanged: (Long, Long) -> Unit
) {
    val span = minOf(totalDurationMs, RingtonePolicy.MAX_WAVEFORM_MS)
    var visibleStart by rememberSaveable(totalDurationMs) {
        mutableLongStateOf((trimStartMs - 5_000L).coerceIn(0, (totalDurationMs - span).coerceAtLeast(0)))
    }
    var activeHandle by rememberSaveable { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(trimStartMs, trimEndMs) {
        if (trimStartMs < visibleStart) visibleStart = trimStartMs
        if (trimEndMs > visibleStart + span) visibleStart = trimEndMs - span
        visibleStart = visibleStart.coerceIn(0, (totalDurationMs - span).coerceAtLeast(0))
    }
    LaunchedEffect(visibleStart, span, enabled) {
        if (enabled) onVisibleWindowChanged(visibleStart, visibleStart + span)
    }
    val currentStart by rememberUpdatedState(trimStartMs)
    val currentEnd by rememberUpdatedState(trimEndMs)
    val currentVisible by rememberUpdatedState(visibleStart)
    val changeRange by rememberUpdatedState(onRangeChange)
    val moveSelection by rememberUpdatedState(onMoveSelection)
    val seek by rememberUpdatedState(onSeekPreview)
    val position = previewPosition.collectAsState()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current

    fun moveHandle(isStart: Boolean, timeMs: Long) {
        if (isStart) changeRange(timeMs.coerceIn(maxOf(0, currentEnd - RingtonePolicy.MAX_CLIP_MS),
            currentEnd - RingtonePolicy.MIN_CLIP_MS), currentEnd)
        else changeRange(currentStart, timeMs.coerceIn(currentStart + RingtonePolicy.MIN_CLIP_MS,
            minOf(totalDurationMs, currentStart + RingtonePolicy.MAX_CLIP_MS)))
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val viewportWidth = maxWidth
        val inset = with(density) { 12.dp.toPx() }
        val timeline = RingtoneTimeline(visibleStart, span, with(density) { viewportWidth.toPx() }, inset)
        val latestTimeline by rememberUpdatedState(timeline)
        val waveformTop = 44.dp
        val waveformBottom = 236.dp
        val handleCenter = 256.dp
        val startLabelX = (with(density) { timeline.x(trimStartMs).toDp() } - 40.dp)
            .coerceIn(0.dp, (viewportWidth - 160.dp).coerceAtLeast(0.dp))
        val endLabelX = (with(density) { timeline.x(trimEndMs).toDp() } - 40.dp)
            .coerceIn(startLabelX + 80.dp, (viewportWidth - 80.dp).coerceAtLeast(startLabelX + 80.dp))

        Column {
            Box(Modifier.fillMaxWidth().height(280.dp)) {
                Canvas(Modifier.fillMaxSize()
                    .pointerInput(enabled, span, totalDurationMs) {
                        if (!enabled) return@pointerInput
                        val hit = with(density) { 24.dp.toPx() }
                        detectTapGestures { offset ->
                            val geometry = latestTimeline
                            val left = abs(offset.x - geometry.x(currentStart))
                            val right = abs(offset.x - geometry.x(currentEnd))
                            when {
                                left <= hit && left <= right -> activeHandle = true
                                right <= hit -> activeHandle = false
                                geometry.time(offset.x) in currentStart..currentEnd -> { activeHandle = null; seek(geometry.time(offset.x)) }
                                else -> activeHandle = null
                            }
                        }
                    }
                    .pointerInput(enabled, span, totalDurationMs) {
                        if (!enabled) return@pointerInput
                        var target = 0
                        var dragStart = 0L
                        var dragEnd = 0L
                        var dragVisible = 0L
                        var draggedPixels = 0f
                        val hit = with(density) { 24.dp.toPx() }
                        detectHorizontalDragGestures(onDragStart = { offset ->
                            val geometry = latestTimeline
                            dragStart = currentStart
                            dragEnd = currentEnd
                            dragVisible = currentVisible
                            draggedPixels = 0f
                            val left = abs(offset.x - geometry.x(dragStart))
                            val right = abs(offset.x - geometry.x(dragEnd))
                            target = when {
                                left <= hit && left <= right -> 1
                                right <= hit -> 2
                                geometry.time(offset.x) in dragStart..dragEnd -> 3
                                else -> 4
                            }
                            activeHandle = when (target) { 1 -> true; 2 -> false; else -> null }
                        }, onHorizontalDrag = { change, pixels ->
                            change.consume()
                            draggedPixels += pixels
                            val delta = latestTimeline.delta(draggedPixels)
                            when (target) {
                                1 -> moveHandle(true, dragStart + delta)
                                2 -> moveHandle(false, dragEnd + delta)
                                3 -> moveSelection(dragStart + delta)
                                4 -> {
                                    val next = (dragVisible - delta).coerceIn(0, (totalDurationMs - span).coerceAtLeast(0))
                                    moveSelection(dragStart + next - dragVisible)
                                    visibleStart = next
                                }
                            }
                        })
                    }) {
                    val top = waveformTop.toPx()
                    val bottom = waveformBottom.toPx()
                    val center = (top + bottom) / 2
                    val left = timeline.x(trimStartMs).coerceIn(inset, size.width - inset)
                    val right = timeline.x(trimEndMs).coerceIn(inset, size.width - inset)
                    if (right > left) drawRect(colors.primary.copy(alpha = 0.08f), Offset(left, top), Size(right - left, bottom - top))
                    if (amplitudes.isNotEmpty() && windowEndMs > windowStartMs) {
                        val barCount = (timeline.contentWidth / 4.dp.toPx()).toInt().coerceIn(1, amplitudes.size)
                        val dataSpan = windowEndMs - windowStartMs
                        val slot = timeline.contentWidth * dataSpan.toFloat() / span.coerceAtLeast(1) / barCount
                        // Group existing samples for the display width without starting another decode.
                        repeat(barCount) { index ->
                            val first = index * amplitudes.size / barCount
                            val end = (index + 1) * amplitudes.size / barCount
                            val time = windowStartMs + ((first + end) * 0.5 / amplitudes.size * dataSpan).toLong()
                            if (time in visibleStart..visibleStart + span) {
                                var amplitude = 0f
                                for (sample in first until end) amplitude = maxOf(amplitude, amplitudes[sample])
                                val x = timeline.x(time)
                                val height = maxOf(1.dp.toPx(), amplitude * (bottom - top) * 0.94f)
                                drawLine(colors.primary.copy(alpha = if (x in left..right) 0.72f else 0.4f),
                                    Offset(x, center - height / 2), Offset(x, center + height / 2), minOf(slot * 0.45f, 2.dp.toPx()))
                            }
                        }
                    }
                    val playhead = position.value
                    if (playhead in trimStartMs..trimEndMs && playhead in visibleStart..visibleStart + span) {
                        val x = timeline.x(playhead)
                        drawLine(colors.onSurface.copy(alpha = 0.7f), Offset(x, top), Offset(x, bottom), 1.dp.toPx())
                    }
                    listOf(true, false).forEach { isStart ->
                        val time = if (isStart) trimStartMs else trimEndMs
                        if (time in visibleStart..visibleStart + span) {
                            val x = timeline.x(time)
                            val handleY = handleCenter.toPx()
                            drawLine(colors.primary, Offset(x, top - 8.dp.toPx()), Offset(x, handleY - 8.dp.toPx()), 2.dp.toPx())
                            drawCircle(colors.background, 8.dp.toPx(), Offset(x, handleY))
                            if (activeHandle == isStart) drawCircle(colors.primary, 8.dp.toPx(), Offset(x, handleY))
                            else drawCircle(colors.primary, 8.dp.toPx(), Offset(x, handleY), style = Stroke(2.dp.toPx()))
                        }
                    }
                }
                listOf(true, false).forEach { isStart ->
                    val time = if (isStart) trimStartMs else trimEndMs
                    if (time in visibleStart..visibleStart + span) {
                        val x = with(density) { timeline.x(time).toDp() }
                        TextButton(onClick = { activeHandle = isStart }, enabled = enabled,
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = if (activeHandle == isStart) colors.primary else colors.onSurfaceVariant),
                            modifier = Modifier.offset(x = if (isStart) startLabelX else endLabelX)
                                .width(80.dp).height(36.dp).semantics { contentDescription = "${if (isStart) "Start" else "End"} time ${formatTimeMs(time)}" }) {
                            Text(formatTimeMs(time), style = MaterialTheme.typography.labelLarge)
                        }
                        Box(Modifier.offset(x = (x - 24.dp).coerceIn(0.dp, (viewportWidth - 48.dp).coerceAtLeast(0.dp)), y = handleCenter - 24.dp)
                            .size(48.dp).semantics {
                                contentDescription = if (isStart) "Selection start" else "Selection end"
                                stateDescription = formatTimeMs(time)
                                progressBarRangeInfo = ProgressBarRangeInfo(time / 1000f, 0f..totalDurationMs / 1000f)
                                if (enabled) {
                                    onClick { activeHandle = isStart; true }
                                    setProgress { value -> moveHandle(isStart, (value * 1000).toLong()); true }
                                }
                            }.focusable(enabled))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(52.dp)) {
                activeHandle?.let { isStart ->
                    val time = if (isStart) trimStartMs else trimEndMs
                    if (time in visibleStart..visibleStart + span) {
                        val x = with(density) { timeline.x(time).toDp() }
                        val controlWidth = 104.dp
                        val controlX = (x - controlWidth / 2).coerceIn(0.dp, (viewportWidth - controlWidth).coerceAtLeast(0.dp))
                        Surface(modifier = Modifier.align(Alignment.CenterStart).offset(x = controlX).width(controlWidth).height(48.dp),
                            shape = CircleShape, color = colors.background, border = BorderStroke(1.dp, colors.outline)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(onClick = { moveHandle(isStart, (if (isStart) currentStart else currentEnd) - 100) },
                                    enabled = enabled, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)
                                        .semantics { contentDescription = "Move ${if (isStart) "start" else "end"} earlier by 0.1 seconds" }) {
                                    Text("−", style = MaterialTheme.typography.titleLarge)
                                }
                                VerticalDivider(Modifier.height(16.dp), color = colors.outline)
                                TextButton(onClick = { moveHandle(isStart, (if (isStart) currentStart else currentEnd) + 100) },
                                    enabled = enabled, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)
                                        .semantics { contentDescription = "Move ${if (isStart) "start" else "end"} later by 0.1 seconds" }) {
                                    Text("+", style = MaterialTheme.typography.titleLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun formatTimeMs(ms: Long): String {
    val value = ms.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d.%d", value / 60_000, (value / 1000) % 60, (value % 1000) / 100)
}

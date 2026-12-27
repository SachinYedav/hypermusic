package com.hypermusic.feature.player.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.hypermusic.core.model.LyricLine
import com.hypermusic.core.model.LyricWord
import com.hypermusic.core.player.PlaybackPositionSample
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlin.math.abs

internal const val MAX_EXTRAPOLATION_MS = 500L
internal const val DISCONTINUITY_RESIDUAL_MS = 250.0
internal const val BACKWARD_WOBBLE_TOLERANCE_MS = 50L

internal data class WordSpan(
    val start: Int,
    val end: Int,
    val startMs: Long
)

internal data class WordClockState(
    val trackId: String? = null,
    val anchorPosMs: Long = 0L,
    val anchorCapturedAtNanos: Long = 0L,
    val playbackSpeed: Float = 1f,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val discontinuitySeq: Long = -1L,
    val renderedPosMs: Long = 0L
)

internal fun buildWordSpans(
    lineText: String,
    words: List<LyricWord>
): List<WordSpan> {
    if (lineText.isEmpty() || words.isEmpty()) return emptyList()

    val spans = mutableListOf<WordSpan>()
    var cursor = 0
    for (i in words.indices) {
        val word = words[i]
        val matchedEnd = when {
            lineText.startsWith(word.text, startIndex = cursor) -> cursor + word.text.length
            i == words.lastIndex && lineText.startsWith(word.text.trimEnd(), startIndex = cursor) ->
                cursor + word.text.trimEnd().length
            i == 0 && cursor == 0 && lineText.startsWith(word.text.trimStart(), startIndex = 0) ->
                word.text.trimStart().length
            else -> return emptyList()
        }

        val spanStart = cursor
        var visibleEnd = matchedEnd
        while (visibleEnd > spanStart && lineText[visibleEnd - 1].isWhitespace()) {
            visibleEnd--
        }

        if (visibleEnd > spanStart) {
            spans.add(
                WordSpan(
                    start = spanStart,
                    end = visibleEnd,
                    startMs = word.startMs
                )
            )
        }
        cursor = matchedEnd
    }

    return if (cursor == lineText.length) spans else emptyList()
}

internal fun advanceWordClock(
    state: WordClockState,
    sample: PlaybackPositionSample,
    nowNanos: Long
): WordClockState {
    val speed = sample.playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
    val anchorNanos = if (sample.capturedAtNanos > 0L) sample.capturedAtNanos else nowNanos

    val isResetOrDiscontinuity =
        state.discontinuitySeq < 0L ||
            state.trackId != sample.trackId ||
            sample.discontinuitySeq != state.discontinuitySeq
    if (isResetOrDiscontinuity) {
        val pos = if (sample.isPlaying && !sample.isBuffering) {
            extrapolatePosition(sample.positionMs, anchorNanos, nowNanos, speed)
        } else {
            sample.positionMs
        }
        return WordClockState(
            trackId = sample.trackId,
            anchorPosMs = sample.positionMs,
            anchorCapturedAtNanos = anchorNanos,
            playbackSpeed = speed,
            isPlaying = sample.isPlaying,
            isBuffering = sample.isBuffering,
            discontinuitySeq = sample.discontinuitySeq,
            renderedPosMs = pos
        )
    }

    if (!sample.isPlaying || sample.isBuffering) {
        return state.copy(
            anchorPosMs = sample.positionMs,
            anchorCapturedAtNanos = anchorNanos,
            playbackSpeed = speed,
            isPlaying = sample.isPlaying,
            isBuffering = sample.isBuffering,
            renderedPosMs = sample.positionMs
        )
    }

    if (!state.isPlaying || state.isBuffering || speed != state.playbackSpeed) {
        val pos = extrapolatePosition(sample.positionMs, anchorNanos, nowNanos, speed)
        return state.copy(
            anchorPosMs = sample.positionMs,
            anchorCapturedAtNanos = anchorNanos,
            playbackSpeed = speed,
            isPlaying = true,
            isBuffering = false,
            renderedPosMs = pos
        )
    }

    // Re-anchor on fresh 250 ms samples and snap if observed movement diverges from expected.
    if (anchorNanos != state.anchorCapturedAtNanos) {
        val elapsedSampleMs = ((anchorNanos - state.anchorCapturedAtNanos) / 1_000_000.0).coerceAtLeast(0.0)
        val expectedDeltaMs = elapsedSampleMs * state.playbackSpeed
        val observedDeltaMs = (sample.positionMs - state.anchorPosMs).toDouble()
        val isDiscontinuity = abs(observedDeltaMs - expectedDeltaMs) > DISCONTINUITY_RESIDUAL_MS

        val extrapolated = extrapolatePosition(sample.positionMs, anchorNanos, nowNanos, speed)
        val nextRendered = if (isDiscontinuity) {
            extrapolated
        } else if (extrapolated < state.renderedPosMs && state.renderedPosMs - extrapolated <= BACKWARD_WOBBLE_TOLERANCE_MS) {
            state.renderedPosMs
        } else {
            extrapolated
        }
        return state.copy(
            anchorPosMs = sample.positionMs,
            anchorCapturedAtNanos = anchorNanos,
            playbackSpeed = speed,
            isPlaying = true,
            isBuffering = false,
            renderedPosMs = nextRendered
        )
    }

    // Cap extrapolation between samples so stalled ticks cannot run far ahead of audio.
    val extrapolated = extrapolatePosition(state.anchorPosMs, state.anchorCapturedAtNanos, nowNanos, speed)
    return state.copy(renderedPosMs = maxOf(state.renderedPosMs, extrapolated))
}

private fun extrapolatePosition(
    anchorPosMs: Long,
    anchorNanos: Long,
    nowNanos: Long,
    speed: Float
): Long {
    if (anchorNanos <= 0L || nowNanos <= anchorNanos) return anchorPosMs
    val deltaMs = (((nowNanos - anchorNanos) / 1_000_000.0) * speed).toLong()
    return anchorPosMs + deltaMs.coerceIn(0L, MAX_EXTRAPOLATION_MS)
}

internal fun resolveActiveWordIndex(spans: List<WordSpan>, positionMs: Long): Int =
    spans.indexOfLast { it.startMs <= positionMs }

/**
 * Discrete per-word highlighting rendered as a single shaped [Text] node to preserve
 * line wrapping, multi-script ligatures, RTL bidi shaping, and TalkBack cohesion.
 */
@Composable
internal fun WordSyncedLyricLine(
    line: LyricLine,
    activeColor: Color,
    upcomingColor: Color,
    positionSampleProvider: () -> PlaybackPositionSample
) {
    val spans = remember(line.text, line.words) {
        buildWordSpans(
            lineText = line.text,
            words = line.words
        )
    }

    if (spans.isEmpty()) {
        Text(
            text = line.text,
            color = activeColor,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        return
    }

    var activeWordIndex by remember(spans) { mutableIntStateOf(-1) }

    LaunchedEffect(spans, positionSampleProvider) {
        var clock = WordClockState()
        snapshotFlow { positionSampleProvider() }.collectLatest { sample ->
            clock = advanceWordClock(clock, sample, System.nanoTime())
            val immediateIdx = resolveActiveWordIndex(spans, clock.renderedPosMs)
            if (immediateIdx != activeWordIndex) {
                activeWordIndex = immediateIdx
            }
            if (sample.isPlaying && !sample.isBuffering) {
                while (currentCoroutineContext().isActive) {
                    withFrameNanos { frameNanos ->
                        clock = advanceWordClock(clock, sample, frameNanos)
                        val nextIdx = resolveActiveWordIndex(spans, clock.renderedPosMs)
                        if (nextIdx != activeWordIndex) {
                            activeWordIndex = nextIdx
                        }
                    }
                }
            }
        }
    }

    val annotatedText = remember(line.text, spans, activeWordIndex, activeColor, upcomingColor) {
        buildAnnotatedString {
            append(line.text)
            addStyle(SpanStyle(color = upcomingColor), start = 0, end = line.text.length)
            if (activeWordIndex >= 0) {
                val endIndex = spans[activeWordIndex.coerceAtMost(spans.lastIndex)].end
                addStyle(SpanStyle(color = activeColor), start = 0, end = endIndex)
            }
        }
    }

    Text(
        text = annotatedText,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold
    )
}

package com.hypermusic.core.recognition

import kotlin.math.log10
import kotlin.math.sqrt

class PcmWindowAssembler(
    val sampleRateHz: Int = PcmAudioRecorder.SAMPLE_RATE_HZ,
    val maxDurationMs: Long = PcmAudioRecorder.DEFAULT_MAX_DURATION_MS,
    val trailingWindowSamples: Int = PcmAudioRecorder.TRAILING_WINDOW_SAMPLES,
    windowScheduleMs: List<Long> = PcmAudioRecorder.DEFAULT_WINDOW_SCHEDULE_MS,
    private val minDbfs: Double = -54.0,
    private val maxDbfs: Double = -16.0
) {
    data class ChunkResult(
        val amplitude: Float,
        val elapsedMs: Long,
        val windows: List<PcmCaptureEvent.WindowReady>,
        val isComplete: Boolean
    )

    val sortedScheduleMs: List<Long> = windowScheduleMs
        .filter { it in 1_000L..maxDurationMs }
        .distinct()
        .sorted()

    var totalSamplesRead: Long = 0L
        private set

    var emittedWindowCount: Int = 0
        private set

    private val maxTotalSamples = ((maxDurationMs / 1000.0) * sampleRateHz).toInt().coerceAtLeast(0)
    private val ringBuffer = ShortArray(minOf(maxTotalSamples, trailingWindowSamples).coerceAtLeast(0))
    private var ringWriteIndex = 0
    private var smoothedAmplitude = 0f

    fun processChunk(samples: ShortArray, length: Int = samples.size): ChunkResult {
        val read = length.coerceIn(0, samples.size)
        if (read > 0) {
            if (ringBuffer.isNotEmpty()) {
                for (i in 0 until read) {
                    ringBuffer[ringWriteIndex] = samples[i]
                    ringWriteIndex = (ringWriteIndex + 1) % ringBuffer.size
                }
            }
            totalSamplesRead += read

            val instantAmp = computeNormalizedRms(samples, read)
            val smoothingFactor = if (instantAmp > smoothedAmplitude) RISE_SMOOTHING else DECAY_SMOOTHING
            smoothedAmplitude = (smoothedAmplitude * (1f - smoothingFactor) + instantAmp * smoothingFactor)
                .coerceIn(0f, 1f)
        }

        val elapsedMs = ((totalSamplesRead * 1000L) / sampleRateHz.coerceAtLeast(1))
            .coerceAtMost(maxDurationMs.coerceAtLeast(0L))

        val windows = if (emittedWindowCount < sortedScheduleMs.size && elapsedMs >= sortedScheduleMs[emittedWindowCount]) {
            buildList {
                while (emittedWindowCount < sortedScheduleMs.size && elapsedMs >= sortedScheduleMs[emittedWindowCount]) {
                    add(
                        PcmCaptureEvent.WindowReady(
                            attempt = emittedWindowCount + 1,
                            samples = copyTrailingWindow(),
                            elapsedMs = elapsedMs,
                            maxDurationMs = maxDurationMs
                        )
                    )
                    emittedWindowCount++
                }
            }
        } else {
            emptyList()
        }

        val isComplete = totalSamplesRead >= maxTotalSamples || emittedWindowCount >= sortedScheduleMs.size
        return ChunkResult(
            amplitude = smoothedAmplitude,
            elapsedMs = elapsedMs,
            windows = windows,
            isComplete = isComplete
        )
    }

    fun computeNormalizedRms(samples: ShortArray, length: Int = samples.size): Float {
        val count = length.coerceIn(0, samples.size)
        if (count <= 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until count) {
            val sample = samples[i].toDouble()
            sumSquares += sample * sample
        }
        val rms = sqrt(sumSquares / count)
        if (rms <= 1.0) return 0f
        val dbfs = 20.0 * log10(rms / PCM_MAX_AMPLITUDE)
        val normalized = (dbfs - minDbfs) / (maxDbfs - minDbfs)
        return normalized.toFloat().coerceIn(0f, 1f)
    }

    private fun copyTrailingWindow(): ShortArray {
        val available = minOf(totalSamplesRead, ringBuffer.size.toLong()).toInt()
        val result = ShortArray(available)
        if (available == 0) return result
        if (totalSamplesRead < ringBuffer.size) {
            System.arraycopy(ringBuffer, 0, result, 0, available)
        } else {
            val firstPart = ringBuffer.size - ringWriteIndex
            System.arraycopy(ringBuffer, ringWriteIndex, result, 0, firstPart)
            System.arraycopy(ringBuffer, 0, result, firstPart, ringWriteIndex)
        }
        return result
    }

    companion object {
        private const val PCM_MAX_AMPLITUDE = 32_768.0
        private const val RISE_SMOOTHING = 0.62f
        private const val DECAY_SMOOTHING = 0.24f
    }
}

class ReadStallTracker(
    private val maxStallMs: Long = 2_500L
) {
    private var stallStartMs: Long? = null

    fun onRead(sampleCount: Int, nowMs: Long): Boolean {
        if (sampleCount > 0) {
            stallStartMs = null
            return false
        }
        val start = stallStartMs ?: nowMs.also { stallStartMs = it }
        return nowMs - start >= maxStallMs
    }
}

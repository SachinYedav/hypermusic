package com.hypermusic.core.recognition

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.sqrt

enum class CaptureQualityBand {
    GOOD,
    TOO_QUIET,
    CLIPPED,
    LOW_BAND_DOMINATED,
    LOW_CONTRAST_NOISY
}

data class AudioQualityAssessment(
    val band: CaptureQualityBand,
    val rmsDbfs: Double,
    val inBandRmsDbfs: Double,
    val clipRatio: Double,
    val inBandEnergyRatio: Double,
    val dynamicSpreadDb: Double
)

data class AudioQualityThresholds(
    val silenceRmsDbfs: Double = -56.0,
    val silenceInBandRmsDbfs: Double = -60.0,
    val clipSampleThreshold: Int = 32_760,
    val clippedRatioThreshold: Double = 0.01,
    val lowBandDominatedRatio: Double = 0.20,
    val lowBandMinRmsDbfs: Double = -42.0,
    val noisyDynamicSpreadDb: Double = 4.0,
    val noisyMinRmsDbfs: Double = -42.0,
    val nearSilenceRmsDbfs: Double = -72.0,
    val nearSilenceInBandDbfs: Double = -75.0
)

class AudioSignalQualityAnalyzer(
    private val sampleRateHz: Int = PcmAudioRecorder.SAMPLE_RATE_HZ,
    private val thresholds: AudioQualityThresholds = AudioQualityThresholds()
) {
    fun isNearSilence(assessment: AudioQualityAssessment): Boolean =
        assessment.rmsDbfs <= thresholds.nearSilenceRmsDbfs &&
            assessment.inBandRmsDbfs <= thresholds.nearSilenceInBandDbfs

    fun assess(samples: ShortArray, length: Int = samples.size): AudioQualityAssessment {
        val count = length.coerceIn(0, samples.size)
        if (count <= 0) {
            return AudioQualityAssessment(
                band = CaptureQualityBand.TOO_QUIET,
                rmsDbfs = FLOOR_DBFS,
                inBandRmsDbfs = FLOOR_DBFS,
                clipRatio = 0.0,
                inBandEnergyRatio = 0.0,
                dynamicSpreadDb = 0.0
            )
        }

        val metrics = analyzeInternal(samples, count, collectFrames = true)
        val band = when {
            metrics.rmsDbfs <= thresholds.silenceRmsDbfs ||
                metrics.inBandRmsDbfs <= thresholds.silenceInBandRmsDbfs -> CaptureQualityBand.TOO_QUIET
            metrics.clipRatio >= thresholds.clippedRatioThreshold -> CaptureQualityBand.CLIPPED
            metrics.rmsDbfs >= thresholds.lowBandMinRmsDbfs &&
                metrics.inBandEnergyRatio < thresholds.lowBandDominatedRatio -> CaptureQualityBand.LOW_BAND_DOMINATED
            metrics.inBandRmsDbfs >= thresholds.noisyMinRmsDbfs &&
                metrics.frameCount >= MIN_DYNAMIC_FRAMES &&
                metrics.dynamicSpreadDb < thresholds.noisyDynamicSpreadDb -> CaptureQualityBand.LOW_CONTRAST_NOISY
            else -> CaptureQualityBand.GOOD
        }

        return AudioQualityAssessment(
            band = band,
            rmsDbfs = metrics.rmsDbfs,
            inBandRmsDbfs = metrics.inBandRmsDbfs,
            clipRatio = metrics.clipRatio,
            inBandEnergyRatio = metrics.inBandEnergyRatio,
            dynamicSpreadDb = metrics.dynamicSpreadDb
        )
    }

    private fun analyzeInternal(
        samples: ShortArray,
        count: Int,
        collectFrames: Boolean
    ): SignalMetrics {
        val safeSampleRate = sampleRateHz.coerceAtLeast(1)
        val dt = 1.0 / safeSampleRate.toDouble()
        val hpRc = 1.0 / (2.0 * PI * HIGH_PASS_HZ)
        val hpAlpha = hpRc / (hpRc + dt)
        val lpRc = 1.0 / (2.0 * PI * LOW_PASS_HZ)
        val lpAlpha = dt / (lpRc + dt)

        val frameSamples = (safeSampleRate / 20).coerceAtLeast(1)
        val completeFrameCount = if (collectFrames) count / frameSamples else 0
        val frameDbfs = if (completeFrameCount > 0) DoubleArray(completeFrameCount) else null

        var sumSq = 0.0
        var inBandSumSq = 0.0
        var clipCount = 0

        // Seed prevX with the first sample so a constant DC offset does not trigger a step transient.
        var prevX = samples[0].toDouble()
        var hpPrev = 0.0
        var lpPrev = 0.0

        var frameSumSq = 0.0
        var frameFilled = 0
        var frameIndex = 0

        for (i in 0 until count) {
            val sampleInt = samples[i].toInt()
            val x = sampleInt.toDouble()
            sumSq += x * x
            if (abs(sampleInt) >= thresholds.clipSampleThreshold) {
                clipCount++
            }

            val hp = hpAlpha * (hpPrev + x - prevX)
            prevX = x
            hpPrev = hp
            val lp = lpPrev + lpAlpha * (hp - lpPrev)
            lpPrev = lp

            val lpSq = lp * lp
            inBandSumSq += lpSq

            if (frameDbfs != null) {
                frameSumSq += lpSq
                frameFilled++
                if (frameFilled == frameSamples) {
                    frameDbfs[frameIndex++] = meanSqToDbfs(frameSumSq / frameSamples)
                    frameSumSq = 0.0
                    frameFilled = 0
                }
            }
        }

        val countDouble = count.toDouble()
        val broadbandMeanSq = finiteOr(sumSq / countDouble, 0.0).coerceAtLeast(0.0)
        val inBandMeanSq = finiteOr(inBandSumSq / countDouble, 0.0).coerceAtLeast(0.0)
        val rmsDbfs = meanSqToDbfs(broadbandMeanSq)
        val inBandRmsDbfs = meanSqToDbfs(inBandMeanSq)
        val clipRatio = finiteOr(clipCount.toDouble() / countDouble, 0.0).coerceIn(0.0, 1.0)
        val inBandEnergyRatio = finiteOr(
            inBandMeanSq / broadbandMeanSq.coerceAtLeast(1e-12),
            0.0
        ).coerceIn(0.0, 1.0)

        val dynamicSpreadDb = if (frameDbfs != null && frameIndex > 0) {
            frameDbfs.sort()
            val noiseFloor = finiteOr(percentile(frameDbfs, NOISE_FLOOR_PERCENTILE), FLOOR_DBFS)
            val p90 = finiteOr(percentile(frameDbfs, PEAK_PERCENTILE), FLOOR_DBFS)
            finiteOr((p90 - noiseFloor).coerceAtLeast(0.0), 0.0)
        } else {
            0.0
        }

        return SignalMetrics(
            rmsDbfs = rmsDbfs,
            inBandRmsDbfs = inBandRmsDbfs,
            clipRatio = clipRatio,
            inBandEnergyRatio = inBandEnergyRatio,
            dynamicSpreadDb = dynamicSpreadDb,
            frameCount = frameIndex
        )
    }

    private fun meanSqToDbfs(meanSq: Double): Double {
        if (!meanSq.isFinite() || meanSq <= 0.0) return FLOOR_DBFS
        val rms = sqrt(meanSq)
        if (!rms.isFinite() || rms <= RMS_EPSILON) return FLOOR_DBFS
        val dbfs = 20.0 * log10(rms / PCM_MAX_AMPLITUDE)
        return finiteOr(dbfs, FLOOR_DBFS).coerceAtLeast(FLOOR_DBFS)
    }

    private fun percentile(sorted: DoubleArray, p: Double): Double {
        if (sorted.isEmpty()) return FLOOR_DBFS
        if (sorted.size == 1) return sorted[0]
        val position = p.coerceIn(0.0, 1.0) * (sorted.size - 1)
        val low = floor(position).toInt()
        val high = ceil(position).toInt()
        if (low == high) return sorted[low]
        return sorted[low] + (sorted[high] - sorted[low]) * (position - low)
    }

    private fun finiteOr(value: Double, fallback: Double): Double =
        if (value.isFinite()) value else fallback

    private class SignalMetrics(
        val rmsDbfs: Double,
        val inBandRmsDbfs: Double,
        val clipRatio: Double,
        val inBandEnergyRatio: Double,
        val dynamicSpreadDb: Double,
        val frameCount: Int
    )

    companion object {
        private const val PCM_MAX_AMPLITUDE = 32_768.0
        private const val FLOOR_DBFS = -120.0
        private const val RMS_EPSILON = 1e-6
        private const val HIGH_PASS_HZ = 250.0
        private const val LOW_PASS_HZ = 5_500.0
        private const val NOISE_FLOOR_PERCENTILE = 0.20
        private const val PEAK_PERCENTILE = 0.90
        private const val MIN_DYNAMIC_FRAMES = 4
    }
}

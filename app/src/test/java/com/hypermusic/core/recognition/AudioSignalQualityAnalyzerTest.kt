package com.hypermusic.core.recognition

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

class AudioSignalQualityAnalyzerTest {

    private val analyzer = AudioSignalQualityAnalyzer(sampleRateHz = SAMPLE_RATE_HZ)

    @Test
    fun `digital silence and empty array are classified as TOO_QUIET with finite fields`() {
        listOf(ShortArray(0), ShortArray(SAMPLE_RATE_HZ)).forEach { samples ->
            val assessment = analyzer.assess(samples)

            assertEquals(CaptureQualityBand.TOO_QUIET, assessment.band)
            assertTrue(analyzer.isNearSilence(assessment))
            assertFinite(assessment)
        }
    }

    @Test
    fun `quiet minus 48 dBFS in-band tone is not skipped`() {
        // Peak 185 on a sine yields RMS ~130.8 -> -47.98 dBFS at full scale 32768.
        val samples = sineWave(freqHz = 1_000.0, peakAmplitude = 185.0, sampleCount = SAMPLE_RATE_HZ)

        val assessment = analyzer.assess(samples)

        assertTrue("Expected rmsDbfs > -56.0, got ${assessment.rmsDbfs}", assessment.rmsDbfs > -56.0)
        assertTrue("Expected inBandRmsDbfs > -60.0, got ${assessment.inBandRmsDbfs}", assessment.inBandRmsDbfs > -60.0)
        assertFalse(analyzer.isNearSilence(assessment))
        assertEquals(CaptureQualityBand.GOOD, assessment.band)
        assertFinite(assessment)
    }

    @Test
    fun `dynamic amplitude-modulated multi-tone is classified as GOOD`() {
        val samples = musicLikeSignal(sampleCount = SAMPLE_RATE_HZ * 3 + SAMPLE_RATE_HZ / 2)

        val assessment = analyzer.assess(samples)

        assertEquals(CaptureQualityBand.GOOD, assessment.band)
        assertFalse(analyzer.isNearSilence(assessment))
        assertTrue("Expected high dynamic spread, got ${assessment.dynamicSpreadDb}", assessment.dynamicSpreadDb >= 4.0)
        assertTrue("Expected high in-band ratio, got ${assessment.inBandEnergyRatio}", assessment.inBandEnergyRatio >= 0.20)
        assertFinite(assessment)
    }

    @Test
    fun `heavily clipped wave is classified as CLIPPED with CLIPPING hint`() {
        val samples = clippedWave(sampleCount = SAMPLE_RATE_HZ)

        val assessment = analyzer.assess(samples)

        assertEquals(CaptureQualityBand.CLIPPED, assessment.band)
        assertTrue("Expected clipRatio >= 0.01, got ${assessment.clipRatio}", assessment.clipRatio >= 0.01)
        assertFalse(analyzer.isNearSilence(assessment))
        assertFinite(assessment)
    }

    @Test
    fun `low-frequency rumble is classified as LOW_BAND_DOMINATED with NOISY hint`() {
        val samples = sineWave(freqHz = 80.0, peakAmplitude = 16_000.0, sampleCount = SAMPLE_RATE_HZ * 2)

        val assessment = analyzer.assess(samples)

        assertEquals(CaptureQualityBand.LOW_BAND_DOMINATED, assessment.band)
        assertTrue(
            "Expected inBandEnergyRatio < 0.20, got ${assessment.inBandEnergyRatio}",
            assessment.inBandEnergyRatio < 0.20
        )
        assertFinite(assessment)
    }

    @Test
    fun `steady broadband white noise is classified as LOW_CONTRAST_NOISY with NOISY hint`() {
        val rng = Random(42L)
        val samples = ShortArray(SAMPLE_RATE_HZ * 3 + SAMPLE_RATE_HZ / 2) {
            (rng.nextInt(16_001) - 8_000).toShort()
        }

        val assessment = analyzer.assess(samples)

        assertEquals(CaptureQualityBand.LOW_CONTRAST_NOISY, assessment.band)
        assertTrue("Expected low dynamic spread, got ${assessment.dynamicSpreadDb}", assessment.dynamicSpreadDb < 4.0)
        assertFinite(assessment)
    }

    @Test
    fun `assess does not mutate input ShortArray`() {
        val samples = musicLikeSignal(sampleCount = SAMPLE_RATE_HZ)
        val snapshot = samples.copyOf()

        analyzer.assess(samples)

        assertArrayEquals(snapshot, samples)
    }

    @Test
    fun `short windows retain quiet clipping and low band assessments`() {
        val chunkSize = 800
        val silence = ShortArray(chunkSize)
        val clipped = clippedWave(sampleCount = chunkSize)
        val rumble = sineWave(freqHz = 80.0, peakAmplitude = 16_000.0, sampleCount = chunkSize)
        val clearMusicChunk = ShortArray(chunkSize) { i ->
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val mixed = 0.45 * sin(2.0 * PI * 440.0 * t) +
                0.35 * sin(2.0 * PI * 880.0 * t) +
                0.20 * sin(2.0 * PI * 1_320.0 * t)
            (mixed * 16_000.0).toInt().toShort()
        }

        assertEquals(CaptureQualityBand.TOO_QUIET, analyzer.assess(ShortArray(0)).band)
        assertEquals(CaptureQualityBand.TOO_QUIET, analyzer.assess(silence).band)
        assertEquals(CaptureQualityBand.CLIPPED, analyzer.assess(clipped).band)
        assertEquals(CaptureQualityBand.LOW_BAND_DOMINATED, analyzer.assess(rumble).band)
        assertEquals(CaptureQualityBand.GOOD, analyzer.assess(clearMusicChunk).band)
    }

    private fun assertFinite(assessment: AudioQualityAssessment) {
        assertTrue(assessment.rmsDbfs.isFinite())
        assertTrue(assessment.inBandRmsDbfs.isFinite())
        assertTrue(assessment.clipRatio.isFinite())
        assertTrue(assessment.inBandEnergyRatio.isFinite())
        assertTrue(assessment.dynamicSpreadDb.isFinite())
    }

    private fun sineWave(freqHz: Double, peakAmplitude: Double, sampleCount: Int): ShortArray =
        ShortArray(sampleCount) { i ->
            val t = i.toDouble() / SAMPLE_RATE_HZ
            (peakAmplitude * sin(2.0 * PI * freqHz * t))
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

    private fun clippedWave(sampleCount: Int): ShortArray =
        ShortArray(sampleCount) { i ->
            val t = i.toDouble() / SAMPLE_RATE_HZ
            (65_000.0 * sin(2.0 * PI * 440.0 * t))
                .toInt()
                .coerceIn(-Short.MAX_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

    private fun musicLikeSignal(sampleCount: Int): ShortArray =
        ShortArray(sampleCount) { i ->
            val t = i.toDouble() / SAMPLE_RATE_HZ
            val envelope = 0.15 + 0.85 * 0.5 * (1.0 + sin(2.0 * PI * 0.8 * t))
            val harmonic = 0.45 * sin(2.0 * PI * 440.0 * t) +
                0.35 * sin(2.0 * PI * 880.0 * t) +
                0.20 * sin(2.0 * PI * 1_320.0 * t)
            (harmonic * envelope * 18_000.0)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
    }
}

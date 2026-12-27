package com.hypermusic.core.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.math.PI
import kotlin.math.sin

class AcousticSignatureEncoderTest {

    @Test
    fun `encode generates valid non-empty shazam signature payload`() {
        val sampleRate = EncodedAcousticSignature.SAMPLE_RATE_HZ
        val samples = dualTonePcm(sampleRate * 4, sampleRate)

        val encoder = SongprintSignatureEncoder()
        val encoded = encoder.encode(samples)

        assertEquals(samples.size, encoded.sampleCount)
        assertTrue(encoded.hasPeaks)
        assertTrue(encoded.encodedSampleCount in 1..samples.size)
        assertEquals(((encoded.encodedSampleCount.toDouble() / sampleRate) * 1000.0).toInt(), encoded.sampleMs)
        assertTrue(encoded.base64Signature.isNotBlank())
        assertTrue(encoded.dataUri.startsWith("data:audio/vnd.shazam.sig;base64,"))

        val decodedBytes = Base64.getDecoder().decode(encoded.base64Signature)
        assertTrue("Expected binary signature payload past 56-byte header", decodedBytes.size > 56)
    }

    @Test
    fun `encode produces valid peaked signature for 3_5 second window`() {
        val sampleRate = EncodedAcousticSignature.SAMPLE_RATE_HZ
        val samples = dualTonePcm((sampleRate * 3.5).toInt(), sampleRate)

        val encoded = SongprintSignatureEncoder().encode(samples)
        val decodedBytes = Base64.getDecoder().decode(encoded.base64Signature)

        assertEquals(56_000, encoded.sampleCount)
        assertTrue(encoded.hasPeaks)
        assertTrue("Expected peaked signature bytes > 56, got ${decodedBytes.size}", decodedBytes.size > 56)
    }

    @Test
    fun `encode returns header-only signature with hasPeaks false for pure silence`() {
        val samples = ShortArray(56_000)

        val encoded = SongprintSignatureEncoder().encode(samples)
        val decodedBytes = Base64.getDecoder().decode(encoded.base64Signature)

        assertEquals(56, decodedBytes.size)
        assertFalse(encoded.hasPeaks)
    }

    @Test
    fun `encoded sample count and sampleMs match little-endian header offset 40 minus 3840`() {
        val sampleRate = EncodedAcousticSignature.SAMPLE_RATE_HZ
        val samples = peakDensePcm(sampleRate * 4, sampleRate)

        val encoded = SongprintSignatureEncoder().encode(samples)
        val decodedBytes = Base64.getDecoder().decode(encoded.base64Signature)
        val rawHeaderCount = ByteBuffer.wrap(decodedBytes, 40, 4)
            .order(ByteOrder.LITTLE_ENDIAN)
            .int
            .toLong() and 0xFFFF_FFFFL
        val expectedSampleCount = rawHeaderCount - 3_840L
        val expectedSampleMs = ((expectedSampleCount.toDouble() / sampleRate) * 1000.0).toInt()

        assertTrue(encoded.hasPeaks)
        assertTrue("Expected header sample count in range, got $expectedSampleCount",
            expectedSampleCount in 1L..samples.size.toLong())
        assertEquals(expectedSampleCount.toInt(), encoded.encodedSampleCount)
        assertEquals(expectedSampleMs, encoded.sampleMs)
    }

    @Test
    fun `repeated encodes on reused SongprintSignatureEncoder produce identical output`() {
        val sampleRate = EncodedAcousticSignature.SAMPLE_RATE_HZ
        val samples = peakDensePcm(sampleRate * 4, sampleRate)
        val encoder = SongprintSignatureEncoder()

        val first = encoder.encode(samples)
        val second = encoder.encode(samples)
        encoder.release()
        val afterRelease = encoder.encode(samples)

        assertEquals(first.base64Signature, second.base64Signature)
        assertEquals(first.encodedSampleCount, second.encodedSampleCount)
        assertEquals(first.hasPeaks, second.hasPeaks)
        assertEquals(first.base64Signature, afterRelease.base64Signature)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `encode rejects empty audio buffer`() {
        SongprintSignatureEncoder().encode(ShortArray(0))
    }

    private fun dualTonePcm(sampleCount: Int, sampleRate: Int): ShortArray =
        ShortArray(sampleCount) { i ->
            val t = i.toDouble() / sampleRate
            val tone = 0.5 * sin(2.0 * PI * 440.0 * t) + 0.4 * sin(2.0 * PI * 880.0 * t)
            (tone * 16_000.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

    private fun peakDensePcm(sampleCount: Int, sampleRate: Int): ShortArray =
        ShortArray(sampleCount) { i ->
            val t = i.toDouble() / sampleRate
            val envelope = 0.35 + 0.65 * (0.5 * (1.0 + sin(2.0 * PI * 1.5 * t)))
            val tone = 0.25 * sin(2.0 * PI * 300.0 * t) +
                0.22 * sin(2.0 * PI * 440.0 * t) +
                0.18 * sin(2.0 * PI * 880.0 * t) +
                0.15 * sin(2.0 * PI * 1_320.0 * t) +
                0.12 * sin(2.0 * PI * 1_760.0 * t) +
                0.08 * sin(2.0 * PI * 2_640.0 * t)
            (tone * envelope * 20_000.0)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
}

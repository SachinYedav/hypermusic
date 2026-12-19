package com.hypermusic.core.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import kotlin.math.PI
import kotlin.math.sin

class AcousticSignatureEncoderTest {

    @Test
    fun `encode generates valid non-empty shazam signature payload`() {
        val sampleRate = EncodedAcousticSignature.SAMPLE_RATE_HZ
        val durationSeconds = 4
        val samples = ShortArray(sampleRate * durationSeconds) { i ->
            val t = i.toDouble() / sampleRate
            val tone = 0.5 * sin(2.0 * PI * 440.0 * t) + 0.4 * sin(2.0 * PI * 880.0 * t)
            (tone * 16_000.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        val encoder = SongprintSignatureEncoder()
        val encoded = encoder.encode(samples)

        assertEquals(samples.size, encoded.sampleCount)
        assertEquals(4_000, encoded.sampleMs)
        assertTrue(encoded.base64Signature.isNotBlank())
        assertTrue(encoded.dataUri.startsWith("data:audio/vnd.shazam.sig;base64,"))

        val decodedBytes = Base64.getDecoder().decode(encoded.base64Signature)
        assertTrue("Expected binary signature header bytes", decodedBytes.size > 48)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `encode rejects empty audio buffer`() {
        SongprintSignatureEncoder().encode(ShortArray(0))
    }
}

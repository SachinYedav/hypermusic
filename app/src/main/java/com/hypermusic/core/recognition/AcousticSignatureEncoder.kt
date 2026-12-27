package com.hypermusic.core.recognition

import io.github.hitenpatel.songprint.SignatureGenerator
import java.util.Base64

data class EncodedAcousticSignature(
    val base64Signature: String,
    val sampleCount: Int,
    val sampleRateHz: Int = SAMPLE_RATE_HZ,
    val hasPeaks: Boolean = true,
    val encodedSampleCount: Int = sampleCount
) {
    val sampleMs: Int
        get() = ((encodedSampleCount.toDouble() / sampleRateHz) * 1000.0).toInt()

    val dataUri: String
        get() = "data:audio/vnd.shazam.sig;base64,$base64Signature"

    companion object {
        const val SAMPLE_RATE_HZ = SignatureGenerator.SAMPLE_RATE
    }
}

/** Converts raw 16 kHz mono 16-bit PCM samples into a Shazam acoustic signature. */
interface AcousticSignatureEncoder {
    fun encode(pcm16kMono: ShortArray): EncodedAcousticSignature
    fun release() = Unit
}

class SongprintSignatureEncoder : AcousticSignatureEncoder {
    // SignatureGenerator mutates internal FFT ring buffers per call and is not thread-safe.
    private val generatorLock = Any()
    private var generator: SignatureGenerator? = null

    override fun encode(pcm16kMono: ShortArray): EncodedAcousticSignature {
        require(pcm16kMono.isNotEmpty()) { "Cannot encode empty PCM audio buffer" }
        val signatureBytes = synchronized(generatorLock) {
            val activeGenerator = generator ?: SignatureGenerator().also { generator = it }
            activeGenerator.generateSignature(pcm16kMono)
        }
        val hasPeaks = signatureBytes.size > SIGNATURE_HEADER_BYTES
        val encodedSampleCount = parseEncodedSampleCount(signatureBytes, pcm16kMono.size)
        val encoded = Base64.getEncoder().encodeToString(signatureBytes)
        return EncodedAcousticSignature(
            base64Signature = encoded,
            sampleCount = pcm16kMono.size,
            sampleRateHz = SignatureGenerator.SAMPLE_RATE,
            hasPeaks = hasPeaks,
            encodedSampleCount = encodedSampleCount
        )
    }

    override fun release() {
        synchronized(generatorLock) {
            generator = null
        }
    }

    private fun parseEncodedSampleCount(signatureBytes: ByteArray, inputSampleCount: Int): Int {
        if (signatureBytes.size < HEADER_SAMPLE_COUNT_OFFSET + Int.SIZE_BYTES) {
            return inputSampleCount
        }
        val rawUnsigned = (signatureBytes[HEADER_SAMPLE_COUNT_OFFSET].toLong() and 0xFFL) or
            ((signatureBytes[HEADER_SAMPLE_COUNT_OFFSET + 1].toLong() and 0xFFL) shl 8) or
            ((signatureBytes[HEADER_SAMPLE_COUNT_OFFSET + 2].toLong() and 0xFFL) shl 16) or
            ((signatureBytes[HEADER_SAMPLE_COUNT_OFFSET + 3].toLong() and 0xFFL) shl 24)
        val decoded = rawUnsigned - HEADER_SAMPLE_BIAS
        return if (decoded in 1L..inputSampleCount.toLong()) decoded.toInt() else inputSampleCount
    }

    companion object {
        // Verified against songprint-0.1.0.jar: 56-byte header, LE sample count + 3840 bias at offset 40.
        private const val SIGNATURE_HEADER_BYTES = 56
        private const val HEADER_SAMPLE_COUNT_OFFSET = 40
        private const val HEADER_SAMPLE_BIAS = 3_840
    }
}

package com.hypermusic.core.recognition

import io.github.hitenpatel.songprint.SignatureGenerator
import java.util.Base64

data class EncodedAcousticSignature(
    val base64Signature: String,
    val sampleCount: Int,
    val sampleRateHz: Int = SAMPLE_RATE_HZ
) {
    val sampleMs: Int
        get() = ((sampleCount.toDouble() / sampleRateHz) * 1000.0).toInt()

    val dataUri: String
        get() = "data:audio/vnd.shazam.sig;base64,$base64Signature"

    companion object {
        const val SAMPLE_RATE_HZ = SignatureGenerator.SAMPLE_RATE
    }
}

/** Converts raw 16 kHz mono 16-bit PCM samples into a Shazam acoustic signature. */
interface AcousticSignatureEncoder {
    fun encode(pcm16kMono: ShortArray): EncodedAcousticSignature
}

/** Pure-Kotlin [AcousticSignatureEncoder] backed by Songprint's constellation generator. */
class SongprintSignatureEncoder : AcousticSignatureEncoder {
    override fun encode(pcm16kMono: ShortArray): EncodedAcousticSignature {
        require(pcm16kMono.isNotEmpty()) { "Cannot encode empty PCM audio buffer" }
        // SignatureGenerator mutates internal FFT ring buffers per call and is not thread-safe.
        val signatureBytes = SignatureGenerator().generateSignature(pcm16kMono)
        val encoded = Base64.getEncoder().encodeToString(signatureBytes)
        return EncodedAcousticSignature(
            base64Signature = encoded,
            sampleCount = pcm16kMono.size,
            sampleRateHz = SignatureGenerator.SAMPLE_RATE
        )
    }
}

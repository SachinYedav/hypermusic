package com.hypermusic.core.ringtone

import android.media.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/** Combines RMS and peak level across all channels for each waveform sample. */
internal object PcmWaveform {
    fun level(buffer: ByteBuffer, offset: Int, size: Int, encoding: Int): Float {
        val data = buffer.duplicate().order(ByteOrder.nativeOrder())
        data.position(offset)
        data.limit(minOf(offset + size, data.capacity()))
        val bytes = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw java.io.IOException("Waveform is unavailable for this audio format.")
        }
        var squares = 0.0
        var count = 0
        var peak = 0f
        while (data.remaining() >= bytes) {
            val sample = when (encoding) {
                AudioFormat.ENCODING_PCM_8BIT -> ((data.get().toInt() and 255) - 128) / 128f
                AudioFormat.ENCODING_PCM_16BIT -> data.short / 32768f
                AudioFormat.ENCODING_PCM_FLOAT -> data.float.takeIf { it.isFinite() } ?: 0f
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                    val value = (data.get().toInt() and 255) or ((data.get().toInt() and 255) shl 8) or (data.get().toInt() shl 16)
                    value / 8_388_608f
                }
                else -> data.int.toLong() / 2_147_483_648f
            }.coerceIn(-1f, 1f)
            peak = maxOf(peak, abs(sample))
            squares += sample.toDouble() * sample
            count++
        }
        return if (count == 0) 0f else (sqrt(squares / count) * 0.85 + peak * 0.15).toFloat()
    }
}

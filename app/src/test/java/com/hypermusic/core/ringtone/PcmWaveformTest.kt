package com.hypermusic.core.ringtone

import android.media.AudioFormat
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmWaveformTest {
    @Test fun rightOnlyStereoAndSilenceAreMeasuredHonestly() {
        val data = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder())
            .putShort(0).putShort(16384).putShort(0).putShort(16384).apply { flip() }
        assertTrue(PcmWaveform.level(data, 0, 8, AudioFormat.ENCODING_PCM_16BIT) > 0.3f)
        assertEquals(0f, PcmWaveform.level(ByteBuffer.allocate(8), 0, 8, AudioFormat.ENCODING_PCM_16BIT), 0f)
    }

    @Test fun clippedTransientDoesNotFlattenQuietMusicIntoFullHeightBars() {
        val data = ByteBuffer.allocate(200).order(ByteOrder.nativeOrder())
        repeat(100) { data.putShort(if (it == 0) 32767 else 1000) }
        data.flip()
        assertTrue(PcmWaveform.level(data, 0, 200, AudioFormat.ENCODING_PCM_16BIT) < 0.3f)
    }
}

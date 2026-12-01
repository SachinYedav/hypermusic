package com.hypermusic.core.ringtone

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.math.pow

data class AudioMetadata(
    val durationMs: Long,
    internal val trackIndex: Int,
    internal val format: MediaFormat
)

/** Decodes a bounded visible window without retaining full-track PCM. */
class AudioWaveformExtractor(private val context: Context) {

    suspend fun probe(uri: Uri): AudioMetadata = withContext(Dispatchers.IO) {
        val probe = probeAudioMetadata(uri)
        if (probe.durationMs < MIN_DURATION_MS) {
            throw IOException("A finite audio file of at least one second is required.")
        }
        probe
    }

    suspend fun extractWindow(
        uri: Uri,
        metadata: AudioMetadata,
        windowStartMs: Long,
        windowEndMs: Long,
        bucketCount: Int = 160
    ): List<Float> = withContext(Dispatchers.Default) { withTimeout(20_000L) {
        require(windowEndMs > windowStartMs && windowEndMs - windowStartMs <= RingtonePolicy.MAX_WAVEFORM_MS)
        val safeBuckets = bucketCount.coerceIn(32, 480)
        val clampedStartUs = windowStartMs.coerceIn(0L, metadata.durationMs) * 1000L
        val clampedEndUs = windowEndMs.coerceIn(windowStartMs + 1L, metadata.durationMs) * 1000L
        val peaks = decodePeakBuckets(
            uri = uri,
            trackIndex = metadata.trackIndex,
            mime = metadata.format.getString(MediaFormat.KEY_MIME) ?: throw IOException("No audio format found."),
            format = metadata.format,
            windowStartUs = clampedStartUs,
            windowEndUs = clampedEndUs,
            bucketCount = safeBuckets
        )
        normalizePeaks(peaks)
    } }

    private fun probeAudioMetadata(uri: Uri): AudioMetadata {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    val formatDurationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        format.getLong(MediaFormat.KEY_DURATION) / 1000L
                    } else 0L
                    val durationMs = if (formatDurationMs > 0L) formatDurationMs else readRetrieverDurationMs(uri)
                    return AudioMetadata(durationMs, i, format)
                }
            }
            throw IOException("No audio track found in the selected file.")
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun readRetrieverDurationMs(uri: Uri): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { mmr.release() }
        }
    }

    private suspend fun decodePeakBuckets(
        uri: Uri,
        trackIndex: Int,
        mime: String,
        format: MediaFormat,
        windowStartUs: Long,
        windowEndUs: Long,
        bucketCount: Int
    ): FloatArray {
        val spanUs = (windowEndUs - windowStartUs).coerceAtLeast(1_000L)
        val peaks = FloatArray(bucketCount)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, uri, null)
            extractor.selectTrack(trackIndex)
            if (windowStartUs > 0L) {
                extractor.seekTo(windowStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            while (!outputDone) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inputBuf = codec.getInputBuffer(inIdx)
                        val sampleSize = if (inputBuf != null) extractor.readSampleData(inputBuf, 0) else -1
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleTimeUs > windowEndUs + 200_000L) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            val ptsUs = bufferInfo.presentationTimeUs
                            if (ptsUs in windowStartUs..windowEndUs) {
                                val bucketIdx = (((ptsUs - windowStartUs).toDouble() / spanUs.toDouble()) * bucketCount)
                                    .toInt()
                                    .coerceIn(0, bucketCount - 1)
                                val peak = PcmWaveform.level(outBuf, bufferInfo.offset, bufferInfo.size, pcmEncoding)
                                if (peak > peaks[bucketIdx]) {
                                    peaks[bucketIdx] = peak
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            return peaks
        } catch (e: CancellationException) {
            throw e
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun normalizePeaks(raw: FloatArray): List<Float> {
        val maxPeak = raw.maxOrNull()?.takeIf { it > 0.001f } ?: return List(raw.size) { 0f }
        return raw.map { peak ->
            val ratio = (peak / maxPeak).coerceIn(0f, 1f)
            // Lift quiet sections so they remain visible in the waveform.
            ratio.pow(0.72f).coerceIn(0f, 1f)
        }
    }

    companion object {
        const val MIN_DURATION_MS = 1_000L
        private const val TIMEOUT_US = 10_000L
    }
}

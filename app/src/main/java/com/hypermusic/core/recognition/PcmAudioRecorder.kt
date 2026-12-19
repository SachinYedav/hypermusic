package com.hypermusic.core.recognition

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.math.log10
import kotlin.math.sqrt

class MicrophonePermissionDeniedException : Exception("Microphone permission not granted")

class MicrophoneUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

sealed interface PcmCaptureEvent {
    data class Amplitude(
        val level: Float,
        val elapsedMs: Long,
        val maxDurationMs: Long
    ) : PcmCaptureEvent

    data class WindowReady(
        val attempt: Int,
        val samples: ShortArray,
        val elapsedMs: Long,
        val maxDurationMs: Long
    ) : PcmCaptureEvent
}

/** Streams 16 kHz mono 16-bit PCM amplitude and progressive trailing fingerprint windows. */
interface PcmAudioCapture {
    fun capture(
        maxDurationMs: Long = PcmAudioRecorder.DEFAULT_MAX_DURATION_MS,
        windowScheduleMs: List<Long> = PcmAudioRecorder.DEFAULT_WINDOW_SCHEDULE_MS
    ): Flow<PcmCaptureEvent>
}

class PcmAudioRecorder(
    private val context: Context
) : PcmAudioCapture {

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val DEFAULT_MAX_DURATION_MS = 12_000L
        const val TRAILING_WINDOW_SAMPLES = SAMPLE_RATE_HZ * 4
        val DEFAULT_WINDOW_SCHEDULE_MS = listOf(3_500L, 6_500L, 9_500L, 12_000L)
        private const val CHUNK_SAMPLES = 800
        private const val MIN_DBFS = -54.0
        private const val MAX_DBFS = -16.0
        private const val PCM_MAX_AMPLITUDE = 32_768.0
    }

    @SuppressLint("MissingPermission")
    override fun capture(
        maxDurationMs: Long,
        windowScheduleMs: List<Long>
    ): Flow<PcmCaptureEvent> = flow {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) throw MicrophonePermissionDeniedException()

        val sortedSchedule = windowScheduleMs.filter { it in 1_000L..maxDurationMs }.distinct().sorted()
        val minBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferBytes <= 0) {
            throw MicrophoneUnavailableException("Unsupported audio capture configuration ($minBufferBytes)")
        }

        val bufferBytes = maxOf(minBufferBytes, CHUNK_SAMPLES * 2 * 4)
        val audioRecord = createAudioRecord(bufferBytes)
            ?: throw MicrophoneUnavailableException("Microphone is busy or unavailable")

        val maxTotalSamples = ((maxDurationMs / 1000.0) * SAMPLE_RATE_HZ).toInt()
        val ringBuffer = ShortArray(minOf(maxTotalSamples, TRAILING_WINDOW_SAMPLES))
        val chunkBuffer = ShortArray(CHUNK_SAMPLES)
        var totalSamplesRead = 0L
        var ringWriteIndex = 0
        var nextWindowIdx = 0
        var smoothedAmplitude = 0f

        try {
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw MicrophoneUnavailableException("Failed to start microphone recording")
            }

            while (currentCoroutineContext().isActive) {
                val read = audioRecord.read(chunkBuffer, 0, chunkBuffer.size)
                if (read < 0) {
                    throw MicrophoneUnavailableException("AudioRecord read failed with code $read")
                }
                if (read == 0) continue

                for (i in 0 until read) {
                    ringBuffer[ringWriteIndex] = chunkBuffer[i]
                    ringWriteIndex = (ringWriteIndex + 1) % ringBuffer.size
                }
                totalSamplesRead += read

                val instantAmp = computeNormalizedRms(chunkBuffer, read)
                val smoothingFactor = if (instantAmp > smoothedAmplitude) 0.62f else 0.24f
                smoothedAmplitude = (smoothedAmplitude * (1f - smoothingFactor) + instantAmp * smoothingFactor)
                    .coerceIn(0f, 1f)
                val elapsedMs = ((totalSamplesRead * 1000L) / SAMPLE_RATE_HZ).coerceAtMost(maxDurationMs)

                emit(
                    PcmCaptureEvent.Amplitude(
                        level = smoothedAmplitude,
                        elapsedMs = elapsedMs,
                        maxDurationMs = maxDurationMs
                    )
                )

                while (nextWindowIdx < sortedSchedule.size && elapsedMs >= sortedSchedule[nextWindowIdx]) {
                    val windowSamples = copyTrailingWindow(ringBuffer, ringWriteIndex, totalSamplesRead)
                    emit(
                        PcmCaptureEvent.WindowReady(
                            attempt = nextWindowIdx + 1,
                            samples = windowSamples,
                            elapsedMs = elapsedMs,
                            maxDurationMs = maxDurationMs
                        )
                    )
                    nextWindowIdx++
                }

                if (totalSamplesRead >= maxTotalSamples || nextWindowIdx >= sortedSchedule.size) {
                    break
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            runCatching {
                if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop()
                }
            }
            audioRecord.release()
        }
    }.flowOn(Dispatchers.IO)

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferBytes: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            }.getOrNull() ?: continue

            if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            candidate.release()
        }
        return null
    }

    private fun copyTrailingWindow(
        ringBuffer: ShortArray,
        ringWriteIndex: Int,
        totalSamplesRead: Long
    ): ShortArray {
        val available = minOf(totalSamplesRead, ringBuffer.size.toLong()).toInt()
        val result = ShortArray(available)
        if (totalSamplesRead < ringBuffer.size) {
            System.arraycopy(ringBuffer, 0, result, 0, available)
        } else {
            val firstPart = ringBuffer.size - ringWriteIndex
            System.arraycopy(ringBuffer, ringWriteIndex, result, 0, firstPart)
            System.arraycopy(ringBuffer, 0, result, firstPart, ringWriteIndex)
        }
        return result
    }

    private fun computeNormalizedRms(samples: ShortArray, length: Int): Float {
        if (length <= 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until length) {
            val sample = samples[i].toDouble()
            sumSquares += sample * sample
        }
        val rms = sqrt(sumSquares / length)
        if (rms <= 1.0) return 0f
        val dbfs = 20.0 * log10(rms / PCM_MAX_AMPLITUDE)
        val normalized = (dbfs - MIN_DBFS) / (MAX_DBFS - MIN_DBFS)
        return normalized.toFloat().coerceIn(0f, 1f)
    }
}

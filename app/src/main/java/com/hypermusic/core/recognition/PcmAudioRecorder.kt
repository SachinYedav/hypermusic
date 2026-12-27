package com.hypermusic.core.recognition

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.hypermusic.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.util.Locale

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
        val maxDurationMs: Long,
        val quality: AudioQualityAssessment? = null
    ) : PcmCaptureEvent
}

/** Streams 16 kHz mono 16-bit PCM amplitude and progressive trailing fingerprint windows. */
interface PcmAudioCapture {
    fun capture(
        maxDurationMs: Long = PcmAudioRecorder.DEFAULT_MAX_DURATION_MS,
        windowScheduleMs: List<Long> = PcmAudioRecorder.DEFAULT_WINDOW_SCHEDULE_MS
    ): Flow<PcmCaptureEvent>
}

internal fun selectPreferredAudioSources(supportsUnprocessed: Boolean): List<Int> =
    if (supportsUnprocessed) {
        listOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.MIC)
    } else {
        listOf(MediaRecorder.AudioSource.MIC)
    }

class PcmAudioRecorder(
    private val context: Context
) : PcmAudioCapture {

    companion object {
        private const val TAG = "PcmAudioRecorder"
        const val SAMPLE_RATE_HZ = 16_000
        const val DEFAULT_MAX_DURATION_MS = 12_000L
        const val TRAILING_WINDOW_SAMPLES = SAMPLE_RATE_HZ * 4
        val DEFAULT_WINDOW_SCHEDULE_MS = listOf(3_500L, 6_500L, 9_500L, 12_000L)
        private const val CHUNK_SAMPLES = 800
        private const val EMPTY_READ_DELAY_MS = 10L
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

        val minBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferBytes <= 0) {
            throw MicrophoneUnavailableException("Unsupported audio capture configuration ($minBufferBytes)")
        }

        val unprocessedSupported = isUnprocessedAudioSupported()
        val bufferBytes = maxOf(minBufferBytes * 2, CHUNK_SAMPLES * 2 * 4)
        val selection = createAudioRecord(bufferBytes, unprocessedSupported)
            ?: throw MicrophoneUnavailableException("Microphone is busy or unavailable")
        val audioRecord = selection.record

        val assembler = PcmWindowAssembler(
            sampleRateHz = SAMPLE_RATE_HZ,
            maxDurationMs = maxDurationMs,
            trailingWindowSamples = TRAILING_WINDOW_SAMPLES,
            windowScheduleMs = windowScheduleMs
        )
        val qualityAnalyzer = AudioSignalQualityAnalyzer(sampleRateHz = SAMPLE_RATE_HZ)
        val stallTracker = ReadStallTracker()
        val chunkBuffer = ShortArray(CHUNK_SAMPLES)

        try {
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw MicrophoneUnavailableException("Failed to start microphone recording")
            }

            // Query availability only: calling AudioEffect.create(sessionId) can alter OEM DSP graphs.
            if (BuildConfig.DEBUG) {
                recognitionDebug(
                    TAG,
                    "capture start: unprocessedSupported=$unprocessedSupported " +
                        "selectedSource=${selection.audioSource} sessionId=${audioRecord.audioSessionId} " +
                        "nsAvailable=${NoiseSuppressor.isAvailable()} " +
                        "agcAvailable=${AutomaticGainControl.isAvailable()} " +
                        "aecAvailable=${AcousticEchoCanceler.isAvailable()}"
                )
            }

            while (currentCoroutineContext().isActive) {
                val read = audioRecord.read(chunkBuffer, 0, chunkBuffer.size)
                if (read < 0) {
                    throw MicrophoneUnavailableException("AudioRecord read failed with code $read")
                }
                if (read == 0) {
                    if (stallTracker.onRead(0, SystemClock.elapsedRealtime())) {
                        throw MicrophoneUnavailableException("Microphone stopped delivering audio")
                    }
                    delay(EMPTY_READ_DELAY_MS)
                    continue
                }
                stallTracker.onRead(read, SystemClock.elapsedRealtime())

                val chunkResult = assembler.processChunk(chunkBuffer, read)
                emit(
                    PcmCaptureEvent.Amplitude(
                        level = chunkResult.amplitude,
                        elapsedMs = chunkResult.elapsedMs,
                        maxDurationMs = maxDurationMs
                    )
                )

                for (window in chunkResult.windows) {
                    val quality = qualityAnalyzer.assess(window.samples)
                    if (BuildConfig.DEBUG) {
                        recognitionDebug(
                            TAG,
                            "window attempt=${window.attempt} elapsedMs=${window.elapsedMs} " +
                                "band=${quality.band} " +
                                "rmsDbfs=${"%.1f".format(Locale.US, quality.rmsDbfs)} " +
                                "inBandDbfs=${"%.1f".format(Locale.US, quality.inBandRmsDbfs)} " +
                                "clipRatio=${"%.4f".format(Locale.US, quality.clipRatio)} " +
                                "inBandRatio=${"%.3f".format(Locale.US, quality.inBandEnergyRatio)}"
                        )
                    }
                    emit(window.copy(quality = quality))
                }

                if (chunkResult.isComplete) {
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

    private fun isUnprocessedAudioSupported(): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return audioManager
            ?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
            ?.equals("true", ignoreCase = true) == true
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferBytes: Int, supportsUnprocessed: Boolean): AudioRecordSelection? {
        val audioFormat = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        for (source in selectPreferredAudioSources(supportsUnprocessed)) {
            val candidate = runCatching {
                AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
            }.getOrNull() ?: continue

            if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                return AudioRecordSelection(candidate, source)
            }
            candidate.release()
        }
        return null
    }

    private data class AudioRecordSelection(
        val record: AudioRecord,
        val audioSource: Int
    )
}

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.hypermusic.core.ringtone

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class RingtoneExporter(private val context: Context, private val tempRegistry: RingtoneTempRegistry) {
    suspend fun exportToM4a(sourceUri: Uri, startMs: Long, endMs: Long,
        onProgress: (Float) -> Unit = {}): File {
        require(startMs >= 0 && endMs - startMs in RingtonePolicy.MIN_CLIP_MS..RingtonePolicy.MAX_CLIP_MS)
        val file = tempRegistry.allocateExport(context)
        val processor = RingtonePcmProcessor()
        val item = MediaItem.Builder().setUri(sourceUri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()).build()
        val edited = EditedMediaItem.Builder(item).setRemoveVideo(true)
            .setEffects(Effects(listOf(processor), emptyList())).build()
        try {
            withContext(Dispatchers.Main.immediate) {
                withTimeout(120_000L) { transform(edited, file, onProgress) }
            }
            if (!file.isFile || file.length() == 0L) throw IOException("The audio clip could not be exported.")
            return file
        } catch (e: TimeoutCancellationException) {
            tempRegistry.releaseAndDelete(file)
            throw IOException("Creating the ringtone took too long. Try again.", e)
        } catch (t: Throwable) { tempRegistry.releaseAndDelete(file); throw t }
    }

    private suspend fun transform(item: EditedMediaItem, file: File, progress: (Float) -> Unit) = coroutineScope {
        var transformer: Transformer? = null
        var ticker: Job? = null
        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                val export = Transformer.Builder(context).setLooper(Looper.getMainLooper())
                    .setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (continuation.isActive) continuation.resumeWithException(IOException("Unable to create this audio clip.", exportException))
                        }
                    }).build()
                transformer = export
                export.start(item, file.absolutePath)
                ticker = launch {
                    val holder = ProgressHolder()
                    while (continuation.isActive) {
                        if (export.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                        delay(120)
                    }
                }
            }
            progress(1f)
        } finally {
            ticker?.cancel()
            // Stop the transformer on its looper before the caller deletes the file.
            withContext(NonCancellable + Dispatchers.Main.immediate) { transformer?.cancel() }
        }
    }
}

/** Passes PCM through so the transformer decodes the audio for precise clip boundaries. */
internal class RingtonePcmProcessor : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding !in setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT))
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val output = replaceOutputBuffer(inputBuffer.remaining())
        output.put(inputBuffer)
        output.flip()
    }
}

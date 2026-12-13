package com.hypermusic.core.extractor.engine

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.VideoStream
import kotlin.math.abs

internal object StreamSelector {
    fun audio(streams: List<AudioStream?>, quality: String): AudioStream? {
        val playable = streams.filterNotNull().filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
            !it.content.isNullOrBlank() }
        val preferredTrack = playable.groupBy { Triple(it.audioTrackId, it.audioLocale, it.audioTrackType) }
            .values.minByOrNull { encodes ->
                when (encodes.first().audioTrackType) {
                    AudioTrackType.ORIGINAL -> 0
                    null -> 1
                    AudioTrackType.SECONDARY -> 2
                    AudioTrackType.DUBBED -> 3
                    AudioTrackType.DESCRIPTIVE -> 4
                }
            }.orEmpty()
        val rated = preferredTrack.filter { it.averageBitrate > 0 }
        val selected = when (quality) {
            "data_saver" -> rated.minByOrNull { it.averageBitrate }
            "high" -> rated.maxByOrNull { it.averageBitrate }
            else -> {
                val standard = rated.filter { it.format in standardFormats }.ifEmpty { rated }
                standard.minWithOrNull(compareBy<AudioStream> { abs(it.averageBitrate.toLong() - 128) }
                    .thenBy { if (it.format == MediaFormat.M4A) 0 else 1 }
                    .thenBy { it.averageBitrate })
            }
        }
        return selected ?: preferredTrack.firstOrNull { it.format in standardFormats } ?: preferredTrack.firstOrNull()
    }

    /** Never selects a video-only stream; callers supply NewPipe's progressive stream list. */
    fun progressiveVideo(streams: List<VideoStream?>): VideoStream? {
        val available = streams.filterNotNull().filter { !it.isVideoOnly() && it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
            !it.content.isNullOrBlank() }
        return available.firstOrNull { it.format == MediaFormat.MPEG_4 && it.getResolution() in setOf("360p", "480p") }
            ?: available.firstOrNull { it.format == MediaFormat.MPEG_4 }
            ?: available.firstOrNull()
    }

    fun splitVideo(streams: List<VideoStream?>): VideoStream? =
        streams.filterNotNull().filter {
            it.isVideoOnly() && it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                it.format == MediaFormat.MPEG_4 && !it.content.isNullOrBlank()
        }.minWithOrNull(compareBy<VideoStream> {
            val height = it.getResolution().substringBefore('p').toIntOrNull()
            // Prefer AVC up to 480p, then choose the resolution closest to 360p.
            if (height != null && height in 1..480 && it.codec?.startsWith("avc", ignoreCase = true) == true) 0 else 1
        }.thenBy { abs((it.getResolution().substringBefore('p').toIntOrNull() ?: 9999) - 360) })

    private val standardFormats = setOf(MediaFormat.M4A, MediaFormat.OPUS, MediaFormat.WEBMA_OPUS)
}

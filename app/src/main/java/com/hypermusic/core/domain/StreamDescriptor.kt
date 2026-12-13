package com.hypermusic.core.domain

/** Provider-selected representation. The signed URL is private transport data, never telemetry. */
data class StreamDescriptor(val url: String, val formatId: String? = null,
    val mimeType: String? = null, val suffix: String? = null,
    val bitrate: Int? = null, val hasVideo: Boolean = false,
    val audioTrackId: String? = null, val isAlternateAudio: Boolean = false)

/** One extraction yields candidates for all supported progressive playback modes and audio qualities. */
data class StreamRepresentations(
    val audio: Map<String, StreamDescriptor>,
    val video: StreamDescriptor?,
    val videoChecked: Boolean = true,
    val hasUnsupportedVideo: Boolean = false,
    val splitVideo: StreamDescriptor? = null
) {
    fun selectAudio(quality: String): StreamDescriptor? = audio[quality] ?: audio["normal"]

    fun select(quality: String, type: String): StreamDescriptor? =
        if (type == "video" || type == "podcast") video else selectAudio(quality) ?: video
}

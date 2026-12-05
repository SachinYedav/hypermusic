package com.hypermusic.core.domain

/** Provider-selected representation. The signed URL is private transport data, never telemetry. */
data class StreamDescriptor(val url: String, val formatId: String? = null,
    val mimeType: String? = null, val suffix: String? = null,
    val bitrate: Int? = null, val hasVideo: Boolean = false)

/** One extraction yields candidates for all supported progressive playback modes and audio qualities. */
data class StreamRepresentations(
    val audio: Map<String, StreamDescriptor>,
    val video: StreamDescriptor?,
    val videoChecked: Boolean = true,
    val hasUnsupportedVideo: Boolean = false
) {
    fun select(quality: String, type: String): StreamDescriptor? =
        if (type == "video" || type == "podcast") video else audio[quality] ?: audio["normal"] ?: video
}

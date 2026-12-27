package com.hypermusic.core.model

data class RecognizedSongMetadata(
    val shazamTrackKey: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val releaseYear: String? = null,
    val artworkUrl: String? = null
)

data class SongRecognitionMatch(
    val metadata: RecognizedSongMetadata,
    val matchedTrack: Track? = null,
    val searchQuery: String = buildList {
        metadata.title.trim().takeIf { it.isNotEmpty() }?.let(::add)
        metadata.artist.trim().takeIf { it.isNotEmpty() }?.let(::add)
    }.joinToString(" ")
)

enum class SongRecognitionError {
    OFFLINE,
    PERMISSION_DENIED,
    MICROPHONE_BUSY_OR_UNAVAILABLE,
    NO_MATCH,
    NO_SIGNAL,
    NOISY_AUDIO,
    AUDIO_CLIPPED,
    NETWORK_ERROR,
    SERVICE_ERROR,
    RATE_LIMITED
}

/** Recognition lifecycle stages streamed by [com.hypermusic.core.recognition.SongRecognitionRepository]. */
sealed interface RecognitionStage {
    data object Preparing : RecognitionStage

    data class Listening(
        val amplitude: Float,
        val elapsedMs: Long,
        val maxDurationMs: Long,
        val attempt: Int
    ) : RecognitionStage

    data class Matching(
        val amplitude: Float,
        val elapsedMs: Long,
        val maxDurationMs: Long,
        val attempt: Int
    ) : RecognitionStage

    data class Matched(val match: SongRecognitionMatch) : RecognitionStage

    data class Failed(
        val error: SongRecognitionError,
        val message: String? = null,
        val retryAfterSeconds: Long? = null
    ) : RecognitionStage
}

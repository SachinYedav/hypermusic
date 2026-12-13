package com.hypermusic.core.player

import kotlinx.serialization.Serializable
import com.hypermusic.core.model.isVideoCapable

@Serializable
enum class PlaybackMode(val sourceType: String) { AUDIO("audio"), VIDEO("video") }

enum class VideoAvailability { UNKNOWN, CHECKING, AVAILABLE, NO_VIDEO, UNSUPPORTED, OFFLINE, FAILED }

data class PlaybackModeState(
    val entryId: String? = null,
    val effective: PlaybackMode = PlaybackMode.AUDIO,
    val video: VideoAvailability = VideoAvailability.UNKNOWN,
    val switchingTo: PlaybackMode? = null,
    val generation: Long = 0
)


internal fun PlaybackModeState.accepts(entry: String, expectedGeneration: Long): Boolean =
    entry == entryId && expectedGeneration == generation

internal fun defaultPlaybackMode(track: com.hypermusic.core.model.Track): PlaybackMode =
    if (track.isVideoCapable()) PlaybackMode.VIDEO else PlaybackMode.AUDIO

internal data class InitialModeDecision(
    val effective: PlaybackMode,
    val video: VideoAvailability
)

/** Resolves initial UI/playback mode before ExoPlayer reaches STATE_READY to avoid layout snaps. */
internal fun resolveInitialMode(
    supportsVideo: Boolean,
    defaultMode: PlaybackMode,
    overrideMode: PlaybackMode?,
    cached: com.hypermusic.core.domain.StreamRepresentations?,
    hasLocalVideo: Boolean = false
): InitialModeDecision {
    if (!supportsVideo) return InitialModeDecision(PlaybackMode.AUDIO, VideoAvailability.NO_VIDEO)
    val initialVideo = when {
        hasLocalVideo || cached?.video != null || cached?.splitVideo != null && cached.audio.isNotEmpty() -> VideoAvailability.AVAILABLE
        cached != null && cached.videoChecked ->
            if (cached.hasUnsupportedVideo) VideoAvailability.UNSUPPORTED else VideoAvailability.NO_VIDEO
        else -> VideoAvailability.UNKNOWN
    }
    val initialEffective = when {
        overrideMode != null -> overrideMode
        initialVideo in setOf(VideoAvailability.NO_VIDEO, VideoAvailability.UNSUPPORTED) -> PlaybackMode.AUDIO
        else -> defaultMode
    }
    return InitialModeDecision(initialEffective, initialVideo)
}

internal enum class ModeChange { RENDER_AUDIO, RENDER_VIDEO, RESOLVE_VIDEO }

internal fun modeChange(target: PlaybackMode, hasMuxedTracks: Boolean): ModeChange = when {
    target == PlaybackMode.AUDIO -> ModeChange.RENDER_AUDIO
    hasMuxedTracks -> ModeChange.RENDER_VIDEO
    else -> ModeChange.RESOLVE_VIDEO
}

/** Keeps the logical occurrence and the player's intent across Media3's add/remove replacement. */
internal fun replacePlaybackResource(
    positionMs: Long,
    playWhenReady: Boolean,
    traversal: List<String>,
    replace: () -> Unit,
    restoreTraversal: (List<String>) -> Unit,
    seek: (Long) -> Unit,
    prepare: () -> Unit,
    restorePlayIntent: (Boolean) -> Unit
) {
    replace()
    if (traversal.isNotEmpty()) restoreTraversal(traversal)
    seek(positionMs.coerceAtLeast(0))
    prepare()
    restorePlayIntent(playWhenReady)
}

package com.hypermusic.core.player

internal data class PlaybackSpeedState(val entryId: String? = null, val speed: Float = 1f)

internal val playbackSpeedPresets = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

internal fun validatedPodcastSpeed(speed: Float): Float =
    speed.takeIf { it in playbackSpeedPresets } ?: 1f

package com.hypermusic.core.player

import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin

internal class PodcastProgressTracker(initialEpoch: Long = 0L) {

    data class PersistCommand(
        val track: Track,
        val positionMs: Long,
        val durationMs: Long,
        val completed: Boolean,
        val generation: Long,
        val forcePersistPosition: Boolean
    )

    var lastPositionMs: Long = 0L
        private set
    var durationMs: Long = 0L
        private set
    var completedThisSession: Boolean = false
        private set
    var canPersist: Boolean = false
        private set
    var historyEpoch: Long = initialEpoch
        private set

    fun isTrackedEpisode(track: Track?): Boolean =
        track != null && !track.isDeviceOrigin() && track.trackType in setOf("podcast_episode", "episode")

    fun resetForTrack(newEpoch: Long) {
        lastPositionMs = 0L
        durationMs = 0L
        completedThisSession = false
        canPersist = false
        historyEpoch = newEpoch
    }

    fun syncHistoryEpoch(newEpoch: Long, isPlaying: Boolean) {
        if (historyEpoch != newEpoch) {
            historyEpoch = newEpoch
            resetOnExternalClear(isPlaying)
        }
    }

    fun resetOnExternalClear(isPlaying: Boolean) {
        lastPositionMs = 0L
        durationMs = 0L
        completedThisSession = false
        canPersist = isPlaying
    }

    fun onPlayingStarted(currentEpoch: Long) {
        if (historyEpoch != currentEpoch) {
            syncHistoryEpoch(currentEpoch, isPlaying = true)
        } else {
            canPersist = true
        }
    }

    fun samplePosition(
        track: Track?,
        positionMs: Long,
        playerDurationMs: Long,
        isPlaying: Boolean,
        restoring: Boolean
    ) {
        if (restoring || !isTrackedEpisode(track)) return
        if (!canPersist && !isPlaying) return
        val dur = resolveDurationMs(track, playerDurationMs)
        val clamped = clampPosition(positionMs, dur)
        if (isPlaying) {
            canPersist = true
        }
        if (dur > 0L && dur - clamped > 35_000L && clamped * 100 < dur * 90) {
            completedThisSession = false
        }
        if (canPersist && (clamped > 0L || isPlaying)) {
            lastPositionMs = clamped
            if (dur > 0L) durationMs = dur
        }
    }

    fun onExplicitSeek(
        track: Track?,
        seekPositionMs: Long,
        playerDurationMs: Long,
        currentEpoch: Long,
        restoring: Boolean
    ): PersistCommand? {
        if (restoring || track == null || !isTrackedEpisode(track)) return null
        if (historyEpoch != currentEpoch) {
            historyEpoch = currentEpoch
        }
        val dur = resolveDurationMs(track, playerDurationMs)
        val clamped = clampPosition(seekPositionMs, dur)
        canPersist = true
        lastPositionMs = clamped
        if (dur > 0L) durationMs = dur
        completedThisSession = dur > 0L && isNearEndPosition(clamped, dur)
        return PersistCommand(
            track = track,
            positionMs = lastPositionMs,
            durationMs = dur,
            completed = completedThisSession,
            generation = historyEpoch,
            forcePersistPosition = true
        )
    }

    fun onEnded(
        track: Track?,
        playerDurationMs: Long,
        currentEpoch: Long,
        restoring: Boolean
    ): PersistCommand? {
        if (restoring || track == null || !isTrackedEpisode(track)) return null
        if (historyEpoch != currentEpoch) {
            syncHistoryEpoch(currentEpoch, isPlaying = false)
            return null
        }
        if (!canPersist) return null
        val dur = resolveDurationMs(track, playerDurationMs).takeIf { it > 0L } ?: durationMs
        completedThisSession = true
        if (dur > 0L) {
            lastPositionMs = dur
            durationMs = dur
        }
        return PersistCommand(
            track = track,
            positionMs = lastPositionMs,
            durationMs = dur,
            completed = true,
            generation = historyEpoch,
            forcePersistPosition = true
        )
    }

    fun buildFlush(
        track: Track?,
        completed: Boolean,
        currentEpoch: Long
    ): PersistCommand? {
        if (track == null || !isTrackedEpisode(track)) return null
        if (historyEpoch != currentEpoch) {
            syncHistoryEpoch(currentEpoch, isPlaying = false)
            return null
        }
        if (!canPersist) return null
        val dur = durationMs.takeIf { it > 0L } ?: ((track.duration ?: 0L) * 1000L)
        val finished = completed || completedThisSession
        return PersistCommand(
            track = track,
            positionMs = lastPositionMs,
            durationMs = dur,
            completed = finished,
            generation = historyEpoch,
            forcePersistPosition = false
        )
    }

    private fun resolveDurationMs(track: Track?, playerDurationMs: Long): Long =
        playerDurationMs.takeIf { it > 0L } ?: ((track?.duration ?: 0L) * 1000L)

    private fun clampPosition(posMs: Long, durMs: Long): Long {
        val safePos = posMs.coerceAtLeast(0L)
        return if (durMs > 0L) safePos.coerceAtMost(durMs) else safePos
    }

    companion object {
        fun isNearEndPosition(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0L && (
                positionMs * 100 >= durationMs * 93 ||
                    (durationMs > 120_000L && durationMs - positionMs <= 30_000L)
                )
    }
}

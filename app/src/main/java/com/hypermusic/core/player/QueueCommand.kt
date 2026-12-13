package com.hypermusic.core.player

import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
data class PlaybackSource(val kind: Kind, val title: String, val id: String? = null) {
    enum class Kind { SINGLE, SHELF, PREVIEW, ALBUM, PLAYLIST, SHOW, LIBRARY, DEVICE, EPISODE, MIX, QUEUE }

    companion object {
        fun single(track: Track) = PlaybackSource(
            when {
                track.isDeviceOrigin() -> Kind.DEVICE
                track.trackType in setOf("podcast", "podcast_episode") -> Kind.EPISODE
                else -> Kind.SINGLE
            }, track.title, track.id
        )
    }
}

enum class QueueOrigin { SOURCE, MANUAL, STATION }

internal data class QueueEntry(val track: Track, val origin: QueueOrigin, val retained: Boolean = false) {
    val id: String = requireNotNull(track.queueEntryId)
    val pendingSuggestion: Boolean get() = origin == QueueOrigin.STATION && !retained
    val display: Track = track.copy(isImplicit = pendingSuggestion)
}

enum class QueuePlacement { PLAY, SHUFFLE, NEXT, APPEND }

internal sealed interface QueueCommand {
    data class Load(
        val source: PlaybackSource,
        val placement: QueuePlacement,
        val tracks: List<Track>? = null,
        val startIndex: Int? = null,
        val localOnly: Boolean = false,
        val fallbackTracks: List<Track>? = null,
        val requireOfflineWhenDisconnected: Boolean = false
    ) : QueueCommand {
        val startsSession get() = placement == QueuePlacement.PLAY || placement == QueuePlacement.SHUFFLE
    }

    data class StartMix(
        val source: PlaybackSource,
        val endpoint: RadioEndpoint,
        val seed: Track? = null,
        val fallbackTracks: List<Track> = emptyList()
    ) : QueueCommand
    data class Tune(val endpoint: RadioEndpoint) : QueueCommand
    data class SetPlaybackSpeed(val entryId: String, val speed: Float) : QueueCommand
    data class PlayEntry(val id: String) : QueueCommand
    data class Remove(val id: String) : QueueCommand
    data class Move(val id: String, val before: String?) : QueueCommand
    data object Clear : QueueCommand
    data object ToggleShuffle : QueueCommand
}

internal data class QueueRequest(
    val command: QueueCommand,
    val result: CompletableDeferred<Int> = CompletableDeferred()
)

internal data class CommittedQueue(
    val tracks: List<Track> = emptyList(),
    val presentation: QueuePresentation = QueuePresentation(),
    val currentIndex: Int = 0
)

/** Orders edits within a session and cancels obsolete resolution work on a newer start. */
internal class QueueCommandLane(private val scope: CoroutineScope) {
    private var session = SupervisorJob(scope.coroutineContext[Job])
    private var pendingStart: Deferred<Boolean>? = null
    private var pendingEdit: Job? = null

    fun replace() {
        session.cancel()
        session = SupervisorJob(scope.coroutineContext[Job])
        pendingStart = null
        pendingEdit = null
    }

    fun start(block: suspend () -> Boolean): Job {
        val task = scope.async(session, start = CoroutineStart.LAZY) { block() }
        pendingStart = task
        task.start()
        return task
    }

    fun edit(block: suspend (Boolean) -> Unit): Job {
        val start = pendingStart?.takeUnless(Job::isCompleted)
        val previous = pendingEdit
        val task = scope.launch(session, start = CoroutineStart.LAZY) {
            val started = start?.await() ?: true
            previous?.join()
            block(started)
        }
        pendingEdit = task
        task.start()
        return task
    }

    fun close() { session.cancel(CancellationException("Playback service stopped")) }
}

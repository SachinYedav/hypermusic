package com.hypermusic.core.player

import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.domain.StreamDescriptor
import com.hypermusic.core.domain.StreamRepresentations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal class RepresentationCache(private val now: () -> Long = System::currentTimeMillis) {
    private data class Entry(val streams: StreamRepresentations, val expiresAt: Long, val audioInvalidated: Boolean = false)
    private val entries = object : LinkedHashMap<String, Entry>(200, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > 200
    }
    @Volatile var generation: Long = 0
        private set

    @Synchronized
    fun get(id: String, checkVideo: Boolean): StreamRepresentations? {
        val entry = entries[id] ?: return null
        if (entry.expiresAt <= now()) {
            entries.remove(id)
            return null
        }
        return entry.streams.takeIf {
            !entry.audioInvalidated && (!checkVideo || it.videoChecked || it.video != null || it.splitVideo != null)
        }
    }

    @Synchronized
    fun put(id: String, streams: StreamRepresentations, expectedGeneration: Long) {
        if (generation != expectedGeneration) return
        val urls = streams.audio.values.map { it.url } +
            listOfNotNull(streams.video?.url, streams.splitVideo?.url)
        val expiry = urls.minOfOrNull { url ->
            val seconds = Regex("[?&]expire=([0-9]+)(?:&|$)").find(url)?.groupValues?.get(1)?.toLongOrNull()
            if (seconds != null && seconds in 1..Long.MAX_VALUE / 1000) seconds * 1000 - 600_000
            else now() + 5 * 60 * 60 * 1000
        } ?: (now() + 60_000)
        entries[id] = Entry(streams, expiry)
    }

    @Synchronized
    fun remove(id: String, failed: StreamDescriptor? = null) {
        generation++
        if (failed == null) entries.remove(id)
        else entries[id]?.let { entry ->
            val streams = entry.streams
            entries[id] = entry.copy(
                audioInvalidated = entry.audioInvalidated ||
                    streams.audio.values.any { it.url == failed.url },
                streams = streams.copy(
                    audio = streams.audio.filterValues { it.url != failed.url },
                    video = streams.video?.takeUnless { it.url == failed.url },
                    splitVideo = streams.splitVideo?.takeUnless { it.url == failed.url },
                    videoChecked = streams.videoChecked && streams.video?.url != failed.url &&
                        streams.splitVideo?.url != failed.url
                )
            )
            if (entries[id]?.streams?.audio.isNullOrEmpty() && entries[id]?.streams?.video == null &&
                entries[id]?.streams?.splitVideo == null) entries.remove(id)
        }
    }

    @Synchronized
    fun clear() {
        generation++
        entries.clear()
    }
}

internal val StreamUrlCache = RepresentationCache()

/** One extraction per key. Queued background work can be promoted without duplicating it. */
object StreamResolutionCoordinator {
    private enum class Lane(val limit: Int) { FOREGROUND(2), DOWNLOAD(1), SPECULATIVE(1) }
    private const val MAX_ACTIVE_EXTRACTIONS = 2
    private class Flight(var priority: Lane) {
        val result = CompletableDeferred<Result<StreamRepresentations>>()
        val admitted = CompletableDeferred<Unit>()
        var subscribers = 0
        var assigned: Lane? = null
        lateinit var job: kotlinx.coroutines.Job
    }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Any()
    private val inFlight = mutableMapOf<String, Flight>()
    private val waiting = mutableListOf<Flight>()
    private val active = Lane.entries.associateWith { 0 }.toMutableMap()

    /** Called under lock. An assigned flight keeps its slot until its operation terminates. */
    private fun dispatch() {
        for (lane in Lane.entries) {
            while (active.getValue(lane) < lane.limit) {
                val totalActive = active.values.sum()
                // Allow foreground work to use a free slot while a download is active.
                if (lane != Lane.FOREGROUND && totalActive >= MAX_ACTIVE_EXTRACTIONS) return
                // Admit speculative work only when no other extraction is active.
                if (lane == Lane.SPECULATIVE && totalActive > 0) return
                val next = waiting.firstOrNull { it.priority == lane && !it.job.isCancelled && it.subscribers > 0 } ?: break
                waiting.remove(next)
                next.assigned = lane
                active[lane] = active.getValue(lane) + 1
                next.admitted.complete(Unit)
            }
        }
    }

    suspend fun resolveStreamSource(videoId: String, quality: String, extractionType: String,
        musicService: MusicService, prefetch: Boolean = false, backgroundDownload: Boolean = false): Result<StreamDescriptor> {
        return resolveRepresentations(videoId, musicService, extractionType != "audio", prefetch, backgroundDownload)
            .mapCatching { it.select(quality, extractionType) ?: throw java.io.IOException("No compatible $extractionType stream") }
    }

    suspend fun resolveRepresentations(videoId: String, musicService: MusicService, checkVideo: Boolean,
        prefetch: Boolean = false, backgroundDownload: Boolean = false): Result<StreamRepresentations> {
        val epoch = StreamUrlCache.generation
        val key = "$videoId|$epoch"
        val priority = if (backgroundDownload) Lane.DOWNLOAD else if (prefetch) Lane.SPECULATIVE else Lane.FOREGROUND
        val flight = synchronized(lock) {
            StreamUrlCache.get(videoId, checkVideo)?.let {
                return Result.success(it)
            }
            val shared = inFlight[key] ?: Flight(priority).also { created ->
                inFlight[key] = created
                created.job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                    try {
                        val result = withTimeout(15_000) {
                            synchronized(lock) { waiting += created; dispatch() }
                            created.admitted.await()
                            StreamUrlCache.get(videoId, checkVideo)?.let { Result.success(it) }
                                ?: musicService.getStreamRepresentations(videoId)
                        }
                        result.onSuccess {
                            StreamUrlCache.put(videoId, it, epoch)
                        }
                        created.result.complete(result)
                    } catch (e: TimeoutCancellationException) {
                        created.result.complete(Result.failure(java.net.SocketTimeoutException("Stream resolution exceeded 15 seconds").apply { initCause(e) }))
                    } catch (e: CancellationException) {
                        created.result.complete(Result.failure(e))
                        throw e
                    } catch (e: Exception) { created.result.complete(Result.failure(e)) }
                }
                // Also runs for cancellation before the lazy coroutine enters its body.
                created.job.invokeOnCompletion { cause ->
                    if (!created.result.isCompleted) created.result.complete(Result.failure(cause ?: CancellationException("Resolution stopped")))
                    synchronized(lock) {
                        waiting.remove(created)
                        created.assigned?.let { active[it] = active.getValue(it) - 1 }
                        if (inFlight[key] === created) inFlight.remove(key)
                        dispatch()
                    }
                }
            }
            shared.subscribers++
            if (priority == Lane.FOREGROUND && shared.assigned == null && shared.priority != Lane.FOREGROUND) {
                shared.priority = Lane.FOREGROUND
                dispatch()
            }
            shared
        }
        flight.job.start()
        try {
            return withTimeout(15_000) { flight.result.await() }
        } catch (e: TimeoutCancellationException) {
            return Result.failure(java.net.SocketTimeoutException("Stream resolution exceeded 15 seconds").apply { initCause(e) })
        } finally {
            synchronized(lock) {
                flight.subscribers--
                if (flight.subscribers == 0 && !flight.result.isCompleted) {
                    if (inFlight[key] === flight) inFlight.remove(key)
                    flight.job.cancel()
                }
            }
        }
    }
}

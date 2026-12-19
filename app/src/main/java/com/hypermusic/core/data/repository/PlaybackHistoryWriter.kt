package com.hypermusic.core.data.repository

import androidx.room.withTransaction
import com.hypermusic.core.data.local.AppDatabase
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.local.entity.PlaybackCheckpoint
import com.hypermusic.core.data.mapper.metadataTypeHint
import com.hypermusic.core.data.mapper.toEntity
import com.hypermusic.core.data.mapper.toPlaybackEventEntity
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin
import com.hypermusic.core.player.PodcastProgressTracker
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.atomic.AtomicLong

/** Survives service teardown. Immutable, cumulative checkpoints make retries idempotent. */
class PlaybackHistoryWriter(private val db: AppDatabase) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val epoch = AtomicLong()
    private val submissionLock = Any()
    private val trackGenerations = HashMap<String, Long>()
    private val episodeGenerations = HashMap<String, Long>()
    val generation: Long get() = epoch.get()
    @Volatile var clearedAtMs: Long = 0
        private set
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    init { scope.launch { for (command in commands) command() } }

    fun trackGeneration(trackId: String): Long =
        synchronized(submissionLock) { trackGenerations[trackId] ?: 0L }

    fun episodeGeneration(episodeId: String): Long =
        synchronized(submissionLock) { episodeGenerations[episodeId] ?: 0L }

    private fun isTrackWriteObsolete(trackId: String, capturedGeneration: Long, capturedTrackGeneration: Long): Boolean =
        synchronized(submissionLock) {
            capturedGeneration != epoch.get() || (trackGenerations[trackId] ?: 0L) != capturedTrackGeneration
        }

    private fun isEpisodeWriteObsolete(
        episodeId: String,
        capturedGeneration: Long,
        capturedTrackGeneration: Long,
        capturedEpisodeGeneration: Long
    ): Boolean = synchronized(submissionLock) {
        capturedGeneration != epoch.get() ||
            (trackGenerations[episodeId] ?: 0L) != capturedTrackGeneration ||
            (episodeGenerations[episodeId] ?: 0L) != capturedEpisodeGeneration
    }

    fun checkpoint(track: Track, session: String, totalMs: Long, generation: Long) {
        if (track.id.isBlank() || totalMs < 10_000) return
        synchronized(submissionLock) {
            val capturedTrackGen = trackGenerations[track.id] ?: 0L
            commands.trySend {
                repeat(3) { attempt ->
                    if (isTrackWriteObsolete(track.id, generation, capturedTrackGen)) return@trySend
                    try {
                        db.withTransaction {
                            if (isTrackWriteObsolete(track.id, generation, capturedTrackGen)) return@withTransaction
                            val now = System.currentTimeMillis()
                            if (!track.isDeviceOrigin()) {
                                db.trackDao().saveMetadata(track.toEntity(), track.metadataTypeHint())
                                val old = db.historyDao().getCheckpoint(session)
                                if (old == null) db.historyDao().pruneCheckpoints(now - 7 * 24 * 60 * 60 * 1000L)
                                val delta = totalMs - (old?.creditedMs ?: 0)
                                if (delta > 0) {
                                    db.historyDao().credit(track.id, delta, if (old == null) 1 else 0, now)
                                    db.historyDao().putCheckpoint(PlaybackCheckpoint(session, track.id, totalMs, now))
                                }
                            }

                            val eventDao = db.playbackEventDao()
                            val existingEvent = eventDao.getBySessionId(session)
                            val hasNewListening = totalMs > (existingEvent?.listenedMs ?: 0L)
                            val eventEndedAt = if (existingEvent == null || hasNewListening) now else existingEvent.endedAt
                            val eventEntity = track.toPlaybackEventEntity(
                                sessionId = session,
                                startedAt = (now - totalMs).coerceAtLeast(0L),
                                endedAt = eventEndedAt,
                                listenedMs = totalMs,
                                existing = existingEvent
                            )
                            if (existingEvent == null || eventEntity != existingEvent) {
                                eventDao.upsert(eventEntity)
                            }
                        }
                        return@trySend
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        if (attempt == 2) com.hypermusic.core.utils.Logger.fatal("PlaybackHistory", "Checkpoint commit failed", e)
                        else delay(100L * (attempt + 1))
                    }
                }
            }
        }
    }

    fun saveEpisodeProgress(
        track: Track,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean,
        generation: Long,
        forcePersistPosition: Boolean = false
    ) {
        if (track.isDeviceOrigin() || track.id.isBlank()) return
        val resolvedDurationMs = durationMs.takeIf { it > 0L } ?: ((track.duration ?: 0L) * 1000L)
        val clampedPosMs = positionMs.coerceAtLeast(0L).let { pos ->
            if (resolvedDurationMs > 0L) pos.coerceAtMost(resolvedDurationMs) else pos
        }
        val nearEnd = PodcastProgressTracker.isNearEndPosition(clampedPosMs, resolvedDurationMs)
        val isFinished = completed || nearEnd
        val storedPosMs = if (completed && resolvedDurationMs > 0L) resolvedDurationMs else clampedPosMs
        val entity = EpisodeProgressEntity(
            episodeId = track.id,
            showId = track.albumId?.takeIf { it.isNotBlank() }
                ?: track.artists?.firstOrNull()?.id?.takeIf { it.isNotBlank() },
            showTitle = track.album?.takeIf { it.isNotBlank() }
                ?: track.artists?.firstOrNull()?.name?.takeIf { it.isNotBlank() },
            title = track.title,
            artist = track.artist,
            artworkUrl = track.artwork,
            positionMs = storedPosMs,
            durationMs = resolvedDurationMs,
            isCompleted = isFinished,
            updatedAt = System.currentTimeMillis(),
            isExplicit = track.isExplicitContent
        )
        synchronized(submissionLock) {
            val capturedTrackGen = trackGenerations[track.id] ?: 0L
            val capturedEpisodeGen = episodeGenerations[track.id] ?: 0L
            commands.trySend {
                if (isEpisodeWriteObsolete(track.id, generation, capturedTrackGen, capturedEpisodeGen)) return@trySend
                try {
                    db.withTransaction {
                        if (isEpisodeWriteObsolete(track.id, generation, capturedTrackGen, capturedEpisodeGen)) {
                            return@withTransaction
                        }
                        val progressDao = db.episodeProgressDao()
                        val previous = progressDao.getProgress(track.id)
                        if (!isFinished && clampedPosMs < 15_000L && !forcePersistPosition && previous == null) {
                            return@withTransaction
                        }
                        progressDao.upsert(entity.preserveKnownExplicit(previous))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.hypermusic.core.utils.Logger.e("PlaybackHistory", "Episode progress write failed", e)
                }
            }
        }
    }

    suspend fun clearEpisodeProgress(episodeId: String) {
        if (episodeId.isBlank()) return
        val completion = CompletableDeferred<Unit>()
        synchronized(submissionLock) {
            episodeGenerations[episodeId] = (episodeGenerations[episodeId] ?: 0L) + 1L
            commands.trySend {
                try {
                    db.episodeProgressDao().deleteById(episodeId)
                    completion.complete(Unit)
                } catch (e: Exception) {
                    completion.completeExceptionally(e)
                }
            }
        }
        completion.await()
    }

    suspend fun clear(trackId: String? = null) {
        val completion = CompletableDeferred<Unit>()
        synchronized(submissionLock) {
            if (trackId == null) {
                clearedAtMs = android.os.SystemClock.elapsedRealtime()
                epoch.incrementAndGet() // Already queued pre-clear checkpoints are obsolete immediately.
            } else {
                trackGenerations[trackId] = (trackGenerations[trackId] ?: 0L) + 1L
            }
            commands.trySend {
            try {
                db.withTransaction {
                    if (trackId == null) {
                        db.historyDao().clearHistory()
                        db.historyDao().clearCheckpoints()
                        db.episodeProgressDao().clearAll()
                        db.playbackEventDao().clearAll()
                    } else {
                        db.historyDao().deleteHistoryByTrackId(trackId)
                        db.historyDao().deleteCheckpointsForTrack(trackId)
                        db.episodeProgressDao().deleteById(trackId)
                        db.playbackEventDao().deleteByTrackId(trackId)
                    }
                    db.trackDao().deleteOrphanTracks()
                }
                completion.complete(Unit)
            } catch (e: Exception) { completion.completeExceptionally(e) }
        }
        }
        completion.await()
    }
}

internal fun EpisodeProgressEntity.preserveKnownExplicit(previous: EpisodeProgressEntity?): EpisodeProgressEntity =
    if (!isExplicit && previous?.isExplicit == true) copy(isExplicit = true) else this

package com.hypermusic.core.data.repository

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.util.AtomicFile
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlaybackMode
import com.hypermusic.core.player.QueueOrigin
import com.hypermusic.core.player.SavedRadioStation
import java.util.UUID
import com.hypermusic.core.model.Track
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.Json

@Immutable
data class PlaybackStateSnapshot(
    val queueTracks: List<Track>,
    val currentIndex: Int,
    val playbackPositionMs: Long,
    val totalDurationMs: Long,
    val shuffleModeEnabled: Boolean,
    val repeatMode: Int,
    val isVideoMode: Boolean,
    val traversalOrder: List<Int> = emptyList(),
    val source: PlaybackSource? = null,
    val station: SavedRadioStation? = null,
    val origins: Map<String, QueueOrigin> = emptyMap(),
    val modeOverrides: Map<String, PlaybackMode> = emptyMap()
)

internal data class RestoredQueue(
    val tracks: List<Track>, val index: Int, val positionMs: Long, val traversal: List<Int>,
    val modeOverrides: Map<String, PlaybackMode>
)

internal fun PlaybackStateSnapshot.restoreQueue(allowExplicit: Boolean, allowSuggestions: Boolean = true): RestoredQueue {
    val retained = queueTracks.withIndex().filter {
        it.value.id.isNotBlank() && (allowExplicit || !it.value.isExplicitContent) &&
            (allowSuggestions || it.index == currentIndex || !it.value.isImplicit)
    }
    val byOldIndex = retained.mapIndexed { index, item -> item.index to index }.toMap()
    val used = mutableSetOf<String>()
    val tracks = retained.map { (_, track) ->
        val id = track.queueEntryId?.takeIf { it.isNotBlank() && used.add(it) }
            ?: UUID.randomUUID().toString().also { used.add(it) }
        track.copy(queueEntryId = id)
    }
    val order = traversalOrder.takeIf { it.size == queueTracks.size && it.toSet() == queueTracks.indices.toSet() }
        ?.mapNotNull(byOldIndex::get).orEmpty()
    val selection = byOldIndex[currentIndex]
    val current = selection ?: order.firstOrNull() ?: 0
    fun partition(indices: List<Int>): List<Int> {
        val (kept, pending) = indices.partition { it == current || !tracks[it].isImplicit }
        return kept + pending
    }
    val physical = partition(tracks.indices.toList())
    val newIndex = physical.withIndex().associate { it.value to it.index }
    return RestoredQueue(
        physical.map(tracks::get),
        newIndex[current] ?: 0,
        if (selection == null) 0 else playbackPositionMs.coerceAtLeast(0),
        partition(order).map(newIndex::getValue),
        modeOverrides.filterKeys { key -> tracks.any { it.queueEntryId == key } }
    )
}

class PlaybackStateStore(context: Context) {

    private val lock = Any()
    private val atomicFile = AtomicFile(File(context.filesDir, "playback_state.json"))

    private data class Write(val snapshot: PlaybackStateSnapshot?, val revision: Long)
    private var revision = 0L
    private val committedRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    private val writes = kotlinx.coroutines.channels.Channel<Write>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val latest = java.util.concurrent.atomic.AtomicReference<Write?>()
    private val writerScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    init {
        writerScope.launch {
            for (write in writes) {
                try {
                    if (write.snapshot == null) synchronized(lock) { atomicFile.delete() }
                    else writeSnapshot(write.snapshot)
                    committedRevision.value = write.revision
                } catch (e: Exception) {
                    com.hypermusic.core.utils.Logger.fatal("PlaybackStateStore", "Resume state commit failed", e)
                }
            }
        }
    }

    fun saveState(snapshot: PlaybackStateSnapshot) {
        synchronized(latest) {
            val write = Write(snapshot.copy(queueTracks = snapshot.queueTracks.toList(), traversalOrder = snapshot.traversalOrder.toList()), ++revision)
            latest.set(write); writes.trySend(write)
        }
    }

    private fun writeSnapshot(snapshot: PlaybackStateSnapshot) {
        synchronized(lock) { writeInternal(PlaybackSnapshotCodec.encode(snapshot)) }
    }

    fun loadState(): PlaybackStateSnapshot? {
        latest.get()?.let { return it.snapshot }
        return synchronized(lock) { readInternal()?.let(PlaybackSnapshotCodec::decode) }
    }

    fun clearState() {
        synchronized(latest) {
            val write = Write(null, ++revision)
            latest.set(write); writes.trySend(write)
        }
    }

    private fun writeInternal(content: String) {
        var stream: FileOutputStream? = null
        try {
            stream = atomicFile.startWrite()
            stream.write(content.toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(stream)
        } catch (e: Exception) {
            if (stream != null) {
                atomicFile.failWrite(stream)
            }
            throw e
        }
    }

    private fun readInternal(): String? {
        return try {
            atomicFile.openRead().use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            }
        } catch (_: Exception) {
            null
        }
    }

}

internal object PlaybackSnapshotCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class DiskSnapshot(
        val version: Int = 2,
        val queueTracks: List<Track>,
        val playbackPositionMs: Long = 0,
        val totalDurationMs: Long = 0,
        val shuffleModeEnabled: Boolean = false,
        val repeatMode: Int = 0,
        val isVideoMode: Boolean = false,
        val currentIndex: Int = 0,
        val traversalOrder: List<Int> = emptyList(),
        val currentEntryId: String? = null,
        val traversalEntryIds: List<String> = emptyList(),
        val source: PlaybackSource? = null,
        val station: SavedRadioStation? = null,
        val origins: Map<String, QueueOrigin> = emptyMap(),
        val modeOverrides: Map<String, PlaybackMode> = emptyMap()
    )

    fun encode(snapshot: PlaybackStateSnapshot): String = with(snapshot) {
        json.encodeToString(DiskSnapshot(
            queueTracks = queueTracks, playbackPositionMs = playbackPositionMs, totalDurationMs = totalDurationMs,
            shuffleModeEnabled = shuffleModeEnabled, repeatMode = repeatMode, isVideoMode = isVideoMode,
            currentEntryId = queueTracks.getOrNull(currentIndex)?.queueEntryId,
            traversalEntryIds = traversalOrder.mapNotNull { queueTracks.getOrNull(it)?.queueEntryId },
            source = source, station = station, origins = origins, modeOverrides = modeOverrides
        ))
    }

    fun decode(content: String): PlaybackStateSnapshot? = runCatching {
        val root = json.parseToJsonElement(content).jsonObject
        val version = root["version"]?.jsonPrimitive?.intOrNull ?: 1
        if (version !in 1..2) return null
        val saved = json.decodeFromJsonElement(DiskSnapshot.serializer(), root)
        if (saved.queueTracks.isEmpty()) return null
        val indices = saved.queueTracks.withIndex().associate { it.value.queueEntryId to it.index }
        PlaybackStateSnapshot(
            saved.queueTracks,
            if (version == 1) saved.currentIndex else indices[saved.currentEntryId] ?: 0,
            saved.playbackPositionMs, saved.totalDurationMs, saved.shuffleModeEnabled, saved.repeatMode, saved.isVideoMode,
            if (version == 1) saved.traversalOrder else saved.traversalEntryIds.map { indices[it] ?: -1 },
            saved.source, saved.station, saved.origins, saved.modeOverrides
        )
    }.getOrNull()
}

package com.hypermusic.core.player

import com.hypermusic.core.model.RadioPage
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.canStartMusicMix
import kotlinx.coroutines.CancellationException

internal data class QueueLoadBatch(val tracks: List<Track>, val startIndex: Int? = null)

internal suspend fun selectCollectionLoadBatch(
    connected: Boolean,
    explicitTracks: List<Track>?,
    requireOfflineWhenDisconnected: Boolean,
    localOnly: Boolean,
    localTracks: List<Track>?,
    fallbackTracks: List<Track>?,
    eligible: (Track) -> Boolean,
    isOfflineAvailable: suspend (Track) -> Boolean,
    fetchRemote: suspend () -> Result<List<Track>>,
    startIndex: Int? = null
): QueueLoadBatch {
    val offlineOnly = !connected && requireOfflineWhenDisconnected
    if (explicitTracks != null) {
        if (!offlineOnly) return QueueLoadBatch(explicitTracks, startIndex)
        val offline = explicitTracks.offlineOccurrences(eligible, isOfflineAvailable)
        val remappedIndex = startIndex?.let { requested ->
            offline.indexOfFirst { it.index == requested }.also { index ->
                require(index >= 0) { "The selected track is unavailable offline" }
            }
        }
        require(offline.isNotEmpty()) { "Connect to the internet or download tracks to play offline" }
        return QueueLoadBatch(offline.map { it.value }, remappedIndex)
    }

    val remote = if (connected && !localOnly) fetchRemote() else null
    (remote?.exceptionOrNull() as? CancellationException)?.let { throw it }
    val remoteTracks = remote?.getOrNull()
    if (remoteTracks != null && (fallbackTracks == null || remoteTracks.any(eligible))) {
        return QueueLoadBatch(remoteTracks)
    }

    val saved = localTracks.orEmpty()
    val eligibleSaved = if (offlineOnly) {
        saved.offlineOccurrences(eligible, isOfflineAvailable).map { it.value }
    } else if (requireOfflineWhenDisconnected) saved.filter(eligible) else saved
    if (eligibleSaved.isNotEmpty() || (localOnly && !offlineOnly)) return QueueLoadBatch(eligibleSaved)

    val fallback = fallbackTracks.orEmpty()
    val eligibleFallback = if (connected) fallback.filter(eligible) else {
        fallback.offlineOccurrences(eligible, isOfflineAvailable).map { it.value }
    }
    if (eligibleFallback.isNotEmpty()) return QueueLoadBatch(eligibleFallback)

    if (remote != null) return QueueLoadBatch(remote.getOrThrow())
    error("Connect to the internet or download tracks to play offline")
}

private suspend fun List<Track>.offlineOccurrences(
    eligible: (Track) -> Boolean,
    isOfflineAvailable: suspend (Track) -> Boolean
): List<IndexedValue<Track>> = withIndex().filter { (_, track) ->
    eligible(track) && isOfflineAvailable(track)
}

internal data class MixStartupResolution(val batch: List<Track>, val station: RadioPage?)

internal suspend fun resolveMixStartupPlan(
    connected: Boolean,
    fallbackTracks: List<Track>,
    eligible: (Track) -> Boolean,
    isOfflineAvailable: suspend (Track) -> Boolean,
    fetchRadio: suspend () -> RadioPage,
    seed: Track? = null
): MixStartupResolution {
    fun isEligibleMusic(track: Track) = eligible(track) && track.canStartMusicMix()

    if (!connected) {
        val offline = fallbackTracks.offlineOccurrences(::isEligibleMusic, isOfflineAvailable)
        require(offline.isNotEmpty()) { "Connect to the internet or download tracks to play this mix offline" }
        return MixStartupResolution(offline.map { it.value }, null)
    }

    val result = try {
        Result.success(fetchRadio())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
    val page = result.getOrNull()
    // A copy of the starting track alone adds no recommendations.
    val hasRecommendations = page?.tracks?.any { it.id != seed?.id && isEligibleMusic(it) } == true
    if (page != null && (hasRecommendations || fallbackTracks.isEmpty())) {
        val batch = startMixBatch(seed, page.tracks, eligible)
        if (batch.isNotEmpty()) return MixStartupResolution(batch, page)
    }

    val fallback = fallbackTracks.filter(::isEligibleMusic)
    if (fallback.isNotEmpty()) return MixStartupResolution(fallback, null)
    result.getOrThrow()
    error("No playable recommendations for this mix")
}

package com.hypermusic.core.player

import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.lyrics.*
import com.hypermusic.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal const val WORD_SYNC_RETRY_TTL_MS = 7L * 24 * 60 * 60 * 1000

/** Track- and language-keyed presentation work. Never owns or mutates an engine. */
class PlayerContentRepository(
    private val music: MusicService,
    private val disk: LyricsDiskCache?,
    private val translator: LyricsTranslator,
    private val discovery: DiscoveryRepository,
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = android.os.SystemClock::elapsedRealtime,
    private val wallClockMs: () -> Long = System::currentTimeMillis,
    private val isOnline: () -> Boolean = { true },
    private val lyricsFetcher: (title: String, artist: String, durationSeconds: Long?) -> Lyrics? = LrcLyricsService::fetchLyrics,
    private val wordSyncUpgradeFetcher: (title: String, artist: String, durationSeconds: Long?) -> WordSyncLookupResult =
        { title, artist, duration -> LrcLyricsService.fetchWordSyncUpgrade(title, artist, duration) },
    private val wordSyncRetryTtlMs: Long = WORD_SYNC_RETRY_TTL_MS
) {
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    val lyrics = MutableStateFlow<LyricsUiState>(LyricsUiState.Idle)
    val related = MutableStateFlow<RelatedUiState>(RelatedUiState.Idle)
    val translationEnabled = MutableStateFlow(false)
    val translating = MutableStateFlow(false)
    val language = MutableStateFlow(java.util.Locale.getDefault().language.ifBlank { "en" })
    private data class Cached<T>(val value: T?, val at: Long)
    private fun <T> cache(limit: Int) = object : LinkedHashMap<String, Cached<T>>(limit, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached<T>>?) = size > limit
    }
    private val lyricsCache = cache<Lyrics>(50)
    private var lyricJob: Job? = null
    private var upgradeJob: Job? = null
    private var relatedJob: Job? = null
    private var translationJob: Job? = null
    private var lyricRevision = 0L
    private var relatedRevision = 0L
    private var sourceId: String? = null
    private var cacheEpoch = LyricsDiskCache.generation
    private var discoveryEpoch = discovery.generation

    private fun invalidateClearedCache() {
        val currentDiscoveryEpoch = discovery.generation
        if (cacheEpoch != LyricsDiskCache.generation) {
            lyricsCache.clear()
            cacheEpoch = LyricsDiskCache.generation
            discoveryEpoch = currentDiscoveryEpoch
            cancel()
        } else if (discoveryEpoch != currentDiscoveryEpoch) {
            discoveryEpoch = currentDiscoveryEpoch
            relatedRevision++
            relatedJob?.cancel()
        }
    }
    private fun <T> Cached<T>.usable() = value != null || clockMs() - at < 300_000

    fun cancel() {
        lyricRevision++; relatedRevision++
        lyricJob?.cancel(); upgradeJob?.cancel(); relatedJob?.cancel(); translationJob?.cancel()
        translating.value = false
    }
    fun onTrackChanged() { cancel(); sourceId = null; lyrics.value = LyricsUiState.Idle; related.value = RelatedUiState.Idle }

    fun fetchLyrics(id: String, track: Track?, force: Boolean = false) {
        invalidateClearedCache()
        lyricJob?.cancel(); upgradeJob?.cancel(); translationJob?.cancel(); translating.value = false
        val request = ++lyricRevision
        val epoch = cacheEpoch
        sourceId = id
        if (!force) lyricsCache[id]?.takeIf { it.usable() }?.let { cached ->
            lyrics.value = cached.value?.let(LyricsUiState::Success) ?: LyricsUiState.Empty
            if (translationEnabled.value) translate()
            cached.value?.let { current ->
                maybeStartWordSyncUpgrade(id, track, current, request, epoch)
            }
            return
        }
        lyrics.value = LyricsUiState.Loading
        lyricJob = scope.launch {
            try {
                var loadedFromDisk = false
                val result = withContext(ioDispatcher) {
                    val saved = if (force) null else disk?.load(id)
                    if (saved != null) {
                        loadedFromDisk = true
                        saved
                    } else {
                        val lookup = runCatching {
                            if (track?.id == id) lyricsFetcher(track.title, track.artist, track.duration) else null
                        }
                        lookup.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                        val lyrics = lookup.getOrNull()
                            ?: if (track?.isDeviceOrigin() == true) null else music.getLyrics(id).getOrThrow()
                        if (lyrics == null) lookup.exceptionOrNull()?.let { throw it }
                        lyrics
                    }
                }?.takeIf { it.text.isNotBlank() }
                ensureActive()
                if (request != lyricRevision || epoch != LyricsDiskCache.generation) return@launch
                lyricsCache[id] = Cached(result, clockMs())
                lyrics.value = result?.let(LyricsUiState::Success) ?: LyricsUiState.Empty
                if (result != null && !loadedFromDisk) {
                    withContext(ioDispatcher) { disk?.save(id, result) }
                }
                if (translationEnabled.value) translate()
                if (loadedFromDisk && result != null) {
                    maybeStartWordSyncUpgrade(id, track, result, request, epoch)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (request == lyricRevision) lyrics.value = LyricsUiState.Error("Unable to load lyrics") }
        }
    }

    private fun isEligibleForWordSyncUpgrade(id: String, track: Track?, current: Lyrics): Boolean {
        if (track?.id != id) return false
        if (current.hasWordSync) return false
        if (current.source != "LRCLIB") return false
        if (!isOnline()) return false
        val checkedAt = current.wordSyncCheckedAt
        return checkedAt == null || wallClockMs() - checkedAt >= wordSyncRetryTtlMs
    }

    private fun maybeStartWordSyncUpgrade(
        id: String,
        track: Track?,
        current: Lyrics,
        request: Long,
        epoch: Long
    ) {
        if (!isEligibleForWordSyncUpgrade(id, track, current) || track == null) return
        upgradeJob?.cancel()
        upgradeJob = scope.launch {
            try {
                val lookup = withContext(ioDispatcher) {
                    wordSyncUpgradeFetcher(track.title, track.artist, track.duration)
                }
                ensureActive()
                if (id != sourceId || request != lyricRevision || epoch != LyricsDiskCache.generation) return@launch
                val latest = (lyrics.value as? LyricsUiState.Success)?.lyrics ?: current
                if (latest.hasWordSync) return@launch
                val checkedAt = wallClockMs()

                when (lookup) {
                    is WordSyncLookupResult.Found -> {
                        val candidate = lookup.lyrics
                        if (!candidate.hasWordSync || candidate.lines.isEmpty()) return@launch
                        val linesMatch = sameLineTexts(latest.lines, candidate.lines)
                        val merged = candidate.copy(
                            lines = if (linesMatch) {
                                candidate.lines.mapIndexed { index, line ->
                                    line.copy(translatedText = latest.lines.getOrNull(index)?.translatedText)
                                }
                            } else {
                                candidate.lines
                            },
                            translatedPlainText = if (linesMatch) latest.translatedPlainText else null,
                            translatedLang = if (linesMatch) latest.translatedLang else null,
                            wordSyncCheckedAt = checkedAt
                        )
                        persistLyrics(id, merged)
                        if (!linesMatch && translationEnabled.value) {
                            translate(force = true)
                        }
                    }
                    WordSyncLookupResult.Unavailable -> {
                        persistLyrics(id, latest.copy(wordSyncCheckedAt = checkedAt))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep cached lyrics untouched and unstamped so a later session can retry.
            }
        }
    }

    private suspend fun persistLyrics(id: String, value: Lyrics) {
        lyricsCache[id] = Cached(value, clockMs())
        lyrics.value = LyricsUiState.Success(value)
        withContext(ioDispatcher) { disk?.save(id, value) }
    }

    private fun sameLineTexts(a: List<LyricLine>, b: List<LyricLine>): Boolean =
        a.size == b.size && a.indices.all { a[it].text == b[it].text }

    private fun mergeTranslationOntoLatest(source: Lyrics, latest: Lyrics, translated: Lyrics): Lyrics? {
        if (latest === source) return translated
        if (!sameLineTexts(source.lines, latest.lines)) return null
        return latest.copy(
            lines = if (latest.lines.isNotEmpty() && translated.lines.size == latest.lines.size) {
                latest.lines.mapIndexed { index, line ->
                    line.copy(translatedText = translated.lines[index].translatedText)
                }
            } else {
                latest.lines
            },
            translatedPlainText = translated.translatedPlainText,
            translatedLang = translated.translatedLang
        )
    }

    fun fetchRelated(id: String, isDeviceLocal: Boolean = false, force: Boolean = false) {
        invalidateClearedCache()
        relatedJob?.cancel()
        val request = ++relatedRevision
        val expectedDiscoveryEpoch = discoveryEpoch
        if (isDeviceLocal || isDeviceUri(id)) {
            related.value = RelatedUiState.Empty
            return
        }
        related.value = RelatedUiState.Loading
        relatedJob = scope.launch {
            try {
                var currentForce = force
                var attempts = 0
                var result: List<BrowseShelf>? = null
                var loopEpoch = expectedDiscoveryEpoch
                while (attempts < 2) {
                    val fetched = discovery.getTrackRelated(id, force = currentForce)
                    ensureActive()
                    if (request != relatedRevision) return@launch
                    val currentGen = discovery.generation
                    if (currentGen != loopEpoch) {
                        loopEpoch = currentGen
                        discoveryEpoch = currentGen
                        currentForce = true
                        attempts++
                        continue
                    }
                    result = fetched.takeIf { it.isNotEmpty() }
                    break
                }
                if (discovery.generation != loopEpoch) return@launch
                related.value = result?.let(RelatedUiState::Success) ?: RelatedUiState.Empty
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (request == relatedRevision) related.value = RelatedUiState.Error("Unable to load related tracks") }
        }
    }

    fun toggleTranslation() {
        translationEnabled.value = !translationEnabled.value
        translationJob?.cancel(); translating.value = false
        if (translationEnabled.value) translate()
    }
    fun setLanguage(lang: String) {
        if (lang == language.value) return
        language.value = lang
        translationJob?.cancel(); translating.value = false
        if (translationEnabled.value) translate(force = true)
    }
    fun translate(force: Boolean = false) {
        translationJob?.cancel(); translating.value = false
        val source = (lyrics.value as? LyricsUiState.Success)?.lyrics ?: return
        val id = sourceId ?: return
        val lang = language.value
        val request = lyricRevision
        val epoch = LyricsDiskCache.generation
        if (!force && source.translatedLang == lang) return
        translationJob = scope.launch {
            translating.value = true
            try {
                val result = withContext(ioDispatcher) { translator.translateLyrics(source, lang) } ?: return@launch
                ensureActive()
                if (id != sourceId || request != lyricRevision || lang != language.value ||
                    !translationEnabled.value || epoch != LyricsDiskCache.generation) return@launch
                val latest = (lyrics.value as? LyricsUiState.Success)?.lyrics ?: source
                val merged = mergeTranslationOntoLatest(source, latest, result) ?: return@launch
                persistLyrics(id, merged)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Original lyrics remain available. */ }
            finally { if (id == sourceId && request == lyricRevision && lang == language.value) translating.value = false }
        }
    }
}

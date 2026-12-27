package com.hypermusic.core.player

import com.hypermusic.core.data.local.dao.DiscoveryCacheDao
import com.hypermusic.core.data.local.entity.DiscoveryCacheEntity
import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.lyrics.LyricsTranslator
import com.hypermusic.core.lyrics.WordSyncLookupResult
import com.hypermusic.core.model.ArtistDetails
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.CollectionDetails
import com.hypermusic.core.model.HomeContinuationData
import com.hypermusic.core.model.HomeData
import com.hypermusic.core.model.LyricLine
import com.hypermusic.core.model.LyricWord
import com.hypermusic.core.model.Lyrics
import com.hypermusic.core.model.SearchFilter
import com.hypermusic.core.model.SearchResults
import com.hypermusic.core.model.SearchSuggestions
import com.hypermusic.core.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerContentRepositoryLyricsTest {

    private class FakeCacheDao : DiscoveryCacheDao {
        private val map = ConcurrentHashMap<String, DiscoveryCacheEntity>()
        override suspend fun getEntry(cacheKey: String) = map[cacheKey]
        override suspend fun upsert(entry: DiscoveryCacheEntity) { map[entry.cacheKey] = entry }
        override suspend fun touch(cacheKey: String, accessedAt: Long) {}
        override suspend fun pruneExpired(beforeMs: Long) {}
        override suspend fun trimToSize(limit: Int) {}
        override suspend fun clearAll() { map.clear() }
    }

    private fun stubMusicService(): MusicService = object : MusicService {
        override suspend fun getHomeFeed(params: String?) = Result.success(HomeData(emptyList(), emptyList()))
        override suspend fun getHomeContinuation(continuationToken: String, visitorData: String?) =
            Result.success(HomeContinuationData(emptyList(), null))
        override suspend fun getStreamUrl(videoId: String, quality: String, extractionType: String) =
            Result.failure<String>(UnsupportedOperationException())
        override suspend fun search(query: String, filter: SearchFilter?) = Result.success(SearchResults(emptyList()))
        override suspend fun getSearchSuggestions(query: String) = Result.success(SearchSuggestions())
        override suspend fun getExplorePage(browseId: String, countryCode: String?) = Result.success(emptyList<BrowseShelf>())
        override suspend fun getAlbumDetails(browseId: String) = Result.failure<CollectionDetails>(UnsupportedOperationException())
        override suspend fun getPlaylistDetails(browseId: String) = Result.failure<CollectionDetails>(UnsupportedOperationException())
        override suspend fun getPodcastDetails(browseId: String) = Result.failure<CollectionDetails>(UnsupportedOperationException())
        override suspend fun getArtistProfile(browseId: String) = Result.failure<ArtistDetails>(UnsupportedOperationException())
        override suspend fun getRadioQueue(videoId: String) = Result.success(emptyList<Track>())
        override suspend fun getLyrics(videoId: String) = Result.success<Lyrics?>(null)
        override suspend fun getRelated(videoId: String) = Result.success(emptyList<BrowseShelf>())
    }

    private fun sampleTrack(id: String = "tr1") = Track(id = id, title = "Song", artist = "Artist", duration = 200L)

    private fun lineSynced(checkedAt: Long? = null, translatedLang: String? = null, translated: String? = null) = Lyrics(
        text = "Hello world\nGoodbye world",
        source = "LRCLIB",
        isSynced = true,
        hasWordSync = false,
        wordSyncCheckedAt = checkedAt,
        translatedLang = translatedLang,
        translatedPlainText = translated,
        lines = listOf(
            LyricLine(1000L, "Hello world", translatedText = if (translated != null) "Hola mundo" else null),
            LyricLine(3000L, "Goodbye world", translatedText = if (translated != null) "Adios mundo" else null)
        )
    )

    private fun wordSynced(firstLineText: String = "Hello world") = Lyrics(
        text = "$firstLineText\nGoodbye world",
        source = "LRCLIB",
        isSynced = true,
        hasWordSync = true,
        wordSyncCheckedAt = 100L,
        lines = listOf(
            LyricLine(
                timeMs = 1000L,
                text = firstLineText,
                words = listOf(LyricWord("Hello ", 1000L), LyricWord("world", 1500L))
            ),
            LyricLine(
                timeMs = 3000L,
                text = "Goodbye world",
                words = listOf(LyricWord("Goodbye ", 3000L), LyricWord("world", 3500L))
            )
        )
    )

    @Test
    fun memoryHitTriggersEligibleUpgradePreservesMatchingTranslationsAndRespectsTtl() = runBlocking {
        var nowWallMs = 10_000L
        var online = true
        val upgradeCalls = AtomicInteger(0)
        var upgradeBehavior: () -> WordSyncLookupResult = { WordSyncLookupResult.Unavailable }

        val discovery = DiscoveryRepository.forTesting(stubMusicService(), FakeCacheDao()) {
            DiscoveryRepository.LocaleSnapshot("en", "IN", true)
        }
        val repo = PlayerContentRepository(
            music = stubMusicService(),
            disk = null,
            translator = LyricsTranslator { l, _ -> l },
            discovery = discovery,
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
            clockMs = { 1_000L },
            wallClockMs = { nowWallMs },
            isOnline = { online },
            lyricsFetcher = { _, _, _ -> lineSynced(checkedAt = null, translatedLang = "es", translated = "Hola mundo\nAdios mundo") },
            wordSyncUpgradeFetcher = { _, _, _ ->
                upgradeCalls.incrementAndGet()
                upgradeBehavior()
            },
            wordSyncRetryTtlMs = 7_000L
        )

        val track = sampleTrack()
        repo.fetchLyrics(track.id, track)
        assertEquals(0, upgradeCalls.get())

        online = false
        repo.fetchLyrics(track.id, track)
        assertEquals(0, upgradeCalls.get())

        online = true
        repo.fetchLyrics(track.id, track)
        assertEquals(1, upgradeCalls.get())
        val stamped = (repo.lyrics.value as LyricsUiState.Success).lyrics
        assertFalse(stamped.hasWordSync)
        assertEquals(10_000L, stamped.wordSyncCheckedAt)
        assertEquals("Hola mundo", stamped.lines[0].translatedText)

        nowWallMs = 15_000L
        repo.fetchLyrics(track.id, track)
        assertEquals(1, upgradeCalls.get())

        nowWallMs = 18_000L
        upgradeBehavior = { throw IOException("network down") }
        repo.fetchLyrics(track.id, track)
        assertEquals(2, upgradeCalls.get())
        assertEquals(10_000L, (repo.lyrics.value as LyricsUiState.Success).lyrics.wordSyncCheckedAt)

        upgradeBehavior = { WordSyncLookupResult.Found(wordSynced()) }
        repo.fetchLyrics(track.id, track)
        assertEquals(3, upgradeCalls.get())
        val upgraded = (repo.lyrics.value as LyricsUiState.Success).lyrics
        assertTrue(upgraded.hasWordSync)
        assertEquals("Hola mundo", upgraded.lines[0].translatedText)
        assertEquals("es", upgraded.translatedLang)
        assertEquals(18_000L, upgraded.wordSyncCheckedAt)
    }

    @Test
    fun upgradeDoesNotClobberMidFlightTranslationAndPreservesWordSync() = runBlocking {
        val upgradeGate = CompletableDeferred<WordSyncLookupResult>()
        val translateGate = CompletableDeferred<Lyrics?>()

        val discovery = DiscoveryRepository.forTesting(stubMusicService(), FakeCacheDao()) {
            DiscoveryRepository.LocaleSnapshot("en", "IN", true)
        }
        val repo = PlayerContentRepository(
            music = stubMusicService(),
            disk = null,
            translator = LyricsTranslator { source, lang ->
                val result = translateGate.await()
                result ?: source.copy(translatedLang = lang)
            },
            discovery = discovery,
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Default,
            clockMs = { 1_000L },
            wallClockMs = { 50_000L },
            isOnline = { true },
            lyricsFetcher = { _, _, _ -> lineSynced(checkedAt = null) },
            wordSyncUpgradeFetcher = { _, _, _ ->
                runBlocking { upgradeGate.await() }
            },
            wordSyncRetryTtlMs = 1_000L
        )

        val track = sampleTrack()
        repo.fetchLyrics(track.id, track)
        withTimeout(2_000) {
            while (repo.lyrics.value !is LyricsUiState.Success) delay(10)
        }
        repo.setLanguage("en")
        repo.toggleTranslation()
        repo.fetchLyrics(track.id, track)

        upgradeGate.complete(WordSyncLookupResult.Found(wordSynced()))
        withTimeout(2_000) {
            while (!(repo.lyrics.value as LyricsUiState.Success).lyrics.hasWordSync) delay(10)
        }

        val translatedOld = lineSynced(translatedLang = "en", translated = "Hello translated\nGoodbye translated")
        translateGate.complete(translatedOld)
        withTimeout(2_000) {
            while ((repo.lyrics.value as LyricsUiState.Success).lyrics.translatedLang != "en") delay(10)
        }

        val finalLyrics = (repo.lyrics.value as LyricsUiState.Success).lyrics
        assertTrue(finalLyrics.hasWordSync)
        assertTrue(finalLyrics.lines[0].words.isNotEmpty())
        assertEquals("Hola mundo", finalLyrics.lines[0].translatedText)
        assertEquals("en", finalLyrics.translatedLang)
    }

    @Test
    fun upgradeWithMismatchedTextDropsStaleTranslation() = runBlocking {
        val discovery = DiscoveryRepository.forTesting(stubMusicService(), FakeCacheDao()) {
            DiscoveryRepository.LocaleSnapshot("en", "IN", true)
        }
        val repo = PlayerContentRepository(
            music = stubMusicService(),
            disk = null,
            translator = LyricsTranslator { l, _ -> l },
            discovery = discovery,
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Unconfined,
            clockMs = { 1_000L },
            wallClockMs = { 50_000L },
            isOnline = { true },
            lyricsFetcher = { _, _, _ -> lineSynced(checkedAt = null, translatedLang = "es", translated = "Hola mundo\nAdios mundo") },
            wordSyncUpgradeFetcher = { _, _, _ -> WordSyncLookupResult.Found(wordSynced(firstLineText = "Different line")) },
            wordSyncRetryTtlMs = 1_000L
        )

        val track = sampleTrack()
        repo.fetchLyrics(track.id, track)
        repo.fetchLyrics(track.id, track)

        val upgraded = (repo.lyrics.value as LyricsUiState.Success).lyrics
        assertTrue(upgraded.hasWordSync)
        assertNull(upgraded.translatedLang)
        assertNull(upgraded.translatedPlainText)
        assertNull(upgraded.lines[0].translatedText)
    }

    @Test
    fun cancellingOverlayStopsInFlightUpgradeFromWritingStaleState() = runBlocking {
        val upgradeStarted = CompletableDeferred<Unit>()
        val upgradeGate = CompletableDeferred<WordSyncLookupResult>()

        val discovery = DiscoveryRepository.forTesting(stubMusicService(), FakeCacheDao()) {
            DiscoveryRepository.LocaleSnapshot("en", "IN", true)
        }
        val repo = PlayerContentRepository(
            music = stubMusicService(),
            disk = null,
            translator = LyricsTranslator { l, _ -> l },
            discovery = discovery,
            mainDispatcher = Dispatchers.Unconfined,
            ioDispatcher = Dispatchers.Default,
            clockMs = { 1_000L },
            wallClockMs = { 50_000L },
            isOnline = { true },
            lyricsFetcher = { _, _, _ -> lineSynced(checkedAt = null) },
            wordSyncUpgradeFetcher = { _, _, _ ->
                upgradeStarted.complete(Unit)
                runBlocking { upgradeGate.await() }
            },
            wordSyncRetryTtlMs = 1_000L
        )

        val track = sampleTrack()
        repo.fetchLyrics(track.id, track)
        withTimeout(2_000) {
            while (repo.lyrics.value !is LyricsUiState.Success) delay(10)
        }
        repo.fetchLyrics(track.id, track)
        withTimeout(2_000) { upgradeStarted.await() }

        repo.cancel()
        upgradeGate.complete(WordSyncLookupResult.Found(wordSynced()))
        delay(50)

        val current = (repo.lyrics.value as LyricsUiState.Success).lyrics
        assertFalse(current.hasWordSync)
        assertNull(current.wordSyncCheckedAt)
    }
}

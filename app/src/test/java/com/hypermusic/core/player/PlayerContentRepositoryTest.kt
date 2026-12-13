package com.hypermusic.core.player

import com.hypermusic.core.data.local.dao.DiscoveryCacheDao
import com.hypermusic.core.data.local.entity.DiscoveryCacheEntity
import com.hypermusic.core.data.repository.DiscoveryRepository
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.lyrics.LyricsTranslator
import com.hypermusic.core.model.ArtistDetails
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.CollectionDetails
import com.hypermusic.core.model.HomeContinuationData
import com.hypermusic.core.model.HomeData
import com.hypermusic.core.model.Lyrics
import com.hypermusic.core.model.SearchSuggestions
import com.hypermusic.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class PlayerContentRepositoryTest {

    private class FakeCacheDao : DiscoveryCacheDao {
        private val map = ConcurrentHashMap<String, DiscoveryCacheEntity>()
        override suspend fun getEntry(cacheKey: String) = map[cacheKey]
        override suspend fun upsert(entry: DiscoveryCacheEntity) { map[entry.cacheKey] = entry }
        override suspend fun touch(cacheKey: String, accessedAt: Long) {
            map[cacheKey]?.let { map[cacheKey] = it.copy(accessedAt = accessedAt) }
        }
        override suspend fun pruneExpired(beforeMs: Long) { map.entries.removeIf { it.value.updatedAt < beforeMs } }
        override suspend fun trimToSize(limit: Int) {}
        override suspend fun clearAll() { map.clear() }
    }

    private suspend fun awaitLoaded(repo: PlayerContentRepository): RelatedUiState {
        withTimeout(2_000) {
            while (repo.related.value is RelatedUiState.Loading || repo.related.value is RelatedUiState.Idle) {
                delay(10)
            }
        }
        return repo.related.value
    }

    private suspend fun awaitLyrics(repo: PlayerContentRepository): LyricsUiState {
        withTimeout(2_000) {
            while (repo.lyrics.value is LyricsUiState.Loading || repo.lyrics.value is LyricsUiState.Idle) {
                delay(10)
            }
        }
        return repo.lyrics.value
    }

    @Test
    fun relatedObeysExplicitAndLanguagePolicyChangesAndClearCache() = runBlocking {
        var locale = DiscoveryRepository.LocaleSnapshot("en", "IN", allowExplicit = true)
        val relatedCalls = AtomicInteger(0)
        val lyricsCalls = AtomicInteger(0)

        val music = object : MusicService {
            override suspend fun getHomeFeed(params: String?) = Result.success(HomeData(emptyList(), emptyList()))
            override suspend fun getHomeContinuation(continuationToken: String, visitorData: String?) =
                Result.success(HomeContinuationData(emptyList(), null))
            override suspend fun getStreamUrl(videoId: String, quality: String, extractionType: String) =
                Result.failure<String>(UnsupportedOperationException())
            override suspend fun search(query: String, filter: com.hypermusic.core.model.SearchFilter?) =
            Result.success(com.hypermusic.core.model.SearchResults(emptyList()))
            override suspend fun getSearchSuggestions(query: String) = Result.success(SearchSuggestions())
            override suspend fun getExplorePage(browseId: String, countryCode: String?) = Result.success(emptyList<BrowseShelf>())
            override suspend fun getAlbumDetails(browseId: String) = Result.failure<CollectionDetails>(UnsupportedOperationException())
            override suspend fun getPlaylistDetails(browseId: String) = Result.failure<CollectionDetails>(UnsupportedOperationException())
            override suspend fun getPodcastDetails(browseId: String) = Result.failure<CollectionDetails>(UnsupportedOperationException())
            override suspend fun getArtistProfile(browseId: String) = Result.failure<ArtistDetails>(UnsupportedOperationException())
            override suspend fun getRadioQueue(videoId: String) = Result.success(emptyList<Track>())
            override suspend fun getLyrics(videoId: String): Result<Lyrics?> {
                lyricsCalls.incrementAndGet()
                return Result.success(Lyrics(text = "Line 1"))
            }
            override suspend fun getRelated(videoId: String): Result<List<BrowseShelf>> {
                relatedCalls.incrementAndGet()
                return Result.success(
                    listOf(
                        BrowseShelf(
                            id = "rel_${locale.hl}",
                            title = if (locale.hl == "hi") "मिलते-जुलते" else "Related",
                            items = listOf(
                                Track("clean_1", title = "Clean", artist = "A", isExplicitContent = false),
                                Track("exp_1", title = "Explicit", artist = "A", isExplicitContent = true)
                            )
                        )
                    )
                )
            }
        }

        val discovery = DiscoveryRepository.forTesting(music, FakeCacheDao()) { locale }
        val repo = PlayerContentRepository(
            music = music,
            disk = null,
            translator = LyricsTranslator { lyrics, _ -> lyrics },
            discovery = discovery,
            mainDispatcher = Dispatchers.Unconfined,
            clockMs = { 1_000L }
        )

        repo.fetchLyrics("tr1", track = null)
        assertTrue(awaitLyrics(repo) is LyricsUiState.Success)

        repo.fetchRelated("tr1")
        val first = awaitLoaded(repo) as RelatedUiState.Success
        assertEquals(listOf("clean_1", "exp_1"), first.shelves.first().items.map { it.id })

        locale = DiscoveryRepository.LocaleSnapshot("en", "IN", allowExplicit = false)
        repo.fetchRelated("tr1")
        val restricted = awaitLoaded(repo) as RelatedUiState.Success
        assertEquals(listOf("clean_1"), restricted.shelves.first().items.map { it.id })

        locale = DiscoveryRepository.LocaleSnapshot("hi", "IN", allowExplicit = false)
        repo.fetchRelated("tr1")
        val localized = awaitLoaded(repo) as RelatedUiState.Success
        assertEquals("मिलते-जुलते", localized.shelves.first().title)

        val beforeClearCount = relatedCalls.get()
        discovery.clearCache()
        repo.fetchRelated("tr1")
        awaitLoaded(repo)
        assertTrue(relatedCalls.get() > beforeClearCount)

        repo.fetchLyrics("tr1", track = null)
        assertEquals(1, lyricsCalls.get())
    }
}

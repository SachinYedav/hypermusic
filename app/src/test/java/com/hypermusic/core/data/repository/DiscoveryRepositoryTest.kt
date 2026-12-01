package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.DiscoveryCacheDao
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.DiscoveryCacheEntity
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.ArtistDetails
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.CollectionDetails
import com.hypermusic.core.model.HomeContinuationData
import com.hypermusic.core.model.HomeData
import com.hypermusic.core.model.Lyrics
import com.hypermusic.core.model.SearchSuggestions
import com.hypermusic.core.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class DiscoveryRepositoryTest {

    private class InMemoryDiscoveryCacheDao : DiscoveryCacheDao {
        val entries = ConcurrentHashMap<String, DiscoveryCacheEntity>()
        val touchCount = AtomicInteger(0)

        override suspend fun getEntry(cacheKey: String): DiscoveryCacheEntity? = entries[cacheKey]

        override suspend fun upsert(entry: DiscoveryCacheEntity) {
            entries[entry.cacheKey] = entry
        }

        override suspend fun touch(cacheKey: String, accessedAt: Long) {
            touchCount.incrementAndGet()
            entries[cacheKey]?.let { entries[cacheKey] = it.copy(accessedAt = accessedAt) }
        }

        override suspend fun pruneExpired(beforeMs: Long) {
            entries.entries.removeIf { it.value.updatedAt < beforeMs }
        }

        override suspend fun trimToSize(limit: Int) {
            if (entries.size <= limit) return
            entries.values.sortedByDescending { it.accessedAt }
                .drop(limit)
                .forEach { entries.remove(it.cacheKey) }
        }

        override suspend fun clearAll() {
            entries.clear()
        }
    }

    private open class FakeMusicService : MusicService {
        override suspend fun getHomeFeed(params: String?) = Result.success(HomeData(emptyList(), emptyList()))
        override suspend fun getHomeContinuation(continuationToken: String, visitorData: String?) =
            Result.success(HomeContinuationData(emptyList(), null))
        override suspend fun getStreamUrl(videoId: String, quality: String, extractionType: String) =
            Result.failure<String>(UnsupportedOperationException())
        override suspend fun search(query: String) = Result.success(emptyList<Track>())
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

    private fun song(id: String, artistId: String = "UC_artist000001", explicit: Boolean = false) = Track(
        id = id,
        title = "Title $id",
        artist = "Artist",
        trackType = "song",
        isExplicitContent = explicit,
        artists = listOf(ArtistInfo(artistId, "Artist"))
    )

    private fun albumShelf(id: String, prefix: String) = BrowseShelf(
        id = id,
        title = "Albums",
        items = listOf(
            Track(id = "${prefix}1", title = "A1", artist = "Artist", trackType = "album"),
            Track(id = "${prefix}2", title = "A2", artist = "Artist", trackType = "album"),
            Track(id = "${prefix}3", title = "A3", artist = "Artist", trackType = "album")
        )
    )

    private fun relatedShelf(prefix: String) = listOf(
        BrowseShelf(
            id = "rel",
            title = "You might also like",
            items = listOf(
                song("${prefix}1", "UC_r1000000001"),
                song("${prefix}2", "UC_r2000000002"),
                song("${prefix}3", "UC_r3000000003"),
                song("${prefix}4", "UC_r4000000004")
            )
        )
    )

    @Test
    fun clearingCacheRejectsInFlightFetchAndFailureCooldownWrites() = runBlocking {
        val dao = InMemoryDiscoveryCacheDao()
        val fetchStarted = CompletableDeferred<Unit>()
        val releaseFetch = CompletableDeferred<Unit>()
        val failStarted = CompletableDeferred<Unit>()
        val releaseFail = CompletableDeferred<Unit>()

        val music = object : FakeMusicService() {
            override suspend fun getRelated(videoId: String): Result<List<BrowseShelf>> {
                if (videoId == "v_success") {
                    fetchStarted.complete(Unit)
                    releaseFetch.await()
                    return Result.success(relatedShelf("ok"))
                }
                failStarted.complete(Unit)
                releaseFail.await()
                return Result.failure(RuntimeException("boom"))
            }
        }
        val repo = DiscoveryRepository.forTesting(music, dao) { DiscoveryRepository.LocaleSnapshot("en", "IN", true) }

        val successJob = async { repo.getTrackRelated("v_success") }
        withTimeout(2_000) { fetchStarted.await() }
        repo.clearCache()
        releaseFetch.complete(Unit)
        successJob.await()
        assertTrue(dao.entries.isEmpty())

        val failureJob = async { runCatching { repo.getTrackRelated("v_fail") } }
        withTimeout(2_000) { failStarted.await() }
        repo.clearCache()
        releaseFail.complete(Unit)
        failureJob.await()
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun fallbackPrefersCachedAlternativesBeforeExtraNetworkCallsAndHonorsBudget() = runBlocking {
        val dao = InMemoryDiscoveryCacheDao()
        val fetchedTracks = mutableListOf<String>()
        val fetchedArtists = mutableListOf<String>()

        val music = object : FakeMusicService() {
            override suspend fun getRelated(videoId: String): Result<List<BrowseShelf>> {
                fetchedTracks.add(videoId)
                return when (videoId) {
                    "t_cached" -> Result.success(relatedShelf("cached"))
                    else -> Result.success(emptyList())
                }
            }

            override suspend fun getArtistProfile(browseId: String): Result<ArtistDetails> {
                fetchedArtists.add(browseId)
                return when (browseId) {
                    "UC_a3_00000003" -> Result.success(
                        ArtistDetails("Artist 3", "", "https://img/a3.jpg", listOf(albumShelf("alb3", "a3")))
                    )
                    else -> Result.failure(RuntimeException("network unavailable"))
                }
            }
        }
        val repo = DiscoveryRepository.forTesting(music, dao) { DiscoveryRepository.LocaleSnapshot("en", "IN", true) }

        repo.getTrackRelated("t_cached")
        repo.getArtistProfileCached("UC_a3_00000003", "Artist 3")
        fetchedTracks.clear()
        fetchedArtists.clear()

        val now = System.currentTimeMillis()
        val trackSignals = listOf(
            TrackSignal(song("t_empty_top"), "UC_a1_00000001", 10, now, 600_000L, true),
            TrackSignal(song("t_uncached_mid"), "UC_a2_00000002", 8, now - 10_000L, 400_000L, true),
            TrackSignal(song("t_cached"), "UC_a3_00000003", 6, now - 20_000L, 300_000L, false)
        )
        val artists = listOf(
            ArtistEntity("UC_a1_00000001", "Artist 1", savedAt = now),
            ArtistEntity("UC_a2_00000002", "Artist 2", savedAt = now - 10_000L),
            ArtistEntity("UC_a3_00000003", "Artist 3", savedAt = now - 20_000L)
        )

        val shelves = repo.refreshHomeDiscoveryShelves(
            trackSignals = trackSignals,
            likedTracks = emptyList(),
            followedArtists = artists,
            recentCollections = emptyList(),
            playAgainIds = emptySet()
        )

        assertEquals(listOf("home_seed_track:t_cached", "home_seed_artist_primary:UC_a3_00000003"), shelves.map { it.id })
        assertEquals(listOf("t_empty_top"), fetchedTracks)
        assertTrue("UC_a3_00000003" !in fetchedArtists)
        assertTrue(fetchedTracks.size + fetchedArtists.size <= DiscoveryRepository.MAX_DISCOVERY_NETWORK_FETCHES_PER_REFRESH)
    }

    @Test
    fun sharedNetworkBudgetCapsTotalFetchesWhenAllSeedsFail() = runBlocking {
        val dao = InMemoryDiscoveryCacheDao()
        val totalCalls = AtomicInteger(0)

        val music = object : FakeMusicService() {
            override suspend fun getRelated(videoId: String): Result<List<BrowseShelf>> {
                totalCalls.incrementAndGet()
                return Result.failure(RuntimeException("offline"))
            }

            override suspend fun getArtistProfile(browseId: String): Result<ArtistDetails> {
                totalCalls.incrementAndGet()
                return Result.failure(RuntimeException("offline"))
            }
        }
        val repo = DiscoveryRepository.forTesting(music, dao) { DiscoveryRepository.LocaleSnapshot("en", "IN", true) }
        val now = System.currentTimeMillis()
        val trackSignals = (1..5).map { idx ->
            TrackSignal(song("t_$idx", "UC_art_0000000$idx"), "UC_art_0000000$idx", 10 - idx, now - idx * 1000L, 500_000L, true)
        }
        val artists = (1..5).map { idx ->
            ArtistEntity("UC_art_0000000$idx", "Artist $idx", savedAt = now - idx * 1000L)
        }

        val shelves = repo.refreshHomeDiscoveryShelves(
            trackSignals = trackSignals,
            likedTracks = emptyList(),
            followedArtists = artists,
            recentCollections = emptyList(),
            playAgainIds = emptySet()
        )

        assertTrue(shelves.isEmpty())
        assertEquals(DiscoveryRepository.MAX_DISCOVERY_NETWORK_FETCHES_PER_REFRESH, totalCalls.get())
    }

    @Test
    fun touchWritesAreThrottledForRecentCacheHits() = runBlocking {
        val dao = InMemoryDiscoveryCacheDao()
        val calls = AtomicInteger(0)
        val music = object : FakeMusicService() {
            override suspend fun getRelated(videoId: String): Result<List<BrowseShelf>> {
                calls.incrementAndGet()
                return Result.success(relatedShelf("t"))
            }
        }
        val repo = DiscoveryRepository.forTesting(music, dao) { DiscoveryRepository.LocaleSnapshot("en", "IN", true) }

        repo.getTrackRelated("v1")
        repo.getTrackRelated("v1")
        repo.getTrackRelated("v1")

        assertEquals(1, calls.get())
        assertEquals(0, dao.touchCount.get())
    }

    @Test
    fun failedForcedRefreshPreservesValidCacheAndDbWriteFailureDoesNotFailFetch() = runBlocking {
        val dao = InMemoryDiscoveryCacheDao()
        var failNetwork = false
        val music = object : FakeMusicService() {
            override suspend fun getRelated(videoId: String): Result<List<BrowseShelf>> {
                return if (failNetwork) {
                    Result.failure(RuntimeException("offline"))
                } else {
                    Result.success(relatedShelf("ok"))
                }
            }
        }
        val repo = DiscoveryRepository.forTesting(music, dao) { DiscoveryRepository.LocaleSnapshot("en", "IN", true) }
        val now = System.currentTimeMillis()
        val trackSignals = listOf(
            TrackSignal(song("seed_ok"), "UC_a1_00000001", 10, now, 600_000L, true)
        )

        val initial = repo.refreshHomeDiscoveryShelves(trackSignals, emptyList(), emptyList(), emptyList(), emptySet())
        assertEquals(1, initial.size)

        failNetwork = true
        val offlineForced = repo.refreshHomeDiscoveryShelves(
            trackSignals, emptyList(), emptyList(), emptyList(), emptySet(), force = true
        )
        assertEquals(listOf("home_seed_track:seed_ok"), offlineForced.map { it.id })
        val entry = dao.getEntry("track|seed_ok|en|IN|true")
        assertTrue(entry != null && !entry.isFailure && entry.payloadJson.isNotBlank())

        val failingUpsertDao = object : DiscoveryCacheDao {
            override suspend fun getEntry(cacheKey: String): DiscoveryCacheEntity? = null
            override suspend fun upsert(entry: DiscoveryCacheEntity) { error("disk full") }
            override suspend fun touch(cacheKey: String, accessedAt: Long) {}
            override suspend fun pruneExpired(beforeMs: Long) {}
            override suspend fun trimToSize(limit: Int) {}
            override suspend fun clearAll() {}
        }
        val repoWithBadDisk = DiscoveryRepository.forTesting(
            object : FakeMusicService() {
                override suspend fun getRelated(videoId: String) = Result.success(relatedShelf("net"))
            },
            failingUpsertDao
        ) { DiscoveryRepository.LocaleSnapshot("en", "IN", true) }

        val liveResult = repoWithBadDisk.getTrackRelated("v_net")
        assertEquals(1, liveResult.size)
        assertEquals("rel", liveResult.first().id)
    }
}

package com.hypermusic.feature.home

import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.FilterChip
import com.hypermusic.core.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedReducerTest {

    private val localShelf = BrowseShelf(
        id = "local_speed_dial",
        title = "Speed dial",
        items = listOf(Track("t1", title = "Song", artist = "Artist"))
    )
    private val discoveryShelf = BrowseShelf(
        id = "home_seed_track:t1",
        title = "More like Song",
        items = listOf(Track("t2", title = "Song 2", artist = "Artist 2"))
    )
    private val jumpBackIn = localShelf.copy(id = "local_jump_back_in")
    private val libraryBanners = localShelf.copy(id = "local_library_banners")
    private val keepListening = localShelf.copy(id = "local_keep_listening")
    private val shows = localShelf.copy(id = "local_podcast_shows")
    private val mixes = discoveryShelf.copy(id = "home_mixed_for_you")
    private val discover = discoveryShelf.copy(id = "home_daily_discover")
    private val primaryArtist = discoveryShelf.copy(id = "home_seed_artist_primary:a1")
    private val secondaryArtist = discoveryShelf.copy(id = "home_seed_artist_secondary:a2")
    private val favoriteArtists = localShelf.copy(id = "local_favorite_artists")

    private fun remoteShelves(count: Int) = (1..count).map { localShelf.copy(id = "remote_$it") }

    private fun merged(
        state: HomeUiState.Success,
        local: List<BrowseShelf>,
        discovery: List<BrowseShelf> = emptyList()
    ) = HomeViewModel.reducePersonalizedState(state, null, null, local, discovery) as HomeUiState.Success

    @Test
    fun offlineErrorRecoversIntoSuccessAndPreservesCachedBackdropUrl() {
        val cachedDefault = HomeUiState.Success(
            remoteShelves = emptyList(),
            chips = listOf(FilterChip("Workout", "workout_params")),
            headerBackdropUrl = "https://lh3.googleusercontent.com/backdrop=w1500-h844-l90-rj"
        )
        val next = HomeViewModel.reducePersonalizedState(
            currentState = HomeUiState.Error("No connection"),
            requestedChip = null,
            cachedDefaultState = cachedDefault,
            localShelves = listOf(localShelf),
            discoveryShelves = listOf(discoveryShelf)
        )

        assertTrue(next is HomeUiState.Success)
        val success = next as HomeUiState.Success
        assertEquals(listOf("local_speed_dial", "home_seed_track:t1"), success.shelves.map { it.id })
        assertEquals("https://lh3.googleusercontent.com/backdrop=w1500-h844-l90-rj", success.headerBackdropUrl)
        assertTrue(success.isExhausted)
    }

    @Test
    fun localUpdatesPreserveInitialLoaderAndFilteredFeed() {
        val loadingNext = HomeViewModel.reducePersonalizedState(
            currentState = HomeUiState.Loading,
            requestedChip = null,
            cachedDefaultState = null,
            localShelves = listOf(localShelf),
            discoveryShelves = listOf(discoveryShelf)
        )
        assertEquals(HomeUiState.Loading, loadingNext)

        val chip = FilterChip("Podcasts", "podcasts_param")
        val chipState = HomeUiState.Success(
            remoteShelves = listOf(BrowseShelf("remote_pod", "Top podcasts", items = listOf(Track("p1", title = "Show", artist = "Host")))),
            chips = listOf(chip),
            headerBackdropUrl = "https://lh3.googleusercontent.com/podcasts=w1500-h844-l90-rj",
            activeChip = chip
        )
        val chipResult = HomeViewModel.reducePersonalizedState(
            currentState = chipState,
            requestedChip = chip,
            cachedDefaultState = null,
            localShelves = listOf(localShelf),
            discoveryShelves = listOf(discoveryShelf)
        )
        assertEquals(chipState, chipResult)
    }

    @Test
    fun personalizedMergeOnDefaultSuccessPreservesBackdropUrl() {
        val initial = HomeUiState.Success(
            remoteShelves = listOf(BrowseShelf("remote_1", "Quick picks", items = listOf(Track("r1", title = "Hit", artist = "Artist")))),
            chips = emptyList(),
            headerBackdropUrl = "https://lh3.googleusercontent.com/default=w1500-h844-l90-rj",
            activeChip = null
        )
        val merged = HomeViewModel.reducePersonalizedState(
            currentState = initial,
            requestedChip = null,
            cachedDefaultState = null,
            localShelves = listOf(localShelf),
            discoveryShelves = emptyList()
        )

        assertTrue(merged is HomeUiState.Success)
        val success = merged as HomeUiState.Success
        assertEquals("https://lh3.googleusercontent.com/default=w1500-h844-l90-rj", success.headerBackdropUrl)
        assertEquals(listOf("local_speed_dial", "remote_1"), success.shelves.map { it.id })
    }

    @Test
    fun shortPagesShowRemainingPersonalizedShelvesAndNewRemoteShelvesFillIn() {
        val remote = remoteShelves(7)
        val firstPage = HomeUiState.Success(remoteShelves = remote.take(1), chips = emptyList(), continuationToken = "page2")
        val local = listOf(localShelf, jumpBackIn, libraryBanners, keepListening)
        val discovery = listOf(discover)
        val firstVisible = listOf(localShelf, remote.first(), discover, libraryBanners, jumpBackIn, keepListening)
        assertEquals(firstVisible, merged(firstPage, local, discovery).shelves)

        val nextPage = firstPage.copy(remoteShelves = HomeViewModel.appendShelves(firstPage.remoteShelves, remote))
        assertEquals(
            listOf(localShelf, remote[0], discover, remote[1], libraryBanners, remote[2],
                jumpBackIn, remote[3], keepListening, remote[4], remote[5], remote[6]),
            merged(nextPage, local, discovery).shelves
        )

        val noRemoteYet = HomeUiState.Success(remoteShelves = emptyList(), chips = emptyList(), continuationToken = "page2")
        assertEquals(listOf(localShelf, discover, libraryBanners, jumpBackIn, keepListening), merged(noRemoteYet, local, discovery).shelves)
    }

    @Test
    fun speedDialLeadsPersonalizedShelvesAndUpdatesPinnedIdsWhenItemsStaySame() {
        val speedDial = BrowseShelf(
            id = "local_speed_dial",
            title = "Speed dial",
            type = "speed_dial",
            items = listOf(Track("t1", title = "Song", artist = "Artist"))
        )
        val remote = remoteShelves(2)
        val initial = HomeUiState.Success(remoteShelves = remote, chips = emptyList())
        val first = HomeViewModel.reducePersonalizedState(
            currentState = initial,
            requestedChip = null,
            cachedDefaultState = null,
            localShelves = listOf(speedDial, jumpBackIn),
            discoveryShelves = emptyList(),
            speedDialPinnedIds = emptySet()
        ) as HomeUiState.Success

        assertEquals(listOf("local_speed_dial", "remote_1", "local_jump_back_in", "remote_2"), first.shelves.map { it.id })
        assertTrue(first.speedDialPinnedIds.isEmpty())

        val pinned = HomeViewModel.reducePersonalizedState(
            currentState = first,
            requestedChip = null,
            cachedDefaultState = null,
            localShelves = listOf(speedDial, jumpBackIn),
            discoveryShelves = emptyList(),
            speedDialPinnedIds = setOf("t1")
        ) as HomeUiState.Success

        assertEquals(setOf("t1"), pinned.speedDialPinnedIds)
    }

    @Test
    fun defaultHomeAlternatesInPriorityOrderThenShowsRemainingRemoteShelves() {
        val remote = remoteShelves(17)
        val state = HomeUiState.Success(remoteShelves = remote, chips = emptyList(), continuationToken = "page2")
        val local = listOf(favoriteArtists, localShelf, shows, keepListening, libraryBanners, jumpBackIn)
        val discovery = listOf(discover, secondaryArtist, mixes, discoveryShelf, primaryArtist)

        val expected = listOf(
            localShelf, remote[0], discover, remote[1], discoveryShelf, remote[2], primaryArtist,
            remote[3], mixes, remote[4], secondaryArtist, remote[5], libraryBanners, remote[6],
            jumpBackIn, remote[7], favoriteArtists, remote[8], keepListening, remote[9], shows, remote[10]
        ) + remote.drop(11)
        assertEquals(expected, merged(state, local, discovery).shelves)
        assertEquals(
            expected,
            merged(state.copy(continuationToken = null, isExhausted = true), local, discovery).shelves
        )
    }

    @Test
    fun missingPersonalizedShelvesLeaveNoGapsBeforeRemoteShelves() {
        val remote = remoteShelves(2)
        val state = HomeUiState.Success(remoteShelves = remote, chips = emptyList(), continuationToken = "next")
        assertEquals(remote, merged(state, emptyList()).shelves)
        assertEquals(listOf(discover) + remote, merged(state, emptyList(), listOf(discover)).shelves)
    }

    @Test
    fun continuationFailureAndRetryKeepPreviouslyVisibleShelvesInPlace() {
        val remote = remoteShelves(7)
        val local = listOf(localShelf, libraryBanners, shows, favoriteArtists)
        val discovery = listOf(primaryArtist, discoveryShelf, secondaryArtist, discover)
        val current = HomeUiState.Success(remoteShelves = remote.take(3), chips = emptyList(), continuationToken = "retry")
        val failed = current.copy(continuationError = true, continuationFailedAfter = current.remoteShelves.size)
        val firstVisible = listOf(localShelf, remote[0], discover, remote[1], discoveryShelf, remote[2], primaryArtist)
        val expected = firstVisible + listOf(secondaryArtist, libraryBanners, favoriteArtists, shows)
        assertEquals(expected, merged(current, local, discovery).shelves)
        val failedVisible = merged(failed, local, discovery)
        assertEquals(expected, failedVisible.shelves)
        assertEquals("retry", failedVisible.continuationToken)
        assertTrue(failedVisible.continuationError)

        val retrying = failed.copy(isLoadingMore = true, continuationError = false)
        assertEquals(expected, merged(retrying, local, discovery).shelves)
        val recovered = retrying.copy(remoteShelves = remote, continuationToken = "next", isLoadingMore = false)
        assertEquals(expected + remote.drop(3), merged(recovered, local, discovery).shelves)
        val recoveredAndExhausted = recovered.copy(continuationToken = null, isExhausted = true)
        assertEquals(expected + remote.drop(3), merged(recoveredAndExhausted, local, discovery).shelves)
    }

    @Test
    fun podcastShelvesAreIndependentAndKeepTheirRelativeOrderOnAnExhaustedFeed() {
        val remote = remoteShelves(2)
        val state = HomeUiState.Success(remoteShelves = remote, chips = emptyList())
        for (podcast in listOf(shows, keepListening)) {
            assertEquals(listOf(localShelf, remote[0], podcast, remote[1]), merged(state, listOf(localShelf, podcast)).shelves)
        }
        assertEquals(
            listOf(localShelf, remote[0], keepListening, remote[1], shows),
            merged(state, listOf(localShelf, keepListening, shows)).shelves
        )
    }

    @Test
    fun lateDiscoveryAndLocalItemUpdatesKeepRelativeOrderOnEachSide() {
        val state = HomeUiState.Success(remoteShelves = remoteShelves(14), chips = emptyList())
        val local = listOf(localShelf, jumpBackIn, libraryBanners, keepListening, shows, favoriteArtists)
        val first = merged(state, local, listOf(secondaryArtist))
        val updatedSpeedDial = localShelf.copy(items = discoveryShelf.items)
        val updated = merged(first, listOf(updatedSpeedDial) + local.drop(1), listOf(primaryArtist, mixes, secondaryArtist, discover))
        val remoteIds = state.remoteShelves.map { it.id }.toSet()
        val existingPersonalizedIds = first.shelves.map { it.id }.filterNot { it in remoteIds }
        val updatedIds = updated.shelves.map { it.id }

        assertEquals(existingPersonalizedIds, updatedIds.filter { it in existingPersonalizedIds })
        assertEquals(state.remoteShelves.map { it.id }, updatedIds.filter { it in remoteIds })
        assertEquals(updatedSpeedDial, updated.shelves.first())
    }

    @Test
    fun localChangesWaitForInFlightRefreshAndReselectOnlyTheLatestInputs() = runBlocking {
        withTimeout(5_000) {
            val work = HomeDiscoveryWork(this)
            val networkStarted = CompletableDeferred<Unit>()
            val finishNetwork = CompletableDeferred<Unit>()
            val reselected = CompletableDeferred<Unit>()
            val results = mutableListOf<String>()

            work.submit(cacheOnly = false) { isCurrent ->
                networkStarted.complete(Unit)
                finishNetwork.await()
                assertTrue(isCurrent())
                results += "refresh"
            }
            networkStarted.await()
            work.submit(cacheOnly = true) { results += "first like" }
            work.submit(cacheOnly = true) { isCurrent ->
                assertTrue(isCurrent())
                results += "latest visit"
                reselected.complete(Unit)
            }

            assertTrue(results.isEmpty())
            finishNetwork.complete(Unit)
            reselected.await()
            assertEquals(listOf("refresh", "latest visit"), results)
        }
    }

}

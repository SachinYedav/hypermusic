package com.hypermusic.feature.home

import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.FilterChip
import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedReducerTest {

    private val localShelf = BrowseShelf(
        id = "local_play_again",
        title = "Play again",
        items = listOf(Track("t1", title = "Song", artist = "Artist"))
    )
    private val discoveryShelf = BrowseShelf(
        id = "home_seed_track:t1",
        title = "More like Song",
        items = listOf(Track("t2", title = "Song 2", artist = "Artist 2"))
    )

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
        assertEquals(listOf("local_play_again", "home_seed_track:t1"), success.shelves.map { it.id })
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
        assertEquals(listOf("local_play_again", "remote_1"), success.shelves.map { it.id })
    }

    @Test
    fun personalizedPlacementUsesDistinctRemoteShelvesAcrossPages() {
        val remote = (1..5).map { localShelf.copy(id = "remote_$it") }
        val jumpBackIn = localShelf.copy(id = "local_jump_back_in")
        val keepListening = localShelf.copy(id = "local_keep_listening")
        fun visible(rows: List<BrowseShelf>, exhausted: Boolean): List<String> {
            val state = HomeUiState.Success(remoteShelves = rows, chips = emptyList(), isExhausted = exhausted)
            val result = HomeViewModel.reducePersonalizedState(
                state, null, null, listOf(localShelf, jumpBackIn, keepListening), listOf(discoveryShelf)
            ) as HomeUiState.Success
            return result.shelves.map { it.id }
        }

        assertEquals(listOf(localShelf.id, "remote_1", "remote_2", jumpBackIn.id), visible(remote.take(2), false))
        val expected = listOf(localShelf.id, "remote_1", "remote_2", jumpBackIn.id,
            "remote_3", "remote_4", discoveryShelf.id, "remote_5", keepListening.id)
        for (split in listOf(2, 3)) {
            val first = remote.take(split)
            val combined = HomeViewModel.appendShelves(first, listOf(first.last()) + remote.drop(split))
            assertEquals(expected, visible(combined, true))
        }
    }
}

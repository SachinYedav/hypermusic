package com.hypermusic.feature.search

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.net.toUri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.dp
import com.hypermusic.core.data.local.entity.SearchHistoryEntity
import com.hypermusic.core.designsystem.components.AppConfirmationModal
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ErrorStateView
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.AppFilterChipsRow
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.History
import com.hypermusic.core.designsystem.icon.Search
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.QueuePlacement
import com.hypermusic.feature.shared.components.CategoryCards
import com.hypermusic.feature.search.components.SearchHeader
import com.hypermusic.feature.search.components.SearchSpotlightCard
import com.hypermusic.feature.search.components.SuggestionRow
import com.hypermusic.feature.search.components.TrackResultCard
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.feature.shared.state.ActionContext
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastAction
import com.hypermusic.feature.shared.state.ToastType
import com.hypermusic.navigation.NavigationEventBus
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SearchScreen(
    onNavigateToCategory: (String, String) -> Unit = { _, _ -> },
    onNavigateToCollection: (String, String, String?, String?, String?) -> Unit = { _, _, _, _, _ -> },
    viewModel: SearchViewModel = koinViewModel(),
    playerRepository: PlayerRepository = koinInject(),
    actionSheetViewModel: ActionSheetViewModel = koinInject(),
    navigationEventBus: NavigationEventBus = koinInject(),
    toastViewModel: GlobalToastViewModel = koinInject(),
    downloadRepository: com.hypermusic.core.data.repository.DownloadRepository = koinInject()
) {
    val screenState by viewModel.screenState.collectAsState()
    val uiState = screenState.uiState
    val suggestions = screenState.suggestions
    val isFocused = screenState.isFocused
    val query by viewModel.searchQuery.collectAsState()
    val recentHistory by viewModel.recentHistory.collectAsState()
    val currentTrack by playerRepository.currentTrack.collectAsState()
    val isPlaying by playerRepository.isPlaying.collectAsState()
    val downloadQueue by downloadRepository.downloadQueue.collectAsState()
    val autoFocusTrigger by navigationEventBus.autoFocusSearchTrigger.collectAsState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val context = LocalContext.current
    var pendingMicFeature by rememberSaveable { mutableStateOf<PendingMicFeature?>(null) }
    var pendingRemoveHistoryEntry by remember { mutableStateOf<SearchHistoryEntity?>(null) }
    val pendingRecognitionQuery by navigationEventBus.recognitionSearchQuery.collectAsState()
    val systemVoiceSearchTrigger by navigationEventBus.systemVoiceSearchTrigger.collectAsState()
    androidx.compose.runtime.LaunchedEffect(pendingRecognitionQuery) {
        val targetQuery = pendingRecognitionQuery ?: return@LaunchedEffect
        navigationEventBus.consumeRecognitionSearchQuery()
        viewModel.onQueryChange(targetQuery)
        viewModel.submitSearch(targetQuery)
    }

    androidx.compose.runtime.LaunchedEffect(autoFocusTrigger) {
        if (autoFocusTrigger > 0L) {
            viewModel.setFocused(true)
            kotlinx.coroutines.delay(150)
            runCatching {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
            navigationEventBus.consumeAutoFocusSearch()
        }
    }

    val speechRecognizerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val matches = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val transcribedText = matches?.firstOrNull()
            if (!transcribedText.isNullOrEmpty()) {
                viewModel.onQueryChange(transcribedText)
                viewModel.submitSearch(transcribedText)
            }
        }
    }

    val systemVoiceFallback = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        }
        try {
            speechRecognizerLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            toastViewModel.showAlertCard(
                title = "Voice Search Unavailable",
                message = "No speech recognition service found on this device. Install Google Speech Services to search with your voice.",
                type = ToastType.ERROR,
                primaryAction = ToastAction("Install") {
                    try {
                        val marketIntent = Intent(Intent.ACTION_VIEW, "market://details?id=com.google.android.googlequicksearchbox".toUri())
                        context.startActivity(marketIntent)
                    } catch (e: Exception) {
                        val webIntent = Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=com.google.android.googlequicksearchbox".toUri())
                        context.startActivity(webIntent)
                    }
                },
                secondaryAction = ToastAction("Dismiss") {
                    toastViewModel.hideToast()
                },
                durationMs = 8000L
            )
        }
    }

    androidx.compose.runtime.LaunchedEffect(systemVoiceSearchTrigger) {
        if (systemVoiceSearchTrigger > 0L) {
            navigationEventBus.consumeSystemVoiceSearch()
            systemVoiceFallback()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val requestedFeature = pendingMicFeature
        pendingMicFeature = null
        if (isGranted) {
            when (requestedFeature) {
                PendingMicFeature.VOICE_SEARCH -> navigationEventBus.openVoiceSearch()
                PendingMicFeature.SONG_RECOGNITION -> navigationEventBus.openSongRecognition()
                null -> Unit
            }
        } else {
            val rationale = if (requestedFeature == PendingMicFeature.SONG_RECOGNITION) {
                "Song recognition needs microphone access to identify music playing nearby. Please grant permission in App Settings."
            } else {
                "Voice search needs microphone access to listen to song queries. Please grant permission in App Settings."
            }
            toastViewModel.showAlertCard(
                title = "Microphone Access Required",
                message = rationale,
                type = ToastType.INFO,
                primaryAction = ToastAction("Open Settings") {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                },
                secondaryAction = ToastAction("Not Now") {
                    toastViewModel.hideToast()
                }
            )
        }
    }

    fun launchWithMicPermission(feature: PendingMicFeature, onGranted: () -> Unit) {
        keyboardController?.hide()
        focusManager.clearFocus()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onGranted()
        } else {
            pendingMicFeature = feature
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    BackHandler(enabled = isFocused || query.isNotEmpty()) {
        viewModel.cancelSearch()
        focusManager.clearFocus()
    }

    androidx.compose.runtime.LaunchedEffect(viewModel, toastViewModel) {
        viewModel.filterFailures.collect {
            toastViewModel.showToast("Couldn't load results", ToastType.ERROR)
        }
    }

    val trimmedQuery = query.trim()
    val isShowingSuggestionsOverlay = isFocused && (trimmedQuery.length >= 2 || recentHistory.isNotEmpty())
    val filterHeader = (uiState as? SearchUiState.Success)
        ?.takeIf { !isShowingSuggestionsOverlay && it.filters.isNotEmpty() }
    val suggestionsListState = rememberLazyListState()
    val resultsListState = rememberLazyListState()
    val categoryGridState = rememberLazyGridState()

    val isScrolled by remember(uiState, isShowingSuggestionsOverlay) {
        derivedStateOf {
            when {
                isShowingSuggestionsOverlay ->
                    suggestionsListState.firstVisibleItemIndex > 0 || suggestionsListState.firstVisibleItemScrollOffset > 0
                uiState is SearchUiState.Success ->
                    resultsListState.firstVisibleItemIndex > 0 || resultsListState.firstVisibleItemScrollOffset > 0
                uiState is SearchUiState.Categories ->
                    categoryGridState.firstVisibleItemIndex > 0 || categoryGridState.firstVisibleItemScrollOffset > 0
                else -> false
            }
        }
    }

    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "searchDividerAlpha"
    )

    ScreenWrapper(disableSafeAreaTop = false) {
        Column(modifier = Modifier.fillMaxSize()) {
            
            SearchHeader(
                query = query,
                isFocused = isFocused,
                onQueryChange = { viewModel.onQueryChange(it) },
                onSubmit = { viewModel.submitSearch(query) },
                onClear = { viewModel.onQueryChange("") },
                onMicPress = {
                    launchWithMicPermission(PendingMicFeature.VOICE_SEARCH) {
                        navigationEventBus.openVoiceSearch()
                    }
                },
                onRecognizePress = {
                    launchWithMicPermission(PendingMicFeature.SONG_RECOGNITION) {
                        navigationEventBus.openSongRecognition()
                    }
                },
                onFocusChange = { viewModel.setFocused(it) },
                onCancel = {
                    viewModel.cancelSearch()
                    focusManager.clearFocus()
                },
                focusRequester = focusRequester
            )

            if (filterHeader != null) {
                AppFilterChipsRow(
                    chips = filterHeader.filters,
                    activeChip = filterHeader.activeFilter,
                    onChipSelect = viewModel::selectFilter,
                    titleProvider = { it.title },
                    isEqual = { a, b -> a.query == b.query && a.params == b.params },
                    isLoading = filterHeader.isFiltering,
                    loadingChip = filterHeader.pendingFilter
                )
            }

            if (dividerAlpha > 0f) {
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = dividerAlpha },
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                )
            }

            fun openMediaResult(
                track: com.hypermusic.core.model.Track,
                shelfItems: List<com.hypermusic.core.model.Track>? = null
            ) {
                com.hypermusic.feature.shared.utils.MediaActionHandler.handleTrackClick(
                    track = track,
                    onNavigateToCollection = onNavigateToCollection,
                    playerRepository = playerRepository,
                    shelfItems = shelfItems,
                    onNavigateToCatalog = { endpoint, title, _ ->
                        onNavigateToCategory(endpoint, title ?: "")
                    }
                )
            }

            fun fillSearchInput(text: String) {
                viewModel.insertQueryToBar(text)
                runCatching {
                    focusRequester.requestFocus()
                    keyboardController?.show()
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                if (isFocused && trimmedQuery.length >= 2) {
                    val lowerQuery = trimmedQuery.lowercase()
                    val matchingHistory = remember(recentHistory, lowerQuery) {
                        recentHistory.filter { it.normalizedQuery.contains(lowerQuery) }.take(3)
                    }
                    val matchedQuerySet = remember(matchingHistory) {
                        matchingHistory.map { it.normalizedQuery }.toSet()
                    }
                    val visibleQueries = remember(suggestions.queries, matchedQuerySet) {
                        suggestions.queries.filterNot { SearchHistoryEntity.normalize(it) in matchedQuerySet }
                    }

                    LazyColumn(
                        state = suggestionsListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                    ) {
                        if (matchingHistory.isNotEmpty()) {
                            items(
                                items = matchingHistory,
                                key = { "match_hist_${it.normalizedQuery}" },
                                contentType = { "history" }
                            ) { entry ->
                                SuggestionRow(
                                    suggestion = entry.query,
                                    currentQuery = query,
                                    leadingIcon = AppIcons.History,
                                    onClick = {
                                        focusManager.clearFocus()
                                        viewModel.submitSearch(entry.query)
                                    },
                                    onLongClick = { pendingRemoveHistoryEntry = entry },
                                    onInsertClick = { fillSearchInput(entry.query) }
                                )
                            }
                        }

                        if (suggestions.richItems.isNotEmpty()) {
                            items(
                                items = suggestions.richItems,
                                key = { "rich_${it.id}" },
                                contentType = { "rich" }
                            ) { richTrack ->
                                TrackResultCard(
                                    track = richTrack,
                                    downloadProgress = downloadQueue[richTrack.id]?.progress?.div(100f),
                                    downloadStatus = downloadQueue[richTrack.id]?.status,
                                    isCurrentTrack = richTrack.id == currentTrack?.id,
                                    isPlaying = isPlaying,
                                    onClick = {
                                        keyboardController?.hide()
                                        focusManager.clearFocus()
                                        openMediaResult(richTrack)
                                    },
                                    onMoreClick = {
                                        keyboardController?.hide()
                                        com.hypermusic.feature.shared.utils.MediaActionHandler.handleTrackMoreClick(
                                            track = richTrack,
                                            actionSheetViewModel = actionSheetViewModel
                                        )
                                    }
                                )
                            }
                        }

                        items(
                            items = visibleQueries,
                            key = { "query_$it" },
                            contentType = { "query" }
                        ) { suggestion ->
                            SuggestionRow(
                                suggestion = suggestion,
                                currentQuery = query,
                                onClick = {
                                    focusManager.clearFocus()
                                    viewModel.submitSearch(suggestion)
                                },
                                onInsertClick = { fillSearchInput(suggestion) }
                            )
                        }
                    }
                } else if (isFocused && recentHistory.isNotEmpty()) {
                    LazyColumn(
                        state = suggestionsListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                    ) {
                        items(
                            items = recentHistory,
                            key = { "focused_hist_${it.normalizedQuery}" },
                            contentType = { "history" }
                        ) { entry ->
                            SuggestionRow(
                                suggestion = entry.query,
                                currentQuery = query,
                                leadingIcon = AppIcons.History,
                                onClick = {
                                    focusManager.clearFocus()
                                    viewModel.submitSearch(entry.query)
                                },
                                onLongClick = { pendingRemoveHistoryEntry = entry },
                                onInsertClick = { fillSearchInput(entry.query) }
                            )
                        }
                    }
                } else {
                    when (uiState) {
                        is SearchUiState.Initial -> {
                        }
                        is SearchUiState.Categories -> {
                            val state = (uiState as SearchUiState.Categories)
                            val defaultPreviewHistory = remember(recentHistory) {
                                recentHistory.take(DEFAULT_RECENT_HISTORY_LIMIT)
                            }
                            CategoryCards(
                                shelves = state.shelves,
                                isLoading = state.isLoading,
                                gridState = categoryGridState,
                                topContent = if (defaultPreviewHistory.isNotEmpty()) {
                                    {
                                        item(span = { GridItemSpan(maxLineSpan) }, key = "recent_searches_hdr") {
                                            Text(
                                                text = "Recent searches",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onBackground
                                            )
                                        }
                                        items(
                                            count = defaultPreviewHistory.size,
                                            span = { GridItemSpan(maxLineSpan) },
                                            key = { idx -> "default_hist_${defaultPreviewHistory[idx].normalizedQuery}" },
                                            contentType = { "history" }
                                        ) { idx ->
                                            val entry = defaultPreviewHistory[idx]
                                            SuggestionRow(
                                                suggestion = entry.query,
                                                currentQuery = "",
                                                leadingIcon = AppIcons.History,
                                                horizontalPadding = 0.dp,
                                                onClick = {
                                                    focusManager.clearFocus()
                                                    viewModel.submitSearch(entry.query)
                                                },
                                                onLongClick = { pendingRemoveHistoryEntry = entry },
                                                onInsertClick = { fillSearchInput(entry.query) }
                                            )
                                        }
                                        item(span = { GridItemSpan(maxLineSpan) }, key = "recent_searches_gap") {
                                            Spacer(modifier = Modifier.height(8.dp))
                                        }
                                    }
                                } else null,
                                onCategoryPress = { id, title ->
                                    onNavigateToCategory(id, title)
                                }
                            )
                        }
                        is SearchUiState.Searching -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                WaveLoader()
                            }
                        }
                        is SearchUiState.Error -> {
                            val errorState = uiState as SearchUiState.Error
                            val friendly = errorState.friendlyError ?: com.hypermusic.core.utils.ErrorClassifier.classify(errorState.message)
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                ErrorStateView(
                                    error = friendly,
                                    onRetry = {
                                        if (query.isNotBlank()) {
                                            viewModel.submitSearch(query)
                                        } else {
                                            viewModel.loadExploreCategories()
                                        }
                                    }
                                )
                            }
                        }
                        is SearchUiState.Success -> {
                            val state = uiState as SearchUiState.Success
                            val results = state.results
                            androidx.compose.runtime.LaunchedEffect(state.query, state.activeFilter) {
                                if (results.isNotEmpty()) resultsListState.scrollToItem(0)
                            }
                            if (results.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    EmptyStateView(
                                        icon = AppIcons.Search,
                                        title = "No results found",
                                        subtitle = if (query.isNotBlank()) "No matches found for \"$query\"" else "Try searching with different keywords"
                                    )
                                }
                            } else {
                                val (spotlightItem, remainingResults) = remember(results) {
                                    val spotlight = results.firstOrNull()?.takeIf {
                                        it.trackType in listOf("artist", "user_profile", "album", "playlist", "podcast_show") ||
                                            com.hypermusic.feature.shared.utils.MediaActionHandler.isPodcastShow(it) ||
                                            it.id.startsWith("UC") || it.id.startsWith("HC") ||
                                            it.id.startsWith("VL") || it.id.startsWith("MPREb")
                                    }
                                    val remaining = if (spotlight != null) results.drop(1) else results
                                    spotlight to remaining
                                }

                                LazyColumn(
                                    state = resultsListState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                                ) {
                                    if (spotlightItem != null) {
                                        item(key = "spotlight_${spotlightItem.id}", contentType = "spotlight") {
                                            val spotlightPlayClick: (() -> Unit)? = when {
                                                com.hypermusic.feature.shared.utils.MediaActionHandler.isPlayable(spotlightItem) -> {
                                                    { playerRepository.playTrack(spotlightItem) }
                                                }
                                                com.hypermusic.feature.shared.utils.MediaActionHandler.isAlbum(spotlightItem) -> {
                                                    {
                                                        playerRepository.queueCollection(
                                                            PlaybackSource(PlaybackSource.Kind.ALBUM, spotlightItem.title, spotlightItem.id),
                                                            QueuePlacement.PLAY
                                                        )
                                                    }
                                                }
                                                com.hypermusic.feature.shared.utils.MediaActionHandler.isPlaylist(spotlightItem) -> {
                                                    {
                                                        playerRepository.queueCollection(
                                                            PlaybackSource(PlaybackSource.Kind.PLAYLIST, spotlightItem.title, spotlightItem.id),
                                                            QueuePlacement.PLAY
                                                        )
                                                    }
                                                }
                                                else -> null
                                            }
                                            val spotlightMixClick: (() -> Unit)? = spotlightItem.radioEndpoint
                                                ?.takeIf { !com.hypermusic.feature.shared.utils.MediaActionHandler.isUserProfile(spotlightItem) }
                                                ?.let { endpoint -> { playerRepository.startMix(spotlightItem.title, endpoint) } }

                                            SearchSpotlightCard(
                                                track = spotlightItem,
                                                downloadProgress = downloadQueue[spotlightItem.id]?.progress?.div(100f),
                                                downloadStatus = downloadQueue[spotlightItem.id]?.status,
                                                currentTrackId = currentTrack?.id,
                                                isPlaying = isPlaying,
                                                onPlayClick = spotlightPlayClick,
                                                onMixClick = spotlightMixClick,
                                                onPreviewItemClick = { preview ->
                                                    openMediaResult(
                                                        track = preview,
                                                        shelfItems = spotlightItem.previewTracks?.filter {
                                                            com.hypermusic.feature.shared.utils.MediaActionHandler.isPlayable(it)
                                                        }
                                                    )
                                                },
                                                onPreviewItemMoreClick = { preview ->
                                                    com.hypermusic.feature.shared.utils.MediaActionHandler.handleTrackMoreClick(
                                                        track = preview,
                                                        actionSheetViewModel = actionSheetViewModel
                                                    )
                                                },
                                                onClick = {
                                                    openMediaResult(spotlightItem)
                                                },
                                                onMoreClick = {
                                                    com.hypermusic.feature.shared.utils.MediaActionHandler.handleTrackMoreClick(
                                                        track = spotlightItem,
                                                        actionSheetViewModel = actionSheetViewModel
                                                    )
                                                }
                                            )
                                        }
                                    }

                                    items(
                                        items = remainingResults,
                                        key = { it.id },
                                        contentType = { "track" }
                                    ) { track ->
                                        TrackResultCard(
                                            track = track,
                                            downloadProgress = downloadQueue[track.id]?.progress?.div(100f),
                                            downloadStatus = downloadQueue[track.id]?.status,
                                            isCurrentTrack = track.id == currentTrack?.id,
                                            isPlaying = isPlaying,
                                            onClick = {
                                                openMediaResult(track)
                                            },
                                            onMoreClick = {
                                                com.hypermusic.feature.shared.utils.MediaActionHandler.handleTrackMoreClick(
                                                    track = track,
                                                    actionSheetViewModel = actionSheetViewModel
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingRemoveHistoryEntry?.let { entry ->
        AppConfirmationModal(
            title = "Remove from search history?",
            message = "\"${entry.query}\" will be removed from your recent searches.",
            confirmText = "Remove",
            onConfirm = {
                viewModel.removeHistoryEntry(entry.normalizedQuery)
                pendingRemoveHistoryEntry = null
            },
            onDismiss = { pendingRemoveHistoryEntry = null }
        )
    }
}

private const val DEFAULT_RECENT_HISTORY_LIMIT = 4

private enum class PendingMicFeature {
    VOICE_SEARCH,
    SONG_RECOGNITION
}

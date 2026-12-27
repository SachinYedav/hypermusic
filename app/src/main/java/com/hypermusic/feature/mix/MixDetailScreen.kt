package com.hypermusic.feature.mix

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hypermusic.core.data.repository.DownloadEnqueueResult
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.designsystem.components.AppChip
import com.hypermusic.core.designsystem.components.AppInputModal
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ErrorStateView
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.MediaListItem
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowDownToLine
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.BookmarkPlus
import com.hypermusic.core.designsystem.icon.CheckCircle2
import com.hypermusic.core.designsystem.icon.Disc3
import com.hypermusic.core.designsystem.icon.MoreVertical
import com.hypermusic.core.designsystem.icon.Pencil
import com.hypermusic.core.designsystem.icon.Play
import com.hypermusic.core.designsystem.icon.Settings2
import com.hypermusic.core.designsystem.icon.X
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.designsystem.theme.RadiusLg
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeHandle
import com.hypermusic.core.designsystem.theme.ShapeMd
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.model.CUSTOM_MIX_ID_PREFIX
import com.hypermusic.core.model.CustomMix
import com.hypermusic.core.model.MAX_MIX_FILTERS
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.isVideoCapable
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.rememberDominantColor
import com.hypermusic.feature.shared.components.rememberResolvedArtistAvatarUrl
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastType
import com.hypermusic.feature.shared.utils.MediaActionHandler
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixDetailScreen(
    onNavigateBack: () -> Unit,
    onNavigateToCollection: (String, String, String?, String?, String?) -> Unit = { _, _, _, _, _ -> },
    viewModel: MixDetailViewModel = koinViewModel(),
    playerRepository: PlayerRepository = koinInject(),
    actionSheetViewModel: ActionSheetViewModel = koinInject(),
    toastViewModel: GlobalToastViewModel = koinInject(),
    downloadRepository: DownloadRepository = koinInject(),
    onPromotedToCustomMix: (mixId: String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val currentTrack by playerRepository.currentTrack.collectAsState()
    val isPlaying by playerRepository.isPlaying.collectAsState()
    val downloadQueue by downloadRepository.downloadQueue.collectAsState()
    val downloadedFlow = remember(downloadRepository) { downloadRepository.getAllDownloadedTracks() }
    val downloadedTracks by downloadedFlow.collectAsState(initial = emptyList())
    val downloadedTrackIds = remember(downloadedTracks) { downloadedTracks.map { it.id }.toSet() }
    val coroutineScope = rememberCoroutineScope()
    var isDownloadEnqueuing by remember { mutableStateOf(false) }

    var showTuneSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    var draftVariety by remember { mutableStateOf(MixVariety.MEDIUM) }
    var draftDiscovery by remember { mutableStateOf(MixDiscovery.BLEND) }
    var draftFilterLabels by remember { mutableStateOf<List<String>>(emptyList()) }

    val openTuneSheet: (CustomMix) -> Unit = { mix ->
        draftVariety = mix.variety
        draftDiscovery = mix.discovery
        draftFilterLabels = mix.selectedFilterLabels
        viewModel.ensureFilterChipsLoaded()
        showTuneSheet = true
    }

    val currentOnNavigateBack by rememberUpdatedState(onNavigateBack)
    val currentOnPromotedToCustomMix by rememberUpdatedState(onPromotedToCustomMix)
    LaunchedEffect(viewModel, toastViewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is MixDetailEvent.ShowMessage -> toastViewModel.showToast(event.message, event.type)
                is MixDetailEvent.MixUpdated -> showTuneSheet = false
                is MixDetailEvent.PromotedToCustomMix -> currentOnPromotedToCustomMix(event.mixId)
            }
        }
    }

    var hasLoadedMix by remember(viewModel.mixId, uiState.isAutoMix) { mutableStateOf(false) }
    LaunchedEffect(uiState.mix != null) {
        if (uiState.mix != null) hasLoadedMix = true
    }
    LaunchedEffect(hasLoadedMix, uiState.isLoading, uiState.mix, uiState.error, uiState.isAutoMix) {
        if (hasLoadedMix && !uiState.isLoading && uiState.mix == null && uiState.error == null && !uiState.isAutoMix) {
            currentOnNavigateBack()
        }
    }

    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp
    val isCompactHeight = screenHeightDp < 500
    val isWideOrLandscape = screenWidthDp >= 600 || isCompactHeight
    val portraitBannerOverlap = minOf(screenWidthDp.dp * 0.58f, 260.dp)

    val density = LocalDensity.current
    val topSafeArea = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val minHeaderHeight = topSafeArea + 56.dp
    val collapseThresholdPx = with(density) {
        if (isWideOrLandscape) 120.dp.toPx() else (portraitBannerOverlap * 0.85f).toPx().coerceAtLeast(1f)
    }
    val listState = rememberLazyListState()

    val titleAlpha by remember(collapseThresholdPx) {
        derivedStateOf {
            val offset = if (listState.firstVisibleItemIndex > 0) {
                collapseThresholdPx
            } else {
                listState.firstVisibleItemScrollOffset.toFloat().coerceAtMost(collapseThresholdPx)
            }
            val fraction = (offset / collapseThresholdPx).coerceIn(0f, 1f)
            if (fraction <= 0.45f) 0f else ((fraction - 0.45f) / 0.55f).coerceIn(0f, 1f)
        }
    }

    val activeMix = uiState.mix
    val playbackSource = remember(activeMix?.mixId, activeMix?.title, uiState.isAutoMix) {
        activeMix?.let {
            PlaybackSource(
                kind = PlaybackSource.Kind.MIX,
                title = it.title,
                id = if (uiState.isAutoMix) it.mixId else "$CUSTOM_MIX_ID_PREFIX${it.mixId}"
            )
        }
    }

    ScreenWrapper(disableSafeAreaTop = true) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                uiState.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WaveLoader()
                    }
                }

                uiState.error != null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ErrorStateView(
                            error = uiState.error!!,
                            onRetry = viewModel::observeMix
                        )
                    }
                }

                activeMix == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyStateView(
                            icon = AppIcons.Disc3,
                            title = "Mix not found",
                            subtitle = if (uiState.isAutoMix) {
                                "This auto mix isn't available right now."
                            } else {
                                "This mix may have been deleted."
                            },
                            actionLabel = "Go back",
                            actionIcon = AppIcons.ArrowLeft,
                            onAction = onNavigateBack
                        )
                    }
                }

                else -> {
                    val coverArtworkUrl = activeMix.artworkUrls.firstOrNull()
                        ?: activeMix.tracks.firstOrNull()?.artwork
                    val context = LocalContext.current
                    val dominantColor = rememberDominantColor(
                        context = context,
                        imageUrl = coverArtworkUrl,
                        defaultColor = MaterialTheme.colorScheme.surfaceVariant
                    )

                    val playableTargets = remember(activeMix.tracks) {
                        MediaActionHandler.filterPlayableTracks(activeMix.tracks)
                    }
                    val allDownloaded = playableTargets.isNotEmpty() &&
                        playableTargets.all { it.id in downloadedTrackIds }
                    val isAnyDownloading = playableTargets.any { track ->
                        val status = downloadQueue[track.id]?.status
                        status == "DOWNLOADING" || status == "PENDING"
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = LocalBottomContentPadding.current)
                    ) {
                        item(key = "mix_hero_header") {
                            MixHeroHeader(
                                mix = activeMix,
                                isAutoMix = uiState.isAutoMix,
                                coverArtworkUrl = coverArtworkUrl,
                                dominantColor = dominantColor,
                                topPadding = minHeaderHeight + 8.dp,
                                isWideOrLandscape = isWideOrLandscape,
                                isCompactHeight = isCompactHeight,
                                portraitBannerOverlap = portraitBannerOverlap,
                                isSavingToMixes = uiState.isSavingToMixes,
                                allDownloaded = allDownloaded,
                                isDownloading = isDownloadEnqueuing || isAnyDownloading,
                                onDownloadClick = {
                                    if (playableTargets.isEmpty() || isDownloadEnqueuing) return@MixHeroHeader
                                    isDownloadEnqueuing = true
                                    coroutineScope.launch {
                                        try {
                                            val result = downloadRepository.enqueueBulkDownload(playableTargets)
                                            val msg = when (result) {
                                                DownloadEnqueueResult.WAITING_FOR_WIFI -> "Queued • Waiting for Wi-Fi"
                                                DownloadEnqueueResult.STARTED -> "Downloading ${playableTargets.size} songs..."
                                                DownloadEnqueueResult.ALREADY_EXISTS -> "Already downloaded"
                                                DownloadEnqueueResult.UNSUPPORTED -> "Unsupported for local files"
                                            }
                                            toastViewModel.showToast(msg, ToastType.INFO)
                                        } finally {
                                            isDownloadEnqueuing = false
                                        }
                                    }
                                },
                                onPlayClick = {
                                    if (activeMix.tracks.isNotEmpty() && playbackSource != null) {
                                        playerRepository.playTracks(
                                            tracks = activeMix.tracks,
                                            startIndex = 0,
                                            source = playbackSource
                                        )
                                    }
                                },
                                onSaveToMixes = viewModel::saveAutoMixToMixes,
                                onEditClick = { showRenameDialog = true },
                                onTuneClick = { openTuneSheet(activeMix) },
                                onMoreClick = {
                                    if (uiState.isAutoMix) {
                                        actionSheetViewModel.openAutoMixSheet(activeMix, isDetailsScreen = true)
                                    } else {
                                        actionSheetViewModel.openCustomMixSheet(activeMix, isDetailsScreen = true)
                                    }
                                },
                                onSeedClick = { seedId, seedTitle, seedArtwork ->
                                    onNavigateToCollection("artist", seedId, seedTitle, null, seedArtwork)
                                }
                            )
                        }

                        if (activeMix.tracks.isEmpty()) {
                            item(key = "mix_empty_tracks") {
                                EmptyStateView(
                                    icon = AppIcons.Disc3,
                                    title = "No tracks in this mix yet",
                                    subtitle = "Try adjusting variety, discovery, or filters to refresh it.",
                                    actionLabel = "Tune mix",
                                    actionIcon = AppIcons.Settings2,
                                    onAction = { openTuneSheet(activeMix) }
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = activeMix.tracks,
                                key = { index, track -> "${track.id}_$index" }
                            ) { index, track ->
                                val isCurrent = currentTrack?.id == track.id
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    MediaListItem(
                                        title = track.title,
                                        subtitle = track.artist,
                                        imageUrl = track.artwork,
                                        trackId = track.id,
                                        trackType = track.trackType,
                                        isExplicit = track.isExplicitContent,
                                        isCurrentTrack = isCurrent,
                                        isPlaying = isCurrent && isPlaying,
                                        landscapeArtwork = track.isVideoCapable(),
                                        modifier = Modifier
                                            .widthIn(max = 960.dp)
                                            .fillMaxWidth(),
                                        onClick = {
                                            if (playbackSource != null) {
                                                playerRepository.playTracks(
                                                    tracks = activeMix.tracks,
                                                    startIndex = index,
                                                    source = playbackSource
                                                )
                                            }
                                        },
                                        onLongClick = {
                                            MediaActionHandler.handleTrackMoreClick(track, actionSheetViewModel)
                                        },
                                        onMoreClick = {
                                            MediaActionHandler.handleTrackMoreClick(track, actionSheetViewModel)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(minHeaderHeight)
                    .graphicsLayer { alpha = titleAlpha }
                    .background(MaterialTheme.colorScheme.background)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(minHeaderHeight)
                    .padding(top = topSafeArea, start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = AppIcons.ArrowLeft,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                Text(
                    text = activeMix?.title.orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .graphicsLayer { alpha = titleAlpha }
                )
            }

            HorizontalDivider(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = minHeaderHeight)
                    .graphicsLayer { alpha = titleAlpha },
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
            )
        }
    }

    if (showTuneSheet && activeMix != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { if (!uiState.isUpdating) showTuneSheet = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = RadiusLg, topEnd = RadiusLg),
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 4.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(ShapeHandle)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Tune mix",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { showTuneSheet = false },
                        enabled = !uiState.isUpdating
                    ) {
                        Icon(
                            imageVector = AppIcons.X,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                MixAdjustContent(
                    variety = draftVariety,
                    discovery = draftDiscovery,
                    availableFilterChips = uiState.availableFilterChips,
                    isLoadingFilters = uiState.isLoadingFilters,
                    selectedFilterLabels = draftFilterLabels,
                    isSubmitting = uiState.isUpdating,
                    onVarietyChange = { draftVariety = it },
                    onDiscoveryChange = { draftDiscovery = it },
                    onFilterToggle = { label ->
                        val next = toggleMixFilter(draftFilterLabels, label)
                        if (next == null) {
                            toastViewModel.showToast("Up to $MAX_MIX_FILTERS filters", ToastType.INFO)
                        } else {
                            draftFilterLabels = next
                        }
                    },
                    onReset = {
                        draftVariety = MixVariety.MEDIUM
                        draftDiscovery = MixDiscovery.BLEND
                        draftFilterLabels = emptyList()
                    },
                    onDone = {
                        viewModel.updateMix(
                            variety = draftVariety,
                            discovery = draftDiscovery,
                            selectedFilterLabels = draftFilterLabels
                        )
                    }
                )
            }
        }
    }

    if (!uiState.isAutoMix && showRenameDialog && activeMix != null) {
        AppInputModal(
            title = "Rename mix",
            label = "Mix name",
            initialValue = activeMix.title,
            confirmText = "Save",
            onDismiss = { showRenameDialog = false },
            onConfirm = { newTitle ->
                viewModel.renameMix(newTitle)
                showRenameDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MixHeroHeader(
    mix: CustomMix,
    isAutoMix: Boolean,
    coverArtworkUrl: String?,
    dominantColor: Color,
    topPadding: Dp,
    isWideOrLandscape: Boolean,
    isCompactHeight: Boolean,
    portraitBannerOverlap: Dp,
    isSavingToMixes: Boolean,
    allDownloaded: Boolean,
    isDownloading: Boolean,
    onDownloadClick: () -> Unit,
    onPlayClick: () -> Unit,
    onSaveToMixes: () -> Unit,
    onEditClick: () -> Unit,
    onTuneClick: () -> Unit,
    onMoreClick: () -> Unit,
    onSeedClick: (id: String, title: String, artworkUrl: String?) -> Unit
) {
    val backgroundColor = MaterialTheme.colorScheme.background
    val trackCountText = if (mix.tracks.size == 1) "1 song" else "${mix.tracks.size} songs"
    val subtitleLine = if (isAutoMix) {
        "Auto Mix • $trackCountText"
    } else {
        "Mix • ${mix.variety.displayLabel()} • ${mix.discovery.displayLabel()} • $trackCountText"
    }

    if (isWideOrLandscape) {
        val artworkSize = if (isCompactHeight) 160.dp else 220.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0.0f to dominantColor.copy(alpha = 0.42f),
                        0.65f to dominantColor.copy(alpha = 0.14f),
                        1.0f to backgroundColor
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .fillMaxWidth()
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        top = topPadding + 12.dp,
                        bottom = 20.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaArtwork(
                    imageUrl = coverArtworkUrl,
                    contentDescription = mix.title,
                    trackType = "playlist",
                    contentScale = ContentScale.Crop,
                    quality = ArtworkQuality.CARD,
                    modifier = Modifier
                        .size(artworkSize)
                        .clip(ShapeMd)
                )

                Spacer(modifier = Modifier.width(24.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = mix.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = subtitleLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start
                    )

                    if (mix.selectedFilterLabels.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            mix.selectedFilterLabels.forEach { filter ->
                                AppChip(
                                    label = filter,
                                    selected = true,
                                    onClick = onTuneClick
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    MixActionRow(
                        mix = mix,
                        isAutoMix = isAutoMix,
                        isSavingToMixes = isSavingToMixes,
                        allDownloaded = allDownloaded,
                        isDownloading = isDownloading,
                        centered = false,
                        onDownloadClick = onDownloadClick,
                        onPlayClick = onPlayClick,
                        onSaveToMixes = onSaveToMixes,
                        onEditClick = onEditClick,
                        onTuneClick = onTuneClick,
                        onMoreClick = onMoreClick
                    )

                    if (mix.seeds.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        MixSeedChipsRow(
                            seeds = mix.seeds,
                            centered = false,
                            onSeedClick = onSeedClick
                        )
                    }
                }
            }
        }
    } else {
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .align(Alignment.TopCenter)
            ) {
                MediaArtwork(
                    imageUrl = coverArtworkUrl,
                    contentDescription = mix.title,
                    trackType = "playlist",
                    contentScale = ContentScale.Crop,
                    quality = ArtworkQuality.CARD,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to backgroundColor.copy(alpha = 0.42f),
                                0.28f to Color.Transparent,
                                0.62f to backgroundColor.copy(alpha = 0.45f),
                                0.86f to backgroundColor.copy(alpha = 0.88f),
                                1.0f to backgroundColor
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to dominantColor.copy(alpha = 0.14f),
                                0.75f to Color.Transparent,
                                1.0f to backgroundColor
                            )
                        )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topPadding + portraitBannerOverlap, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = mix.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = subtitleLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )

                if (mix.selectedFilterLabels.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        mix.selectedFilterLabels.forEach { filter ->
                            AppChip(
                                label = filter,
                                selected = true,
                                onClick = onTuneClick
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                MixActionRow(
                    mix = mix,
                    isAutoMix = isAutoMix,
                    isSavingToMixes = isSavingToMixes,
                    allDownloaded = allDownloaded,
                    isDownloading = isDownloading,
                    centered = true,
                    onDownloadClick = onDownloadClick,
                    onPlayClick = onPlayClick,
                    onSaveToMixes = onSaveToMixes,
                    onEditClick = onEditClick,
                    onTuneClick = onTuneClick,
                    onMoreClick = onMoreClick,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                if (mix.seeds.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(20.dp))
                    MixSeedChipsRow(
                        seeds = mix.seeds,
                        centered = true,
                        onSeedClick = onSeedClick
                    )
                }
            }
        }
    }
}

@Composable
private fun MixActionRow(
    mix: CustomMix,
    isAutoMix: Boolean,
    isSavingToMixes: Boolean,
    allDownloaded: Boolean,
    isDownloading: Boolean,
    centered: Boolean,
    onDownloadClick: () -> Unit,
    onPlayClick: () -> Unit,
    onSaveToMixes: () -> Unit,
    onEditClick: () -> Unit,
    onTuneClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.then(if (centered) Modifier.fillMaxWidth() else Modifier),
        horizontalArrangement = if (centered) {
            Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(12.dp, Alignment.Start)
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        MixSecondaryActionButton(
            icon = if (allDownloaded) AppIcons.CheckCircle2 else AppIcons.ArrowDownToLine,
            contentDescription = if (allDownloaded) "Downloaded" else "Download mix",
            isLoading = isDownloading,
            enabled = mix.tracks.isNotEmpty() && !isDownloading && !allDownloaded,
            onClick = onDownloadClick
        )

        if (isAutoMix) {
            MixSecondaryActionButton(
                icon = AppIcons.BookmarkPlus,
                contentDescription = "Save to Mixes",
                isLoading = isSavingToMixes,
                enabled = mix.seeds.isNotEmpty() && !isSavingToMixes,
                onClick = onSaveToMixes
            )
        } else {
            MixSecondaryActionButton(
                icon = AppIcons.Pencil,
                contentDescription = "Rename mix",
                onClick = onEditClick
            )
        }

        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(
                    if (mix.tracks.isNotEmpty()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                )
                .clickable(enabled = mix.tracks.isNotEmpty(), onClick = onPlayClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.Play,
                contentDescription = "Play mix",
                tint = if (mix.tracks.isNotEmpty()) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier
                    .size(26.dp)
                    .offset(x = 2.dp)
            )
        }

        MixSecondaryActionButton(
            icon = AppIcons.Settings2,
            contentDescription = "Tune mix",
            onClick = onTuneClick
        )

        MixSecondaryActionButton(
            icon = AppIcons.MoreVertical,
            contentDescription = "More options",
            onClick = onMoreClick
        )
    }
}

@Composable
private fun MixSeedChipsRow(
    seeds: List<com.hypermusic.core.model.MixSeed>,
    centered: Boolean,
    onSeedClick: (id: String, title: String, artworkUrl: String?) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = if (centered) PaddingValues(horizontal = 16.dp) else PaddingValues(0.dp),
        horizontalArrangement = if (centered) {
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(8.dp, Alignment.Start)
        }
    ) {
        items(items = seeds, key = { "seed_${it.id}" }) { seed ->
            val isArtist = seed.type.equals("artist", ignoreCase = true)
            val resolvedArtworkUrl = if (isArtist) {
                rememberResolvedArtistAvatarUrl(artistId = seed.id, fallbackUrl = seed.artworkUrl)
            } else {
                seed.artworkUrl
            }
            Surface(
                shape = ShapeFull,
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Row(
                    modifier = Modifier
                        .clickable(enabled = isArtist) {
                            onSeedClick(seed.id, seed.title, resolvedArtworkUrl)
                        }
                        .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MediaArtwork(
                        imageUrl = resolvedArtworkUrl,
                        contentDescription = null,
                        trackType = seed.type,
                        quality = ArtworkQuality.THUMBNAIL,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(if (isArtist) CircleShape else ShapeSm)
                    )
                    Text(
                        text = seed.title,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MixSecondaryActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    isLoading: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

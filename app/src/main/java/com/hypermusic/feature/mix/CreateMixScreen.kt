package com.hypermusic.feature.mix

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ErrorStateView
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.ArrowLeft
import com.hypermusic.core.designsystem.icon.Check
import com.hypermusic.core.designsystem.icon.Music
import com.hypermusic.core.designsystem.icon.Search
import com.hypermusic.core.designsystem.icon.X
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.designsystem.theme.ShapeSm
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.feature.shared.components.rememberResolvedArtistAvatarUrl
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

@Composable
fun CreateMixScreen(
    onNavigateBack: () -> Unit,
    onMixCreated: (mixId: String) -> Unit,
    viewModel: CreateMixViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var inlineMessage by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    val currentOnMixCreated by rememberUpdatedState(onMixCreated)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is CreateMixEvent.MixCreated -> currentOnMixCreated(event.mixId)
                is CreateMixEvent.ShowMessage -> inlineMessage = event.message to event.isError
            }
        }
    }

    LaunchedEffect(inlineMessage) {
        if (inlineMessage != null) {
            delay(2500L)
            inlineMessage = null
        }
    }

    BackHandler(enabled = uiState.step == CreateMixStep.ADJUST) {
        viewModel.backToPickMusic()
    }

    ScreenWrapper(disableSafeAreaTop = false, disableSafeAreaBottom = true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            when (uiState.step) {
                CreateMixStep.PICK_MUSIC -> PickMusicStep(
                    uiState = uiState,
                    inlineMessage = inlineMessage,
                    onSearchActiveChange = viewModel::setSearchActive,
                    onSearchQueryChange = viewModel::searchSeeds,
                    onSearchSubmit = viewModel::submitSearch,
                    onSeedClick = viewModel::toggleSeedSelection,
                    onRemoveSeed = viewModel::removeSeed,
                    onRetry = viewModel::retryCurrentList,
                    onNext = viewModel::goToAdjustStep,
                    onClose = onNavigateBack
                )

                CreateMixStep.ADJUST -> AdjustMixStep(
                    uiState = uiState,
                    inlineMessage = inlineMessage,
                    onBack = viewModel::backToPickMusic,
                    onClose = onNavigateBack,
                    onVarietyChange = viewModel::setVariety,
                    onDiscoveryChange = viewModel::setDiscovery,
                    onFilterToggle = viewModel::toggleFilterChip,
                    onReset = viewModel::resetAdjustments,
                    onDone = viewModel::createMix
                )
            }
        }
    }
}

@Composable
private fun PickMusicStep(
    uiState: CreateMixUiState,
    inlineMessage: Pair<String, Boolean>?,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: (String) -> Unit,
    onSeedClick: (MixSeed) -> Unit,
    onRemoveSeed: (MixSeed) -> Unit,
    onRetry: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val selectedIds = remember(uiState.selectedSeeds) {
        uiState.selectedSeeds.mapTo(hashSetOf()) { it.id }
    }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedContent(
                targetState = uiState.isSearchActive,
                transitionSpec = {
                    if (targetState) {
                        (fadeIn(tween(180)) + slideInHorizontally(tween(200)) { it / 10 }) togetherWith
                            (fadeOut(tween(140)) + slideOutHorizontally(tween(140)) { -it / 14 })
                    } else {
                        (fadeIn(tween(180)) + slideInHorizontally(tween(200)) { -it / 14 }) togetherWith
                            (fadeOut(tween(140)) + slideOutHorizontally(tween(140)) { it / 10 })
                    }
                },
                label = "PickMusicHeaderTransition",
                modifier = Modifier.weight(1f)
            ) { searchActive ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (searchActive) {
                        LaunchedEffect(Unit) {
                            focusRequester.requestFocus()
                        }

                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                onSearchActiveChange(false)
                            }
                        ) {
                            Icon(
                                imageVector = AppIcons.ArrowLeft,
                                contentDescription = "Close search",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        Surface(
                            shape = ShapeFull,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BasicTextField(
                                    value = uiState.searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            focusManager.clearFocus()
                                            onSearchSubmit(uiState.searchQuery)
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(focusRequester),
                                    decorationBox = { innerTextField ->
                                        Box(contentAlignment = Alignment.CenterStart) {
                                            if (uiState.searchQuery.isEmpty()) {
                                                Text(
                                                    text = "Search artists or songs",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            innerTextField()
                                        }
                                    }
                                )
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onSearchQueryChange("") },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.X,
                                            contentDescription = "Clear search",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (uiState.selectedSeeds.isNotEmpty()) {
                                SelectedSeedsHeaderCluster(
                                    seeds = uiState.selectedSeeds,
                                    onRemoveSeed = onRemoveSeed
                                )
                            } else {
                                Text(
                                    text = "Pick music",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(onClick = { onSearchActiveChange(true) }) {
                            Icon(
                                imageVector = AppIcons.Search,
                                contentDescription = "Search artists or songs",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }

            IconButton(onClick = onClose) {
                Icon(
                    imageVector = AppIcons.X,
                    contentDescription = "Close",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val isSearching = uiState.isActiveSearchQuery
            val isLoading = if (isSearching) uiState.isSearching else uiState.isLoadingSeeds
            val error = if (isSearching) uiState.searchError else uiState.seedsError
            val seeds = uiState.displayedSeeds

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        WaveLoader()
                    }
                }

                error != null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        ErrorStateView(error = error, onRetry = onRetry)
                    }
                }

                seeds.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateView(
                            icon = if (isSearching) AppIcons.Search else AppIcons.Music,
                            title = if (isSearching) "No matching music" else "No suggestions yet",
                            subtitle = if (isSearching) {
                                "Try searching for another artist or song."
                            } else {
                                "Search for artists or songs to start your mix."
                            },
                            actionLabel = if (!isSearching) "Search music" else null,
                            actionIcon = if (!isSearching) AppIcons.Search else null,
                            onAction = if (!isSearching) ({ onSearchActiveChange(true) }) else null
                        )
                    }
                }

                else -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 104.dp),
                            modifier = Modifier
                                .widthIn(max = 960.dp)
                                .fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(
                                items = seeds,
                                key = { "${it.type}_${it.id}" }
                            ) { seed ->
                                MixSeedGridTile(
                                    seed = seed,
                                    isSelected = seed.id in selectedIds,
                                    onClick = { onSeedClick(seed) }
                                )
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                InlineFeedbackBanner(inlineMessage = inlineMessage)

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val countText = if (uiState.selectedSeeds.isEmpty()) {
                            "Pick 1–$MAX_MIX_SEEDS artists or songs"
                        } else {
                            "${uiState.selectedSeeds.size} selected • Max $MAX_MIX_SEEDS"
                        }

                        Text(
                            text = countText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        )

                        Button(
                            onClick = onNext,
                            enabled = uiState.selectedSeeds.isNotEmpty(),
                            shape = ShapeFull,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = "Next",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MixSeedGridTile(
    seed: MixSeed,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val isArtist = seed.type.equals("artist", ignoreCase = true)
    val resolvedArtworkUrl = if (isArtist) {
        rememberResolvedArtistAvatarUrl(artistId = seed.id, fallbackUrl = seed.artworkUrl)
    } else {
        seed.artworkUrl
    }
    val artworkShape = if (isArtist) CircleShape else ShapeSm
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
        } else {
            Color.Transparent
        },
        label = "SeedSelectionBorder"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ShapeSm)
            .semantics {
                selected = isSelected
                contentDescription = "${seed.title}${if (isSelected) ", selected" else ""}"
            }
            .clickable(role = Role.Checkbox, onClick = onClick),
        horizontalAlignment = if (isArtist) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(artworkShape)
                .border(
                    width = if (isSelected) 1.5.dp else 0.dp,
                    color = borderColor,
                    shape = artworkShape
                )
        ) {
            MediaArtwork(
                imageUrl = resolvedArtworkUrl,
                contentDescription = null,
                trackType = seed.type,
                contentScale = ContentScale.Crop,
                quality = ArtworkQuality.THUMBNAIL,
                modifier = Modifier.fillMaxSize()
            )
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = seed.title,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = if (isArtist) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (isArtist) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )

        if (!isArtist && !seed.subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = seed.subtitle.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SelectedSeedsHeaderCluster(
    seeds: List<MixSeed>,
    onRemoveSeed: (MixSeed) -> Unit,
    modifier: Modifier = Modifier
) {
    val avatarSize = 34.dp
    val step = 24.dp
    val count = seeds.size
    val clusterWidth = if (count <= 0) 0.dp else avatarSize + step * (count - 1)

    Box(
        modifier = modifier
            .width(clusterWidth)
            .height(avatarSize),
        contentAlignment = Alignment.CenterStart
    ) {
        seeds.forEachIndexed { index, seed ->
            val isArtist = seed.type.equals("artist", ignoreCase = true)
            val resolvedArtworkUrl = if (isArtist) {
                rememberResolvedArtistAvatarUrl(artistId = seed.id, fallbackUrl = seed.artworkUrl)
            } else {
                seed.artworkUrl
            }
            val shape = if (isArtist) CircleShape else ShapeSm
            MediaArtwork(
                imageUrl = resolvedArtworkUrl,
                contentDescription = "Remove ${seed.title}",
                trackType = seed.type,
                contentScale = ContentScale.Crop,
                quality = ArtworkQuality.THUMBNAIL,
                modifier = Modifier
                    .offset(x = step * index)
                    .zIndex((count - index).toFloat())
                    .size(avatarSize)
                    .clip(shape)
                    .border(1.5.dp, MaterialTheme.colorScheme.background, shape)
                    .clickable { onRemoveSeed(seed) }
            )
        }
    }
}

@Composable
private fun AdjustMixStep(
    uiState: CreateMixUiState,
    inlineMessage: Pair<String, Boolean>?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onVarietyChange: (MixVariety) -> Unit,
    onDiscoveryChange: (MixDiscovery) -> Unit,
    onFilterToggle: (String) -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = AppIcons.ArrowLeft,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            Text(
                text = "Adjust",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )

            IconButton(onClick = onClose) {
                Icon(
                    imageVector = AppIcons.X,
                    contentDescription = "Close",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
            ) {
                MixAdjustControls(
                    variety = uiState.variety,
                    discovery = uiState.discovery,
                    availableFilterChips = uiState.availableFilterChips,
                    isLoadingFilters = uiState.isLoadingFilters,
                    selectedFilterLabels = uiState.selectedFilterLabels,
                    onVarietyChange = onVarietyChange,
                    onDiscoveryChange = onDiscoveryChange,
                    onFilterToggle = onFilterToggle,
                    errorMessage = uiState.createError?.title
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                InlineFeedbackBanner(inlineMessage = inlineMessage)

                MixAdjustActionBar(
                    isSubmitting = uiState.isCreating,
                    onReset = onReset,
                    onDone = onDone,
                    doneLabel = "Done",
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun InlineFeedbackBanner(inlineMessage: Pair<String, Boolean>?) {
    AnimatedVisibility(
        visible = inlineMessage != null,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        inlineMessage?.let { (message, isError) ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

package com.hypermusic.feature.stats.recap

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationEndReason
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hypermusic.core.designsystem.components.BlurredArtworkImage
import com.hypermusic.core.designsystem.components.EmptyStateView
import com.hypermusic.core.designsystem.components.ScreenWrapper
import com.hypermusic.core.designsystem.components.WaveLoader
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.BarChart2
import com.hypermusic.core.designsystem.icon.Check
import com.hypermusic.core.designsystem.icon.Share2
import com.hypermusic.core.designsystem.icon.Volume2
import com.hypermusic.core.designsystem.icon.VolumeX
import com.hypermusic.core.designsystem.icon.X
import com.hypermusic.core.designsystem.theme.ShapeFull
import com.hypermusic.core.utils.DynamicColors
import com.hypermusic.core.utils.rememberDynamicColors
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastType
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.math.roundToInt

private const val AUTO_SLIDE_DURATION_MS = 6_000L
private const val HOLD_PAUSE_DELAY_MS = 140L

internal fun resolveStoryTapPage(
    currentPage: Int,
    lastIndex: Int,
    tapX: Float,
    viewportWidth: Int
): Int? {
    if (viewportWidth <= 0 || lastIndex <= 0) return null
    val isLeftTap = tapX < viewportWidth * 0.30f
    return when {
        isLeftTap && currentPage > 0 -> currentPage - 1
        !isLeftTap && currentPage < lastIndex -> currentPage + 1
        else -> null
    }
}

private data class SlideAuraPalette(
    val top: Color,
    val mid: Color,
    val bottom: Color,
    val accent: Color
)

private fun slidePaletteFor(
    dynamicTop: Color,
    dynamicMid: Color,
    dynamicDark: Color,
    appAccent: Color,
    surface: Color,
    isDarkTheme: Boolean
): SlideAuraPalette = if (isDarkTheme) {
    SlideAuraPalette(dynamicTop, dynamicMid, dynamicDark, appAccent)
} else {
    SlideAuraPalette(surface, surface, surface, appAccent)
}

@Composable
fun RecapScreen(
    onNavigateBack: () -> Unit,
    viewModel: RecapViewModel = koinViewModel(),
    toastViewModel: GlobalToastViewModel = koinInject()
) {
    val uiState by viewModel.uiState.collectAsState()
    val previewState by viewModel.previewState.collectAsState()
    val currentTrackId = previewState.activeTrackId
    val isPlaying = previewState.isPlaying
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val slides = uiState.slides
    val pagerState = rememberPagerState(pageCount = { slides.size.coerceAtLeast(1) })
    val settledSlide = slides.getOrNull(pagerState.settledPage)
    val visibleSlide = slides.getOrNull(pagerState.currentPage) ?: settledSlide
    val appBackground = MaterialTheme.colorScheme.background
    val isDarkTheme = appBackground.luminance() < 0.5f
    val artworkForSlide = when (visibleSlide) {
        is RecapSlide.Intro -> visibleSlide.heroArtworkUrl
        is RecapSlide.PeakEra -> visibleSlide.soundtrackTrack?.artwork
        is RecapSlide.TopObsession -> visibleSlide.leadTrack.track.artwork
        is RecapSlide.TopRotation -> visibleSlide.soundtrackTrack?.artwork
        is RecapSlide.ArtistOrbit -> visibleSlide.leadArtist.artworkUrl
        is RecapSlide.Milestones -> visibleSlide.leadAlbum?.artworkUrl
        is RecapSlide.Summary -> visibleSlide.summary.topTracks.firstOrNull()?.track?.artwork
            ?: visibleSlide.summary.topArtists.firstOrNull()?.artworkUrl
        null -> null
    }
    val dynamicColors = rememberDynamicColors(
        context = context,
        imageUrl = artworkForSlide,
        defaultBackground = MaterialTheme.colorScheme.surface
    )
    val appAccent = MaterialTheme.colorScheme.primary
    val targetPalette = remember(visibleSlide, dynamicColors, appAccent, appBackground, isDarkTheme) {
        slidePaletteFor(
            dynamicTop = dynamicColors.gradientTop,
            dynamicMid = dynamicColors.gradientMid,
            dynamicDark = dynamicColors.gradientDark,
            appAccent = appAccent,
            surface = appBackground,
            isDarkTheme = isDarkTheme
        )
    }

    val topAura by animateColorAsState(targetPalette.top, tween(520), label = "AuraTop")
    val midAura by animateColorAsState(targetPalette.mid, tween(520), label = "AuraMid")
    val bottomAura by animateColorAsState(targetPalette.bottom, tween(520), label = "AuraBottom")
    val accentAura by animateColorAsState(targetPalette.accent, tween(520), label = "AuraAccent")

    val infiniteTransition = rememberInfiniteTransition(label = "RecapOrbs")
    val orbDrift by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "OrbDrift"
    )

    var isSoundEnabled by remember { mutableStateOf(true) }
    var isLifecyclePaused by remember { mutableStateOf(false) }
    var isTouchPressed by remember { mutableStateOf(false) }
    var isHoldPaused by remember { mutableStateOf(false) }
    val slideProgress = remember { Animatable(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(isTouchPressed) {
        if (isTouchPressed) {
            delay(HOLD_PAUSE_DELAY_MS)
            isHoldPaused = true
        } else {
            isHoldPaused = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isLifecyclePaused = true
                    viewModel.pausePreview()
                }
                Lifecycle.Event.ON_RESUME -> isLifecyclePaused = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(context) {
        onDispose {
            viewModel.stopPreview()
            val activity = context.findActivity()
            val hostActive = activity != null &&
                !activity.isFinishing &&
                !activity.isChangingConfigurations &&
                (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
            if (hostActive) {
                viewModel.resumeMainIfPausedByUs()
            }
        }
    }

    ScreenWrapper(disableSafeAreaTop = true) {
        Box(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.TopCenter
        ) {
            if (!artworkForSlide.isNullOrBlank()) {
                BlurredArtworkImage(
                    artworkUrl = artworkForSlide,
                    blurRadius = 32.dp,
                    modifier = Modifier.alpha(if (isDarkTheme) 0.48f else 0.30f)
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            topAura.copy(alpha = if (isDarkTheme) 0.62f else 0.78f),
                            midAura.copy(alpha = if (isDarkTheme) 0.78f else 0.88f),
                            bottomAura.copy(alpha = if (isDarkTheme) 0.90f else 0.94f)
                        )
                    )
                )
            )
            RecapAtmosphere(accentColor = accentAura, drift = orbDrift, modifier = Modifier.fillMaxSize())

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars),
                contentAlignment = Alignment.TopCenter
            ) {
                when {
                    uiState.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            WaveLoader()
                        }
                    }
                    slides.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            IconButton(
                                onClick = onNavigateBack,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.X,
                                    contentDescription = "Close",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                EmptyStateView(
                                    icon = AppIcons.BarChart2,
                                    title = "No ${uiState.selectedEvent.periodLabel} recap yet",
                                    subtitle = "Not enough listening data for this year."
                                )
                            }
                        }
                    }
                    else -> {
                        LaunchedEffect(pagerState.settledPage, uiState.selectedEvent.key, slides.size) {
                            val page = pagerState.settledPage
                            if (slides.isEmpty() || page >= slides.lastIndex) {
                                slideProgress.snapTo(1f)
                                return@LaunchedEffect
                            }
                            slideProgress.snapTo(0f)

                            while (slideProgress.value < 1f && isActive) {
                                snapshotFlow {
                                    isHoldPaused || isLifecyclePaused || pagerState.isScrollInProgress
                                }.distinctUntilChanged().first { paused -> !paused }

                                val remainingFraction = (1f - slideProgress.value).coerceIn(0f, 1f)
                                val remainingMs = (remainingFraction * AUTO_SLIDE_DURATION_MS)
                                    .roundToInt()
                                    .coerceAtLeast(1)

                                var finished = false
                                coroutineScope {
                                    val animJob = launch {
                                        val result = slideProgress.animateTo(
                                            targetValue = 1f,
                                            animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing)
                                        )
                                        finished = result.endReason == AnimationEndReason.Finished
                                    }
                                    val pauseWatcher = launch {
                                        snapshotFlow {
                                            isHoldPaused || isLifecyclePaused || pagerState.isScrollInProgress
                                        }.distinctUntilChanged().first { paused -> paused }
                                        animJob.cancel()
                                    }
                                    animJob.join()
                                    pauseWatcher.cancel()
                                }
                                if (finished) break
                            }

                            if (isActive &&
                                pagerState.settledPage == page &&
                                page < slides.lastIndex &&
                                !isHoldPaused &&
                                !isLifecyclePaused &&
                                !pagerState.isScrollInProgress
                            ) {
                                pagerState.animateScrollToPage(page + 1)
                            }
                        }

                        LaunchedEffect(pagerState.settledPage, isSoundEnabled, isLifecyclePaused, uiState.selectedEvent.key, slides.size) {
                            if (!isSoundEnabled || isLifecyclePaused) {
                                viewModel.pausePreview()
                                return@LaunchedEffect
                            }
                            val targetTrack = slides.getOrNull(pagerState.settledPage)?.soundtrackTrack ?: run {
                                viewModel.pausePreview()
                                return@LaunchedEffect
                            }
                            delay(140L)
                            if (!isActive || !isSoundEnabled || isLifecyclePaused) return@LaunchedEffect
                            viewModel.playSlideTrack(targetTrack)
                        }

                        val isSummarySlide = settledSlide is RecapSlide.Summary
                        LaunchedEffect(isSummarySlide, uiState.selectedEvent.key) {
                            if (isSummarySlide) {
                                viewModel.markRecapCompleted(uiState.selectedEvent.key)
                            }
                        }

                        Column(
                            modifier = Modifier
                                .widthIn(max = 580.dp)
                                .fillMaxSize()
                        ) {
                            StoryProgressBarRow(
                                totalSlides = slides.size,
                                currentIndex = pagerState.settledPage,
                                activeProgress = { slideProgress.value },
                                accentColor = accentAura,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "HYPERMUSIC RECAP",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.4.sp
                                    ),
                                    color = accentAura,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val activeAudioTrack = settledSlide?.soundtrackTrack
                                    if (activeAudioTrack != null) {
                                        IconButton(
                                            onClick = { isSoundEnabled = !isSoundEnabled },
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.82f))
                                        ) {
                                            Icon(
                                                imageVector = if (isSoundEnabled) AppIcons.Volume2 else AppIcons.VolumeX,
                                                contentDescription = if (isSoundEnabled) "Mute recap soundtrack" else "Play recap soundtrack",
                                                tint = if (isSoundEnabled) accentAura else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    IconButton(onClick = onNavigateBack) {
                                        Icon(
                                            imageVector = AppIcons.X,
                                            contentDescription = "Close recap",
                                            tint = MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                isTouchPressed = event.changes.any { it.pressed }
                                            }
                                        }
                                    }
                                    .pointerInput(slides.size) {
                                        if (slides.size <= 1) return@pointerInput
                                        detectTapGestures { offset ->
                                            val targetPage = resolveStoryTapPage(
                                                currentPage = pagerState.currentPage,
                                                lastIndex = slides.lastIndex,
                                                tapX = offset.x,
                                                viewportWidth = size.width
                                            ) ?: return@detectTapGestures
                                            scope.launch {
                                                pagerState.animateScrollToPage(targetPage)
                                            }
                                        }
                                    }
                            ) {
                                HorizontalPager(
                                    state = pagerState,
                                    beyondViewportPageCount = 1,
                                    key = { index -> slides.getOrNull(index)?.key ?: "page_$index" },
                                    modifier = Modifier.fillMaxSize()
                                ) { pageIndex ->
                                    val slide = slides.getOrNull(pageIndex) ?: return@HorizontalPager
                                    val isSlideActive = pageIndex == pagerState.settledPage

                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                val rawOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                                                val absOffset = abs(rawOffset).coerceIn(0f, 1f)
                                                val scale = lerp(0.91f, 1f, 1f - absOffset)
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = lerp(0.45f, 1f, 1f - absOffset)
                                            }
                                    ) {
                                        when (slide) {
                                            is RecapSlide.Intro -> RecapIntroSlide(
                                                slide = slide,
                                                accentColor = accentAura,
                                                isActive = isSlideActive
                                            )
                                            is RecapSlide.PeakEra -> RecapPeakSlide(
                                                slide = slide,
                                                accentColor = accentAura,
                                                isActive = isSlideActive
                                            )
                                            is RecapSlide.TopObsession -> RecapTopTrackSlide(
                                                slide = slide,
                                                accentColor = accentAura,
                                                isActive = isSlideActive
                                            )
                                            is RecapSlide.TopRotation -> RecapRotationSlide(
                                                slide = slide,
                                                accentColor = accentAura,
                                                isActive = isSlideActive,
                                                currentTrackId = currentTrackId,
                                                isPlaying = isPlaying
                                            )
                                            is RecapSlide.ArtistOrbit -> RecapArtistSlide(
                                                slide = slide,
                                                accentColor = accentAura,
                                                orbFloat = orbDrift
                                            )
                                            is RecapSlide.Milestones -> RecapMilestoneSlide(
                                                slide = slide,
                                                accentColor = accentAura
                                            )
                                            is RecapSlide.Summary -> SummarySlideContent(
                                                slide = slide,
                                                dynamicColors = dynamicColors,
                                                onShareImage = { graphicsLayer ->
                                                    scope.launch {
                                                        val ok = shareRecapCardBitmap(context, graphicsLayer, slide.event)
                                                        if (!ok) {
                                                            toastViewModel.showToast("Couldn't share recap image", ToastType.ERROR)
                                                        }
                                                    }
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
    }
}

@Composable
private fun StoryProgressBarRow(
    totalSlides: Int,
    currentIndex: Int,
    activeProgress: () -> Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        repeat(totalSlides) { index ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(3.dp)
                    .clip(ShapeFull)
                    .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f))
            ) {
                when {
                    index < currentIndex -> {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f))
                        )
                    }
                    index == currentIndex -> {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = activeProgress().coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                                .background(accentColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummarySlideContent(
    slide: RecapSlide.Summary,
    dynamicColors: DynamicColors,
    onShareImage: (GraphicsLayer) -> Unit
) {
    val themes = remember(dynamicColors) { recapCardThemes(dynamicColors) }
    var selectedThemeIndex by remember(slide.event.key) { mutableIntStateOf(0) }
    val currentTheme = themes.getOrElse(selectedThemeIndex) { themes.first() }
    val graphicsLayer = rememberGraphicsLayer()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = "SHARE CARD",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            )
            Text(
                text = "Your recap",
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = FontFamily.Serif,
                fontSize = 29.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.7).sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    graphicsLayer.record {
                        this@drawWithContent.drawContent()
                    }
                    drawLayer(graphicsLayer)
                }
        ) {
            RecapSharePosterCard(
                event = slide.event,
                summary = slide.summary,
                theme = currentTheme
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "STYLE",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.64f),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp),
                modifier = Modifier.weight(1f)
            )
            themes.forEachIndexed { index, theme ->
                val isSelected = index == selectedThemeIndex
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .then(
                            if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(theme.previewColor)
                            .then(
                                if (!isSelected) {
                                    Modifier.border(
                                        1.dp,
                                        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.25f),
                                        CircleShape
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable { selectedThemeIndex = index },
                        contentAlignment = Alignment.Center
                    ) {
                        val checkScale by animateFloatAsState(
                            targetValue = if (isSelected) 1f else 0f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "recapThemeCheck"
                        )
                        if (checkScale > 0.05f) {
                            Icon(
                                imageVector = AppIcons.Check,
                                contentDescription = theme.name,
                                tint = if (theme.previewColor.luminance() > 0.5f) Color.Black else Color.White,
                                modifier = Modifier
                                    .size(13.dp)
                                    .graphicsLayer {
                                        scaleX = checkScale
                                        scaleY = checkScale
                                    }
                            )
                        }
                    }
                }
            }
        }

        Button(
            onClick = { onShareImage(graphicsLayer) },
            shape = ShapeFull,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Icon(
                imageVector = AppIcons.Share2,
                contentDescription = null,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Share recap",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

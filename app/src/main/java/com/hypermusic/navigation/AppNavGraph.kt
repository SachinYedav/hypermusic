package com.hypermusic.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hypermusic.core.data.repository.AppUpdateRepository
import com.hypermusic.core.data.repository.LocalMediaRepository
import com.hypermusic.core.designsystem.theme.LocalBottomContentPadding
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.RecapEventSpec
import com.hypermusic.core.model.StatsPeriod
import com.hypermusic.core.model.StatsSectionType
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.feature.downloads.DownloadScreen
import com.hypermusic.feature.equalizer.EqualizerScreen
import com.hypermusic.feature.explore.ExploreCategoryScreen
import com.hypermusic.feature.explore.ExploreHomeScreen
import com.hypermusic.feature.home.HomeScreen
import com.hypermusic.feature.library.HistoryScreen
import com.hypermusic.feature.library.LibraryScreen
import com.hypermusic.feature.library.LikedSongsScreen
import com.hypermusic.feature.library.SavedEpisodesScreen
import com.hypermusic.feature.mix.CreateMixScreen
import com.hypermusic.feature.mix.MixDetailScreen
import com.hypermusic.feature.player.PlayerSheet
import com.hypermusic.feature.ringtone.RingtoneEditorScreen
import com.hypermusic.feature.search.SearchScreen
import com.hypermusic.feature.search.recognition.SongRecognitionSheet
import com.hypermusic.feature.search.recognition.SoundSearchHistoryScreen
import com.hypermusic.feature.search.voice.VoiceSearchSheet
import com.hypermusic.feature.settings.screens.AboutScreen
import com.hypermusic.feature.settings.screens.AppUpdatesScreen
import com.hypermusic.feature.settings.screens.AudioSettingsScreen
import com.hypermusic.feature.settings.screens.ContentPrivacySettingsScreen
import com.hypermusic.feature.settings.screens.DownloadsSettingsScreen
import com.hypermusic.feature.settings.screens.LegalScreen
import com.hypermusic.feature.settings.screens.OpenSourceLicensesScreen
import com.hypermusic.feature.settings.screens.PlaybackSettingsScreen
import com.hypermusic.feature.settings.screens.SettingsScreen
import com.hypermusic.feature.shared.components.ArtistSelectionOverlay
import com.hypermusic.feature.shared.components.GlobalActionSheetOverlay
import com.hypermusic.feature.shared.components.GlobalToastOverlay
import com.hypermusic.feature.shared.screens.ArtistScreen
import com.hypermusic.feature.shared.screens.CatalogScreen
import com.hypermusic.feature.shared.screens.CollectionScreen
import com.hypermusic.feature.shared.screens.SongCreditsScreen
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastType
import com.hypermusic.feature.stats.StatsLeaderboardScreen
import com.hypermusic.feature.stats.StatsScreen
import com.hypermusic.feature.stats.recap.RecapScreen
import com.hypermusic.feature.widget.preview.WidgetPreviewScreen
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject
import kotlin.math.roundToInt

@Composable
fun AppNavGraph(
    playerRepository: PlayerRepository = koinInject(),
    appUpdateRepository: AppUpdateRepository = koinInject(),
    musicService: MusicService = koinInject(),
    localMedia: LocalMediaRepository = koinInject(),
    toastViewModel: GlobalToastViewModel = koinInject(),
    navigationEventBus: NavigationEventBus = koinInject()
) {
    val navController = rememberNavController()
    val currentTrack by playerRepository.currentTrack.collectAsState()
    var isCreateOpen by remember { mutableStateOf(false) }
    var isCreatingPlaylist by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    AppNavigationEffects(
        navController = navController,
        navigationEventBus = navigationEventBus,
        playerRepository = playerRepository,
        musicService = musicService,
        localMedia = localMedia,
        toastViewModel = toastViewModel
    )
    AppStartupFeedbackEffects(
        appUpdateRepository = appUpdateRepository,
        playerRepository = playerRepository,
        toastViewModel = toastViewModel,
        onNavigateToUpdates = { navController.navigateSafely("app_updates") }
    )

    val onNavigateBack: () -> Unit = { navController.popBackStackSafely() }
    val navigateToCollection: (String, String, String?, String?, String?) -> Unit =
        { type, id, title, subtitle, artworkUrl ->
            navController.navigateToCollection(type, id, title, subtitle, artworkUrl)
        }
    val navigateToCatalog: (String, String?, String?) -> Unit = { endpoint, title, subtitle ->
        navController.navigateToCatalog(endpoint, title, subtitle)
    }
    val navigateToCategory: (String, String) -> Unit = { id, title ->
        navController.navigateToCategory(id, title)
    }
    val navigateToStatsLeaderboard: (StatsSectionType, StatsPeriod, String) -> Unit =
        { sectionType, period, title ->
            navController.navigateToStatsLeaderboard(sectionType, period, title)
        }
    val navigateToRecap: (RecapEventSpec) -> Unit = { event ->
        navController.navigateToRecap(event)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val navBarBottom = WindowInsets.navigationBars.getBottom(density)
        val navBarBottomDp = with(density) { navBarBottom.toDp() }
        val bottomBarHeightPx = with(density) { BottomNavContentHeight.toPx() } + navBarBottom.toFloat()

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route
        val isRingtoneEditor = currentRoute?.startsWith("ringtone_editor/") == true
        val isRecap = currentRoute?.startsWith("recap") == true
        val isCreateMix = currentRoute == "create_mix"
        val isSettingsFlow = isSettingsRoute(currentRoute)
        val hideChrome = isRingtoneEditor || isRecap || isCreateMix || isSettingsFlow

        LaunchedEffect(navBackStackEntry?.id, hideChrome) {
            isCreateOpen = false
        }

        val totalBottomPadding = if (hideChrome) {
            navBarBottomDp + 16.dp
        } else if (currentTrack != null) {
            BottomNavContentHeight + navBarBottomDp + 64.dp + 16.dp
        } else {
            BottomNavContentHeight + navBarBottomDp + 16.dp
        }

        CompositionLocalProvider(LocalBottomContentPadding provides totalBottomPadding) {
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier.fillMaxSize()
            ) {
                composable("home") {
                    HomeScreen(
                        onNavigateToCollection = navigateToCollection,
                        onNavigateToCatalog = navigateToCatalog,
                        onNavigateToCategory = navigateToCategory,
                        onNavigateToLikedSongs = { navController.navigateSafely("liked_songs") },
                        onNavigateToDownloads = {
                            if (navController.navigateToBottomTab("library", resetToRoot = true)) {
                                navigationEventBus.setLibraryFilter("Downloads")
                            }
                        },
                        onNavigateToSavedEpisodes = { navController.navigateSafely("saved_episodes") },
                        onNavigateToRecap = navigateToRecap,
                        onNavigateToSettings = { navController.navigateSafely("settings") },
                        onNavigateToAutoMix = { seedTrackId ->
                            navController.navigateSafely("auto_mix/${Uri.encode(seedTrackId)}")
                        },
                        onNavigateToCustomMix = { mixId ->
                            navController.navigateSafely("custom_mix/${Uri.encode(mixId)}")
                        }
                    )
                }
                composable("explore") {
                    ExploreHomeScreen(
                        onNavigateToCollection = navigateToCollection,
                        onNavigateToCatalog = navigateToCatalog,
                        onNavigateToCategory = navigateToCategory,
                        onNavigateToSearch = {
                            if (navController.navigateToBottomTab("search", resetToRoot = true)) {
                                navigationEventBus.triggerAutoFocusSearch()
                            }
                        }
                    )
                }
                composable("search") {
                    SearchScreen(
                        onNavigateToCategory = navigateToCategory,
                        onNavigateToCollection = navigateToCollection
                    )
                }
                composable("sound_search_history") {
                    SoundSearchHistoryScreen(
                        onNavigateBack = onNavigateBack,
                        onOpenInSearch = { query ->
                            if (navController.popBackStackSafely()) {
                                navigationEventBus.submitRecognitionSearchQuery(query)
                            }
                        }
                    )
                }
                composable(
                    route = "explore/{categoryId}/{title}",
                    arguments = listOf(
                        navArgument("categoryId") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType }
                    )
                ) {
                    ExploreCategoryScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToCollection = navigateToCollection,
                        onNavigateToCatalog = navigateToCatalog,
                        onNavigateToCategory = navigateToCategory,
                        onNavigateToSearch = {
                            if (navController.navigateToBottomTab("search", resetToRoot = true)) {
                                navigationEventBus.triggerAutoFocusSearch()
                            }
                        }
                    )
                }
                composable(
                    route = "collection/{type}/{id}?title={title}&subtitle={subtitle}&artworkUrl={artworkUrl}",
                    arguments = listOf(
                        navArgument("type") { type = NavType.StringType },
                        navArgument("id") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType; nullable = true },
                        navArgument("subtitle") { type = NavType.StringType; nullable = true },
                        navArgument("artworkUrl") { type = NavType.StringType; nullable = true }
                    )
                ) { backStackEntry ->
                    val type = backStackEntry.arguments?.getString("type") ?: "album"
                    CollectionScreen(
                        type = type,
                        onNavigateBack = onNavigateBack,
                        onNavigateToCollection = navigateToCollection
                    )
                }
                artistRoute(
                    route = "artist/{id}",
                    onNavigateBack = onNavigateBack,
                    onNavigateToCollection = navigateToCollection,
                    onNavigateToCatalog = navigateToCatalog
                )
                artistRoute(
                    route = "user_profile/{id}",
                    isUserProfileDefault = true,
                    onNavigateBack = onNavigateBack,
                    onNavigateToCollection = navigateToCollection,
                    onNavigateToCatalog = navigateToCatalog
                )
                composable(
                    route = "catalog/{endpoint}?title={title}&subtitle={subtitle}",
                    arguments = listOf(
                        navArgument("endpoint") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType; nullable = true },
                        navArgument("subtitle") { type = NavType.StringType; nullable = true }
                    )
                ) {
                    CatalogScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToCollection = navigateToCollection
                    )
                }
                composable("downloads") {
                    DownloadScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToStorageSettings = { navController.navigateSafely("settings/downloads") }
                    )
                }
                composable("history") {
                    HistoryScreen(onNavigateBack = onNavigateBack)
                }
                composable("library") {
                    LibraryScreen(
                        onNavigateToLikedSongs = { navController.navigateSafely("liked_songs") },
                        onNavigateToSavedEpisodes = { navController.navigateSafely("saved_episodes") },
                        onNavigateToCollection = navigateToCollection,
                        onNavigateToDownloads = { navController.navigateSafely("downloads") },
                        onNavigateToHistory = { navController.navigateSafely("history") },
                        onNavigateToStatistics = { navController.navigateSingleTop("statistics") },
                        onNavigateToCustomMix = { mixId ->
                            navController.navigateSafely("custom_mix/${Uri.encode(mixId)}")
                        }
                    )
                }
                composable("create_mix") {
                    CreateMixScreen(
                        onNavigateBack = onNavigateBack,
                        onMixCreated = { mixId ->
                            navController.navigate("custom_mix/${Uri.encode(mixId)}") {
                                popUpTo("create_mix") { inclusive = true }
                            }
                        }
                    )
                }
                composable(
                    route = "custom_mix/{mixId}",
                    arguments = listOf(navArgument("mixId") { type = NavType.StringType })
                ) {
                    MixDetailScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToCollection = navigateToCollection
                    )
                }
                composable(
                    route = "auto_mix/{autoSeedId}",
                    arguments = listOf(navArgument("autoSeedId") { type = NavType.StringType })
                ) {
                    MixDetailScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToCollection = navigateToCollection,
                        onPromotedToCustomMix = { newMixId ->
                            navController.navigate("custom_mix/${Uri.encode(newMixId)}") {
                                popUpTo("auto_mix/{autoSeedId}") { inclusive = true }
                            }
                        }
                    )
                }
                composable("statistics") {
                    StatsScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToCollection = navigateToCollection,
                        onNavigateToStatsLeaderboard = navigateToStatsLeaderboard,
                        onNavigateToRecap = navigateToRecap
                    )
                }
                composable(
                    route = "recap?year={year}&key={key}",
                    arguments = listOf(
                        navArgument("year") { type = NavType.StringType; nullable = true },
                        navArgument("key") { type = NavType.StringType; nullable = true }
                    )
                ) {
                    RecapScreen(onNavigateBack = onNavigateBack)
                }
                composable(
                    route = "statistics/{section}?timeframe={timeframe}&year={year}&month={month}&startDay={startDay}&endDay={endDay}&title={title}",
                    arguments = listOf(
                        navArgument("section") { type = NavType.StringType },
                        navArgument("timeframe") { type = NavType.StringType; nullable = true },
                        navArgument("year") { type = NavType.StringType; nullable = true },
                        navArgument("month") { type = NavType.StringType; nullable = true },
                        navArgument("startDay") { type = NavType.StringType; nullable = true },
                        navArgument("endDay") { type = NavType.StringType; nullable = true },
                        navArgument("title") { type = NavType.StringType; nullable = true }
                    )
                ) {
                    StatsLeaderboardScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToCollection = navigateToCollection
                    )
                }
                composable("liked_songs") {
                    LikedSongsScreen(onNavigateBack = onNavigateBack)
                }
                composable("saved_episodes") {
                    SavedEpisodesScreen(onNavigateBack = onNavigateBack)
                }
                composable("settings") {
                    SettingsScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToPlayback = { navController.navigateSafely("settings/playback") },
                        onNavigateToAudio = { navController.navigateSafely("settings/audio") },
                        onNavigateToDownloads = { navController.navigateSafely("settings/downloads") },
                        onNavigateToContent = { navController.navigateSafely("settings/content") },
                        onNavigateToWidgets = { navController.navigateSafely("widgets_preview") },
                        onNavigateToAppUpdates = { navController.navigateSafely("app_updates") },
                        onNavigateToAbout = { navController.navigateSafely("about") }
                    )
                }
                composable("settings/playback") {
                    PlaybackSettingsScreen(onNavigateBack = onNavigateBack)
                }
                composable("settings/audio") {
                    AudioSettingsScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToEqualizer = { navController.navigateSafely("equalizer") }
                    )
                }
                composable("settings/downloads") {
                    DownloadsSettingsScreen(onNavigateBack = onNavigateBack)
                }
                composable("settings/content") {
                    ContentPrivacySettingsScreen(onNavigateBack = onNavigateBack)
                }
                composable("about") {
                    AboutScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToLegal = { navController.navigateSafely("legal") },
                        onNavigateToOpenSource = { navController.navigateSafely("open_source_licenses") }
                    )
                }
                composable("app_updates") {
                    AppUpdatesScreen(onNavigateBack = onNavigateBack)
                }
                composable("widgets_preview") {
                    WidgetPreviewScreen(onNavigateBack = onNavigateBack)
                }
                composable("equalizer") {
                    EqualizerScreen(onNavigateBack = onNavigateBack)
                }
                composable("legal") {
                    LegalScreen(onNavigateBack = onNavigateBack)
                }
                composable("open_source_licenses") {
                    OpenSourceLicensesScreen(onNavigateBack = onNavigateBack)
                }
                composable(
                    route = "ringtone_editor/{trackId}?title={title}&artist={artist}&trackType={trackType}&isDeviceLocal={isDeviceLocal}",
                    arguments = listOf(
                        navArgument("trackId") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType; nullable = true },
                        navArgument("artist") { type = NavType.StringType; nullable = true },
                        navArgument("trackType") { type = NavType.StringType; defaultValue = "song" },
                        navArgument("isDeviceLocal") { type = NavType.BoolType; defaultValue = false }
                    )
                ) {
                    RingtoneEditorScreen(onNavigateBack = onNavigateBack)
                }
                composable(
                    route = "song_credits/{trackId}?title={title}&artist={artist}&album={album}&artworkUrl={artworkUrl}&trackType={trackType}&artistsJson={artistsJson}",
                    arguments = listOf(
                        navArgument("trackId") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType; nullable = true },
                        navArgument("artist") { type = NavType.StringType; nullable = true },
                        navArgument("album") { type = NavType.StringType; nullable = true },
                        navArgument("artworkUrl") { type = NavType.StringType; nullable = true },
                        navArgument("trackType") { type = NavType.StringType; defaultValue = "song" },
                        navArgument("artistsJson") { type = NavType.StringType; nullable = true }
                    )
                ) {
                    SongCreditsScreen(
                        onNavigateBack = onNavigateBack,
                        onNavigateToArtist = { id, isUserProfile ->
                            navController.navigateToArtistCredit(id, isUserProfile)
                        }
                    )
                }
            }
        }

        PlayerSheet(
            navController = navController,
            bottomBarHeight = bottomBarHeightPx,
            hideChrome = hideChrome,
            onNavigateToEqualizer = { navController.navigateSingleTop("equalizer") },
            onOpenRingtoneEditor = { track -> navController.navigateToRingtoneEditor(track) },
            onViewSongCredits = { track -> navController.navigateToSongCredits(track) },
            bottomBar = { modifier ->
                BottomNavigationBar(
                    navController = navController,
                    isCreateOpen = isCreateOpen,
                    onCreateClick = { isCreateOpen = !isCreateOpen },
                    modifier = modifier
                )
            }
        )

        if (!hideChrome) {
            CreatePopoverOverlay(
                visible = isCreateOpen,
                bottomBarHeightPx = bottomBarHeightPx.roundToInt(),
                onDismiss = { isCreateOpen = false },
                onCreatePlaylist = { name ->
                    if (!isCreatingPlaylist) {
                        isCreatingPlaylist = true
                        coroutineScope.launch {
                            try {
                                val newId = localMedia.createPlaylist(name, null)
                                toastViewModel.showToast("Playlist created", ToastType.SUCCESS)
                                navigateToCollection("playlist", newId, name, null, null)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                toastViewModel.showToast("Couldn't create playlist", ToastType.ERROR)
                            } finally {
                                isCreatingPlaylist = false
                            }
                        }
                    }
                },
                onOpenMixCreator = {
                    navController.navigateSafely("create_mix")
                }
            )
        }

        val isSongRecognitionOpen by navigationEventBus.isSongRecognitionOpen.collectAsState()
        if (isSongRecognitionOpen) {
            SongRecognitionSheet(
                onDismiss = { navigationEventBus.closeSongRecognition() },
                onOpenInSearch = { matchedQuery ->
                    navigationEventBus.closeSongRecognition()
                    navigationEventBus.submitRecognitionSearchQuery(matchedQuery)
                },
                onOpenHistory = {
                    navigationEventBus.closeSongRecognition()
                    navController.navigateToSoundSearchHistory()
                }
            )
        }

        val isVoiceSearchOpen by navigationEventBus.isVoiceSearchOpen.collectAsState()
        if (isVoiceSearchOpen) {
            VoiceSearchSheet(
                onDismiss = { navigationEventBus.closeVoiceSearch() },
                onSubmitQuery = { voiceQuery ->
                    navigationEventBus.closeVoiceSearch()
                    navigationEventBus.submitVoiceSearchQuery(voiceQuery)
                },
                onFallbackToSystemVoice = {
                    navigationEventBus.closeVoiceSearch()
                    navigationEventBus.triggerSystemVoiceSearch()
                }
            )
        }

        GlobalActionSheetOverlay(navController = navController)
        ArtistSelectionOverlay(navController = navController)
        GlobalToastOverlay()
    }
}

private fun NavGraphBuilder.artistRoute(
    route: String,
    isUserProfileDefault: Boolean? = null,
    onNavigateBack: () -> Unit,
    onNavigateToCollection: (String, String, String?, String?, String?) -> Unit,
    onNavigateToCatalog: (String, String?, String?) -> Unit
) {
    val arguments = buildList {
        add(navArgument("id") { type = NavType.StringType })
        if (isUserProfileDefault != null) {
            add(
                navArgument("isUserProfile") {
                    type = NavType.BoolType
                    defaultValue = isUserProfileDefault
                }
            )
        }
    }
    composable(route = route, arguments = arguments) {
        ArtistScreen(
            onNavigateBack = onNavigateBack,
            onNavigateToCollection = onNavigateToCollection,
            onNavigateToCatalog = onNavigateToCatalog
        )
    }
}

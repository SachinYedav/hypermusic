package com.hypermusic.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import com.hypermusic.core.data.repository.AppUpdateRepository
import com.hypermusic.core.data.repository.LocalMediaRepository
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.PlayerRepository
import com.hypermusic.core.utils.Logger
import com.hypermusic.core.utils.NetworkUtils
import com.hypermusic.core.utils.ShareType
import com.hypermusic.feature.shared.state.GlobalToastViewModel
import com.hypermusic.feature.shared.state.ToastAction
import com.hypermusic.feature.shared.state.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject

@Composable
internal fun AppNavigationEffects(
    navController: NavController,
    navigationEventBus: NavigationEventBus,
    playerRepository: PlayerRepository,
    musicService: MusicService,
    localMedia: LocalMediaRepository,
    toastViewModel: GlobalToastViewModel
) {
    val context = LocalContext.current
    val navTarget by navigationEventBus.navTargetFlow.collectAsState()

    LaunchedEffect(navTarget) {
        navTarget?.let { target ->
            try {
                val resetTabToRoot = target == "library" &&
                    navigationEventBus.libraryFilterTrigger.value != null
                navController.navigateSafely(
                    target = target,
                    requireResumed = false,
                    resetTabToRoot = resetTabToRoot
                )
            } catch (e: Exception) {
                Logger.e("AppNavGraph", "Navigation failed for $target", e)
            }
            navigationEventBus.consumeNavTarget()
        }
    }

    LaunchedEffect(navigationEventBus, navController, context) {
        navigationEventBus.deepLinkFlow.collectLatest { link ->
            if (link == null) return@collectLatest
            try {
                if (link.type.isPlayable) {
                    val connected = NetworkUtils.isConnected(context)
                    val track = localMedia.getTrack(link.id) ?: if (connected) {
                        val endpoint = if (link.type == ShareType.PODCAST_EPISODE) {
                            RadioEndpoint(videoId = link.id)
                        } else {
                            RadioEndpoint.track(link.id)
                        }
                        musicService.getRadioPage(endpoint).getOrThrow()
                            .tracks.firstOrNull { it.id == link.id }
                    } else {
                        null
                    }
                    if (navigationEventBus.deepLinkFlow.value !== link) return@collectLatest
                    if (track == null) {
                        val message = if (connected) {
                            "This shared item is unavailable"
                        } else {
                            "Connect to the internet to open this shared item"
                        }
                        toastViewModel.showToast(message, ToastType.ERROR)
                        return@collectLatest
                    }
                    val resolved = if (
                        link.type == ShareType.PODCAST_EPISODE &&
                        track.trackType == "song" &&
                        !track.isAudioTypeConfirmed
                    ) {
                        track.copy(trackType = "podcast_episode")
                    } else {
                        track
                    }
                    playerRepository.playTracks(
                        listOf(resolved),
                        source = PlaybackSource.single(resolved),
                        requireOfflineWhenDisconnected = true
                    )
                } else {
                    navController.awaitResumedShareDestination()
                    if (navigationEventBus.deepLinkFlow.value === link) {
                        navController.navigateToCollection(link.type.parameter, link.id)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e("AppNavGraph", "Deep link failed for ${link.type.parameter}:${link.id}", e)
                if (navigationEventBus.deepLinkFlow.value === link) {
                    toastViewModel.showToast("Unable to open shared link", ToastType.ERROR)
                }
            } finally {
                navigationEventBus.consumeDeepLink(link)
            }
        }
    }
}

@Composable
internal fun AppStartupFeedbackEffects(
    appUpdateRepository: AppUpdateRepository,
    playerRepository: PlayerRepository,
    toastViewModel: GlobalToastViewModel,
    onNavigateToUpdates: () -> Unit,
    preferencesManager: PreferencesManager = koinInject()
) {
    LaunchedEffect(Unit) {
        try {
            if (!preferencesManager.userSettingsFlow.first().autoCheckUpdates) {
                return@LaunchedEffect
            }
            val result = appUpdateRepository.checkForUpdates()
            result.getOrNull()?.let { checkResult ->
                if (checkResult.isUpdateAvailable && checkResult.updateData != null) {
                    toastViewModel.showAlertCard(
                        title = "Update Available",
                        message = "HyperMusic v${checkResult.updateData.latestVersion} is available with new features and improvements.",
                        type = ToastType.INFO,
                        primaryAction = ToastAction("Update") {
                            onNavigateToUpdates()
                        },
                        secondaryAction = ToastAction("Later") {
                            toastViewModel.hideToast()
                        },
                        durationMs = 10000L
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    val playerError by playerRepository.playerError.collectAsState()
    LaunchedEffect(playerError) {
        playerError?.let {
            toastViewModel.showAlertCard(
                title = "Playback Stopped",
                message = it.ifBlank { "Unable to stream audio. Check your internet connection and try again." },
                type = ToastType.ERROR,
                primaryAction = ToastAction("Retry") {
                    playerRepository.retryPlayback()
                },
                secondaryAction = ToastAction("Dismiss") {
                    playerRepository.clearPlayerError()
                    toastViewModel.hideToast()
                },
                durationMs = 8000L
            )
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun NavController.awaitResumedShareDestination() {
    currentBackStackEntryFlow.flatMapLatest { entry ->
        entry.lifecycle.currentStateFlow
            .filter { it.isAtLeast(Lifecycle.State.RESUMED) }
            .map { entry }
    }.first { entry ->
        currentBackStackEntry === entry && entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }
}

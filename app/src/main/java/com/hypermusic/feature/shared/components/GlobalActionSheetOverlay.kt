package com.hypermusic.feature.shared.components

import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.canStartMusicMix
import com.hypermusic.core.utils.NetworkUtils
import com.hypermusic.core.player.PlaybackSource
import com.hypermusic.core.player.QueuePlacement
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.hypermusic.navigation.navigateToArtist
import com.hypermusic.navigation.navigateToArtistCredit
import com.hypermusic.navigation.navigateToCollection
import com.hypermusic.navigation.navigateToRingtoneEditor
import com.hypermusic.navigation.navigateToSongCredits
import com.hypermusic.navigation.navigateToUserProfile
import com.hypermusic.core.designsystem.components.AppConfirmationModal
import com.hypermusic.core.designsystem.components.AppFloatingBottomSheet
import com.hypermusic.core.designsystem.components.MediaArtwork
import com.hypermusic.core.designsystem.icon.AppIcons
import com.hypermusic.core.designsystem.icon.*
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.CUSTOM_MIX_ID_PREFIX
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.canOpenAlbum
import com.hypermusic.core.model.canOpenArtist
import com.hypermusic.core.model.canViewSongCredits
import com.hypermusic.core.model.isDeviceOrigin
import com.hypermusic.core.model.normalizedArtistCredits
import com.hypermusic.core.utils.ShareHelper
import com.hypermusic.core.utils.ShareType
import com.hypermusic.feature.shared.state.ActionContext
import com.hypermusic.feature.shared.state.ActionSheetViewModel
import com.hypermusic.feature.shared.utils.MediaActionHandler
import com.hypermusic.core.designsystem.theme.ShapeXs
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalActionSheetOverlay(
    actionSheetViewModel: ActionSheetViewModel = koinInject(),
    navController: NavController
) {
    val currentContext by actionSheetViewModel.currentContext.collectAsState()
    val context = LocalContext.current
    var pendingDeleteMix by remember { mutableStateOf<ActionContext.CustomMixContext?>(null) }

    if (currentContext != null) {
        val rawArtistContext = currentContext as? ActionContext.ArtistContext
        val resolvedArtistAvatar = rememberResolvedArtistAvatarUrl(
            artistId = rawArtistContext?.id,
            fallbackUrl = rawArtistContext?.avatarUrl,
            preferRemoteArtistAvatar = true
        )
        val effectiveContext = if (
            rawArtistContext != null &&
            !resolvedArtistAvatar.isNullOrBlank() &&
            resolvedArtistAvatar != rawArtistContext.avatarUrl
        ) {
            rawArtistContext.copy(avatarUrl = resolvedArtistAvatar)
        } else {
            currentContext!!
        }

        AppFloatingBottomSheet(
            onDismissRequest = { actionSheetViewModel.closeSheet() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                ActionSheetHeader(context = effectiveContext)

                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                )

                LazyColumn {
                    when (val ctx = effectiveContext) {
                        is ActionContext.TrackContext,
                        is ActionContext.HistoryTrackContext,
                        is ActionContext.DownloadTrackContext,
                        is ActionContext.PlaylistTrackContext -> {
                            val track = when (ctx) {
                                is ActionContext.TrackContext -> ctx.track
                                is ActionContext.HistoryTrackContext -> ctx.track
                                is ActionContext.DownloadTrackContext -> ctx.track
                                is ActionContext.PlaylistTrackContext -> ctx.track
                                else -> return@LazyColumn
                            }

                            // Scope removal actions to the supplied ActionContext.
                            when (ctx) {
                                is ActionContext.HistoryTrackContext -> {
                                    item {
                                        ActionRow(
                                            icon = AppIcons.Trash2,
                                            label = "Remove from History",
                                            iconColor = MaterialTheme.colorScheme.error,
                                            textColor = MaterialTheme.colorScheme.error,
                                            onClick = { actionSheetViewModel.removeFromHistory(track.id) }
                                        )
                                    }
                                }
                                is ActionContext.DownloadTrackContext -> {
                                    item {
                                        ActionRow(
                                            icon = AppIcons.Trash2,
                                            label = "Remove Download",
                                            iconColor = MaterialTheme.colorScheme.error,
                                            textColor = MaterialTheme.colorScheme.error,
                                            onClick = { actionSheetViewModel.removeDownload(track.id) }
                                        )
                                    }
                                }
                                is ActionContext.PlaylistTrackContext -> {
                                    if (ctx.isLocalPlaylist) {
                                        item {
                                            ActionRow(
                                                icon = AppIcons.Trash2,
                                                label = "Remove from Playlist",
                                                iconColor = MaterialTheme.colorScheme.error,
                                                textColor = MaterialTheme.colorScheme.error,
                                                onClick = { actionSheetViewModel.removeFromPlaylist(ctx.playlistId, track.id) }
                                            )
                                        }
                                    }
                                }
                                else -> {}
                            }

                            val isDownloadContext = ctx is ActionContext.DownloadTrackContext
                            val isFromSpeedDial = (ctx as? ActionContext.TrackContext)?.isFromSpeedDial == true
                            when {
                                track.isDeviceOrigin() -> {
                                    renderDeviceLocalTrackActions(
                                        track = track,
                                        viewModel = actionSheetViewModel,
                                        navController = navController
                                    )
                                }
                                MediaActionHandler.isPodcastEpisode(track) -> {
                                    renderPodcastEpisodeActions(
                                        track = track,
                                        showId = track.albumId,
                                        showTitle = track.album,
                                        showDownload = !isDownloadContext,
                                        isFromSpeedDial = isFromSpeedDial,
                                        viewModel = actionSheetViewModel,
                                        navController = navController,
                                        context = context
                                    )
                                }
                                else -> {
                                    renderTrackActions(
                                        track = track,
                                        showDownload = !isDownloadContext,
                                        isFromSpeedDial = isFromSpeedDial,
                                        viewModel = actionSheetViewModel,
                                        navController = navController,
                                        context = context
                                    )
                                }
                            }
                        }
                        is ActionContext.DeviceLocalTrackContext -> {
                            renderDeviceLocalTrackActions(
                                track = ctx.track,
                                viewModel = actionSheetViewModel,
                                navController = navController
                            )
                        }
                        is ActionContext.PodcastEpisodeContext -> {
                            if (ctx.isKeepListening) {
                                item {
                                    ActionRow(
                                        icon = AppIcons.Trash2,
                                        label = "Remove from resume list",
                                        iconColor = MaterialTheme.colorScheme.error,
                                        textColor = MaterialTheme.colorScheme.error,
                                        onClick = { actionSheetViewModel.removeFromKeepListening(ctx.track.id) }
                                    )
                                }
                            }
                            renderPodcastEpisodeActions(
                                track = ctx.track,
                                showId = ctx.showId ?: ctx.track.albumId,
                                showTitle = ctx.showTitle ?: ctx.track.album,
                                showDownload = true,
                                isFromSpeedDial = ctx.isFromSpeedDial,
                                viewModel = actionSheetViewModel,
                                navController = navController,
                                context = context
                            )
                        }
                        is ActionContext.AlbumContext -> {
                            renderContainerActions(
                                id = ctx.id,
                                title = ctx.title,
                                artistOrSubtitle = ctx.artist,
                                artworkUrl = ctx.artworkUrl,
                                isAlbum = true,
                                isLocal = ctx.isLocal,
                                radioEndpoint = ctx.radioEndpoint,
                                loadedTracks = ctx.loadedTracks,
                                isDetailsScreen = ctx.isDetailsScreen,
                                isFromSpeedDial = ctx.isFromSpeedDial,
                                creatorId = null,
                                creatorIsUserProfile = false,
                                artists = ctx.artists,
                                viewModel = actionSheetViewModel,
                                navController = navController,
                                context = context
                            )
                        }
                        is ActionContext.PlaylistContext -> {
                            renderContainerActions(
                                id = ctx.id,
                                title = ctx.title,
                                artistOrSubtitle = "Playlist",
                                artworkUrl = ctx.artworkUrl,
                                isAlbum = false,
                                isLocal = ctx.isLocal,
                                radioEndpoint = ctx.radioEndpoint,
                                loadedTracks = ctx.loadedTracks,
                                isDetailsScreen = ctx.isDetailsScreen,
                                isFromSpeedDial = ctx.isFromSpeedDial,
                                creatorId = ctx.creatorId,
                                creatorIsUserProfile = ctx.creatorIsUserProfile,
                                viewModel = actionSheetViewModel,
                                navController = navController,
                                context = context
                            )
                        }
                        is ActionContext.CustomMixContext -> {
                            renderCustomMixActions(
                                ctx = ctx,
                                viewModel = actionSheetViewModel,
                                navController = navController,
                                onRequestDelete = { mixToDelete ->
                                    actionSheetViewModel.closeSheet()
                                    pendingDeleteMix = mixToDelete
                                }
                            )
                        }
                        is ActionContext.AutoMixContext -> {
                            renderAutoMixActions(
                                ctx = ctx,
                                viewModel = actionSheetViewModel,
                                navController = navController
                            )
                        }
                        is ActionContext.PodcastContext -> {
                            renderPodcastShowActions(
                                id = ctx.id,
                                title = ctx.title,
                                author = ctx.author,
                                artworkUrl = ctx.artworkUrl,
                                loadedTracks = ctx.loadedTracks,
                                isDetailsScreen = ctx.isDetailsScreen,
                                isFromSpeedDial = ctx.isFromSpeedDial,
                                creatorId = ctx.creatorId,
                                creatorIsUserProfile = ctx.creatorIsUserProfile,
                                viewModel = actionSheetViewModel,
                                navController = navController,
                                context = context
                            )
                        }
                        is ActionContext.ArtistContext -> {
                            renderArtistActions(
                                id = ctx.id,
                                name = ctx.name,
                                avatarUrl = ctx.avatarUrl,
                                radioEndpoint = ctx.radioEndpoint,
                                isUserProfile = ctx.isUserProfile,
                                isFromSpeedDial = ctx.isFromSpeedDial,
                                viewModel = actionSheetViewModel,
                                navController = navController,
                                context = context
                            )
                        }
                    }
                }
            }
        }
    }

    val playlistSelectorTracks by actionSheetViewModel.playlistSelectorTracks.collectAsState()
    if (playlistSelectorTracks != null) {
        PlaylistSelectorSheet(
            preserveOccurrences = actionSheetViewModel.preservePlaylistOccurrences,
            tracks = playlistSelectorTracks!!,
            onDismiss = { actionSheetViewModel.closePlaylistSelector() }
        )
    }

    pendingDeleteMix?.let { mix ->
        AppConfirmationModal(
            title = "Delete mix?",
            message = "Remove \"${mix.title}\" from your mixes? This can't be undone.",
            confirmText = "Delete",
            cancelText = "Cancel",
            isDestructive = true,
            onConfirm = {
                pendingDeleteMix = null
                actionSheetViewModel.deleteCustomMix(mix.mixId)
            },
            onDismiss = { pendingDeleteMix = null }
        )
    }
}


private fun LazyListScope.renderSpeedDialActions(
    track: Track,
    isFromSpeedDial: Boolean,
    viewModel: ActionSheetViewModel
) {
    if (track.id.isBlank() || track.isDeviceOrigin()) return
    item(key = "speed_dial_actions_${track.id}") {
        val isPinned by viewModel.isPinnedToSpeedDialFlow(track.id).collectAsState(initial = false)
        Column(modifier = Modifier.fillMaxWidth()) {
            ActionRow(
                icon = if (isPinned) AppIcons.PinOff else AppIcons.Pin,
                label = if (isPinned) "Unpin from Speed dial" else "Pin to Speed dial",
                iconColor = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = { viewModel.toggleSpeedDialPin(track, isPinned) }
            )
            if (isFromSpeedDial && !isPinned) {
                ActionRow(
                    icon = AppIcons.EyeOff,
                    label = "Remove from Speed dial",
                    onClick = { viewModel.dismissFromSpeedDial(track) }
                )
            }
        }
    }
}

private fun LazyListScope.renderTrackActions(
    track: Track,
    showDownload: Boolean,
    isFromSpeedDial: Boolean,
    viewModel: ActionSheetViewModel,
    navController: NavController,
    context: Context
) {
    if (track.canStartMusicMix()) {
        item {
            ActionRow(icon = AppIcons.Radio, label = "Start mix", onClick = { viewModel.startMix(track) })
        }
    }
    item {
        ActionRow(icon = AppIcons.PlayNext, label = "Play Next", onClick = { viewModel.playNext(track) })
    }
    item {
        ActionRow(icon = AppIcons.AddToQueue, label = "Add to Queue", onClick = { viewModel.appendToQueue(track) })
    }
    item {
        ActionRow(icon = AppIcons.AddToPlaylist, label = "Add to Playlist", onClick = {
            viewModel.openPlaylistSelector(listOf(track))
        })
    }
    item {
        val isLiked by viewModel.isTrackLikedFlow(track.id).collectAsState(initial = false)
        ActionRow(
            icon = if (isLiked) AppIcons.HeartFilled else AppIcons.Heart,
            label = if (isLiked) "Liked" else "Like",
            iconColor = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            onClick = { viewModel.toggleLike(track, isLiked) }
        )
    }
    if (showDownload) {
        item {
            ActionRow(icon = AppIcons.ArrowDownToLine, label = "Download", onClick = { viewModel.downloadTrack(track) })
        }
    }
    renderSpeedDialActions(track = track, isFromSpeedDial = isFromSpeedDial, viewModel = viewModel)
    if (track.canOpenAlbum()) {
        item {
            ActionRow(
                icon = AppIcons.Disc3,
                label = "Go to Album",
                onClick = {
                    viewModel.closeSheet()
                    val albumId = track.albumId?.trim()
                    if (!albumId.isNullOrEmpty()) {
                        navController.navigateToCollection("album", albumId, track.album, track.artist, track.artwork)
                    }
                }
            )
        }
    }
    if (track.canOpenArtist()) {
        val artists = track.artists.normalizedArtistCredits()
        item {
            val artist = artists.singleOrNull()
            val isUserProfile = artist?.isUserProfile == true
            ActionRow(
                icon = if (isUserProfile) AppIcons.User else AppIcons.ArtistNote,
                label = if (isUserProfile) "Go to Profile" else "Go to Artist",
                onClick = {
                    if (artist == null) {
                        viewModel.openArtistSelector(artists)
                    } else {
                        viewModel.closeSheet()
                        navController.navigateToArtistCredit(artist.id, artist.isUserProfile)
                    }
                }
            )
        }
    }
    if (track.canViewSongCredits() && NetworkUtils.isValidatedConnection(context)) {
        item {
            ActionRow(
                icon = AppIcons.Users,
                label = "View song credits",
                onClick = {
                    viewModel.closeSheet()
                    navController.navigateToSongCredits(track)
                }
            )
        }
    }
    item {
        if (rememberCanEditRingtone(track)) ActionRow(icon = AppIcons.Bell, label = "Set as Ringtone", onClick = {
            viewModel.closeSheet()
            navController.navigateToRingtoneEditor(track)
        })
    }
    item {
        ActionRow(icon = AppIcons.Share2, label = "Share", onClick = {
            ShareHelper.shareContent(context, ShareType.TRACK, track.id, track.title)
            viewModel.closeSheet()
        })
    }
}

private fun LazyListScope.renderDeviceLocalTrackActions(
    track: Track,
    viewModel: ActionSheetViewModel,
    navController: NavController
) {
    item {
        ActionRow(icon = AppIcons.PlayNext, label = "Play Next", onClick = { viewModel.playNext(track) })
    }
    item {
        ActionRow(icon = AppIcons.AddToQueue, label = "Add to Queue", onClick = { viewModel.appendToQueue(track) })
    }
    item {
        if (rememberCanEditRingtone(track)) ActionRow(icon = AppIcons.Bell, label = "Set as Ringtone", onClick = {
            viewModel.closeSheet()
            navController.navigateToRingtoneEditor(track)
        })
    }
    item {
        val isLiked by viewModel.isTrackLikedFlow(track.id).collectAsState(initial = false)
        if (isLiked) {
            ActionRow(
                icon = AppIcons.HeartFilled,
                label = "Remove from Liked Songs",
                iconColor = MaterialTheme.colorScheme.primary,
                onClick = { viewModel.toggleLike(track, isLiked) }
            )
        }
    }
}

private fun LazyListScope.renderPodcastEpisodeActions(
    track: Track,
    showId: String?,
    showTitle: String?,
    showDownload: Boolean,
    isFromSpeedDial: Boolean,
    viewModel: ActionSheetViewModel,
    navController: NavController,
    context: Context
) {
    item {
        ActionRow(icon = AppIcons.Play, label = "Play Episode", onClick = { viewModel.playTrack(track) })
    }
    item {
        ActionRow(icon = AppIcons.PlayNext, label = "Play Next", onClick = { viewModel.playNext(track, isEpisode = true) })
    }
    item {
        ActionRow(icon = AppIcons.AddToQueue, label = "Add to Queue", onClick = { viewModel.appendToQueue(track, isEpisode = true) })
    }
    item {
        val isSaved by viewModel.isEpisodeSavedFlow(track.id).collectAsState(initial = false)
        ActionRow(
            icon = if (isSaved) AppIcons.BookmarkFilled else AppIcons.Bookmark,
            label = if (isSaved) "Remove from Saved Episodes" else "Save Episode for Later",
            iconColor = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            onClick = { viewModel.toggleSaveEpisode(track, isSaved, showId, showTitle) }
        )
    }
    val targetShowId = showId ?: track.albumId
    if (!targetShowId.isNullOrBlank()) {
        item {
            ActionRow(icon = AppIcons.Podcast, label = "Go to Podcast Show", onClick = {
                viewModel.closeSheet()
                navController.navigateToCollection("podcast", targetShowId, showTitle ?: track.album, null, track.artwork)
            })
        }
    }
    if (showDownload) {
        item {
            ActionRow(icon = AppIcons.ArrowDownToLine, label = "Download Episode", onClick = { viewModel.downloadTrack(track) })
        }
    }
    renderSpeedDialActions(
        track = track.copy(albumId = targetShowId, album = showTitle ?: track.album),
        isFromSpeedDial = isFromSpeedDial,
        viewModel = viewModel
    )
    item {
        ActionRow(icon = AppIcons.Share2, label = "Share Episode", onClick = {
            ShareHelper.shareContent(context, ShareType.PODCAST_EPISODE, track.id, track.title)
            viewModel.closeSheet()
        })
    }
}

private fun LazyListScope.renderContainerActions(
    id: String,
    title: String,
    artistOrSubtitle: String,
    artworkUrl: String?,
    isAlbum: Boolean,
    isLocal: Boolean,
    radioEndpoint: RadioEndpoint?,
    loadedTracks: List<Track>?,
    isDetailsScreen: Boolean,
    isFromSpeedDial: Boolean,
    creatorId: String?,
    creatorIsUserProfile: Boolean,
    artists: List<ArtistInfo>? = null,
    viewModel: ActionSheetViewModel,
    navController: NavController,
    context: Context
) {
    val typeName = if (isAlbum) "Album" else "Playlist"
    val shareType = if (isAlbum) ShareType.ALBUM else ShareType.PLAYLIST

    val source = PlaybackSource(if (isAlbum) PlaybackSource.Kind.ALBUM else PlaybackSource.Kind.PLAYLIST, title, id)
    if (radioEndpoint != null && !isLocal && NetworkUtils.isValidatedConnection(context)) {
        item {
            ActionRow(icon = AppIcons.Radio, label = "Start mix", onClick = { viewModel.startMix(title, radioEndpoint) })
        }
    }
    if (!isDetailsScreen) {
        item {
            ActionRow(icon = AppIcons.Play, label = "Play", onClick = {
                viewModel.playContainer(source, QueuePlacement.PLAY, isLocal, loadedTracks)
            })
        }
        item {
            ActionRow(icon = AppIcons.Shuffle, label = "Shuffle Play", onClick = {
                viewModel.playContainer(source, QueuePlacement.SHUFFLE, isLocal, loadedTracks)
            })
        }
    }
    item {
        ActionRow(icon = AppIcons.PlayNext, label = "Play Next", onClick = {
            viewModel.playContainer(source, QueuePlacement.NEXT, isLocal, loadedTracks)
        })
    }
    item {
        ActionRow(icon = AppIcons.AddToQueue, label = "Add to Queue", onClick = {
            viewModel.playContainer(source, QueuePlacement.APPEND, isLocal, loadedTracks)
        })
    }
    val selectableTracks = loadedTracks?.filterNot { it.isDeviceOrigin() }.orEmpty()
    if (!isLocal && selectableTracks.isNotEmpty()) {
        item {
            ActionRow(icon = AppIcons.AddToPlaylist, label = "Add to Playlist", onClick = {
                viewModel.openPlaylistSelector(selectableTracks, preserveOccurrences = true)
            })
        }
    }
    val containerArtists = if (isAlbum) artists.normalizedArtistCredits() else emptyList()
    if (isAlbum && containerArtists.isNotEmpty()) {
        item {
            val single = containerArtists.singleOrNull()
            val isUserProfile = single?.isUserProfile == true
            ActionRow(
                icon = if (isUserProfile) AppIcons.User else AppIcons.ArtistNote,
                label = if (isUserProfile) "Go to Profile" else "Go to Artist",
                onClick = {
                    if (single == null) {
                        viewModel.openArtistSelector(containerArtists)
                    } else {
                        viewModel.closeSheet()
                        navController.navigateToArtistCredit(single.id, single.isUserProfile)
                    }
                }
            )
        }
    } else if (!isAlbum && !creatorId.isNullOrBlank()) {
        item {
            val creatorLabel = if (creatorIsUserProfile) "Go to Profile" else "Go to Creator"
            ActionRow(icon = AppIcons.User, label = creatorLabel, onClick = {
                viewModel.closeSheet()
                navController.navigateToArtistCredit(creatorId, creatorIsUserProfile)
            })
        }
    }
    if (!isDetailsScreen) {
        item {
            val isSaved by if (isAlbum) {
                viewModel.isAlbumSavedFlow(id).collectAsState(initial = false)
            } else {
                viewModel.isPlaylistSavedFlow(id).collectAsState(initial = false)
            }
            ActionRow(
                icon = if (isSaved) AppIcons.BookmarkFilled else AppIcons.Bookmark,
                label = if (isSaved) "Remove from Library" else "Save $typeName",
                iconColor = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = {
                    if (isAlbum) viewModel.toggleSaveAlbum(id, isSaved)
                    else viewModel.toggleSavePlaylist(id, isSaved)
                }
            )
        }
        item {
            ActionRow(icon = AppIcons.ArrowDownToLine, label = "Download", onClick = {
                viewModel.downloadContainer(id, isAlbum)
            })
        }
    }
    renderSpeedDialActions(
        track = Track(
            id = id,
            title = title,
            artist = artistOrSubtitle,
            artwork = artworkUrl,
            trackType = if (isAlbum) "album" else "playlist",
            radioEndpoint = radioEndpoint
        ),
        isFromSpeedDial = isFromSpeedDial,
        viewModel = viewModel
    )
    if (!isLocal) {
        item {
            ActionRow(icon = AppIcons.Share2, label = "Share", onClick = {
                ShareHelper.shareContent(context, shareType, id, title)
                viewModel.closeSheet()
            })
        }
    }
}

private fun LazyListScope.renderPodcastShowActions(
    id: String,
    title: String,
    author: String,
    artworkUrl: String?,
    loadedTracks: List<Track>?,
    isDetailsScreen: Boolean,
    isFromSpeedDial: Boolean,
    creatorId: String?,
    creatorIsUserProfile: Boolean,
    artists: List<ArtistInfo>? = null,
    viewModel: ActionSheetViewModel,
    navController: NavController,
    context: Context
) {
    if (!isDetailsScreen) {
        item {
            ActionRow(icon = AppIcons.Play, label = "Play", onClick = {
                viewModel.queuePodcastShow(id, title, QueuePlacement.PLAY, loadedTracks)
            })
        }
        item {
            ActionRow(icon = AppIcons.Shuffle, label = "Shuffle Play", onClick = {
                viewModel.queuePodcastShow(id, title, QueuePlacement.SHUFFLE, loadedTracks)
            })
        }
    }
    item {
        ActionRow(icon = AppIcons.PlayNext, label = "Play Next", onClick = {
            viewModel.queuePodcastShow(id, title, QueuePlacement.NEXT, loadedTracks)
        })
    }
    if (!loadedTracks.isNullOrEmpty()) {
        item {
            ActionRow(icon = AppIcons.AddToQueue, label = "Add to Queue", onClick = {
                viewModel.queuePodcastShow(id, title, QueuePlacement.APPEND, loadedTracks)
            })
        }
    }
    if (!creatorId.isNullOrBlank()) {
        item {
            val creatorLabel = if (creatorIsUserProfile) "Go to Profile" else "Go to Creator"
            ActionRow(icon = AppIcons.User, label = creatorLabel, onClick = {
                viewModel.closeSheet()
                navController.navigateToArtistCredit(creatorId, creatorIsUserProfile)
            })
        }
    }
    if (!isDetailsScreen) {
        item {
            val isSaved by viewModel.isPodcastSavedFlow(id).collectAsState(initial = false)
            ActionRow(
                icon = if (isSaved) AppIcons.BookmarkFilled else AppIcons.Bookmark,
                label = if (isSaved) "Remove from Library" else "Save Podcast",
                iconColor = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = {
                    viewModel.toggleSavePodcastShow(id, isSaved, title, author, artworkUrl)
                }
            )
        }
    }
    renderSpeedDialActions(
        track = Track(
            id = id,
            title = title,
            artist = author,
            artwork = artworkUrl,
            trackType = "podcast"
        ),
        isFromSpeedDial = isFromSpeedDial,
        viewModel = viewModel
    )
    item {
        ActionRow(icon = AppIcons.Share2, label = "Share", onClick = {
            ShareHelper.shareContent(context, ShareType.PODCAST, id, title)
            viewModel.closeSheet()
        })
    }
}

private fun LazyListScope.renderArtistActions(
    id: String,
    name: String,
    avatarUrl: String?,
    radioEndpoint: RadioEndpoint?,
    isUserProfile: Boolean,
    isFromSpeedDial: Boolean,
    viewModel: ActionSheetViewModel,
    navController: NavController,
    context: Context
) {
    if (radioEndpoint != null && !isUserProfile && NetworkUtils.isValidatedConnection(context)) {
        item {
            ActionRow(icon = AppIcons.Radio, label = "Start mix", onClick = { viewModel.startMix(name, radioEndpoint) })
        }
    }
    item {
        ActionRow(icon = AppIcons.User, label = "Go to Profile", onClick = {
            viewModel.closeSheet()
            if (isUserProfile) {
                navController.navigateToUserProfile(id)
            } else {
                navController.navigateToArtist(id)
            }
        })
    }
    if (!isUserProfile) {
        item {
            var isSaved by remember(id) { mutableStateOf(false) }
            LaunchedEffect(id) {
                isSaved = viewModel.isArtistSaved(id)
            }
            ActionRow(
                icon = if (isSaved) AppIcons.UserCheck else AppIcons.UserPlus,
                label = if (isSaved) "Unfollow" else "Follow",
                iconColor = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = {
                    viewModel.toggleFollowArtist(id, name, avatarUrl, isSaved)
                }
            )
        }
        renderSpeedDialActions(
            track = Track(
                id = id,
                title = name,
                artist = "Artist",
                artwork = avatarUrl,
                trackType = "artist",
                radioEndpoint = radioEndpoint
            ),
            isFromSpeedDial = isFromSpeedDial,
            viewModel = viewModel
        )
    }
    item {
        ActionRow(icon = AppIcons.Share2, label = "Share", onClick = {
            ShareHelper.shareContent(
                context,
                if (isUserProfile) ShareType.USER_PROFILE else ShareType.ARTIST,
                id,
                name
            )
            viewModel.closeSheet()
        })
    }
}


@Composable
fun ActionSheetHeader(context: ActionContext) {
    val title: String
    val subtitle: String
    val artworkUrl: String?
    val isCircular: Boolean
    val trackType: String?
    val isDeviceLocal: Boolean
    val isExplicit: Boolean

    when (context) {
        is ActionContext.TrackContext,
        is ActionContext.DeviceLocalTrackContext,
        is ActionContext.HistoryTrackContext,
        is ActionContext.DownloadTrackContext,
        is ActionContext.PlaylistTrackContext -> {
            val track = when (context) {
                is ActionContext.TrackContext -> context.track
                is ActionContext.DeviceLocalTrackContext -> context.track
                is ActionContext.HistoryTrackContext -> context.track
                is ActionContext.DownloadTrackContext -> context.track
                is ActionContext.PlaylistTrackContext -> context.track
                else -> return
            }
            title = track.title
            subtitle = if (MediaActionHandler.isPodcastEpisode(track)) {
                if (!track.album.isNullOrBlank()) "Episode • ${track.album}"
                else if (!track.artist.isNullOrBlank()) "Episode • ${track.artist}"
                else "Podcast Episode"
            } else {
                track.artist
            }
            artworkUrl = track.artwork
            isCircular = false
            trackType = track.trackType
            isDeviceLocal = track.isDeviceOrigin()
            isExplicit = track.isExplicitContent
        }
        is ActionContext.AlbumContext -> {
            title = context.title
            val cleanArtist = context.artist?.removePrefix("Album • ")?.removePrefix("Album •")?.trim() ?: ""
            subtitle = if (cleanArtist.isNotEmpty()) "Album • $cleanArtist" else "Album"
            artworkUrl = context.artworkUrl
            isCircular = false
            trackType = "album"
            isDeviceLocal = false
            isExplicit = false
        }
        is ActionContext.PlaylistContext -> {
            title = context.title
            subtitle = "Playlist"
            artworkUrl = context.artworkUrl
            isCircular = false
            trackType = "playlist"
            isDeviceLocal = false
            isExplicit = false
        }
        is ActionContext.CustomMixContext -> {
            title = context.title
            subtitle = context.subtitle
            artworkUrl = context.artworkUrl
            isCircular = false
            trackType = "playlist"
            isDeviceLocal = false
            isExplicit = false
        }
        is ActionContext.AutoMixContext -> {
            title = context.title
            subtitle = context.subtitle
            artworkUrl = context.artworkUrl
            isCircular = false
            trackType = "playlist"
            isDeviceLocal = false
            isExplicit = false
        }
        is ActionContext.ArtistContext -> {
            title = context.name
            subtitle = if (context.isUserProfile) "Profile" else "Artist"
            artworkUrl = context.avatarUrl
            isCircular = true
            trackType = if (context.isUserProfile) "user_profile" else "artist"
            isDeviceLocal = false
            isExplicit = false
        }
        is ActionContext.PodcastContext -> {
            title = context.title
            val cleanAuthor = context.author?.removePrefix("Podcast • ")?.removePrefix("Podcast •")?.trim() ?: ""
            subtitle = if (cleanAuthor.isNotEmpty()) "Podcast • $cleanAuthor" else "Podcast"
            artworkUrl = context.artworkUrl
            isCircular = false
            trackType = "podcast"
            isDeviceLocal = false
            isExplicit = false
        }
        is ActionContext.PodcastEpisodeContext -> {
            title = context.track.title
            val rawShow = context.showTitle?.ifBlank { null } ?: context.track.artist?.ifBlank { null }
            val cleanShow = rawShow?.removePrefix("Episode • ")?.removePrefix("Episode •")?.trim()
            subtitle = if (!cleanShow.isNullOrBlank()) {
                "Episode • $cleanShow"
            } else {
                "Podcast Episode"
            }
            artworkUrl = context.track.artwork
            isCircular = false
            trackType = "podcast_episode"
            isDeviceLocal = false
            isExplicit = context.track.isExplicitContent
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val shape = if (isCircular) CircleShape else ShapeXs
        MediaArtwork(
            imageUrl = artworkUrl,
            contentDescription = null,
            trackType = trackType,
            isDeviceLocal = isDeviceLocal,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(52.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            com.hypermusic.core.designsystem.components.MediaSubtitleText(
                text = subtitle,
                isExplicit = isExplicit,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    iconColor: Color = MaterialTheme.colorScheme.onSurface,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconColor,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = FontWeight.Medium,
                color = textColor
            ),
            modifier = Modifier.weight(1f)
        )
    }
}

private fun LazyListScope.renderCustomMixActions(
    ctx: ActionContext.CustomMixContext,
    viewModel: ActionSheetViewModel,
    navController: NavController,
    onRequestDelete: (ActionContext.CustomMixContext) -> Unit
) {
    if (!ctx.isDetailsScreen) {
        item {
            ActionRow(icon = AppIcons.Play, label = "Play", onClick = {
                viewModel.playCustomMix(ctx, shuffle = false)
            })
        }
    }
    item {
        ActionRow(icon = AppIcons.Shuffle, label = "Shuffle Play", onClick = {
            viewModel.playCustomMix(ctx, shuffle = true)
        })
    }
    if (ctx.tracks.isNotEmpty()) {
        item {
            ActionRow(icon = AppIcons.PlayNext, label = "Play Next", onClick = {
                viewModel.queueCustomMix(ctx, QueuePlacement.NEXT)
            })
        }
        item {
            ActionRow(icon = AppIcons.AddToQueue, label = "Add to Queue", onClick = {
                viewModel.queueCustomMix(ctx, QueuePlacement.APPEND)
            })
        }
        item {
            ActionRow(icon = AppIcons.ListPlus, label = "Save as Playlist", onClick = {
                viewModel.saveCustomMixAsPlaylist(ctx)
            })
        }
    }
    renderSpeedDialActions(
        track = Track(
            id = "$CUSTOM_MIX_ID_PREFIX${ctx.mixId}",
            title = ctx.title,
            artist = ctx.subtitle,
            artwork = ctx.artworkUrl,
            trackType = "custom_mix"
        ),
        isFromSpeedDial = false,
        viewModel = viewModel
    )
    if (!ctx.isDetailsScreen) {
        item {
            ActionRow(icon = AppIcons.Settings2, label = "Open & Tune Mix", onClick = {
                viewModel.closeSheet()
                navController.navigate("custom_mix/${Uri.encode(ctx.mixId)}")
            })
        }
    }
    item {
        ActionRow(
            icon = AppIcons.Trash2,
            label = "Delete Mix",
            iconColor = MaterialTheme.colorScheme.error,
            textColor = MaterialTheme.colorScheme.error,
            onClick = { onRequestDelete(ctx) }
        )
    }
}

private fun LazyListScope.renderAutoMixActions(
    ctx: ActionContext.AutoMixContext,
    viewModel: ActionSheetViewModel,
    navController: NavController
) {
    if (!ctx.isDetailsScreen) {
        item {
            ActionRow(icon = AppIcons.Play, label = "Play", onClick = {
                viewModel.playAutoMix(ctx, shuffle = false)
            })
        }
    }
    item {
        ActionRow(icon = AppIcons.Shuffle, label = "Shuffle Play", onClick = {
            viewModel.playAutoMix(ctx, shuffle = true)
        })
    }
    if (ctx.tracks.isNotEmpty()) {
        item {
            ActionRow(icon = AppIcons.PlayNext, label = "Play Next", onClick = {
                viewModel.queueAutoMix(ctx, QueuePlacement.NEXT)
            })
        }
        item {
            ActionRow(icon = AppIcons.AddToQueue, label = "Add to Queue", onClick = {
                viewModel.queueAutoMix(ctx, QueuePlacement.APPEND)
            })
        }
        item {
            ActionRow(icon = AppIcons.ListPlus, label = "Save as Playlist", onClick = {
                viewModel.saveAutoMixAsPlaylist(ctx)
            })
        }
    }
    item {
        ActionRow(icon = AppIcons.BookmarkPlus, label = "Save to Mixes", onClick = {
            viewModel.saveAutoMixToMixes(ctx)
        })
    }
    if (!ctx.isDetailsScreen) {
        item {
            ActionRow(icon = AppIcons.Settings2, label = "Open Mix", onClick = {
                viewModel.closeSheet()
                navController.navigate("auto_mix/${Uri.encode(ctx.seedTrackId)}")
            })
        }
    }
}

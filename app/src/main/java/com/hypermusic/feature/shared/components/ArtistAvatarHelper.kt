package com.hypermusic.feature.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.utils.NetworkUtils
import org.koin.compose.koinInject

/**
 * Resolves a remote square/circle artist avatar via lightweight InnerTube fields projection
 * while immediately falling back to [fallbackUrl] offline or before load completion.
 */
@Composable
fun rememberResolvedArtistAvatarUrl(
    artistId: String?,
    fallbackUrl: String? = null,
    preferRemoteArtistAvatar: Boolean = true,
    musicService: MusicService = koinInject()
): String? {
    val cleanId = artistId?.trim()?.takeIf { it.startsWith("UC") || it.startsWith("HC") }
    val context = LocalContext.current
    val cachedUrl = remember(cleanId, musicService) {
        musicService.peekCachedArtistAvatar(cleanId)
    }
    var resolvedUrl by remember(cleanId, fallbackUrl, cachedUrl) {
        mutableStateOf(cachedUrl ?: fallbackUrl?.takeIf { it.isNotBlank() })
    }

    LaunchedEffect(cleanId, fallbackUrl, preferRemoteArtistAvatar, cachedUrl) {
        if (cleanId == null || cachedUrl != null) return@LaunchedEffect
        if (!preferRemoteArtistAvatar && !fallbackUrl.isNullOrBlank()) return@LaunchedEffect
        if (!NetworkUtils.isValidatedConnection(context)) return@LaunchedEffect
        musicService.getArtistAvatar(cleanId).getOrNull()?.takeIf { it.isNotBlank() }?.let { url ->
            resolvedUrl = url
        }
    }

    return resolvedUrl
}

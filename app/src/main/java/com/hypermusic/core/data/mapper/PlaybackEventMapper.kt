package com.hypermusic.core.data.mapper

import com.hypermusic.core.data.local.dao.ResolvedPlaybackEvent
import com.hypermusic.core.data.local.entity.PlaybackEventEntity
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isDeviceOrigin

internal fun Track.toPlaybackEventEntity(
    sessionId: String,
    startedAt: Long,
    endedAt: Long,
    listenedMs: Long,
    existing: PlaybackEventEntity? = null
): PlaybackEventEntity {
    val deviceLocal = isDeviceOrigin() || existing?.isDeviceLocal == true
    val resolvedType = metadataTypeHint()
        ?: existing?.trackType?.takeIf { it.isNotBlank() }
        ?: trackType?.takeIf { it.isNotBlank() }
        ?: "song"

    return PlaybackEventEntity(
        sessionId = sessionId,
        trackId = id,
        title = if (deviceLocal) title.takeIf { it.isNotBlank() } ?: existing?.title.orEmpty() else "",
        artist = if (deviceLocal) artist.takeIf { it.isNotBlank() } ?: existing?.artist.orEmpty() else "",
        album = if (deviceLocal) album?.takeIf { it.isNotBlank() } ?: existing?.album else null,
        trackType = resolvedType,
        isDeviceLocal = deviceLocal,
        isExplicit = isExplicitContent || existing?.isExplicit == true,
        startedAt = existing?.startedAt ?: startedAt,
        endedAt = maxOf(existing?.endedAt ?: 0L, endedAt),
        listenedMs = maxOf(existing?.listenedMs ?: 0L, listenedMs)
    )
}

internal fun ResolvedPlaybackEvent.toDomainTrack(): Track {
    val resolvedArtists = decodeArtistsJson(artistsJson)?.takeIf { it.isNotEmpty() }
        ?: artistId?.takeIf { it.isNotBlank() }?.let { listOf(ArtistInfo(id = it, name = artist)) }
    return Track(
        id = trackId,
        title = title,
        artist = artist,
        artwork = artworkUrl,
        trackType = trackType,
        isExplicitContent = isExplicit,
        isDeviceLocal = isDeviceLocal,
        artists = resolvedArtists,
        album = album,
        albumId = albumId,
        lastPlayedAt = endedAt,
        hasSongCredits = hasSongCredits
    )
}

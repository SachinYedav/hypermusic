package com.hypermusic.core.data.mapper

import com.hypermusic.core.data.local.entity.SpeedDialItemEntity
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class SpeedDialMetadata(
    val artists: List<ArtistInfo>? = null,
    val album: String? = null,
    val albumId: String? = null,
    val duration: Long? = null,
    val radioEndpoint: RadioEndpoint? = null,
    val isAudioTypeConfirmed: Boolean = false,
    val hasSongCredits: Boolean? = null
)

private val speedDialJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

fun Track.toSpeedDialEntity(
    status: String,
    position: Int = 0,
    updatedAt: Long = System.currentTimeMillis()
): SpeedDialItemEntity {
    val metadata = SpeedDialMetadata(
        artists = artists?.takeIf { it.isNotEmpty() },
        album = album?.takeIf { it.isNotBlank() },
        albumId = albumId?.takeIf { it.isNotBlank() },
        duration = duration?.takeIf { it > 0L },
        radioEndpoint = radioEndpoint,
        isAudioTypeConfirmed = isAudioTypeConfirmed,
        hasSongCredits = hasSongCredits
    )
    val encodedMetadata = runCatching { speedDialJson.encodeToString(metadata) }.getOrNull()
    return SpeedDialItemEntity(
        itemId = id,
        itemType = trackType?.takeIf { it.isNotBlank() } ?: "song",
        title = title,
        subtitle = artist.takeIf { it.isNotBlank() },
        artworkUrl = artwork?.takeIf { it.isNotBlank() },
        isExplicit = isExplicitContent,
        status = status,
        position = position,
        updatedAt = updatedAt,
        metadataJson = encodedMetadata
    )
}

fun SpeedDialItemEntity.toDomainTrack(): Track {
    val metadata = metadataJson?.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching { speedDialJson.decodeFromString<SpeedDialMetadata>(raw) }.getOrNull()
    }
    return Track(
        id = itemId,
        title = title,
        artist = subtitle.orEmpty(),
        artwork = artworkUrl,
        duration = metadata?.duration,
        trackType = itemType,
        isExplicitContent = isExplicit,
        artists = metadata?.artists,
        album = metadata?.album,
        albumId = metadata?.albumId,
        radioEndpoint = metadata?.radioEndpoint,
        isAudioTypeConfirmed = metadata?.isAudioTypeConfirmed == true,
        hasSongCredits = metadata?.hasSongCredits
    )
}

package com.hypermusic.core.data.mapper

import com.hypermusic.core.data.local.entity.AlbumEntity
import com.hypermusic.core.data.local.entity.SavedEpisodeWithTrack
import com.hypermusic.core.data.local.entity.TrackEntity
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.ArtistInfo
import org.json.JSONArray
import org.json.JSONObject

internal fun Track.metadataTypeHint(): String? =
    trackType?.takeIf { it.isNotBlank() && (it != "song" || isAudioTypeConfirmed) }

internal fun preserveKnownArtistProfiles(current: String?, incoming: String): String {
    if (current.isNullOrBlank()) return incoming

    return try {
        val previous = JSONArray(current)
        val profileIds = buildSet {
            for (index in 0 until previous.length()) {
                val credit = previous.optJSONObject(index) ?: continue
                val id = credit.optString("id").trim()
                if (credit.optBoolean("isUserProfile") && id.isNotEmpty()) add(id)
            }
        }
        if (profileIds.isEmpty()) return incoming

        val refreshed = JSONArray(incoming)
        var changed = false
        for (index in 0 until refreshed.length()) {
            val credit = refreshed.optJSONObject(index) ?: continue
            if (credit.optString("id").trim() in profileIds && !credit.optBoolean("isUserProfile")) {
                credit.put("isUserProfile", true)
                changed = true
            }
        }
        if (changed) refreshed.toString() else incoming
    } catch (_: org.json.JSONException) {
        incoming
    }
}

internal fun encodeArtistsJson(artists: List<ArtistInfo>?): String? {
    if (artists.isNullOrEmpty()) return null
    val array = JSONArray()
    artists.forEach { artist ->
        val obj = JSONObject()
        obj.put("id", artist.id)
        obj.put("name", artist.name)
        if (artist.isUserProfile) obj.put("isUserProfile", true)
        array.put(obj)
    }
    return array.toString()
}

internal fun decodeArtistsJson(json: String?): List<ArtistInfo>? {
    if (json.isNullOrEmpty()) return null
    return try {
        val array = JSONArray(json)
        buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                add(ArtistInfo(obj.getString("id"), obj.getString("name"), obj.optBoolean("isUserProfile", false)))
            }
        }
    } catch (_: Exception) {
        null
    }
}

fun Track.toEntity(): TrackEntity {
    val json = encodeArtistsJson(this.artists)

    return TrackEntity(
        id = this.id,
        title = this.title,
        artist = this.artist,
        album = this.album,
        albumId = this.albumId,
        artworkUrl = this.artwork?.takeIf { it.isNotBlank() },
        duration = this.duration?.toInt(),
        artistsJson = json,
        trackType = this.trackType ?: "song",
        isExplicit = this.isExplicitContent,
        hasSongCredits = this.hasSongCredits
    )
}

internal fun AlbumEntity.toDomainArtists(): List<ArtistInfo>? =
    decodeArtistsJson(this.artistsJson)?.takeIf { it.isNotEmpty() }
        ?: this.artistId?.takeIf { it.isNotBlank() }?.let { listOf(ArtistInfo(it, this.artistName)) }

fun TrackEntity.toDomain(): Track {
    val artistsList = decodeArtistsJson(this.artistsJson)?.takeIf { it.isNotEmpty() }
        ?: this.artistId?.takeIf { it.isNotBlank() }?.let {
            listOf(ArtistInfo(id = it, name = this.artist))
        }

    return Track(
        id = this.id,
        title = this.title,
        artist = this.artist,
        artwork = this.artworkUrl,
        duration = this.duration?.toLong(),
        trackType = this.trackType,
        isExplicitContent = this.isExplicit,
        artists = artistsList,
        album = this.album,
        albumId = this.albumId,
        hasSongCredits = this.hasSongCredits
    )
}

internal fun SavedEpisodeWithTrack.toDomain(): Track {
    val canonical = track?.toDomain()
    return Track(
        id = episode.episodeId,
        title = canonical?.title?.takeIf { it.isNotBlank() } ?: episode.title,
        artist = canonical?.artist?.takeIf { it.isNotBlank() } ?: episode.author,
        artwork = canonical?.artwork ?: episode.artworkUrl,
        duration = canonical?.duration?.takeIf { it > 0L } ?: episode.duration,
        trackType = "podcast_episode",
        isExplicitContent = canonical?.isExplicitContent == true || progressExplicit,
        artists = canonical?.artists,
        album = episode.showTitle ?: canonical?.album,
        albumId = episode.showId ?: canonical?.albumId,
        hasSongCredits = false,
        description = episode.description,
        releaseDate = episode.releaseDate
    )
}

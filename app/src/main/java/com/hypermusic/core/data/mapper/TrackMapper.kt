package com.hypermusic.core.data.mapper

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

fun Track.toEntity(): TrackEntity {
    val json = if (this.artists != null && this.artists.isNotEmpty()) {
        val array = JSONArray()
        this.artists.forEach { 
            val obj = JSONObject()
            obj.put("id", it.id)
            obj.put("name", it.name)
            if (it.isUserProfile) obj.put("isUserProfile", true)
            array.put(obj)
        }
        array.toString()
    } else null

    return TrackEntity(
        id = this.id,
        title = this.title,
        artist = this.artist,
        artistId = this.artists?.firstOrNull()?.id,
        album = this.album,
        albumId = this.albumId,
        artworkUrl = this.artwork?.takeIf { it.isNotBlank() },
        duration = this.duration?.toInt(),
        artistsJson = json,
        trackType = this.trackType ?: "song",
        isExplicit = this.isExplicitContent
    )
}

fun TrackEntity.toDomain(): Track {
    val artistsList = if (!this.artistsJson.isNullOrEmpty()) {
        try {
            val array = JSONArray(this.artistsJson)
            val list = mutableListOf<ArtistInfo>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(ArtistInfo(obj.getString("id"), obj.getString("name"), obj.optBoolean("isUserProfile", false)))
            }
            list
        } catch (e: Exception) { null }
    } else null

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
        albumId = this.albumId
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
        description = episode.description,
        releaseDate = episode.releaseDate
    )
}

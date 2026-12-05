package com.hypermusic.core.model

import kotlinx.serialization.Serializable

@Serializable
data class RadioEndpoint(
    val videoId: String? = null,
    val playlistId: String? = null,
    val params: String? = null,
    val index: Int? = null,
    val playlistSetVideoId: String? = null
) {
    companion object {
        fun track(id: String) = RadioEndpoint(videoId = id, playlistId = "RDAMVM$id")
    }
}

data class RadioChip(val title: String, val endpoint: RadioEndpoint?, val selected: Boolean)

data class RadioPage(
    val tracks: List<Track>,
    val title: String?,
    val cursor: String?,
    val chips: List<RadioChip>?
)

fun Track.canStartMusicMix(): Boolean =
    !isDeviceOrigin() && trackType in setOf(null, "song", "video")

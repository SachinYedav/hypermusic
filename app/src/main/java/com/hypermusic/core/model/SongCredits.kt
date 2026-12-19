package com.hypermusic.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class SongCreditSection(
    val role: String,
    val names: List<String>
)

@Immutable
data class SongCredits(
    val videoId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val metadataLine: String? = null,
    val artists: List<ArtistInfo> = emptyList(),
    val sections: List<SongCreditSection> = emptyList()
)

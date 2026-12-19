package com.hypermusic.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "RecognitionHistory",
    indices = [Index(value = ["recognizedAt"])]
)
data class RecognitionHistoryEntity(
    @PrimaryKey val trackKey: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val releaseYear: String? = null,
    val artworkUrl: String? = null,
    val matchedTrackId: String? = null,
    val matchedTrackType: String? = null,
    val searchQuery: String,
    val recognizedAt: Long = System.currentTimeMillis()
)

package com.hypermusic.core.data.local.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(
    tableName = "PlaybackEvents",
    indices = [
        Index(value = ["startedAt"], name = "idx_playback_events_started_at"),
        Index(value = ["trackId", "startedAt"], name = "idx_playback_events_track_started")
    ]
)
data class PlaybackEventEntity(
    @PrimaryKey val sessionId: String,
    val trackId: String,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val trackType: String = "song",
    val isDeviceLocal: Boolean = false,
    val isExplicit: Boolean = false,
    val startedAt: Long,
    val endedAt: Long,
    val listenedMs: Long
)

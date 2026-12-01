package com.hypermusic.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "EpisodeProgress",
    indices = [Index(value = ["updatedAt"], name = "idx_episode_progress_updated")]
)
data class EpisodeProgressEntity(
    @PrimaryKey val episodeId: String,
    val showId: String? = null,
    val showTitle: String? = null,
    val title: String,
    val artist: String,
    val artworkUrl: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val isCompleted: Boolean = false,
    val updatedAt: Long,
    val isExplicit: Boolean = false
)

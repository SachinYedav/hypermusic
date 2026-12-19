package com.hypermusic.core.data.local.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object SpeedDialStatus {
    const val PINNED = "PINNED"
    const val DISMISSED = "DISMISSED"
}

@Immutable
@Entity(
    tableName = "SpeedDialItems",
    indices = [
        Index(value = ["status", "position", "updatedAt"], name = "idx_speed_dial_status_order")
    ]
)
data class SpeedDialItemEntity(
    @PrimaryKey val itemId: String,
    val itemType: String,
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val isExplicit: Boolean = false,
    val status: String = SpeedDialStatus.PINNED,
    val position: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val metadataJson: String? = null
)

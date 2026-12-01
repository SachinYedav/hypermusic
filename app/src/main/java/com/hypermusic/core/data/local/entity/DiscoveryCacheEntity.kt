package com.hypermusic.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "DiscoveryCache",
    indices = [
        Index(value = ["seedType", "updatedAt"], name = "idx_discovery_seed_updated"),
        Index(value = ["updatedAt"], name = "idx_discovery_updated")
    ]
)
data class DiscoveryCacheEntity(
    @PrimaryKey val cacheKey: String,
    val seedId: String,
    val seedType: String,
    val seedTitle: String,
    val localeKey: String,
    val payloadJson: String,
    val updatedAt: Long,
    val isFailure: Boolean = false,
    val accessedAt: Long = updatedAt
)

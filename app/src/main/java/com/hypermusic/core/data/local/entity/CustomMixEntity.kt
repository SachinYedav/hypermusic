package com.hypermusic.core.data.local.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "CustomMixes")
data class CustomMixEntity(
    @PrimaryKey val mixId: String,
    val title: String,
    val seedsJson: String,
    val variety: String,
    val discovery: String,
    val selectedFilterLabel: String? = null,
    val artworkUrlsJson: String,
    val cachedTracksJson: String,
    val createdAt: Long,
    val updatedAt: Long
)

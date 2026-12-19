package com.hypermusic.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "SearchHistory",
    indices = [Index(value = ["searchedAt"])]
)
data class SearchHistoryEntity(
    @PrimaryKey val normalizedQuery: String,
    val query: String,
    val searchedAt: Long = System.currentTimeMillis()
) {
    companion object {
        fun normalize(raw: String): String = raw.trim().lowercase()
    }
}

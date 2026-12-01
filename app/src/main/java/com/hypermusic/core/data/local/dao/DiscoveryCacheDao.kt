package com.hypermusic.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hypermusic.core.data.local.entity.DiscoveryCacheEntity

@Dao
interface DiscoveryCacheDao {
    @Query("SELECT * FROM DiscoveryCache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getEntry(cacheKey: String): DiscoveryCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: DiscoveryCacheEntity)

    @Query("UPDATE DiscoveryCache SET accessedAt = :accessedAt WHERE cacheKey = :cacheKey")
    suspend fun touch(cacheKey: String, accessedAt: Long)

    @Query("DELETE FROM DiscoveryCache WHERE updatedAt < :beforeMs")
    suspend fun pruneExpired(beforeMs: Long)

    @Query(
        "DELETE FROM DiscoveryCache WHERE cacheKey NOT IN " +
            "(SELECT cacheKey FROM DiscoveryCache ORDER BY accessedAt DESC LIMIT :limit)"
    )
    suspend fun trimToSize(limit: Int)

    @Query("DELETE FROM DiscoveryCache")
    suspend fun clearAll()
}

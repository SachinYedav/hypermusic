package com.hypermusic.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hypermusic.core.data.local.entity.SpeedDialItemEntity
import com.hypermusic.core.data.local.entity.SpeedDialStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface SpeedDialDao {

    @Query("SELECT * FROM SpeedDialItems ORDER BY status ASC, position ASC, updatedAt DESC")
    fun observeAllEntries(): Flow<List<SpeedDialItemEntity>>

    @Query(
        "SELECT * FROM SpeedDialItems WHERE status = '${SpeedDialStatus.PINNED}' " +
            "ORDER BY position ASC, updatedAt DESC"
    )
    fun observePinnedItems(): Flow<List<SpeedDialItemEntity>>

    @Query("SELECT itemId FROM SpeedDialItems WHERE status = '${SpeedDialStatus.DISMISSED}'")
    fun observeDismissedIds(): Flow<List<String>>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM SpeedDialItems WHERE itemId = :itemId " +
            "AND status = '${SpeedDialStatus.PINNED}')"
    )
    fun observeIsPinned(itemId: String): Flow<Boolean>

    @Query("SELECT * FROM SpeedDialItems WHERE itemId = :itemId LIMIT 1")
    suspend fun getEntry(itemId: String): SpeedDialItemEntity?

    @Query(
        "SELECT COALESCE(MIN(position), 1) - 1 FROM SpeedDialItems " +
            "WHERE status = '${SpeedDialStatus.PINNED}'"
    )
    suspend fun getLeadingPinPosition(): Int

    @Query("SELECT COUNT(*) FROM SpeedDialItems WHERE status = '${SpeedDialStatus.PINNED}'")
    suspend fun getPinnedCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SpeedDialItemEntity)

    @Query("DELETE FROM SpeedDialItems WHERE itemId = :itemId")
    suspend fun deleteById(itemId: String)

    @Query("DELETE FROM SpeedDialItems WHERE status = '${SpeedDialStatus.DISMISSED}'")
    suspend fun clearDismissed()

    @Query("DELETE FROM SpeedDialItems")
    suspend fun clearAll()
}

package com.hypermusic.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.hypermusic.core.data.local.entity.RecognitionHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RecognitionHistoryDao {

    @Query("SELECT * FROM RecognitionHistory ORDER BY recognizedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<RecognitionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: RecognitionHistoryEntity)

    @Query("DELETE FROM RecognitionHistory WHERE trackKey NOT IN (SELECT trackKey FROM RecognitionHistory ORDER BY recognizedAt DESC LIMIT :maxEntries)")
    suspend fun pruneExcess(maxEntries: Int = 50)

    @Transaction
    suspend fun recordAndPrune(entry: RecognitionHistoryEntity, maxEntries: Int = 50) {
        upsert(entry)
        pruneExcess(maxEntries)
    }

    @Query("DELETE FROM RecognitionHistory WHERE trackKey = :trackKey")
    suspend fun deleteByKey(trackKey: String)

    @Query("DELETE FROM RecognitionHistory")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM RecognitionHistory")
    suspend fun getCount(): Int
}

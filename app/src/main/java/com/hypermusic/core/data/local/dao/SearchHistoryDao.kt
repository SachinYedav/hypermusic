package com.hypermusic.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.hypermusic.core.data.local.entity.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchHistoryDao {

    @Query("SELECT * FROM SearchHistory ORDER BY searchedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 30): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SearchHistoryEntity)

    @Query("DELETE FROM SearchHistory WHERE normalizedQuery NOT IN (SELECT normalizedQuery FROM SearchHistory ORDER BY searchedAt DESC LIMIT :maxEntries)")
    suspend fun pruneExcess(maxEntries: Int = 30)

    @Transaction
    suspend fun recordAndPrune(entry: SearchHistoryEntity, maxEntries: Int = 30) {
        upsert(entry)
        pruneExcess(maxEntries)
    }

    @Query("DELETE FROM SearchHistory WHERE normalizedQuery = :normalizedQuery")
    suspend fun deleteByKey(normalizedQuery: String)

    @Query("DELETE FROM SearchHistory")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM SearchHistory")
    suspend fun getCount(): Int
}

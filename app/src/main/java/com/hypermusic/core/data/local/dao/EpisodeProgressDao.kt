package com.hypermusic.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EpisodeProgressDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: EpisodeProgressEntity)

    @Query("SELECT * FROM EpisodeProgress WHERE episodeId = :episodeId LIMIT 1")
    suspend fun getProgress(episodeId: String): EpisodeProgressEntity?

    @Query("SELECT * FROM EpisodeProgress")
    fun observeAllProgress(): Flow<List<EpisodeProgressEntity>>

    @Query(
        """
        SELECT * FROM EpisodeProgress
        WHERE isCompleted = 0
          AND positionMs >= 15000
          AND (
              durationMs <= 0
              OR (
                  (positionMs * 100) < (durationMs * 93)
                  AND (durationMs <= 120000 OR (durationMs - positionMs) > 30000)
              )
          )
        ORDER BY updatedAt DESC
        LIMIT :limit
        """
    )
    fun getKeepListeningEpisodes(limit: Int = 10): Flow<List<EpisodeProgressEntity>>

    @Query("SELECT COUNT(*) FROM EpisodeProgress WHERE episodeId NOT IN (SELECT trackId FROM PlaybackHistory)")
    suspend fun getAdditionalHistoryCount(): Int

    @Query("DELETE FROM EpisodeProgress WHERE episodeId = :episodeId")
    suspend fun deleteById(episodeId: String)

    @Query("DELETE FROM EpisodeProgress")
    suspend fun clearAll()
}

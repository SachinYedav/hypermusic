package com.hypermusic.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hypermusic.core.data.local.entity.CustomMixEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomMixDao {
    @Query("SELECT * FROM CustomMixes ORDER BY updatedAt DESC")
    fun observeAllMixes(): Flow<List<CustomMixEntity>>

    @Query("SELECT * FROM CustomMixes WHERE mixId = :mixId LIMIT 1")
    fun observeMixById(mixId: String): Flow<CustomMixEntity?>

    @Query("SELECT * FROM CustomMixes WHERE mixId = :mixId LIMIT 1")
    suspend fun getMixById(mixId: String): CustomMixEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMix(mix: CustomMixEntity)

    @Query("DELETE FROM CustomMixes WHERE mixId = :mixId")
    suspend fun deleteMix(mixId: String)
}

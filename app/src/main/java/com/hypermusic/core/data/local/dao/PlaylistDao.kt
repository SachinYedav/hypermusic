package com.hypermusic.core.data.local.dao

import androidx.room.*
import com.hypermusic.core.data.local.entity.PlaylistEntity
import com.hypermusic.core.data.local.entity.PlaylistTrackCrossRef
import com.hypermusic.core.data.local.entity.PlaylistTrackEntry
import com.hypermusic.core.data.local.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Update
    suspend fun updatePlaylist(playlist: PlaylistEntity)

    @Delete
    suspend fun deletePlaylist(playlist: PlaylistEntity)

    @Query("SELECT * FROM Playlists ORDER BY updatedAt DESC")
    fun getAllPlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM Playlists WHERE playlistId = :playlistId")
    suspend fun getPlaylistById(playlistId: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrackCrossRef(crossRef: PlaylistTrackCrossRef)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrackCrossRefs(crossRefs: List<PlaylistTrackCrossRef>)

    @Query("SELECT COALESCE(MAX(position), -1) FROM PlaylistTracks WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: String): Int

    @Query("DELETE FROM PlaylistTracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun deleteTrack(playlistId: String, trackId: String)

    @Transaction
    suspend fun replaceTrack(crossRef: PlaylistTrackCrossRef) {
        deleteTrack(crossRef.playlistId, crossRef.trackId)
        insertPlaylistTrackCrossRef(crossRef)
    }

    @Transaction
    suspend fun appendTracks(playlistId: String, trackIds: List<String>, preserveOccurrences: Boolean) {
        val start = getMaxPosition(playlistId) + 1
        val ids = if (preserveOccurrences) trackIds else trackIds.distinct()
        if (!preserveOccurrences) ids.forEach { deleteTrack(playlistId, it) }
        insertPlaylistTrackCrossRefs(ids.mapIndexed { index, id -> PlaylistTrackCrossRef(playlistId, id, start + index) })
    }

    @Query("DELETE FROM PlaylistTracks WHERE playlistId = :playlistId")
    suspend fun deleteAllPlaylistTracks(playlistId: String)

    @Query("SELECT * FROM Playlists WHERE playlistId = :playlistId")
    fun observePlaylist(playlistId: String): Flow<PlaylistEntity?>

    @Query("""
        SELECT Tracks.* FROM PlaylistTracks
        INNER JOIN Tracks ON Tracks.id = PlaylistTracks.trackId
        WHERE PlaylistTracks.playlistId = :playlistId
        ORDER BY PlaylistTracks.position, PlaylistTracks.occurrenceId
    """)
    fun observeTracks(playlistId: String): Flow<List<TrackEntity>>

    @Query("""
        SELECT Tracks.*, PlaylistTracks.position AS position, PlaylistTracks.addedAt AS playlistAddedAt, PlaylistTracks.occurrenceId AS occurrenceId
        FROM PlaylistTracks
        INNER JOIN Tracks ON Tracks.id = PlaylistTracks.trackId
        WHERE PlaylistTracks.playlistId = :playlistId
        ORDER BY PlaylistTracks.position ASC, PlaylistTracks.occurrenceId ASC
    """)
    fun observeOrderedTrackEntries(playlistId: String): Flow<List<PlaylistTrackEntry>>
}

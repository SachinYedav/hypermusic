package com.hypermusic.core.data.local.dao

import androidx.compose.runtime.Immutable
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.hypermusic.core.data.local.entity.PlaybackEventEntity
import kotlinx.coroutines.flow.Flow

@Immutable
data class ResolvedPlaybackEvent(
    val sessionId: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val artistsJson: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val artworkUrl: String? = null,
    val trackType: String = "song",
    val isDeviceLocal: Boolean = false,
    val isExplicit: Boolean = false,
    val startedAt: Long,
    val endedAt: Long,
    val listenedMs: Long,
    val hasSongCredits: Boolean? = null
)

data class RecapWindowTotals(
    val playCount: Int,
    val totalListenMs: Long
)

data class PlaybackRecapRow(
    val trackId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val trackType: String?,
    val isExplicit: Boolean,
    val startedAt: Long,
    val listenedMs: Long
)

@Dao
interface PlaybackEventDao {

    @Query("SELECT * FROM PlaybackEvents WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getBySessionId(sessionId: String): PlaybackEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: PlaybackEventEntity)

    @Query(
        """
        SELECT
            e.sessionId,
            e.trackId,
            COALESCE(NULLIF(t.title, ''), e.title) AS title,
            COALESCE(NULLIF(t.artist, ''), e.artist) AS artist,
            t.artistId AS artistId,
            t.artistsJson AS artistsJson,
            COALESCE(NULLIF(t.album, ''), e.album) AS album,
            t.albumId AS albumId,
            t.artworkUrl AS artworkUrl,
            COALESCE(NULLIF(t.trackType, ''), e.trackType) AS trackType,
            e.isDeviceLocal AS isDeviceLocal,
            (e.isExplicit OR COALESCE(t.isExplicit, 0)) AS isExplicit,
            e.startedAt,
            e.endedAt,
            e.listenedMs,
            t.hasSongCredits AS hasSongCredits
        FROM PlaybackEvents e
        LEFT JOIN Tracks t ON e.trackId = t.id
        ORDER BY e.startedAt DESC
        """
    )
    fun observeAllEvents(): Flow<List<ResolvedPlaybackEvent>>

    @Query(
        """
        SELECT
            e.sessionId,
            e.trackId,
            COALESCE(NULLIF(t.title, ''), e.title) AS title,
            COALESCE(NULLIF(t.artist, ''), e.artist) AS artist,
            t.artistId AS artistId,
            t.artistsJson AS artistsJson,
            COALESCE(NULLIF(t.album, ''), e.album) AS album,
            t.albumId AS albumId,
            t.artworkUrl AS artworkUrl,
            COALESCE(NULLIF(t.trackType, ''), e.trackType) AS trackType,
            e.isDeviceLocal AS isDeviceLocal,
            (e.isExplicit OR COALESCE(t.isExplicit, 0)) AS isExplicit,
            e.startedAt,
            e.endedAt,
            e.listenedMs,
            t.hasSongCredits AS hasSongCredits
        FROM PlaybackEvents e
        LEFT JOIN Tracks t ON e.trackId = t.id
        ORDER BY e.startedAt DESC
        """
    )
    suspend fun getAllEventsOnce(): List<ResolvedPlaybackEvent>

    @Query(
        """
        SELECT
            e.sessionId,
            e.trackId,
            COALESCE(NULLIF(t.title, ''), e.title) AS title,
            COALESCE(NULLIF(t.artist, ''), e.artist) AS artist,
            t.artistId AS artistId,
            t.artistsJson AS artistsJson,
            COALESCE(NULLIF(t.album, ''), e.album) AS album,
            t.albumId AS albumId,
            t.artworkUrl AS artworkUrl,
            COALESCE(NULLIF(t.trackType, ''), e.trackType) AS trackType,
            e.isDeviceLocal AS isDeviceLocal,
            (e.isExplicit OR COALESCE(t.isExplicit, 0)) AS isExplicit,
            e.startedAt,
            e.endedAt,
            e.listenedMs,
            t.hasSongCredits AS hasSongCredits
        FROM PlaybackEvents e
        LEFT JOIN Tracks t ON e.trackId = t.id
        WHERE e.startedAt >= :fromMs AND e.startedAt < :toMs
        ORDER BY e.startedAt DESC
        """
    )
    fun observeEventsInRange(fromMs: Long, toMs: Long): Flow<List<ResolvedPlaybackEvent>>

    @Query(
        """
        SELECT
            e.trackId,
            COALESCE(NULLIF(t.title, ''), e.title) AS title,
            COALESCE(NULLIF(t.artist, ''), e.artist) AS artist,
            t.artworkUrl AS artworkUrl,
            COALESCE(NULLIF(t.trackType, ''), e.trackType) AS trackType,
            (e.isExplicit OR COALESCE(t.isExplicit, 0)) AS isExplicit,
            e.startedAt,
            e.listenedMs
        FROM PlaybackEvents e
        LEFT JOIN Tracks t ON e.trackId = t.id
        WHERE e.listenedMs > 0 AND e.trackId != ''
        """
    )
    fun observeRecapRows(): Flow<List<PlaybackRecapRow>>

    @Query(
        """
        SELECT COUNT(*) AS playCount, COALESCE(SUM(e.listenedMs), 0) AS totalListenMs
        FROM PlaybackEvents e
        LEFT JOIN Tracks t ON e.trackId = t.id
        WHERE e.listenedMs > 0
          AND e.trackId != ''
          AND COALESCE(NULLIF(t.trackType, ''), e.trackType) NOT IN ('podcast', 'podcast_show', 'podcast_episode', 'episode', 'playlist', 'album', 'artist', 'user_profile', 'genre')
          AND (:allowExplicit != 0 OR (e.isExplicit = 0 AND COALESCE(t.isExplicit, 0) = 0))
          AND e.startedAt >= :fromMs
          AND e.startedAt < :toMs
        """
    )
    suspend fun getRecapWindowTotals(
        fromMs: Long,
        toMs: Long,
        allowExplicit: Boolean
    ): RecapWindowTotals

    @Query(
        """
        SELECT t.artworkUrl
        FROM PlaybackEvents e
        LEFT JOIN Tracks t ON e.trackId = t.id
        WHERE e.listenedMs > 0
          AND e.trackId != ''
          AND t.artworkUrl IS NOT NULL
          AND t.artworkUrl != ''
          AND COALESCE(NULLIF(t.trackType, ''), e.trackType) NOT IN ('podcast', 'podcast_show', 'podcast_episode', 'episode', 'playlist', 'album', 'artist', 'user_profile', 'genre')
          AND (:allowExplicit != 0 OR (e.isExplicit = 0 AND COALESCE(t.isExplicit, 0) = 0))
          AND e.startedAt >= :fromMs
          AND e.startedAt < :toMs
        GROUP BY t.artworkUrl
        ORDER BY SUM(e.listenedMs) DESC, COUNT(*) DESC
        LIMIT 4
        """
    )
    suspend fun getRecapTopArtworkUrls(
        fromMs: Long,
        toMs: Long,
        allowExplicit: Boolean
    ): List<String>

    @Query("SELECT COUNT(*) FROM PlaybackEvents")
    suspend fun getEventsCount(): Int

    @Query("DELETE FROM PlaybackEvents WHERE trackId = :trackId")
    suspend fun deleteByTrackId(trackId: String)

    @Query("DELETE FROM PlaybackEvents")
    suspend fun clearAll()
}

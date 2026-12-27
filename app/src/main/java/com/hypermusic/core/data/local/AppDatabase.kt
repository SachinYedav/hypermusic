package com.hypermusic.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.hypermusic.core.data.local.dao.*
import com.hypermusic.core.data.local.entity.*

@Database(
    entities = [
        TrackEntity::class,
        HistoryEntity::class,
        PlaybackCheckpoint::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        AlbumEntity::class,
        AlbumTrackCrossRef::class,
        ArtistEntity::class,
        DownloadEntity::class,
        DownloadQueueEntity::class,
        PodcastEntity::class,
        SavedEpisodeEntity::class,
        RecentCollectionEntity::class,
        DiscoveryCacheEntity::class,
        EpisodeProgressEntity::class,
        SpeedDialItemEntity::class,
        PlaybackEventEntity::class,
        SearchHistoryEntity::class,
        RecognitionHistoryEntity::class,
        CustomMixEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun historyDao(): HistoryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun albumDao(): AlbumDao
    abstract fun artistDao(): ArtistDao
    abstract fun downloadDao(): DownloadDao
    abstract fun podcastDao(): PodcastDao
    abstract fun recentCollectionDao(): RecentCollectionDao
    abstract fun discoveryCacheDao(): DiscoveryCacheDao
    abstract fun episodeProgressDao(): EpisodeProgressDao
    abstract fun speedDialDao(): SpeedDialDao
    abstract fun playbackEventDao(): PlaybackEventDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun recognitionHistoryDao(): RecognitionHistoryDao
    abstract fun customMixDao(): CustomMixDao

    companion object {
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `CustomMixes` (
                        `mixId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `seedsJson` TEXT NOT NULL,
                        `variety` TEXT NOT NULL,
                        `discovery` TEXT NOT NULL,
                        `selectedFilterLabel` TEXT,
                        `artworkUrlsJson` TEXT NOT NULL,
                        `cachedTracksJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`mixId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `SpeedDialItems` (
                        `itemId` TEXT NOT NULL,
                        `itemType` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT,
                        `artworkUrl` TEXT,
                        `isExplicit` INTEGER NOT NULL DEFAULT 0,
                        `status` TEXT NOT NULL,
                        `position` INTEGER NOT NULL DEFAULT 0,
                        `updatedAt` INTEGER NOT NULL,
                        `metadataJson` TEXT,
                        PRIMARY KEY(`itemId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_speed_dial_status_order` ON `SpeedDialItems` (`status`, `position`, `updatedAt`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `PlaybackEvents` (
                        `sessionId` TEXT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL DEFAULT '',
                        `artist` TEXT NOT NULL DEFAULT '',
                        `album` TEXT,
                        `trackType` TEXT NOT NULL,
                        `isDeviceLocal` INTEGER NOT NULL DEFAULT 0,
                        `isExplicit` INTEGER NOT NULL DEFAULT 0,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER NOT NULL,
                        `listenedMs` INTEGER NOT NULL,
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_playback_events_started_at` ON `PlaybackEvents` (`startedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_playback_events_track_started` ON `PlaybackEvents` (`trackId`, `startedAt`)"
                )
                db.execSQL("ALTER TABLE `Albums` ADD COLUMN `artistsJson` TEXT")
                db.execSQL("ALTER TABLE `Albums` ADD COLUMN `collectionTypeLabel` TEXT")
                db.execSQL("ALTER TABLE `Albums` ADD COLUMN `totalDurationText` TEXT")
                db.execSQL("ALTER TABLE `Playlists` ADD COLUMN `creatorName` TEXT")
                db.execSQL("ALTER TABLE `Playlists` ADD COLUMN `creatorId` TEXT")
                db.execSQL("ALTER TABLE `Playlists` ADD COLUMN `creatorIsUserProfile` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `Playlists` ADD COLUMN `creatorAvatarUrl` TEXT")
                db.execSQL("ALTER TABLE `Playlists` ADD COLUMN `trackCountText` TEXT")
                db.execSQL("ALTER TABLE `Podcasts` ADD COLUMN `authorIsUserProfile` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `Tracks` ADD COLUMN `hasSongCredits` INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `SearchHistory` (
                        `normalizedQuery` TEXT NOT NULL,
                        `query` TEXT NOT NULL,
                        `searchedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`normalizedQuery`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_SearchHistory_searchedAt` ON `SearchHistory` (`searchedAt`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `RecognitionHistory` (
                        `trackKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT,
                        `releaseYear` TEXT,
                        `artworkUrl` TEXT,
                        `matchedTrackId` TEXT,
                        `matchedTrackType` TEXT,
                        `searchQuery` TEXT NOT NULL,
                        `recognizedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`trackKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_RecognitionHistory_recognizedAt` ON `RecognitionHistory` (`recognizedAt`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE DownloadQueue ADD COLUMN audioOnly INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE Downloads ADD COLUMN videoSizeBytes INTEGER")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE PlaylistTracks_new (
                        occurrenceId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        playlistId TEXT NOT NULL,
                        trackId TEXT NOT NULL,
                        position INTEGER NOT NULL,
                        addedAt INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO PlaylistTracks_new (playlistId, trackId, position, addedAt)
                    SELECT playlistId, trackId, position, addedAt FROM PlaylistTracks
                    ORDER BY playlistId, position, addedAt, trackId
                """.trimIndent())
                db.execSQL("DROP TABLE PlaylistTracks")
                db.execSQL("ALTER TABLE PlaylistTracks_new RENAME TO PlaylistTracks")
                db.execSQL("CREATE INDEX index_PlaylistTracks_playlistId ON PlaylistTracks (playlistId)")
                db.execSQL("CREATE INDEX index_PlaylistTracks_trackId ON PlaylistTracks (trackId)")
            }
        }


        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `Tracks` ADD COLUMN `isExplicit` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `DiscoveryCache` (
                        `cacheKey` TEXT NOT NULL,
                        `seedId` TEXT NOT NULL,
                        `seedType` TEXT NOT NULL,
                        `seedTitle` TEXT NOT NULL,
                        `localeKey` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `isFailure` INTEGER NOT NULL,
                        `accessedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_discovery_seed_updated` ON `DiscoveryCache` (`seedType`, `updatedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_discovery_updated` ON `DiscoveryCache` (`updatedAt`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `EpisodeProgress` (
                        `episodeId` TEXT NOT NULL,
                        `showId` TEXT,
                        `showTitle` TEXT,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `artworkUrl` TEXT,
                        `positionMs` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `isCompleted` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `isExplicit` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`episodeId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_episode_progress_updated` ON `EpisodeProgress` (`updatedAt`)"
                )
            }
        }
    }
}

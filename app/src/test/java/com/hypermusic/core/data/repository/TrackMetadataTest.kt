package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.TrackDao
import com.hypermusic.core.data.local.entity.EpisodeProgressEntity
import com.hypermusic.core.data.local.entity.SavedEpisodeEntity
import com.hypermusic.core.data.local.entity.SavedEpisodeWithTrack
import com.hypermusic.core.data.local.entity.TrackEntity
import com.hypermusic.core.data.mapper.metadataTypeHint
import com.hypermusic.core.data.mapper.toDomain
import com.hypermusic.core.data.mapper.toEntity
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.isVideoCapable
import com.hypermusic.core.model.normalizedArtistCredits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMetadataTest {
    private val track = Track("track", title = "Track", artist = "Artist")

    @Test
    fun untypedInsertsDefaultToSongAndRefreshesPassKnownTypeHintsOnly() = runBlocking {
        for (knownType in listOf("video", "podcast_episode")) {
            val dao = MetadataDao()
            dao.save(track.copy(trackType = null))
            assertEquals("song", dao.stored?.trackType)

            dao.save(track.copy(trackType = knownType))
            assertEquals(knownType, dao.lastTypeHint)
            dao.save(track.copy(title = "Refreshed"))
            assertNull(dao.lastTypeHint)
            assertEquals("Refreshed", dao.stored?.title)

            dao.save(track.copy(isAudioTypeConfirmed = true))
            assertEquals("song", dao.lastTypeHint)
        }
    }

    @Test
    fun contributorRefreshKeepsKnownProfileRoleAndUsesRefreshedCredits() = runBlocking {
        val dao = MetadataDao()
        dao.save(track.copy(artists = listOf(
            ArtistInfo("UCprofile", "Old creator name", isUserProfile = true),
            ArtistInfo("UCremoved", "Removed", isUserProfile = true)
        )))
        val refresh = listOf(ArtistInfo("UCprofile", "Creator"), ArtistInfo("UCartist", "Artist"))
        dao.save(track.copy(artists = refresh))
        val expected = listOf(refresh.first().copy(isUserProfile = true), refresh.last())
        assertEquals(expected, dao.stored?.toDomain()?.artists)
    }

    @Test
    fun trackMapperRoundTripsArtistUserProfileFlag() {
        val credits = listOf(
            ArtistInfo("UCartist", "Regular Artist", isUserProfile = false),
            ArtistInfo("UCuser", "User Channel", isUserProfile = true)
        )
        val roundTripped = track.copy(artists = credits).toEntity().toDomain()
        assertEquals(credits, roundTripped.artists)
    }

    @Test
    fun normalizedCreditsUseUniqueIdsAndRetainTheProfileRole() {
        val credits = listOf(
            ArtistInfo("  ", "Invalid"),
            ArtistInfo(" UCprofile", ""),
            ArtistInfo("UCartist", "Artist"),
            ArtistInfo("UCprofile", " Creator ", isUserProfile = true)
        )
        assertEquals(
            listOf(ArtistInfo("UCprofile", "Creator", isUserProfile = true), ArtistInfo("UCartist", "Artist")),
            credits.normalizedArtistCredits()
        )
    }

    @Test
    fun isVideoCapableMatchesRemoteVideoAndPodcastTypesOnly() {
        assertTrue(track.copy(trackType = "video").isVideoCapable())
        assertTrue(track.copy(trackType = "podcast_episode").isVideoCapable())
        assertTrue(track.copy(trackType = "podcast").isVideoCapable())
        assertFalse(track.copy(trackType = "song").isVideoCapable())
        assertFalse(track.copy(trackType = null).isVideoCapable())
        assertFalse(track.copy(trackType = "video", isDeviceLocal = true).isVideoCapable())
        assertFalse(track.copy(id = "content://media/external/audio/1", trackType = "video").isVideoCapable())
    }

    @Test
    fun savedEpisodesRestoreExplicitAndContributorMetadataWithLegacyFallback() {
        val episode = SavedEpisodeEntity(
            episodeId = track.id, title = "Saved title", author = "Saved artist", artworkUrl = "saved artwork",
            showId = "show", showTitle = "Show", duration = 42L, description = "Description", releaseDate = "Date"
        )
        val profile = ArtistInfo("UCprofile", "Creator", isUserProfile = true)
        val canonical = track.copy(artists = listOf(profile), isExplicitContent = true).toEntity()
        val restored = SavedEpisodeWithTrack(episode, canonical, progressExplicit = false).toDomain()
        assertTrue(restored.isExplicitContent)
        assertEquals(listOf(profile), restored.artists)
        assertEquals("podcast_episode", restored.trackType)
        assertEquals(episode.showId, restored.albumId)
        assertEquals(episode.description, restored.description)
        assertEquals(episode.duration, restored.duration)

        val legacy = SavedEpisodeWithTrack(episode, track = null, progressExplicit = true).toDomain()
        assertTrue(legacy.isExplicitContent)
        assertEquals(episode.title, legacy.title)
        assertEquals(episode.artworkUrl, legacy.artwork)
        assertFalse(SavedEpisodeWithTrack(episode, track = null, progressExplicit = false).toDomain().isExplicitContent)
    }

    @Test
    fun episodeProgressRefreshKeepsKnownExplicitFlagAndAdvancesPosition() {
        val progress = EpisodeProgressEntity(
            episodeId = "episode", title = "Episode", artist = "Creator",
            positionMs = 20_000L, durationMs = 90_000L, updatedAt = 20_000L, isExplicit = true
        )
        val refresh = progress.copy(positionMs = 30_000L, updatedAt = 30_000L, isExplicit = false)
        assertEquals(progress.copy(positionMs = 30_000L, updatedAt = 30_000L), refresh.preserveKnownExplicit(progress))
        assertEquals(progress, progress.preserveKnownExplicit(refresh))
        assertEquals(refresh, refresh.preserveKnownExplicit(null))
    }

    private class MetadataDao : TrackDao {
        var stored: TrackEntity? = null
            private set
        var lastTypeHint: String? = null
            private set

        suspend fun save(track: Track) = saveMetadata(track.toEntity(), track.metadataTypeHint())

        override suspend fun insertTrack(track: TrackEntity): Long {
            if (stored != null) return -1L
            stored = track
            return 1L
        }

        override suspend fun getTrackById(trackId: String): TrackEntity? = stored

        override suspend fun enrichMetadata(
            id: String, title: String, artist: String, artistId: String?, album: String?, albumId: String?,
            artists: String?, duration: Int?, artwork: String?, type: String?, isExplicit: Boolean
        ) {
            lastTypeHint = type
            val previous = requireNotNull(stored)
            stored = previous.copy(
                title = title,
                artistsJson = artists ?: previous.artistsJson
            )
        }

        override suspend fun updateLocalPaths(id: String, path: String?, artwork: String?) = unused()
        override suspend fun insertTracks(tracks: List<TrackEntity>): List<Long> = unused()
        override suspend fun updateTrack(track: TrackEntity) = unused()
        override fun getLikedTracks(): Flow<List<TrackEntity>> = unused()
        override fun isTrackLiked(trackId: String): Flow<Boolean?> = unused()
        override suspend fun updateLikedStatus(trackId: String, isLiked: Boolean) = unused()
        override suspend fun clearAllLocalPaths() = unused()
        override suspend fun deleteOrphanTracks(): Int = unused()

        private fun unused(): Nothing = error("Unused by metadata tests")
    }
}

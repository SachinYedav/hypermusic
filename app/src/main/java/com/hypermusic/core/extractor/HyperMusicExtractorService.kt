package com.hypermusic.core.extractor

import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.RadioPage
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.extractor.engine.YouTubeMusicEngine
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.SearchFilter
import com.hypermusic.core.model.SearchResults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import com.hypermusic.core.datastore.PreferencesManager
import kotlinx.coroutines.flow.first

/** Applies content preferences and maps extractor results to app models. */
class HyperMusicExtractorService(private val preferencesManager: PreferencesManager) : MusicService {

    private suspend fun isExplicitAllowed(): Boolean {
        return preferencesManager.userSettingsFlow.first().allowExplicitContent
    }

    private suspend fun getLanguage(): String {
        val lang = preferencesManager.userSettingsFlow.first().contentLanguage
        return if (lang == "auto") java.util.Locale.getDefault().language else lang
    }

    private suspend fun getRegion(): String {
        val region = preferencesManager.userSettingsFlow.first().contentRegion
        return if (region == "auto") java.util.Locale.getDefault().country else region
    }

    override suspend fun getHomeFeed(params: String?): Result<com.hypermusic.core.model.HomeData> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val feed = YouTubeMusicEngine.getHomeFeed(params, hl, gl)
            val explicitAllowed = isExplicitAllowed()
            
            val fallbackOccurrences = mutableMapOf<String, Int>()
            val uiShelves = feed.shelves.map { shelf ->
                val stableId = shelf.moreEndpoint?.takeIf { it.isNotBlank() }?.let { "home_endpoint:$it" }
                    ?: fallbackShelfId(shelf.title, shelf.type, fallbackOccurrences)
                shelf.toUiShelf(explicitAllowed, stableId = stableId)
            }.filter { it.items.isNotEmpty() }
            
            val uiChips = feed.chips?.map { chip ->
                com.hypermusic.core.model.FilterChip(
                    title = chip.title,
                    params = chip.params
                )
            } ?: emptyList()
            
            Result.success(
                com.hypermusic.core.model.HomeData(
                    shelves = uiShelves,
                    chips = uiChips,
                    continuationToken = feed.continuationToken,
                    visitorData = feed.visitorData,
                    backgroundImageUrl = feed.backgroundImageUrl
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getHomeContinuation(
        continuationToken: String,
        visitorData: String?
    ): Result<com.hypermusic.core.model.HomeContinuationData> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val (shelves, nextToken) = YouTubeMusicEngine.getHomeContinuation(continuationToken, visitorData, hl, gl)
            val explicitAllowed = isExplicitAllowed()

            val fallbackOccurrences = mutableMapOf<String, Int>()
            val uiShelves = shelves.map { shelf ->
                val stableId = shelf.moreEndpoint?.takeIf { it.isNotBlank() }?.let { "home_endpoint:$it" }
                    ?: fallbackShelfId(shelf.title, shelf.type, fallbackOccurrences)
                shelf.toUiShelf(explicitAllowed, stableId = stableId)
            }.filter { it.items.isNotEmpty() }

            Result.success(com.hypermusic.core.model.HomeContinuationData(uiShelves, nextToken))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fallbackShelfId(title: String, type: String?, occurrences: MutableMap<String, Int>): String {
        val base = "home_shelf:${type ?: "carousel"}:${title.ifBlank { "shelf" }}"
        val occurrence = occurrences.getOrDefault(base, 0) + 1
        occurrences[base] = occurrence
        return "$base:$occurrence"
    }

    override suspend fun getStreamUrl(videoId: String, quality: String, extractionType: String): Result<String> =
        getStreamSource(videoId, quality, extractionType).map { it.url }

    override suspend fun getStreamSource(videoId: String, quality: String, extractionType: String): Result<com.hypermusic.core.domain.StreamDescriptor> {
        return try {
            Result.success(com.hypermusic.core.extractor.engine.ExtractionRequest.execute {
                YouTubeMusicEngine.getStreamSource(videoId, quality, extractionType)
            })
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    }

    override suspend fun getStreamRepresentations(videoId: String): Result<com.hypermusic.core.domain.StreamRepresentations> =
        try {
            Result.success(com.hypermusic.core.extractor.engine.ExtractionRequest.execute {
                YouTubeMusicEngine.getStreamRepresentations(videoId)
            })
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }

    override suspend fun search(query: String, filter: SearchFilter?): Result<SearchResults> = withContext(Dispatchers.IO) {
        try {
            val page = YouTubeMusicEngine.search(filter?.query ?: query, getLanguage(), getRegion(), filter?.params)
            val explicitAllowed = isExplicitAllowed()
            val tracks = page.items.filter { explicitAllowed || !it.isExplicit }.map { it.toUiTrack(explicitAllowed) }
            Result.success(SearchResults(tracks, page.filters, page.selectedFilter))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getSearchSuggestions(query: String): Result<com.hypermusic.core.model.SearchSuggestions> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val extracted = YouTubeMusicEngine.getSearchSuggestions(query, hl, gl)
            val explicitAllowed = isExplicitAllowed()
            val richTracks = extracted.richItems
                .filter { explicitAllowed || !it.isExplicit }
                .map { it.toUiTrack(explicitAllowed) }
            Result.success(
                com.hypermusic.core.model.SearchSuggestions(
                    queries = extracted.queries.toList(),
                    richItems = richTracks
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getExplorePage(browseId: String, countryCode: String?): Result<List<BrowseShelf>> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val region = getRegion()
            val gl = countryCode ?: region
            val formData = if (browseId == "FEmusic_charts" && !gl.isNullOrBlank()) listOf(gl) else null
            val shelves = YouTubeMusicEngine.getExplorePage(browseId, hl, gl, formData)
            val explicitAllowed = isExplicitAllowed()
            
            val uiShelves = shelves.mapIndexed { index, shelf ->
                val stableId = shelf.moreEndpoint ?: "${shelf.title.ifBlank { "shelf" }}_${index}_${java.util.UUID.randomUUID().toString().take(6)}"
                shelf.toUiShelf(explicitAllowed, stableId = stableId, defaultType = "grid")
            }.filter { it.items.isNotEmpty() }
            Result.success(uiShelves)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getAlbumDetails(browseId: String): Result<com.hypermusic.core.model.CollectionDetails> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val album = YouTubeMusicEngine.getAlbumDetails(browseId, hl, gl)
            val explicitAllowed = isExplicitAllowed()
            
            val bottomShelves = album.shelves?.map { shelf ->
                shelf.toUiShelf(explicitAllowed)
            }?.filter { it.items.isNotEmpty() } ?: emptyList()

            val uiCollection = com.hypermusic.core.model.CollectionDetails(
                id = browseId,
                title = album.title,
                subtitle = album.artist,
                artworkUrl = album.artworkUrl,
                year = album.year,
                artistId = album.artistId,
                artists = album.artists?.map { it.toDomain() }
                    ?: if (!album.artistId.isNullOrBlank()) listOf(ArtistInfo(album.artistId, album.artist)) else null,
                tracks = album.tracks.filter { explicitAllowed || !it.isExplicit }.map { item ->
                    Track(
                        id = item.id,
                        title = item.title,
                        artist = item.artist,
                        artwork = item.artworkUrl,
                        trackType = item.trackType ?: "song",
                        isAudioTypeConfirmed = item.trackType == "song",
                        isExplicitContent = item.isExplicit,
                        artists = item.artists?.map { it.toDomain() },
                        album = item.album ?: album.title,
                        albumId = item.albumId ?: browseId
                    )
                },
                shelves = bottomShelves,
                radioEndpoint = album.radioEndpoint
            )
            Result.success(uiCollection)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getPlaylistDetails(browseId: String): Result<com.hypermusic.core.model.CollectionDetails> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val playlist = YouTubeMusicEngine.getPlaylistDetails(browseId, hl, gl)
            val explicitAllowed = isExplicitAllowed()
            
            val bottomShelves = playlist.shelves?.map { shelf ->
                shelf.toUiShelf(explicitAllowed)
            }?.filter { it.items.isNotEmpty() } ?: emptyList()

            val uiCollection = com.hypermusic.core.model.CollectionDetails(
                id = browseId,
                title = playlist.title,
                subtitle = playlist.creator,
                artworkUrl = playlist.artworkUrl,
                year = playlist.trackCount,
                artistId = playlist.creatorId,
                artists = if (!playlist.creatorId.isNullOrBlank()) listOf(ArtistInfo(playlist.creatorId, playlist.creator, playlist.creatorIsUserProfile)) else null,
                tracks = playlist.tracks.filter { explicitAllowed || !it.isExplicit }.map { item ->
                    Track(
                        id = item.id,
                        title = item.title,
                        artist = item.artist,
                        artwork = item.artworkUrl,
                        trackType = item.trackType ?: "song",
                        isAudioTypeConfirmed = item.trackType == "song",
                        isExplicitContent = item.isExplicit,
                        artists = item.artists?.map { it.toDomain() },
                        album = item.album,
                        albumId = item.albumId
                    )
                },
                shelves = bottomShelves,
                radioEndpoint = playlist.radioEndpoint,
                creatorAvatarUrl = playlist.creatorAvatarUrl,
                creatorIsUserProfile = playlist.creatorIsUserProfile,
                continuationToken = playlist.continuationToken
            )
            Result.success(uiCollection)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getPodcastDetails(browseId: String): Result<com.hypermusic.core.model.CollectionDetails> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val podcast = YouTubeMusicEngine.getPodcastDetails(browseId, hl, gl)
            val explicitAllowed = isExplicitAllowed()
            
            val uiCollection = com.hypermusic.core.model.CollectionDetails(
                id = browseId,
                title = podcast.title,
                subtitle = podcast.creator,
                artworkUrl = podcast.artworkUrl,
                year = null,
                artistId = podcast.creatorId,
                artists = if (!podcast.creatorId.isNullOrBlank()) listOf(ArtistInfo(podcast.creatorId, podcast.creator, podcast.creatorIsUserProfile)) else null,
                tracks = podcast.episodes.filter { explicitAllowed || !it.isExplicit }.map { item ->
                    Track(
                        id = item.id,
                        title = item.title,
                        artist = item.artist,
                        artwork = item.artworkUrl,
                        duration = item.duration.toLong(),
                        trackType = "podcast_episode",
                        isExplicitContent = item.isExplicit,
                        artists = item.artists?.map { it.toDomain() },
                        description = item.description,
                        releaseDate = item.releaseDate,
                        album = podcast.title,
                        albumId = browseId
                    )
                },
                creatorIsUserProfile = podcast.creatorIsUserProfile,
                continuationToken = podcast.continuationToken
            )
            Result.success(uiCollection)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getCollectionContinuation(
        type: String,
        continuationToken: String,
        title: String?,
        subtitle: String?,
        artistId: String?,
        artworkUrl: String?,
        collectionId: String?,
        creatorIsUserProfile: Boolean
    ): Result<com.hypermusic.core.model.CollectionContinuationData> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val page = YouTubeMusicEngine.getCollectionContinuation(
                type = type,
                continuationToken = continuationToken,
                creator = subtitle,
                creatorId = artistId,
                artworkUrl = artworkUrl,
                creatorIsUserProfile = creatorIsUserProfile,
                hl = hl,
                gl = gl
            )
            val explicitAllowed = isExplicitAllowed()
            val tracks = page.tracks.filter { explicitAllowed || !it.isExplicit }.map { item ->
                Track(
                    id = item.id,
                    title = item.title,
                    artist = item.artist,
                    artwork = item.artworkUrl,
                    duration = if (type == "podcast") item.duration.toLong() else null,
                    trackType = if (type == "podcast") "podcast_episode" else (item.trackType ?: "song"),
                    isAudioTypeConfirmed = type != "podcast" && item.trackType == "song",
                    isExplicitContent = item.isExplicit,
                    artists = item.artists?.map { it.toDomain() },
                    description = item.description,
                    releaseDate = item.releaseDate,
                    album = if (type == "podcast") title ?: item.album else item.album,
                    albumId = if (type == "podcast") collectionId ?: item.albumId else item.albumId
                )
            }
            val shelves = page.shelves.map { shelf ->
                shelf.toUiShelf(explicitAllowed)
            }.filter { it.items.isNotEmpty() }
            Result.success(
                com.hypermusic.core.model.CollectionContinuationData(
                    tracks = tracks,
                    shelves = shelves,
                    continuationToken = page.continuationToken
                )
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getArtistProfile(browseId: String): Result<com.hypermusic.core.model.ArtistDetails> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val artist = YouTubeMusicEngine.getArtistProfile(browseId, hl, gl)
            val explicitAllowed = isExplicitAllowed()
            
            val uiShelves = artist.shelves.map { shelf ->
                shelf.toUiShelf(explicitAllowed)
            }.filter { it.items.isNotEmpty() }
            
            val uiCollection = com.hypermusic.core.model.ArtistDetails(
                title = artist.name,
                subtitle = artist.subtitle,
                artworkUrl = artist.artworkUrl,
                shelves = uiShelves,
                description = artist.description,
                descriptionRuns = artist.descriptionRuns?.map { com.hypermusic.core.model.TextRun(it.text, it.url) },
                radioEndpoint = artist.radioEndpoint
            )
            Result.success(uiCollection)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getRadioQueue(videoId: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val radioTracks = YouTubeMusicEngine.getRadioQueue(videoId, hl, gl)
            val explicitAllowed = isExplicitAllowed()
            
            val uiTracks = radioTracks.filter { explicitAllowed || !it.isExplicit }
                .map { it.toRadioTrack(isImplicit = true) }
            Result.success(uiTracks)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getRadioPage(endpoint: RadioEndpoint, cursor: String?): Result<RadioPage> = withContext(Dispatchers.IO) {
        try {
            val page = YouTubeMusicEngine.getRadioPage(endpoint, cursor, getLanguage(), getRegion())
            Result.success(RadioPage(page.tracks.map { it.toRadioTrack() }, page.queueTitle, page.cursor, page.chips))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getLyrics(videoId: String): Result<com.hypermusic.core.model.Lyrics?> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val lyrics = YouTubeMusicEngine.getLyrics(videoId, hl, gl)
            if (lyrics != null) {
                Result.success(com.hypermusic.core.model.Lyrics(text = lyrics.text, source = lyrics.source))
            } else {
                Result.success(null)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getRelated(videoId: String): Result<List<BrowseShelf>> = withContext(Dispatchers.IO) {
        try {
            val hl = getLanguage()
            val gl = getRegion()
            val shelves = YouTubeMusicEngine.getRelated(videoId, hl, gl)
            val explicitAllowed = isExplicitAllowed()

            val fallbackOccurrences = mutableMapOf<String, Int>()
            val uiShelves = shelves.map { shelf ->
                val baseId = "related:${videoId}:${shelf.title.lowercase().replace(" ", "_")}"
                val count = fallbackOccurrences.getOrDefault(baseId, 0) + 1
                fallbackOccurrences[baseId] = count
                val shelfId = if (count == 1) baseId else "$baseId:$count"
                shelf.toUiShelf(explicitAllowed, stableId = shelfId)
            }.filter { it.items.isNotEmpty() || !it.description.isNullOrBlank() }

            Result.success(uiShelves)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun com.hypermusic.core.extractor.models.BrowseShelf.toUiShelf(
        explicitAllowed: Boolean,
        stableId: String = title,
        defaultType: String = "carousel"
    ): BrowseShelf = BrowseShelf(
        id = stableId,
        title = title,
        type = type ?: defaultType,
        items = items.filter { explicitAllowed || !it.isExplicit }.map { it.toUiTrack(explicitAllowed) },
        description = description,
        descriptionRuns = descriptionRuns?.map { com.hypermusic.core.model.TextRun(it.text, it.url) },
        footer = footer,
        moreEndpoint = moreEndpoint
    )
}

internal fun com.hypermusic.core.extractor.models.BrowseItem.toUiTrack(explicitAllowed: Boolean): Track = Track(
    id = id,
    title = title,
    artist = subtitle,
    artwork = artworkUrl,
    trackType = type,
    isAudioTypeConfirmed = isAudioTypeConfirmed,
    radioEndpoint = radioEndpoint,
    isExplicitContent = isExplicit,
    artists = artists?.map { it.toDomain() },
    album = album,
    albumId = albumId,
    chartRank = chartRank,
    chartTrend = chartTrend,
    creatorAvatarUrl = creatorAvatarUrl,
    previewTracks = previewTracks?.filter { explicitAllowed || !it.isExplicit }?.map { it.toUiTrack(explicitAllowed) }
)

private fun com.hypermusic.core.extractor.models.ExtractedEntity.toDomain(): ArtistInfo =
    ArtistInfo(id = id, name = name, isUserProfile = isUserProfile)

private fun com.hypermusic.core.extractor.models.ExtractedTrack.toRadioTrack(isImplicit: Boolean = false): Track = Track(
    id = id,
    title = title,
    artist = artist,
    artwork = artworkUrl,
    duration = duration.toLong(),
    trackType = trackType ?: "song",
    isAudioTypeConfirmed = trackType == "song",
    isImplicit = isImplicit,
    isExplicitContent = isExplicit,
    artists = artists?.map { it.toDomain() },
    album = album,
    albumId = albumId
)

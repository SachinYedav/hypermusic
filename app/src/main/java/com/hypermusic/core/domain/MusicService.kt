package com.hypermusic.core.domain

import com.hypermusic.core.model.SearchFilter
import com.hypermusic.core.model.SearchResults
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track

/** Remote music catalog, stream and metadata operations. */
interface MusicService {
    suspend fun getHomeFeed(params: String? = null): Result<com.hypermusic.core.model.HomeData>
    suspend fun getHomeContinuation(continuationToken: String, visitorData: String? = null): Result<com.hypermusic.core.model.HomeContinuationData>
    suspend fun getStreamUrl(videoId: String, quality: String, extractionType: String = "audio"): Result<String>
    suspend fun getStreamSource(videoId: String, quality: String, extractionType: String = "audio"): Result<StreamDescriptor> =
        getStreamUrl(videoId, quality, extractionType).map { StreamDescriptor(it) }
    suspend fun getStreamRepresentations(videoId: String): Result<StreamRepresentations> =
        Result.failure(UnsupportedOperationException("Shared stream extraction unavailable"))
    suspend fun search(query: String, filter: SearchFilter? = null): Result<SearchResults>
    suspend fun getSearchSuggestions(query: String): Result<com.hypermusic.core.model.SearchSuggestions>
    suspend fun getExplorePage(browseId: String, countryCode: String? = null): Result<List<BrowseShelf>>
    suspend fun getAlbumDetails(browseId: String): Result<com.hypermusic.core.model.CollectionDetails>
    suspend fun getPlaylistDetails(browseId: String): Result<com.hypermusic.core.model.CollectionDetails>
    suspend fun getPodcastDetails(browseId: String): Result<com.hypermusic.core.model.CollectionDetails>
    suspend fun getCollectionContinuation(
        type: String,
        continuationToken: String,
        title: String? = null,
        subtitle: String? = null,
        creatorId: String? = null,
        artworkUrl: String? = null,
        collectionId: String? = null,
        creatorIsUserProfile: Boolean = false
    ): Result<com.hypermusic.core.model.CollectionContinuationData> =
        Result.success(com.hypermusic.core.model.CollectionContinuationData(emptyList()))
    suspend fun reloadCollectionSection(
        type: String,
        reloadToken: String,
        title: String? = null,
        subtitle: String? = null,
        creatorId: String? = null,
        artworkUrl: String? = null,
        collectionId: String? = null,
        creatorIsUserProfile: Boolean = false
    ): Result<com.hypermusic.core.model.CollectionContinuationData> =
        getCollectionContinuation(
            type = type,
            continuationToken = reloadToken,
            title = title,
            subtitle = subtitle,
            creatorId = creatorId,
            artworkUrl = artworkUrl,
            collectionId = collectionId,
            creatorIsUserProfile = creatorIsUserProfile
        )
    suspend fun getArtistProfile(browseId: String): Result<com.hypermusic.core.model.ArtistDetails>
    fun peekCachedArtistAvatar(artistId: String?): String? = null
    suspend fun getArtistAvatar(artistId: String): Result<String?> = Result.success(null)
    suspend fun getRadioQueue(videoId: String): Result<List<Track>>
    suspend fun getRadioPage(endpoint: com.hypermusic.core.model.RadioEndpoint, cursor: String? = null): Result<com.hypermusic.core.model.RadioPage> =
        Result.failure(UnsupportedOperationException("Radio paging unavailable"))
    suspend fun getLyrics(videoId: String): Result<com.hypermusic.core.model.Lyrics?>
    suspend fun getSongCredits(videoId: String): Result<com.hypermusic.core.model.SongCredits?> =
        Result.success(null)
    suspend fun getRelated(videoId: String): Result<List<BrowseShelf>>
}

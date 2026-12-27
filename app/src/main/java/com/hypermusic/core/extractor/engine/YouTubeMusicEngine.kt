package com.hypermusic.core.extractor.engine

import com.hypermusic.core.extractor.common.JsonUtils
import com.hypermusic.core.extractor.errors.EngineException
import com.hypermusic.core.extractor.errors.ExtractorException
import com.hypermusic.core.extractor.models.BrowseShelf
import com.hypermusic.core.extractor.models.ExtractedLyrics
import com.hypermusic.core.extractor.models.ExtractedTrack
import com.hypermusic.core.extractor.models.WatchNextResult
import com.hypermusic.core.extractor.network.NetworkClient
import com.hypermusic.core.utils.Logger
import com.hypermusic.core.extractor.parsers.SearchParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization

/** Coordinates direct InnerTube catalog requests and NewPipe stream extraction. */
object YouTubeMusicEngine {
    private const val BASE_URL = "https://music.youtube.com/youtubei/v1"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private const val ARTIST_AVATAR_FIELDS =
        "microformat.microformatDataRenderer.thumbnail,header.musicImmersiveHeaderRenderer.title,header.musicVisualHeaderRenderer(title,foregroundThumbnail)"

    private val lyricsBrowseIdCache = BoundedLruCache<String, String>(200)
    private val relatedBrowseIdCache = BoundedLruCache<String, String>(200)
    private val songCreditsCache = BoundedLruCache<String, com.hypermusic.core.model.SongCredits>(200)
    private val artistAvatarCache = BoundedLruCache<String, String>(500)
    private val artistAvatarMissingCache = BoundedLruCache<String, Boolean>(250)
    private val inFlightArtistAvatars = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    init {
        NewPipe.init(NewPipeDownloader.instance, Localization.DEFAULT)
    }

    suspend fun search(query: String, hl: String, gl: String, params: String?): SearchParser.Result {
        return try {
            Logger.d("Engine: Searching for '$query'")

            val payload = PayloadBuilder.buildSearchPayload(query, hl, gl, params)
            val requestBody = payload.toRequestBody(JSON_MEDIA_TYPE)

            val request = Request.Builder()
                .url("$BASE_URL/search?alt=json&hl=$hl&gl=$gl")
                .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
                .post(requestBody)
                .build()

            val responseBody = NetworkClient.executeAsync(request).use {
                it.body?.string() ?: throw EngineException("Empty response body")
            }

            Logger.d("Engine: Successfully fetched search response, parsing now...")
            Parsers.parseSearchResponse(responseBody)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: Search failed", e)
            throw EngineException("Failed to execute search for query: $query", e)
        }
    }

    suspend fun getSearchSuggestions(query: String, hl: String = "en", gl: String = "IN"): com.hypermusic.core.extractor.models.ExtractedSearchSuggestions {
        return try {
            Logger.d("Engine: Fetching search suggestions for '$query'")

            val payload = PayloadBuilder.buildSearchSuggestionsPayload(query, hl, gl)
            val requestBody = payload.toRequestBody(JSON_MEDIA_TYPE)

            val request = Request.Builder()
                .url("$BASE_URL/music/get_search_suggestions?alt=json&hl=$hl&gl=$gl")
                .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
                .post(requestBody)
                .build()

            val response = NetworkClient.executeAsync(request)
            val responseBody = response.body?.string() ?: throw EngineException("Empty response body")

            Parsers.parseSearchSuggestions(responseBody)
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getSearchSuggestions failed", e)
            throw EngineException("Failed to fetch search suggestions for query: $query", e)
        }
    }

    fun getStreamSource(videoId: String, quality: String, extractionType: String = "audio"): com.hypermusic.core.domain.StreamDescriptor =
        getStreamRepresentations(videoId).select(quality, extractionType)
            ?: throw EngineException("No compatible stream for $videoId")

    fun getStreamRepresentations(videoId: String): com.hypermusic.core.domain.StreamRepresentations {
        val info = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(
            ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId"
        )
        val audio = buildMap {
            for (quality in listOf("normal", "high", "data_saver")) {
                val selected = StreamSelector.audio(info.audioStreams, quality) ?: continue
                put(quality, describeStream(selected, false, selected.averageBitrate))
            }
        }
        val video = StreamSelector.progressiveVideo(info.videoStreams)?.let { describeStream(it, true) }
        val splitVideo = if (audio.isNotEmpty()) {
            StreamSelector.splitVideo(info.videoOnlyStreams)?.let { describeStream(it, true) }
        } else null
        return com.hypermusic.core.domain.StreamRepresentations(
            audio, video,
            videoChecked = info.errors.none { it.message == "Couldn't get video streams" },
            hasUnsupportedVideo = video == null && splitVideo == null &&
                (info.videoStreams.isNotEmpty() || info.videoOnlyStreams.isNotEmpty()),
            splitVideo = splitVideo
        )
    }

    /** Maps the selected stream to transport metadata. */
    private fun describeStream(stream: org.schabi.newpipe.extractor.stream.Stream, video: Boolean, bitrate: Int? = null):
        com.hypermusic.core.domain.StreamDescriptor {
        val audio = stream as? org.schabi.newpipe.extractor.stream.AudioStream
        return com.hypermusic.core.domain.StreamDescriptor(
            stream.content, stream.id, stream.format?.mimeType, stream.format?.suffix, bitrate, video,
            audioTrackId = audio?.audioTrackId,
            isAlternateAudio = audio?.audioTrackType?.let {
                it != org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL
            } == true
        )
    }

    private fun fetchBrowse(
        browseId: String,
        params: String? = null,
        hl: String = "en",
        gl: String = "IN",
        formDataValues: List<String>? = null
    ): String {
        val effectiveGl = if (gl == "ZZ") "US" else gl
        val payload = PayloadBuilder.buildBrowsePayload(browseId, params, hl, effectiveGl, formDataValues)
        val requestBody = payload.toRequestBody(JSON_MEDIA_TYPE)

        val request = Request.Builder()
            .url("$BASE_URL/browse?alt=json&hl=$hl&gl=$effectiveGl")
            .header("Accept-Language", "$hl-$effectiveGl,$hl;q=0.9")
            .post(requestBody)
            .build()

        val response = NetworkClient.executeSync(request)
        return response.body?.string() ?: throw EngineException("Empty response body")
    }

    private suspend fun fetchBrowseAsync(
        browseId: String,
        params: String? = null,
        hl: String = "en",
        gl: String = "IN",
        formDataValues: List<String>? = null,
        fields: String? = null
    ): String {
        val effectiveGl = if (gl == "ZZ") "US" else gl
        val payload = PayloadBuilder.buildBrowsePayload(browseId, params, hl, effectiveGl, formDataValues)
        val requestBody = payload.toRequestBody(JSON_MEDIA_TYPE)
        val url = "$BASE_URL/browse".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "json")
            .addQueryParameter("hl", hl)
            .addQueryParameter("gl", effectiveGl)
            .apply {
                if (!fields.isNullOrBlank()) addQueryParameter("fields", fields)
            }
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Accept-Language", "$hl-$effectiveGl,$hl;q=0.9")
            .post(requestBody)
            .build()

        val response = NetworkClient.executeAsync(request)
        return response.body?.string() ?: throw EngineException("Empty response body")
    }

    private suspend fun fetchContinuationAsync(
        continuationToken: String,
        visitorData: String? = null,
        hl: String = "en",
        gl: String = "IN"
    ): String {
        val payload = PayloadBuilder.buildContinuationPayload(continuationToken, visitorData, hl, gl)
        val requestBody = payload.toRequestBody(JSON_MEDIA_TYPE)

        val request = Request.Builder()
            .url("$BASE_URL/browse?continuation=$continuationToken&ctoken=$continuationToken&alt=json&hl=$hl&gl=$gl")
            .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
            .post(requestBody)
            .build()

        val response = NetworkClient.executeAsync(request)
        return response.body?.string() ?: throw EngineException("Empty response body for continuation")
    }

    suspend fun getHomeFeed(params: String? = null, hl: String = "en", gl: String = "IN"): com.hypermusic.core.extractor.models.HomeFeed {
        return try {
            Logger.d("Engine: Fetching initial Home Feed (params: $params)")
            val homeBody = fetchBrowseAsync("FEmusic_home", params, hl, gl)
            val homeParsed = Parsers.parseHomeFeed(homeBody)

            val shelves = if (homeParsed.shelves.isEmpty() && homeParsed.continuationToken == null && params == null) {
                try {
                    val chartsBody = fetchBrowseAsync("FEmusic_charts", null, hl, gl)
                    Parsers.parseHomeFeed(chartsBody).shelves
                } catch (e: Exception) {
                    Logger.w("Engine: Fallback charts fetch failed", e)
                    homeParsed.shelves
                }
            } else {
                homeParsed.shelves
            }

            com.hypermusic.core.extractor.models.HomeFeed(
                shelves = shelves,
                chips = homeParsed.chips,
                continuationToken = homeParsed.continuationToken,
                visitorData = homeParsed.visitorData,
                backgroundImageUrl = homeParsed.backgroundImageUrl
            )
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getHomeFeed failed", e)
            throw EngineException("Failed to fetch Home Feed", e)
        }
    }

    suspend fun getHomeContinuation(
        continuationToken: String,
        visitorData: String? = null,
        hl: String = "en",
        gl: String = "IN"
    ): Pair<Array<com.hypermusic.core.extractor.models.BrowseShelf>, String?> {
        return try {
            val contBody = fetchContinuationAsync(continuationToken, visitorData, hl, gl)
            Parsers.parseContinuationFeed(contBody)
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getHomeContinuation failed", e)
            throw EngineException("Failed to fetch continuation feed", e)
        }
    }

    fun getAlbumDetails(browseId: String, hl: String = "en", gl: String = "IN"): com.hypermusic.core.extractor.models.AlbumDetails {
        return try {
            Logger.d("Engine: Fetching Album Details for $browseId")
            val responseBody = fetchBrowse(browseId, null, hl, gl)
            Parsers.parseAlbumDetails(responseBody, browseId)
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getAlbumDetails failed", e)
            throw EngineException("Failed to fetch Album Details", e)
        }
    }

    /** Adds VL to supported raw playlist IDs before browsing. */
    fun getPlaylistDetails(browseId: String, hl: String = "en", gl: String = "IN"): com.hypermusic.core.extractor.models.PlaylistDetails {
        return try {
            val targetBrowseId = if (!browseId.startsWith("VL") && (browseId.startsWith("PL") || browseId.startsWith("RD") || browseId.startsWith("OLAK5uy_"))) {
                "VL$browseId"
            } else {
                browseId
            }
            Logger.d("Engine: Fetching Playlist Details for $targetBrowseId")
            val responseBody = fetchBrowse(targetBrowseId, null, hl, gl)
            Parsers.parsePlaylistDetails(responseBody)
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getPlaylistDetails failed", e)
            throw EngineException("Failed to fetch Playlist Details", e)
        }
    }

    fun getPodcastDetails(browseId: String, hl: String = "en", gl: String = "IN"): com.hypermusic.core.extractor.models.PodcastShowDetails {
        return try {
            Logger.d("Engine: Fetching Podcast Details for $browseId")
            val responseBody = fetchBrowse(browseId, null, hl, gl)
            Parsers.parsePodcastDetails(responseBody)
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getPodcastDetails failed", e)
            throw EngineException("Failed to fetch Podcast Details", e)
        }
    }

    suspend fun getCollectionContinuation(
        type: String,
        continuationToken: String,
        creator: String? = null,
        creatorId: String? = null,
        artworkUrl: String? = null,
        creatorIsUserProfile: Boolean = false,
        hl: String = "en",
        gl: String = "IN"
    ): com.hypermusic.core.extractor.models.CollectionContinuation {
        return try {
            Logger.d("Engine: Fetching Collection Continuation (type=$type)")
            val responseBody = fetchContinuationAsync(continuationToken, hl = hl, gl = gl)
            if (type == "podcast") {
                Parsers.parsePodcastContinuation(responseBody, creator, creatorId, artworkUrl, creatorIsUserProfile)
            } else {
                Parsers.parsePlaylistContinuation(responseBody, creator.orEmpty(), creatorId, artworkUrl.orEmpty())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getCollectionContinuation failed", e)
            throw EngineException("Failed to fetch Collection Continuation", e)
        }
    }

    fun getArtistProfile(browseId: String, hl: String = "en", gl: String = "IN"): com.hypermusic.core.extractor.models.ArtistProfile {
        return try {
            Logger.d("Engine: Fetching Artist Profile for $browseId")
            val responseBody = fetchBrowse(browseId, null, hl, gl)
            Parsers.parseArtistProfile(responseBody)
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getArtistProfile failed", e)
            throw EngineException("Failed to fetch Artist Profile", e)
        }
    }

    fun peekCachedArtistAvatar(artistId: String?): String? {
        val cleanId = artistId?.trim()?.takeIf { JsonUtils.isNavigableArtistProfileId(it) } ?: return null
        return artistAvatarCache[cleanId]
    }

    /** Fetches only artist thumbnail/header fields via InnerTube `fields` projection. */
    suspend fun getArtistAvatar(artistId: String, hl: String = "en", gl: String = "IN"): String? {
        val cleanId = artistId.trim()
        if (!JsonUtils.isNavigableArtistProfileId(cleanId)) return null
        artistAvatarCache[cleanId]?.let { return it }
        if (artistAvatarMissingCache[cleanId] == true) return null

        val created = CompletableDeferred<String?>()
        val existing = inFlightArtistAvatars.putIfAbsent(cleanId, created)
        if (existing != null) {
            return existing.await()
        }

        return try {
            val responseBody = fetchBrowseAsync(
                browseId = cleanId,
                hl = hl,
                gl = gl,
                fields = ARTIST_AVATAR_FIELDS
            )
            val avatarUrl = Parsers.parseArtistAvatar(responseBody)?.takeIf { it.isNotBlank() }
            if (avatarUrl != null) {
                artistAvatarCache[cleanId] = avatarUrl
            } else {
                artistAvatarMissingCache[cleanId] = true
            }
            created.complete(avatarUrl)
            avatarUrl
        } catch (e: CancellationException) {
            created.complete(null)
            throw e
        } catch (e: Exception) {
            Logger.w("Engine: Failed to fetch artist avatar for $cleanId", e)
            created.complete(null)
            null
        } finally {
            inFlightArtistAvatars.remove(cleanId, created)
        }
    }

    fun getExplorePage(
        browseId: String,
        hl: String = "en",
        gl: String = "IN",
        formDataValues: List<String>? = null
    ): Array<com.hypermusic.core.extractor.models.BrowseShelf> {
        return try {
            Logger.d("Engine: Fetching Explore Page for $browseId (gl=$gl, formData=$formDataValues)")
            val finalFormData = formDataValues ?: if (browseId.substringBefore("|||") == "FEmusic_charts" && !gl.isNullOrBlank()) listOf(gl) else null
            val responseBody = fetchBrowse(browseId, null, hl, gl, finalFormData)
            val feed = Parsers.parseHomeFeed(responseBody)
            feed.shelves
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getExplorePage failed", e)
            throw EngineException("Failed to fetch Explore Page for $browseId", e)
        }
    }

    /** Loads watch-next tracks and caches available lyrics/related browse IDs. */
    fun getWatchNext(videoId: String, hl: String = "en", gl: String = "IN"): WatchNextResult {
        return try {
            Logger.d("Engine: Fetching Watch Next for '$videoId'")

            val payload = PayloadBuilder.buildRadioPayload(videoId, hl, gl)
            val requestBody = payload.toRequestBody(JSON_MEDIA_TYPE)

            val request = Request.Builder()
                .url("$BASE_URL/next?alt=json&hl=$hl&gl=$gl")
                .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
                .post(requestBody)
                .build()

            val response = NetworkClient.executeSync(request)
            val responseBody = response.body?.string() ?: throw EngineException("Empty response body")

            val result = Parsers.parseWatchNext(responseBody, videoId)

            result.lyricsBrowseId?.let { lyricsBrowseIdCache[videoId] = it }
            result.relatedBrowseId?.let { relatedBrowseIdCache[videoId] = it }

            result
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.e("Engine: getWatchNext failed", e)
            throw EngineException("Failed to fetch Watch Next for video: $videoId", e)
        }
    }

    suspend fun getRadioPage(
        endpoint: com.hypermusic.core.model.RadioEndpoint, cursor: String?, hl: String, gl: String
    ): WatchNextResult {
        val url = "$BASE_URL/next".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "json").addQueryParameter("hl", hl).addQueryParameter("gl", gl)
        if (cursor != null) {
            url.addQueryParameter("continuation", cursor).addQueryParameter("ctoken", cursor)
        }
        val request = Request.Builder().url(url.build())
            .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
            .post(PayloadBuilder.buildRadioPayload(endpoint, hl, gl).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return NetworkClient.executeAsync(request).use { response ->
            val body = response.body?.string() ?: throw EngineException("Empty watch queue")
            Parsers.parseWatchNext(body, "")
        }
    }

    /** Returns radio tracks from one watch-next response. */
    fun getRadioQueue(videoId: String, hl: String = "en", gl: String = "IN"): Array<ExtractedTrack> {
        return getWatchNext(videoId, hl, gl).tracks
    }

    /** Returns null for missing lyrics; retrieval and parsing failures propagate to the caller. */
    fun getLyrics(videoId: String, hl: String = "en", gl: String = "IN"): ExtractedLyrics? {
        return try {
            Logger.d("Engine: Getting lyrics for '$videoId'")

            var browseId = lyricsBrowseIdCache[videoId]
            if (browseId == null) {
                val watchNext = getWatchNext(videoId, hl, gl)
                browseId = watchNext.lyricsBrowseId
            }

            if (browseId.isNullOrEmpty()) {
                Logger.d("Engine: No lyrics browseId found for video: $videoId")
                return null
            }

            val responseBody = fetchBrowse(browseId, hl = hl, gl = gl)
            Parsers.parseLyrics(responseBody)
        } catch (e: Exception) {
            Logger.w("Engine: Failed to get lyrics for $videoId", e)
            throw e
        }
    }

    /** Returns live track credits dialog details for [videoId], or null when absent. */
    suspend fun getSongCredits(
        videoId: String,
        hl: String = "en",
        gl: String = "IN"
    ): com.hypermusic.core.model.SongCredits? {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) return null
        val cacheKey = "$cleanId|$hl|$gl"
        songCreditsCache[cacheKey]?.let { return it }

        return try {
            Logger.d("Engine: Fetching song credits for '$cleanId'")
            val responseBody = fetchBrowseAsync("MPTC$cleanId", hl = hl, gl = gl)
            Parsers.parseSongCredits(responseBody, cleanId)?.also { credits ->
                songCreditsCache[cacheKey] = credits
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExtractorException) {
            throw e
        } catch (e: Exception) {
            Logger.w("Engine: Failed to get song credits for $cleanId", e)
            throw EngineException("Failed to fetch song credits for track: $cleanId", e)
        }
    }

    /** Returns an empty array for missing content; retrieval and parsing failures propagate. */
    fun getRelated(videoId: String, hl: String = "en", gl: String = "IN"): Array<BrowseShelf> {
        return try {
            Logger.d("Engine: Getting related content for '$videoId'")

            var browseId = relatedBrowseIdCache[videoId]
            if (browseId == null) {
                val watchNext = getWatchNext(videoId, hl, gl)
                browseId = watchNext.relatedBrowseId
            }

            if (browseId.isNullOrEmpty()) {
                Logger.d("Engine: No related browseId found for video: $videoId")
                return emptyArray()
            }

            val responseBody = fetchBrowse(browseId, hl = hl, gl = gl)
            Parsers.parseRelated(responseBody)
        } catch (e: Exception) {
            Logger.w("Engine: Failed to get related content for $videoId", e)
            throw e
        }
    }
}

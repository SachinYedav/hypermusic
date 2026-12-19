package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.common.ItemParsers
import com.hypermusic.core.extractor.common.JsonUtils
import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.extractor.models.BrowseShelf
import com.hypermusic.core.extractor.models.CollectionContinuation
import com.hypermusic.core.extractor.models.ExtractedSortOption
import com.hypermusic.core.extractor.models.ExtractedTrack
import com.hypermusic.core.extractor.models.PlaylistDetails
import com.hypermusic.core.utils.Logger
import org.json.JSONArray
import org.json.JSONObject

/** Parses playlist metadata, tracks and additional shelves. */
object PlaylistParser {

    @Throws(ParsingException::class)
    fun parsePlaylistDetails(jsonString: String): PlaylistDetails {
        val tracks = mutableListOf<ExtractedTrack>()
        var playlistTitle = "Unknown Playlist"
        var creator = "Unknown Creator"
        var creatorId: String? = null
        var creatorAvatarUrl: String? = null
        var creatorIsUserProfile = false
        var trackCount = ""
        var artworkUrl = ""
        var headerMeta = ItemParsers.HeaderSubtitleMetadata()
        var description: String? = null

        try {
            val root = JSONObject(jsonString)

            val microformat = root.optJSONObject("microformat")?.optJSONObject("microformatDataRenderer")
            if (microformat != null) {
                playlistTitle = microformat.optString("title", playlistTitle)
                val thumbnails = microformat.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails).ifEmpty { artworkUrl }
            }

            var header = root.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
                ?: root.optJSONObject("header")?.optJSONObject("musicResponsiveHeaderRenderer")
                ?: root.optJSONObject("header")?.optJSONObject("musicHeaderRenderer")

            if (header == null) {
                val tabs = root.optJSONObject("contents")
                    ?.optJSONObject("twoColumnBrowseResultsRenderer")
                    ?.optJSONArray("tabs")
                    ?: root.optJSONObject("contents")
                        ?.optJSONObject("singleColumnBrowseResultsRenderer")
                        ?.optJSONArray("tabs")

                if (tabs != null && tabs.length() > 0) {
                    val sectionContents = tabs.optJSONObject(0)
                        ?.optJSONObject("tabRenderer")
                        ?.optJSONObject("content")
                        ?.optJSONObject("sectionListRenderer")
                        ?.optJSONArray("contents")

                    if (sectionContents != null) {
                        for (i in 0 until sectionContents.length()) {
                            val item = sectionContents.optJSONObject(i) ?: continue
                            val responsiveHeader = item.optJSONObject("musicResponsiveHeaderRenderer")
                            if (responsiveHeader != null) {
                                header = responsiveHeader
                                break
                            }
                        }
                    }
                }
            }

            if (header != null) {
                val headerTitle = header.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                if (headerTitle != null) playlistTitle = headerTitle

                val straplineRuns = header.optJSONObject("straplineTextOne")?.optJSONArray("runs")
                if (straplineRuns != null && straplineRuns.length() > 0) {
                    val firstRun = straplineRuns.optJSONObject(0)
                    creator = firstRun?.optString("text") ?: creator

                    val browseEp = firstRun?.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                    val browseId = browseEp?.optString("browseId")
                    if (!browseId.isNullOrEmpty()) {
                        creatorId = browseId
                        val pType = browseEp.optJSONObject("browseEndpointContextSupportedConfigs")
                            ?.optJSONObject("browseEndpointContextMusicConfig")
                            ?.optString("pageType")
                        if (pType == "MUSIC_PAGE_TYPE_USER_CHANNEL") {
                            creatorIsUserProfile = true
                        }
                    }
                } else {
                    // Fall back to subtitle runs for creator metadata.
                    val subtitleRuns = header.optJSONObject("subtitle")?.optJSONArray("runs")
                    if (subtitleRuns != null && subtitleRuns.length() > 0) {
                        for (i in 0 until subtitleRuns.length()) {
                            val run = subtitleRuns.optJSONObject(i) ?: continue
                            val browseEp = run.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("browseEndpoint")
                            val browseId = browseEp?.optString("browseId")
                            if (!browseId.isNullOrEmpty()) {
                                creator = run.optString("text")
                                creatorId = browseId
                                val pType = browseEp.optJSONObject("browseEndpointContextSupportedConfigs")
                                    ?.optJSONObject("browseEndpointContextMusicConfig")
                                    ?.optString("pageType")
                                if (pType == "MUSIC_PAGE_TYPE_USER_CHANNEL") {
                                    creatorIsUserProfile = true
                                }
                                break
                            }
                        }

                        if (creator == "Unknown Creator" || creatorId.isNullOrEmpty()) {
                            val firstText = subtitleRuns.optJSONObject(0)?.optString("text")?.trim().orEmpty()
                            if (firstText.isNotEmpty() && !JsonUtils.isMediaKindLabel(firstText) && !JsonUtils.isPlaylistYearText(firstText)) {
                                creator = firstText
                            }
                        }
                    }
                }

                val facepileVm = header.optJSONObject("facepile")?.optJSONObject("avatarStackViewModel")
                if (facepileVm != null) {
                    if (creator == "Unknown Creator" || creator == "Playlist" || creator == "") {
                        val facepileText = facepileVm.optJSONObject("text")?.optString("content")
                        if (!facepileText.isNullOrEmpty()) {
                            creator = facepileText
                        }
                    }
                    if (creatorAvatarUrl == null) {
                        val sources = facepileVm.optJSONArray("avatars")
                            ?.optJSONObject(0)
                            ?.optJSONObject("avatarViewModel")
                            ?.optJSONObject("image")
                            ?.optJSONArray("sources")
                        if (sources != null && sources.length() > 0) {
                            creatorAvatarUrl = sources.optJSONObject(sources.length() - 1)
                                ?.optString("url")
                                ?.takeIf { it.isNotEmpty() }
                                ?: JsonUtils.extractArtworkFromThumbnails(sources).takeIf { it.isNotEmpty() }
                        }
                    }
                    val facepileBrowseEp = facepileVm.optJSONObject("rendererContext")
                        ?.optJSONObject("commandContext")
                        ?.optJSONObject("onTap")
                        ?.optJSONObject("innertubeCommand")
                        ?.optJSONObject("browseEndpoint")
                    val facepileBrowseId = facepileBrowseEp?.optString("browseId")
                    if (!facepileBrowseId.isNullOrEmpty()) {
                        if (creatorId.isNullOrEmpty()) {
                            creatorId = facepileBrowseId
                        }
                        val facepilePageType = facepileBrowseEp.optJSONObject("browseEndpointContextSupportedConfigs")
                            ?.optJSONObject("browseEndpointContextMusicConfig")
                            ?.optString("pageType")
                        if (facepilePageType == "MUSIC_PAGE_TYPE_USER_CHANNEL" && creatorId == facepileBrowseId) {
                            creatorIsUserProfile = true
                        }
                    }
                }

                val secondSubtitleRuns = header.optJSONObject("secondSubtitle")?.optJSONArray("runs")
                val subtitleRuns = header.optJSONObject("subtitle")?.optJSONArray("runs")
                headerMeta = ItemParsers.parseHeaderSubtitleMetadata(subtitleRuns, secondSubtitleRuns)
                description = ItemParsers.extractHeaderDescription(header)

                if (secondSubtitleRuns != null && secondSubtitleRuns.length() > 0) {
                    val countText = JsonUtils.runsToText(secondSubtitleRuns)
                    if (countText.isNotEmpty()) {
                        trackCount = countText
                    }
                } else if (subtitleRuns != null && subtitleRuns.length() > 0) {
                    val countText = JsonUtils.runsToText(subtitleRuns)
                    if (countText.contains("song") || countText.contains("track")) {
                        trackCount = countText
                    }
                }

                val thumbnails = header.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                    ?: header.optJSONObject("thumbnail")
                        ?.optJSONObject("croppedSquareThumbnailRenderer")
                        ?.optJSONObject("thumbnail")
                        ?.optJSONArray("thumbnails")

                artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails).ifEmpty { artworkUrl }
            }

            if (creator == "Unknown Creator" && microformat != null) {
                val microformatDesc = microformat.optString("description")
                if (microformatDesc.contains("•")) {
                    val parts = microformatDesc.split("•")
                    if (parts.size > 1 && parts[1].isNotBlank()) {
                        creator = parts[1].trim()
                    }
                }
            }

            val bottomShelves = mutableListOf<BrowseShelf>()
            val secListRenderer = root.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")
                ?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?: root.optJSONObject("contents")
                    ?.optJSONObject("twoColumnBrowseResultsRenderer")
                    ?.optJSONObject("secondaryContents")
                    ?.optJSONObject("sectionListRenderer")

            val sortOptions = mutableListOf<ExtractedSortOption>()
            val inlineToken = parsePlaylistSections(
                contents = secListRenderer?.optJSONArray("contents"),
                tracks = tracks,
                bottomShelves = bottomShelves,
                creator = creator,
                creatorId = creatorId,
                artworkUrl = artworkUrl,
                root = root,
                sortOptionsOut = sortOptions
            )
            val continuationToken = inlineToken ?: ItemParsers.extractContinuationToken(secListRenderer)

            // Infer a missing creator ID from an exact artist-name match among the first five tracks.
            if (creator.isNotEmpty() && creator != "Unknown Creator" && creator != "YouTube Music" && creatorId.isNullOrEmpty()) {
                if (tracks.isNotEmpty()) {
                    val limit = if (tracks.size > 5) 5 else tracks.size
                    for (i in 0 until limit) {
                        val track = tracks[i]
                        val trackArtistId = track.artists?.firstOrNull()?.id
                        if (track.artist == creator && !trackArtistId.isNullOrEmpty()) {
                            creatorId = trackArtistId
                            break
                        }
                    }
                }
            }

            if (creator == "Unknown Creator" && playlistTitle != "Unknown Playlist") {
                creator = "YouTube Music"
            }

            if (trackCount.isEmpty() && tracks.isNotEmpty()) {
                trackCount = "${tracks.size} tracks"
            }

            return PlaylistDetails(
                title = playlistTitle,
                creator = creator,
                creatorId = creatorId,
                trackCount = trackCount,
                artworkUrl = artworkUrl,
                tracks = tracks.toTypedArray(),
                shelves = if (bottomShelves.isNotEmpty()) bottomShelves.toTypedArray() else null,
                radioEndpoint = RadioQueueParser.findCollectionMix(root),
                creatorAvatarUrl = creatorAvatarUrl,
                creatorIsUserProfile = creatorIsUserProfile,
                continuationToken = continuationToken,
                collectionTypeLabel = headerMeta.typeLabel,
                year = headerMeta.year,
                itemCountText = headerMeta.itemCountText,
                totalDurationText = headerMeta.totalDurationText,
                description = description,
                sortOptions = sortOptions
            )
        } catch (e: Exception) {
            Logger.e("PlaylistParser: Failed to parse Playlist Details", e)
            throw ParsingException("Failed to parse Playlist Details", cause = e)
        }
    }

    @Throws(ParsingException::class)
    fun parsePlaylistContinuation(
        jsonString: String,
        creator: String = "",
        creatorId: String? = null,
        artworkUrl: String = ""
    ): CollectionContinuation {
        val tracks = mutableListOf<ExtractedTrack>()
        val bottomShelves = mutableListOf<BrowseShelf>()
        val sortOptions = mutableListOf<ExtractedSortOption>()
        try {
            val root = JSONObject(jsonString)
            val page = ItemParsers.collectionContinuationEnvelope(
                jsonString, "musicPlaylistShelfContinuation", "musicShelfContinuation"
            )
            val inlineToken = if (page.isSectionList) {
                parsePlaylistSections(
                    contents = page.contents,
                    tracks = tracks,
                    bottomShelves = bottomShelves,
                    creator = creator,
                    creatorId = creatorId,
                    artworkUrl = artworkUrl,
                    root = root,
                    sortOptionsOut = sortOptions
                )
            } else {
                page.contents?.let { rows ->
                    for (index in 0 until rows.length()) {
                        val row = rows.optJSONObject(index) ?: continue
                        ItemParsers.parseTrackItem(row, creator, creatorId, artworkUrl)?.let(tracks::add)
                    }
                }
                null
            }
            return CollectionContinuation(
                tracks = tracks.toTypedArray(),
                shelves = bottomShelves.toTypedArray(),
                continuationToken = inlineToken ?: page.nextToken,
                sortOptions = sortOptions.takeIf { it.isNotEmpty() }
            )
        } catch (e: ParsingException) {
            throw e
        } catch (e: Exception) {
            Logger.e("PlaylistParser: Failed to parse playlist continuation", e)
            throw ParsingException("Failed to parse playlist continuation", cause = e)
        }
    }

    private fun parsePlaylistSections(
        contents: JSONArray?,
        tracks: MutableList<ExtractedTrack>,
        bottomShelves: MutableList<BrowseShelf>,
        creator: String,
        creatorId: String?,
        artworkUrl: String,
        root: JSONObject? = null,
        sortOptionsOut: MutableList<ExtractedSortOption>? = null
    ): String? {
        if (contents == null) return null
        var inlineContinuation: String? = null
        for (i in 0 until contents.length()) {
            val section = contents.optJSONObject(i) ?: continue
            val playlistShelf = section.optJSONObject("musicPlaylistShelfRenderer")
                ?: section.optJSONObject("musicShelfRenderer")
            val shelfContents = playlistShelf?.optJSONArray("contents")

            if (playlistShelf != null && sortOptionsOut != null && sortOptionsOut.isEmpty()) {
                sortOptionsOut.addAll(ItemParsers.extractPlaylistSortOptions(playlistShelf, root))
            }

            if (shelfContents != null) {
                for (k in 0 until shelfContents.length()) {
                    val trackItem = shelfContents.optJSONObject(k) ?: continue
                    ItemParsers.parseTrackItem(trackItem, creator, creatorId, artworkUrl)?.let {
                        tracks.add(it)
                    }
                }
                if (inlineContinuation == null) {
                    inlineContinuation = ItemParsers.extractContinuationToken(playlistShelf)
                }
            } else if (section.optJSONObject("musicCarouselShelfRenderer") != null) {
                val singleSectionArray = JSONArray().put(section)
                ItemParsers.extractShelves(singleSectionArray, bottomShelves)
            }
        }
        return inlineContinuation
    }
}

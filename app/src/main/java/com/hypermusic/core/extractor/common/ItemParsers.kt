package com.hypermusic.core.extractor.common

import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.extractor.models.BrowseItem
import com.hypermusic.core.extractor.models.BrowseShelf
import com.hypermusic.core.extractor.models.ExtractedEntity
import com.hypermusic.core.extractor.models.ExtractedTrack
import com.hypermusic.core.extractor.parsers.RadioQueueParser
import com.hypermusic.core.utils.Logger
import org.json.JSONArray
import org.json.JSONObject

/** Shared parsers for media items and shelves. */
object ItemParsers {
    private val durationPattern = Regex("^(?:\\d+:)?\\d+:\\d{2}$")

    private fun parseDurationSeconds(text: String): Double? {
        if (!durationPattern.matches(text)) return null
        return text.split(":").fold(0.0) { total, part ->
            total * 60 + (part.toDoubleOrNull() ?: return null)
        }
    }

    internal fun extractMusicVideoType(watchEndpoint: JSONObject?): String? =
        watchEndpoint?.optJSONObject("watchEndpointMusicSupportedConfigs")
            ?.optJSONObject("watchEndpointMusicConfig")
            ?.optString("musicVideoType")
            ?.takeIf { it.isNotEmpty() }

    internal fun extractTrackTypeHint(watchEndpoint: JSONObject?): String? =
        classifyMusicVideoType(extractMusicVideoType(watchEndpoint))

    private fun classifyMusicVideoType(musicVideoType: String?): String? =
        when (musicVideoType?.removePrefix("MUSIC_VIDEO_TYPE_")) {
            "OMV", "UGC", "OFFICIAL_SOURCE_MUSIC" -> "video"
            "ATV", "PRIVATELY_OWNED_TRACK" -> "song"
            "PODCAST_EPISODE" -> "podcast_episode"
            else -> null
        }

    private fun JSONObject.watchVideoId(): String? =
        (opt("videoId") as? String)?.takeIf { it.isNotBlank() }

    private fun pickWatchEndpoint(vararg endpoints: JSONObject?, videoId: String? = null): JSONObject? =
        endpoints.firstOrNull { endpoint ->
            endpoint?.watchVideoId()?.let { videoId == null || it == videoId } == true
        }

    private fun JSONObject.overlayWatchEndpoint(): JSONObject? =
        optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")

    private fun extractUnlinkedSubtitleLabel(runs: JSONArray?): String? {
        val firstRun = runs?.optJSONObject(0) ?: return null
        if (firstRun.has("navigationEndpoint")) return null
        return firstRun.optString("text").substringBefore(" • ").trim().takeIf { it.isNotEmpty() }
    }

    fun resolveItemTypeAndId(
        rawBrowseId: String?,
        pageType: String?,
        videoId: String?,
        isVideoHint: Boolean = false,
        firstSubtitleWord: String? = null,
        musicVideoType: String? = null
    ): Pair<String, String>? {
        val bId = rawBrowseId ?: ""
        val pType = pageType ?: ""
        val vId = videoId ?: ""
        val subHint = firstSubtitleWord?.trim() ?: ""

        if (pType == "MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE" ||
            bId.startsWith("MPSP") || bId.startsWith("MPP") ||
            subHint.equals("Podcast", ignoreCase = true)
        ) {
            if (bId.isNotEmpty()) return Pair(bId, "podcast_show")
        }

        // User profiles also use UC IDs, so profile metadata takes precedence over the artist fallback.
        if (pType == "MUSIC_PAGE_TYPE_USER_CHANNEL" || subHint.equals("Profile", ignoreCase = true)) {
            if (bId.isNotEmpty()) return Pair(bId, "user_profile")
        }
        if (pType == "MUSIC_PAGE_TYPE_ARTIST" ||
            bId.startsWith("UC") || bId.startsWith("HC") || bId.startsWith("FEmusic_library_privately_owned_artist") ||
            subHint.equals("Artist", ignoreCase = true)
        ) {
            if (bId.isNotEmpty()) return Pair(bId, "artist")
        }

        if (pType == "MUSIC_PAGE_TYPE_PLAYLIST" ||
            bId.startsWith("VL") || bId.startsWith("PL") || bId.startsWith("RD") || bId.startsWith("OLAK5uy") ||
            subHint.equals("Playlist", ignoreCase = true)
        ) {
            if (bId.isNotEmpty()) {
                val normalizedId = if (!bId.startsWith("VL") && (bId.startsWith("PL") || bId.startsWith("RD") || bId.startsWith("OLAK5uy"))) {
                    "VL$bId"
                } else {
                    bId
                }
                return Pair(normalizedId, "playlist")
            }
        }

        val confirmedType = classifyMusicVideoType(musicVideoType)
        if (confirmedType == "podcast_episode") {
            val finalId = if (vId.isNotEmpty()) vId else bId.removePrefix("MPED")
            if (finalId.isNotEmpty()) return Pair(finalId, confirmedType)
        }

        if (vId.isNotEmpty() && confirmedType != null) return Pair(vId, confirmedType)

        if (!subHint.equals("Video", ignoreCase = true) &&
            !subHint.equals("Song", ignoreCase = true) &&
            (pType == "MUSIC_PAGE_TYPE_PODCAST_EPISODE_DETAIL_PAGE" ||
                (pType == "MUSIC_PAGE_TYPE_NON_MUSIC_AUDIO_TRACK_PAGE" && !isVideoHint) ||
                bId.startsWith("MPED") ||
                subHint.equals("Episode", ignoreCase = true))
        ) {
            val finalId = if (vId.isNotEmpty()) vId else bId.removePrefix("MPED")
            if (finalId.isNotEmpty()) return Pair(finalId, "podcast_episode")
        }

        if (pType == "MUSIC_PAGE_TYPE_ALBUM" ||
            bId.startsWith("MPREb") || bId.startsWith("MPRE") ||
            subHint.equals("Album", ignoreCase = true) ||
            subHint.equals("Single", ignoreCase = true) ||
            subHint.equals("EP", ignoreCase = true)
        ) {
            if (bId.isNotEmpty()) return Pair(bId, "album")
        }

        if (vId.isNotEmpty()) {
            val type = if (isVideoHint || subHint.equals("Video", ignoreCase = true)) "video" else "song"
            return Pair(vId, type)
        }

        // Unclassified browse IDs fall back to albums.
        if (bId.isNotEmpty()) {
            return Pair(bId, "album")
        }

        return null
    }

    /** Reads a responsive search row. */
    fun parseSearchItem(item: JSONObject): BrowseItem? {
        return try {
            val renderer = item.optJSONObject("musicResponsiveListItemRenderer") ?: return null
            val flexColumns = renderer.optJSONArray("flexColumns") ?: return null
            if (flexColumns.length() < 1) return null

            val titleCol = flexColumns.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
            val title = titleCol?.optString("text") ?: "Unknown Title"

            val subtitleRuns = flexColumns.optJSONObject(1)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")

            val subtitleBuilder = StringBuilder()
            var extractedArtistId: String? = null
            var extractedAlbumId: String? = null
            var extractedAlbumName: String? = null
            val extractedArtists = mutableListOf<ExtractedEntity>()

            if (subtitleRuns != null) {
                for (j in 0 until subtitleRuns.length()) {
                    val runObj = subtitleRuns.optJSONObject(j) ?: continue
                    val runText = runObj.optString("text") ?: ""
                    subtitleBuilder.append(runText)

                    val browseEndpoint = runObj.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                    val browseId = browseEndpoint?.optString("browseId")
                    if (!browseId.isNullOrEmpty()) {
                        if (browseId.startsWith("UC")) {
                            if (extractedArtistId == null) extractedArtistId = browseId
                            extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                        } else if (browseId.startsWith("MPREb")) {
                            if (extractedAlbumId == null) {
                                extractedAlbumId = browseId
                                extractedAlbumName = runText
                            }
                        }
                    }
                }
            }
            var subtitle = subtitleBuilder.toString()
            if (subtitle.startsWith("Song • ")) subtitle = subtitle.substring(7)
            if (subtitle.startsWith("Video • ")) subtitle = subtitle.substring(8)

            // Fallback: Check menu for "Go to album" browseId
            if (extractedAlbumId == null) {
                val menuAlbum = JsonUtils.extractAlbumFromMenu(renderer.optJSONObject("menu"))
                if (menuAlbum != null) {
                    extractedAlbumId = menuAlbum.second
                    if (menuAlbum.first != null) extractedAlbumName = menuAlbum.first
                }
            }

            val endpoint = renderer.optJSONObject("navigationEndpoint")
            val primaryBrowse = endpoint?.optJSONObject("browseEndpoint")
            val watchEndpointObj = pickWatchEndpoint(
                endpoint?.optJSONObject("watchEndpoint"),
                renderer.overlayWatchEndpoint(),
                titleCol?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
            )
            val videoId = watchEndpointObj?.watchVideoId()
            val musicVideoType = extractMusicVideoType(watchEndpointObj)

            val browseEndpoint = primaryBrowse?.takeIf { it.optString("browseId").isNotBlank() }
                ?: if (videoId.isNullOrEmpty()) {
                    titleCol?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                } else null
            val pageType = JsonUtils.extractBrowsePageType(browseEndpoint)
            val firstSubWord = extractUnlinkedSubtitleLabel(subtitleRuns)

            val resolved = resolveItemTypeAndId(
                rawBrowseId = browseEndpoint?.optString("browseId"),
                pageType = pageType,
                videoId = videoId,
                isVideoHint = firstSubWord.equals("Video", ignoreCase = true),
                firstSubtitleWord = firstSubWord,
                musicVideoType = musicVideoType
            ) ?: return null

            val id = resolved.first
            val type = resolved.second

            val thumbnails = renderer.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
            val artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails)

            BrowseItem(
                id = id,
                type = type,
                title = title,
                subtitle = subtitle,
                artworkUrl = artworkUrl,
                isExplicit = JsonUtils.isExplicit(renderer),
                isAudioTypeConfirmed = type == "song" && classifyMusicVideoType(musicVideoType) == "song",
                radioEndpoint = collectionMix(renderer, type),
                artistId = extractedArtistId,
                album = extractedAlbumName,
                albumId = extractedAlbumId,
                artists = extractedArtists.toTypedArray()
            )
        } catch (e: Exception) {
            Logger.w("ItemParsers: Failed to parse search item", e)
            null
        }
    }

    /** Reads a spotlight music-card shelf. */
    fun parseMusicCardShelf(cardShelf: JSONObject): BrowseItem? {
        return try {
            val titleObj = cardShelf.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
            val title = titleObj?.optString("text") ?: "Unknown"

            val subtitleObj = cardShelf.optJSONObject("subtitle")?.optJSONArray("runs")
            val subtitleBuilder = StringBuilder()
            val firstRunText = extractUnlinkedSubtitleLabel(subtitleObj)
            var extractedArtistId: String? = null
            val extractedArtists = mutableListOf<ExtractedEntity>()

            if (subtitleObj != null) {
                for (k in 0 until subtitleObj.length()) {
                    val run = subtitleObj.optJSONObject(k) ?: continue
                    val text = run.optString("text") ?: ""
                    subtitleBuilder.append(text)

                    val browseEndpoint = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    val bId = browseEndpoint?.optString("browseId")
                    if (!bId.isNullOrEmpty() && (bId.startsWith("UC") || bId.startsWith("HC"))) {
                        if (extractedArtistId == null) extractedArtistId = bId
                        extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, bId, text))
                    }
                }
            }
            val subtitle = subtitleBuilder.toString()

            val thumbnails = cardShelf.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
            val artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails)

            val titleEndpoint = titleObj?.optJSONObject("navigationEndpoint")
            val tapEndpoint = cardShelf.optJSONObject("onTap")
            val browseEndpoint = titleEndpoint?.optJSONObject("browseEndpoint")
                ?.takeIf { it.optString("browseId").isNotBlank() }
                ?: tapEndpoint?.optJSONObject("browseEndpoint")
            val browseId = browseEndpoint?.optString("browseId")
            val pageType = JsonUtils.extractBrowsePageType(browseEndpoint)

            var watchEndpointObj = pickWatchEndpoint(
                titleEndpoint?.optJSONObject("watchEndpoint"),
                tapEndpoint?.optJSONObject("watchEndpoint")
            )

            val buttons = cardShelf.optJSONArray("buttons")
            var buttonPlaylistId: String? = null
            if (buttons != null && buttons.length() > 0) {
                for (b in 0 until buttons.length()) {
                    val cmd = buttons.optJSONObject(b)?.optJSONObject("buttonRenderer")?.optJSONObject("command") ?: continue
                    if (watchEndpointObj == null) {
                        watchEndpointObj = pickWatchEndpoint(cmd.optJSONObject("watchEndpoint"))
                    }
                    val bPl = cmd.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")
                    if (buttonPlaylistId == null && !bPl.isNullOrEmpty()) {
                        buttonPlaylistId = bPl
                    }
                }
            }
            val videoId = watchEndpointObj?.watchVideoId()
            val musicVideoType = extractMusicVideoType(watchEndpointObj)

            val resolved = resolveItemTypeAndId(
                rawBrowseId = browseId?.takeIf { it.isNotBlank() }
                    ?: buttonPlaylistId?.takeIf { videoId == null || firstRunText.equals("Playlist", ignoreCase = true) },
                pageType = pageType,
                videoId = videoId,
                isVideoHint = firstRunText.equals("Video", ignoreCase = true),
                firstSubtitleWord = firstRunText,
                musicVideoType = musicVideoType
            ) ?: return null

            val id = resolved.first
            val type = resolved.second

            val previewTracks = mutableListOf<BrowseItem>()
            val shelfContents = cardShelf.optJSONArray("contents")
            if (shelfContents != null) {
                for (i in 0 until shelfContents.length()) {
                    if (previewTracks.size >= 3) break
                    val child = shelfContents.optJSONObject(i) ?: continue
                    if (child.has("musicResponsiveListItemRenderer")) {
                        parseSearchItem(child)?.let { previewTracks.add(it) }
                    }
                }
            }

            BrowseItem(
                id = id,
                type = type,
                title = title,
                subtitle = subtitle,
                artworkUrl = artworkUrl,
                isExplicit = JsonUtils.isExplicit(cardShelf),
                isAudioTypeConfirmed = type == "song" && classifyMusicVideoType(musicVideoType) == "song",
                radioEndpoint = collectionMix(cardShelf, type),
                artistId = extractedArtistId,
                album = null,
                albumId = null,
                artists = extractedArtists.toTypedArray(),
                previewTracks = if (previewTracks.isNotEmpty()) previewTracks.toTypedArray() else null
            )
        } catch (e: Exception) {
            Logger.w("ItemParsers: Failed to parse musicCardShelf", e)
            null
        }
    }

    /** Reads a two-row card or responsive list item. */
    fun parseBrowseItem(itemContainer: JSONObject): BrowseItem? {
        return try {
            val musicVideoType: String?
            var item = itemContainer.optJSONObject("musicTwoRowItemRenderer")
            var isResponsive = false
            if (item == null) {
                item = itemContainer.optJSONObject("musicResponsiveListItemRenderer")
                if (item != null) isResponsive = true
            }
            if (item == null) return null

            var id = ""
            var type = "album"
            var itemTitle = ""
            var subtitle = ""
            var artworkUrl = ""
            var extractedArtistId: String? = null
            var extractedAlbumId: String? = null
            var extractedAlbumName: String? = null
            val extractedArtists = mutableListOf<ExtractedEntity>()
            var chartRank: String? = null
            var chartTrend: String? = null

            if (isResponsive) {
                val cic = item.optJSONObject("customIndexColumn")?.optJSONObject("musicCustomIndexColumnRenderer")
                if (cic != null) {
                    chartRank = cic.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                    val iconType = cic.optJSONObject("icon")?.optString("iconType")
                    chartTrend = when (iconType) {
                        "ARROW_DROP_UP" -> "UP"
                        "ARROW_DROP_DOWN" -> "DOWN"
                        "ARROW_CHART_NEUTRAL" -> "NEUTRAL"
                        else -> null
                    }
                }

                val flexColumns = item.optJSONArray("flexColumns") ?: return null
                if (flexColumns.length() < 1) return null

                itemTitle = flexColumns.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                    ?.optJSONObject(0)
                    ?.optString("text") ?: "Unknown Title"

                val subtitleRuns = flexColumns.optJSONObject(1)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                val subtitleBuilder = StringBuilder()
                if (subtitleRuns != null) {
                    for (k in 0 until subtitleRuns.length()) {
                        val runObj = subtitleRuns.optJSONObject(k)
                        val runText = runObj?.optString("text") ?: ""
                        subtitleBuilder.append(runText)
                        val browseEndpoint = runObj?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                        val browseId = browseEndpoint?.optString("browseId")
                        if (!browseId.isNullOrEmpty()) {
                            if (browseId.startsWith("UC")) {
                                if (extractedArtistId == null) extractedArtistId = browseId
                                extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                            } else if (extractedAlbumId == null && browseId.startsWith("MPREb")) {
                                extractedAlbumId = browseId
                                extractedAlbumName = runText
                            }
                        }
                    }
                }
                subtitle = subtitleBuilder.toString()
                if (subtitle.startsWith("Song • ")) subtitle = subtitle.substring(7)
                var hasVideoSubtitle = false
                if (subtitle.startsWith("Video • ")) {
                    subtitle = subtitle.substring(8)
                    hasVideoSubtitle = true
                }

                if (extractedAlbumId == null) {
                    val menuAlbum = JsonUtils.extractAlbumFromMenu(item.optJSONObject("menu"))
                    if (menuAlbum != null) {
                        extractedAlbumId = menuAlbum.second
                        if (menuAlbum.first != null) extractedAlbumName = menuAlbum.first
                    }
                }

                val endpoint = item.optJSONObject("navigationEndpoint")
                val browseEndpoint = endpoint?.optJSONObject("browseEndpoint")
                val browseId = browseEndpoint?.optString("browseId")
                val pageType = browseEndpoint?.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")

                val watchEndpointObj = pickWatchEndpoint(
                    endpoint?.optJSONObject("watchEndpoint"),
                    item.overlayWatchEndpoint()
                )
                val videoId = watchEndpointObj?.watchVideoId()
                musicVideoType = extractMusicVideoType(watchEndpointObj)

                val isVideoHint = hasVideoSubtitle
                val firstSubWord = extractUnlinkedSubtitleLabel(subtitleRuns)

                val resolved = resolveItemTypeAndId(
                    rawBrowseId = browseId,
                    pageType = pageType,
                    videoId = videoId,
                    isVideoHint = isVideoHint,
                    firstSubtitleWord = firstSubWord,
                    musicVideoType = musicVideoType
                )
                if (resolved != null) {
                    id = resolved.first
                    type = resolved.second
                }

                val thumbnails = item.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails)
            } else {
                val endpoint = item.optJSONObject("navigationEndpoint")
                val browseEndpoint = endpoint?.optJSONObject("browseEndpoint")
                val browseId = browseEndpoint?.optString("browseId")
                val pageType = browseEndpoint?.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType")

                val watchEndpointObj = pickWatchEndpoint(
                    endpoint?.optJSONObject("watchEndpoint"),
                    item.overlayWatchEndpoint()
                )
                val videoId = watchEndpointObj?.watchVideoId()
                musicVideoType = extractMusicVideoType(watchEndpointObj)
                val aspectRatio = item.optString("aspectRatio")

                itemTitle = item.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""

                val subtitleRuns = item.optJSONObject("subtitle")?.optJSONArray("runs")
                val subtitleBuilder = StringBuilder()
                if (subtitleRuns != null) {
                    for (k in 0 until subtitleRuns.length()) {
                        val runObj = subtitleRuns.optJSONObject(k)
                        val runText = runObj?.optString("text") ?: ""
                        subtitleBuilder.append(runText)
                        val browseEndpoint = runObj?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                        val bId = browseEndpoint?.optString("browseId")
                        if (!bId.isNullOrEmpty()) {
                            if (bId.startsWith("UC")) {
                                if (extractedArtistId == null) extractedArtistId = bId
                                extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, bId, runText))
                            } else if (extractedAlbumId == null && bId.startsWith("MPREb")) {
                                extractedAlbumId = bId
                                extractedAlbumName = runText
                            }
                        }
                    }
                }
                subtitle = subtitleBuilder.toString()

                val isVideoHint = aspectRatio.contains("16_BY_9")
                val firstSubWord = extractUnlinkedSubtitleLabel(subtitleRuns)

                val resolved = resolveItemTypeAndId(
                    rawBrowseId = browseId,
                    pageType = pageType,
                    videoId = videoId,
                    isVideoHint = isVideoHint,
                    firstSubtitleWord = firstSubWord,
                    musicVideoType = musicVideoType
                )
                if (resolved != null) {
                    id = resolved.first
                    type = resolved.second
                }

                val thumbnails = item.optJSONObject("thumbnailRenderer")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails)
            }

            if (id.isEmpty()) return null

            val cornerThumbnail = item.optJSONObject("thumbnailCornerOverlay")
                ?.optJSONObject("musicThumbnailRenderer")
            val creatorAvatarUrl = cornerThumbnail
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
                ?.let { JsonUtils.extractArtworkFromThumbnails(it) }
                ?.takeIf { it.isNotEmpty() }
            if (extractedArtistId == null) {
                val cornerBrowseId = cornerThumbnail
                    ?.optJSONObject("onTap")
                    ?.optJSONObject("browseEndpoint")
                    ?.optString("browseId")
                if (!cornerBrowseId.isNullOrEmpty() && cornerBrowseId.startsWith("UC")) {
                    extractedArtistId = cornerBrowseId
                }
            }

            BrowseItem(
                id = id,
                type = type,
                title = itemTitle,
                subtitle = subtitle,
                artworkUrl = artworkUrl,
                isExplicit = JsonUtils.isExplicit(item),
                isAudioTypeConfirmed = type == "song" && classifyMusicVideoType(musicVideoType) == "song",
                radioEndpoint = collectionMix(item, type),
                artistId = extractedArtistId,
                album = extractedAlbumName,
                albumId = extractedAlbumId,
                artists = extractedArtists.toTypedArray(),
                chartRank = chartRank,
                chartTrend = chartTrend,
                creatorAvatarUrl = creatorAvatarUrl
            )
        } catch (e: Exception) {
            Logger.w("ItemParsers: Failed to parse browse item", e)
            null
        }
    }

    private fun collectionMix(item: JSONObject, type: String) =
        if (type == "album" || type == "playlist" || type == "artist") {
            RadioQueueParser.findEndpoint(item.optJSONObject("menu"), RadioQueueParser::isCollectionMix)
                ?: RadioQueueParser.findEndpoint(item.optJSONArray("buttons"), RadioQueueParser::isCollectionMix)
        } else null

    /** Reads a responsive track row, with parent metadata as fallback. */
    fun parseTrackItem(
        item: JSONObject,
        parentArtist: String? = null,
        parentArtistId: String? = null,
        parentArtworkUrl: String? = null,
        parentAlbum: String? = null,
        parentAlbumId: String? = null
    ): ExtractedTrack? {
        return try {
            val renderer = item.optJSONObject("musicResponsiveListItemRenderer") ?: return null

            val flexColumns = renderer.optJSONArray("flexColumns") ?: return null
            if (flexColumns.length() < 2) return null

            val titleCol = flexColumns.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
            val playlistVideoId = renderer.optJSONObject("playlistItemData")?.watchVideoId()
            val watchEndpointObj = pickWatchEndpoint(
                renderer.overlayWatchEndpoint(),
                renderer.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint"),
                titleCol?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint"),
                videoId = playlistVideoId
            )
            val videoId = playlistVideoId ?: watchEndpointObj?.watchVideoId() ?: return null
            val trackTypeHint = extractTrackTypeHint(watchEndpointObj)
            val title = titleCol?.optString("text") ?: "Unknown Title"

            var duration = 0.0
            val fixedColumns = renderer.optJSONArray("fixedColumns")
            if (fixedColumns != null && fixedColumns.length() > 0) {
                val runs = fixedColumns.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                if (runs != null && runs.length() > 0) {
                    val runText = runs.optJSONObject(0)?.optString("text") ?: ""
                    parseDurationSeconds(runText)?.let { duration = it }
                }
            }

            // Read artist metadata; a matching subtitle duration overrides fixedColumns.
            val artistColRuns = flexColumns.optJSONObject(1)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")

            val artistBuilder = StringBuilder()
            var artistId: String? = null
            var albumId: String? = null
            var albumName: String? = null
            val extractedArtists = mutableListOf<ExtractedEntity>()

            if (artistColRuns != null) {
                for (j in 0 until artistColRuns.length()) {
                    val runObj = artistColRuns.optJSONObject(j) ?: continue
                    val runText = runObj.optString("text")

                    val browseEndpoint = runObj.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                    val browseId = browseEndpoint?.optString("browseId")
                    if (!browseId.isNullOrEmpty()) {
                        if (browseId.startsWith("UC")) {
                            if (artistId == null) artistId = browseId
                            extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                        } else if (albumId == null && browseId.startsWith("MPREb")) {
                            albumId = browseId
                            albumName = runText
                        }
                    }

                    val runDuration = parseDurationSeconds(runText)
                    if (runText == " • " || runText == " & ") {
                        artistBuilder.append(runText)
                    } else if (runDuration != null) {
                        duration = runDuration
                    } else if (runText != "Song" && runText != "Video") {
                        artistBuilder.append(runText)
                    }
                }
            }

            if (albumId == null && flexColumns.length() > 2) {
                val albumColRuns = flexColumns.optJSONObject(2)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                if (albumColRuns != null) {
                    for (j in 0 until albumColRuns.length()) {
                        val runObj = albumColRuns.optJSONObject(j) ?: continue
                        val bId = runObj.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
                        if (!bId.isNullOrEmpty() && bId.startsWith("MPREb")) {
                            albumId = bId
                            albumName = runObj.optString("text")
                            break
                        }
                    }
                }
            }

            // Fallback: Check menu for "Go to album" browseId
            if (albumId == null) {
                val menuAlbum = JsonUtils.extractAlbumFromMenu(renderer.optJSONObject("menu"))
                if (menuAlbum != null) {
                    albumId = menuAlbum.second
                    if (menuAlbum.first != null) albumName = menuAlbum.first
                }
            }

            // Fallback to parentAlbum / parentAlbumId
            if (albumId == null) {
                albumId = parentAlbumId
                albumName = parentAlbum
            }

            var artist = artistBuilder.toString().replace(Regex("^( • )|( • )$"), "").trim()
            if (artist.isEmpty() || artist == "Unknown Artist") {
                artist = parentArtist ?: "Unknown Artist"
            }
            if (artist.startsWith("• ")) artist = artist.substring(2).trim()
            if (artistId == null) artistId = parentArtistId

            var artworkUrl = parentArtworkUrl ?: ""
            val thumbnails = renderer.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
            if (thumbnails != null && thumbnails.length() > 0) {
                artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails).ifEmpty { artworkUrl }
            }

            ExtractedTrack(
                id = videoId,
                title = title,
                artist = artist,
                artistId = artistId,
                album = albumName,
                albumId = albumId,
                duration = duration,
                artworkUrl = artworkUrl,
                isExplicit = JsonUtils.isExplicit(renderer),
                artists = extractedArtists.toTypedArray(),
                trackType = trackTypeHint
            )
        } catch (e: Exception) {
            Logger.w("ItemParsers: Failed to parse track item", e)
            null
        }
    }

    internal data class CollectionContinuationEnvelope(
        val contents: JSONArray?,
        val nextToken: String?,
        val isSectionList: Boolean
    )

    /** A recognized empty page can end pagination. An unknown envelope is a retryable parse failure. */
    internal fun collectionContinuationEnvelope(
        jsonString: String,
        vararg shelfRenderers: String
    ): CollectionContinuationEnvelope {
        val continuation = JSONObject(jsonString).optJSONObject("continuationContents")
        val shelf = shelfRenderers.firstNotNullOfOrNull { continuation?.optJSONObject(it) }
        val container = shelf ?: continuation?.optJSONObject("sectionListContinuation")
            ?: throw ParsingException("Unrecognized collection continuation response")
        return CollectionContinuationEnvelope(
            contents = container.optJSONArray("contents"),
            nextToken = extractContinuationToken(container),
            isSectionList = shelf == null
        )
    }

    fun extractContinuationToken(container: JSONObject?): String? {
        if (container == null) return null
        val contArrayToken = container.optJSONArray("continuations")
            ?.optJSONObject(0)
            ?.optJSONObject("nextContinuationData")
            ?.optString("continuation")
            ?.takeIf { it.isNotEmpty() }
        if (contArrayToken != null) return contArrayToken

        val contents = container.optJSONArray("contents") ?: return null
        for (i in contents.length() - 1 downTo 0) {
            val itemToken = contents.optJSONObject(i)
                ?.optJSONObject("continuationItemRenderer")
                ?.optJSONObject("continuationEndpoint")
                ?.optJSONObject("continuationCommand")
                ?.optString("token")
                ?.takeIf { it.isNotEmpty() }
            if (itemToken != null) return itemToken
        }
        return null
    }

    private data class ShelfHeaderData(
        val title: String,
        val moreEndpoint: String? = null
    )

    private fun parseCarouselShelfHeader(headerRenderer: JSONObject?): ShelfHeaderData {
        val titleObj = headerRenderer?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
        val mainTitle = titleObj?.optString("text")?.takeIf { it.isNotEmpty() } ?: "Shelf"

        val moreBtnEndpoint = headerRenderer?.optJSONObject("moreContentButton")
            ?.optJSONObject("buttonRenderer")
            ?.optJSONObject("navigationEndpoint")
            ?.optJSONObject("browseEndpoint")
            ?: titleObj?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        var moreEndpoint: String? = null
        if (moreBtnEndpoint != null) {
            val bid = moreBtnEndpoint.optString("browseId")
            val params = moreBtnEndpoint.optString("params")
            val pageType = moreBtnEndpoint.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
            if (bid.isNotEmpty() && pageType != "MUSIC_PAGE_TYPE_ARTIST" && pageType != "MUSIC_PAGE_TYPE_USER_CHANNEL" && !bid.startsWith("UC")) {
                moreEndpoint = if (params.isNotEmpty()) "$bid|||$params" else bid
            }
        }

        return ShelfHeaderData(title = mainTitle, moreEndpoint = moreEndpoint)
    }

    /** Adds supported carousel, grid and list shelves to the supplied list. */
    fun extractShelves(contents: JSONArray, shelvesList: MutableList<BrowseShelf>) {
        for (i in 0 until contents.length()) {
            val section = contents.optJSONObject(i) ?: continue

            var carousel = section.optJSONObject("musicCarouselShelfRenderer")
            if (carousel == null) {
                carousel = section.optJSONObject("musicImmersiveCarouselShelfRenderer")
            }

            val grid = section.optJSONObject("gridRenderer")
            var headerData = ShelfHeaderData(title = "Shelf")
            var shelfType = "carousel"
            var carouselContents: JSONArray? = null
            var numItemsPerColumn = 1

            if (grid != null) {
                shelfType = "grid"
                val gridTitleObj = grid.optJSONObject("header")
                    ?.optJSONObject("gridHeaderRenderer")
                    ?.optJSONObject("title")
                    ?.optJSONArray("runs")
                    ?.optJSONObject(0)
                headerData = ShelfHeaderData(title = gridTitleObj?.optString("text") ?: "Explore")
                carouselContents = grid.optJSONArray("items")
            } else if (carousel != null) {
                val headerRenderer = carousel.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                    ?: carousel.optJSONObject("header")?.optJSONObject("musicImmersiveCarouselShelfBasicHeaderRenderer")
                headerData = parseCarouselShelfHeader(headerRenderer)
                numItemsPerColumn = carousel.optInt("numItemsPerColumn", 1)
                carouselContents = carousel.optJSONArray("contents")
            } else {
                val musicShelf = section.optJSONObject("musicShelfRenderer")
                if (musicShelf != null) {
                    shelfType = "list"
                    val shelfTitle = musicShelf.optJSONObject("title")
                        ?.optJSONArray("runs")
                        ?.optJSONObject(0)
                        ?.optString("text") ?: "Top Songs"
                    val bottomBrowse = musicShelf.optJSONObject("bottomEndpoint")
                        ?.optJSONObject("browseEndpoint")
                        ?: musicShelf.optJSONObject("bottomButton")
                            ?.optJSONObject("buttonRenderer")
                            ?.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                    var bottomMoreEndpoint: String? = null
                    if (bottomBrowse != null) {
                        val bid = bottomBrowse.optString("browseId")
                        val params = bottomBrowse.optString("params")
                        val pageType = bottomBrowse.optJSONObject("browseEndpointContextSupportedConfigs")
                            ?.optJSONObject("browseEndpointContextMusicConfig")
                            ?.optString("pageType")
                        if (bid.isNotEmpty() && pageType != "MUSIC_PAGE_TYPE_ARTIST" && pageType != "MUSIC_PAGE_TYPE_USER_CHANNEL" && !bid.startsWith("UC")) {
                            bottomMoreEndpoint = if (params.isNotEmpty()) "$bid|||$params" else bid
                        }
                    }
                    headerData = ShelfHeaderData(title = shelfTitle, moreEndpoint = bottomMoreEndpoint)
                    carouselContents = musicShelf.optJSONArray("contents")
                } else {
                    val itemSection = section.optJSONObject("itemSectionRenderer")
                    if (itemSection != null) {
                        val innerContents = itemSection.optJSONArray("contents")
                        if (innerContents != null && innerContents.length() > 0) {
                            val innerShelf = innerContents.optJSONObject(0)?.optJSONObject("musicCarouselShelfRenderer")
                            if (innerShelf != null) {
                                shelfType = "carousel"
                                val headerRenderer = innerShelf.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                                headerData = parseCarouselShelfHeader(headerRenderer)
                                carouselContents = innerShelf.optJSONArray("contents")
                            }
                        }
                    }
                }
            }

            if (carouselContents == null) continue

            val itemsList = mutableListOf<BrowseItem>()
            for (j in 0 until carouselContents.length()) {
                try {
                    val itemContainer = carouselContents.optJSONObject(j) ?: continue

                    val navButton = itemContainer.optJSONObject("musicNavigationButtonRenderer")
                    if (navButton != null) {
                        val buttonText = navButton.optJSONObject("buttonText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Explore"
                        val endpoint = navButton.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint")
                        val browseId = endpoint?.optString("browseId") ?: ""
                        val params = endpoint?.optString("params") ?: ""
                        val combinedId = if (params.isNotEmpty()) "$browseId|||$params" else browseId
                        if (combinedId.isNotEmpty()) {
                            itemsList.add(
                                BrowseItem(
                                    id = combinedId,
                                    type = "genre",
                                    title = buttonText,
                                    subtitle = "Explore",
                                    artworkUrl = "",
                                    artistId = null,
                                    album = null,
                                    albumId = null,
                                    artists = emptyArray()
                                )
                            )
                        }
                        continue
                    }

                    val multiRow = itemContainer.optJSONObject("musicMultiRowListItemRenderer")
                    if (multiRow != null) {
                        val titleRun = multiRow.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                        val titleObj = titleRun?.optString("text") ?: "Unknown Title"
                        val secondTitleText = multiRow.optJSONObject("secondTitle")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
                        val rawSub = secondTitleText.ifEmpty {
                            JsonUtils.runsToText(multiRow.optJSONObject("subtitle")?.optJSONArray("runs"))
                        }
                        val hasEpisodePrefix = rawSub.startsWith("Episode • ") || rawSub.equals("Episode", ignoreCase = true)
                        val hasVideoPrefix = rawSub.startsWith("Video • ") || rawSub.equals("Video", ignoreCase = true)
                        val hasSongPrefix = rawSub.startsWith("Song • ") || rawSub.equals("Song", ignoreCase = true)
                        val sub = when {
                            rawSub.startsWith("Podcast • ") -> rawSub.substring(10)
                            rawSub.startsWith("Episode • ") -> rawSub.substring(10)
                            rawSub.startsWith("Video • ") -> rawSub.substring(8)
                            rawSub.startsWith("Song • ") -> rawSub.substring(7)
                            else -> rawSub
                        }

                        val targetEndpoint = multiRow.optJSONObject("onTap")
                        val navigationEndpoint = multiRow.optJSONObject("navigationEndpoint")
                        val watchEndpointObj = pickWatchEndpoint(
                            targetEndpoint?.optJSONObject("watchEndpoint"),
                            navigationEndpoint?.optJSONObject("watchEndpoint"),
                            multiRow.overlayWatchEndpoint(),
                            titleRun?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
                        )
                        val videoId = watchEndpointObj?.watchVideoId().orEmpty()
                        val browseEndpointObj = targetEndpoint?.optJSONObject("browseEndpoint")
                            ?: navigationEndpoint?.optJSONObject("browseEndpoint")
                            ?: if (videoId.isEmpty()) {
                                titleRun?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                            } else null
                        val browseId = browseEndpointObj?.optString("browseId") ?: ""
                        val pageType = JsonUtils.extractBrowsePageType(browseEndpointObj)
                        val musicVideoType = extractMusicVideoType(watchEndpointObj)

                        val subLabelHint = when {
                            hasEpisodePrefix -> "Episode"
                            hasVideoPrefix -> "Video"
                            hasSongPrefix -> "Song"
                            else -> null
                        }
                        val resolved = resolveItemTypeAndId(
                            rawBrowseId = browseId,
                            pageType = pageType,
                            videoId = videoId,
                            isVideoHint = hasVideoPrefix,
                            firstSubtitleWord = subLabelHint,
                            musicVideoType = musicVideoType
                        )

                        val thumbnails = multiRow.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                        val artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails)

                        if (resolved != null) {
                            val id = resolved.first
                            val itemType = if (
                                resolved.second == "song" &&
                                musicVideoType == null &&
                                !hasSongPrefix &&
                                !hasVideoPrefix &&
                                multiRow.optJSONObject("playbackProgress")?.optJSONObject("musicPlaybackProgressRenderer") != null
                            ) {
                                "podcast_episode"
                            } else {
                                resolved.second
                            }
                            itemsList.add(
                                BrowseItem(
                                    id = id,
                                    type = itemType,
                                    title = titleObj,
                                    subtitle = sub,
                                    artworkUrl = artworkUrl,
                                    isExplicit = JsonUtils.isExplicit(multiRow),
                                    isAudioTypeConfirmed = itemType == "song" && classifyMusicVideoType(musicVideoType) == "song",
                                    artistId = null,
                                    album = null,
                                    albumId = null,
                                    artists = emptyArray()
                                )
                            )
                        }
                        continue
                    }

                    parseBrowseItem(itemContainer)?.let { itemsList.add(it) }
                } catch (e: Exception) {
                    Logger.w("ItemParsers: Failed to parse item in shelf, skipping", e)
                }
            }

            if (itemsList.isNotEmpty()) {
                val resolvedType = if (numItemsPerColumn > 1 && itemsList.all { it.type == "artist" }) {
                    "chart_artists"
                } else {
                    shelfType
                }
                shelvesList.add(
                    BrowseShelf(
                        title = headerData.title,
                        type = resolvedType,
                        items = itemsList.toTypedArray(),
                        moreEndpoint = headerData.moreEndpoint
                    )
                )
            }
        }
    }
}

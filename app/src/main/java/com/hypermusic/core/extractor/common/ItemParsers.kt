package com.hypermusic.core.extractor.common

import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.extractor.models.BrowseItem
import com.hypermusic.core.extractor.models.BrowseShelf
import com.hypermusic.core.extractor.models.ExtractedEntity
import com.hypermusic.core.extractor.models.ExtractedSortOption
import com.hypermusic.core.extractor.models.ExtractedTrack
import com.hypermusic.core.extractor.parsers.RadioQueueParser
import com.hypermusic.core.utils.Logger
import org.json.JSONArray
import org.json.JSONObject

/** Shared parsers for media items and shelves. */
object ItemParsers {

    private val trackJoinerRegex = Regex("""^(?:&|,|/|×|feat\.?|ft\.?)$""", RegexOption.IGNORE_CASE)
    private val bulletSplitRegex = Regex("""[•·]""")
    private val extraCountAddonRegex = Regex("""(?i)^\s*[\d.,]+\s*[KMB]?\s*(?:streams?|likes?|comments?|listeners?|subscribers?)\s*$""")
    private val relativeTimeAddonRegex = Regex("""(?i)^\s*(?:\d+\s+(?:sec|second|min|minute|hr|hour|day|wk|week|mo|month|yr|year)s?\s+ago|\d+[smhdwy]\s+ago)\s*$""")
    private val textDurationAddonRegex = Regex("""(?i)^\s*\d+(?:\.\d+)?\s*(?:hr|hrs|hour|hours|min|mins|minute|minutes|sec|secs|second|seconds)(?:\s+\d+\s*(?:min|mins|sec|secs))?\s*$""")

    private val artistCarryingTypes = setOf("song", "video", "album", "podcast_episode")

    private fun resolveFallbackArtistEntity(
        menuArtist: ExtractedEntity?,
        rawName: String,
        fallbackId: String? = null
    ): ExtractedEntity? {
        val cleanName = rawName.trim().takeUnless {
            it.isEmpty() || it.equals("Unknown Artist", ignoreCase = true)
        }.orEmpty()
        if (menuArtist != null) return menuArtist.copy(name = cleanName)
        val cleanFallback = fallbackId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return ExtractedEntity(id = cleanFallback, name = cleanName)
    }

    private fun isTrackSubtitleAddOn(segment: String): Boolean {
        val trimmed = segment.trim()
        return trimmed.isEmpty() ||
            JsonUtils.isMediaKindLabel(trimmed) ||
            JsonUtils.isPlayOrViewCountText(trimmed) ||
            JsonUtils.isPlaylistYearText(trimmed) ||
            JsonUtils.parseDurationSeconds(trimmed) != null ||
            extraCountAddonRegex.matches(trimmed) ||
            relativeTimeAddonRegex.matches(trimmed) ||
            textDurationAddonRegex.matches(trimmed)
    }

    /** Keeps only artist credits when rendering tracks inside browse shelves. */
    internal fun cleanBrowseTrackSubtitle(runs: JSONArray?, fallbackText: String = ""): String {
        val builder = StringBuilder()
        var pendingJoiner: String? = null
        var pendingBullet = false

        fun appendSegment(segment: String, exactText: String = segment) {
            if (builder.isNotEmpty()) {
                when {
                    pendingJoiner != null -> builder.append(pendingJoiner)
                    pendingBullet -> builder.append(", ")
                }
            }
            builder.append(exactText)
            pendingJoiner = null
            pendingBullet = false
        }

        if (runs != null && runs.length() > 0) {
            for (i in 0 until runs.length()) {
                val runObj = runs.optJSONObject(i) ?: continue
                val runText = runObj.optString("text")
                val trimmed = runText.trim()

                val browseEndpoint = runObj.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                val browseId = browseEndpoint?.optString("browseId")
                if (!browseId.isNullOrEmpty()) {
                    if (JsonUtils.isArtistOrProfileEndpoint(browseEndpoint, browseId)) {
                        appendSegment(trimmed, runText)
                    }
                    continue
                }

                when {
                    trimmed == "•" || trimmed == "·" -> {
                        if (builder.isNotEmpty()) {
                            pendingBullet = true
                            pendingJoiner = null
                        }
                    }
                    trackJoinerRegex.matches(trimmed) -> {
                        if (builder.isNotEmpty() && !pendingBullet) {
                            pendingJoiner = runText
                        }
                    }
                    runText.contains('•') || runText.contains('·') -> {
                        runText.split(bulletSplitRegex).forEachIndexed { idx, rawPart ->
                            if (idx > 0 && builder.isNotEmpty()) {
                                pendingBullet = true
                                pendingJoiner = null
                            }
                            val part = rawPart.trim()
                            if (part.isNotEmpty() && !pendingBullet && !isTrackSubtitleAddOn(part)) {
                                appendSegment(part)
                            }
                        }
                    }
                    !pendingBullet && trimmed.isNotEmpty() && !isTrackSubtitleAddOn(trimmed) -> {
                        appendSegment(trimmed, runText)
                    }
                }
            }
        } else if (fallbackText.isNotBlank()) {
            fallbackText.split(bulletSplitRegex).forEachIndexed { idx, rawPart ->
                if (idx > 0 && builder.isNotEmpty()) pendingBullet = true
                val part = rawPart.trim()
                if (part.isNotEmpty() && !pendingBullet && !isTrackSubtitleAddOn(part)) {
                    appendSegment(part)
                }
            }
        }

        return builder.toString().trim()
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
                        if (JsonUtils.isArtistOrProfileEndpoint(browseEndpoint, browseId)) {
                            extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                        } else if (JsonUtils.isAlbumEndpoint(browseEndpoint, browseId)) {
                            if (extractedAlbumId == null) {
                                extractedAlbumId = browseId
                                extractedAlbumName = runText
                            }
                        }
                    }
                }
            }
            if (extractedAlbumId == null && flexColumns.length() > 2) {
                for (c in 2 until flexColumns.length()) {
                    val colRuns = flexColumns.optJSONObject(c)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                        ?.optJSONArray("runs") ?: continue
                    for (j in 0 until colRuns.length()) {
                        val runObj = colRuns.optJSONObject(j) ?: continue
                        val ep = runObj.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                        val bId = ep.optString("browseId")
                        if (JsonUtils.isAlbumEndpoint(ep, bId)) {
                            extractedAlbumId = bId
                            extractedAlbumName = runObj.optString("text")
                            break
                        }
                    }
                    if (extractedAlbumId != null) break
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

            if (extractedArtists.isEmpty() && type in artistCarryingTypes) {
                val menuArtist = JsonUtils.extractArtistFromMenu(renderer.optJSONObject("menu"))
                val cleanName = if (type == "song" || type == "video") {
                    cleanBrowseTrackSubtitle(subtitleRuns, subtitle).ifBlank { subtitle }
                } else {
                    subtitle
                }
                resolveFallbackArtistEntity(menuArtist, cleanName)?.let {
                    extractedArtists.add(it)
                }
            }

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
                hasSongCredits = if (type == "song" || type == "video") {
                    JsonUtils.extractHasSongCreditsFromMenu(renderer.optJSONObject("menu"))
                } else if (type == "podcast_episode") {
                    false
                } else {
                    null
                },
                radioEndpoint = collectionMix(renderer, type),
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
            val extractedArtists = mutableListOf<ExtractedEntity>()

            if (subtitleObj != null) {
                for (k in 0 until subtitleObj.length()) {
                    val run = subtitleObj.optJSONObject(k) ?: continue
                    val text = run.optString("text") ?: ""
                    subtitleBuilder.append(text)

                    val browseEndpoint = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    val bId = browseEndpoint?.optString("browseId")
                    if (!bId.isNullOrEmpty() && (bId.startsWith("UC") || bId.startsWith("HC"))) {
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
                hasSongCredits = if (type == "song" || type == "video") {
                    JsonUtils.extractHasSongCreditsFromMenu(cardShelf.optJSONObject("menu"))
                } else if (type == "podcast_episode") {
                    false
                } else {
                    null
                },
                radioEndpoint = collectionMix(cardShelf, type),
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
            var rawSubtitleRuns: JSONArray? = null
            var artworkUrl = ""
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
                rawSubtitleRuns = subtitleRuns
                val subtitleBuilder = StringBuilder()
                if (subtitleRuns != null) {
                    for (k in 0 until subtitleRuns.length()) {
                        val runObj = subtitleRuns.optJSONObject(k)
                        val runText = runObj?.optString("text") ?: ""
                        subtitleBuilder.append(runText)
                        val browseEndpoint = runObj?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                        val browseId = browseEndpoint?.optString("browseId")
                        if (!browseId.isNullOrEmpty()) {
                            if (JsonUtils.isArtistOrProfileEndpoint(browseEndpoint, browseId)) {
                                extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                            } else if (extractedAlbumId == null && JsonUtils.isAlbumEndpoint(browseEndpoint, browseId)) {
                                extractedAlbumId = browseId
                                extractedAlbumName = runText
                            }
                        }
                    }
                }
                if (extractedAlbumId == null && flexColumns.length() > 2) {
                    for (c in 2 until flexColumns.length()) {
                        val colRuns = flexColumns.optJSONObject(c)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")
                            ?.optJSONArray("runs") ?: continue
                        for (k in 0 until colRuns.length()) {
                            val runObj = colRuns.optJSONObject(k) ?: continue
                            val ep = runObj.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                            val bId = ep.optString("browseId")
                            if (JsonUtils.isAlbumEndpoint(ep, bId)) {
                                extractedAlbumId = bId
                                extractedAlbumName = runObj.optString("text")
                                break
                            }
                        }
                        if (extractedAlbumId != null) break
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
                rawSubtitleRuns = subtitleRuns
                val subtitleBuilder = StringBuilder()
                if (subtitleRuns != null) {
                    for (k in 0 until subtitleRuns.length()) {
                        val runObj = subtitleRuns.optJSONObject(k)
                        val runText = runObj?.optString("text") ?: ""
                        subtitleBuilder.append(runText)
                        val browseEndpoint = runObj?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                        val bId = browseEndpoint?.optString("browseId")
                        if (!bId.isNullOrEmpty()) {
                            if (JsonUtils.isArtistOrProfileEndpoint(browseEndpoint, bId)) {
                                extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, bId, runText))
                            } else if (extractedAlbumId == null && JsonUtils.isAlbumEndpoint(browseEndpoint, bId)) {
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

            if (type == "song" || type == "video") {
                subtitle = cleanBrowseTrackSubtitle(rawSubtitleRuns, subtitle)
                if (extractedAlbumId == null && !isResponsive) {
                    val menuAlbum = JsonUtils.extractAlbumFromMenu(item.optJSONObject("menu"))
                    if (menuAlbum != null) {
                        extractedAlbumId = menuAlbum.second
                        if (menuAlbum.first != null) extractedAlbumName = menuAlbum.first
                    }
                }
            }

            val cornerThumbnail = item.optJSONObject("thumbnailCornerOverlay")
                ?.optJSONObject("musicThumbnailRenderer")
            val creatorAvatarUrl = cornerThumbnail
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
                ?.let { JsonUtils.extractArtworkFromThumbnails(it) }
                ?.takeIf { it.isNotEmpty() }
            val cornerEndpoint = cornerThumbnail
                ?.optJSONObject("onTap")
                ?.optJSONObject("browseEndpoint")
            val cornerBrowseId = cornerEndpoint?.optString("browseId")
            if (
                extractedArtists.isEmpty() &&
                type == "playlist" &&
                !cornerBrowseId.isNullOrEmpty() &&
                JsonUtils.isNavigableArtistProfileId(cornerBrowseId)
            ) {
                extractedArtists.add(JsonUtils.toArtistEntity(cornerEndpoint, cornerBrowseId, subtitle))
            }
            if (extractedArtists.isEmpty() && type in artistCarryingTypes) {
                val menuArtist = JsonUtils.extractArtistFromMenu(item.optJSONObject("menu"))
                resolveFallbackArtistEntity(menuArtist, subtitle)?.let {
                    extractedArtists.add(it)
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
                hasSongCredits = if (type == "song" || type == "video") {
                    JsonUtils.extractHasSongCreditsFromMenu(item.optJSONObject("menu"))
                } else if (type == "podcast_episode") {
                    false
                } else {
                    null
                },
                radioEndpoint = collectionMix(item, type),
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

            val titleRuns = flexColumns.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs")
            val titleCol = titleRuns?.optJSONObject(0)
            val playlistData = renderer.optJSONObject("playlistItemData")
            val playlistVideoId = playlistData?.watchVideoId()
            val occurrenceId = playlistData?.optString("playlistSetVideoId")?.takeIf { it.isNotBlank() }
            val voteSortValue = playlistData?.optLong("voteSortValue", -1L)?.takeIf { it > 0L }
            val watchEndpointObj = pickWatchEndpoint(
                renderer.overlayWatchEndpoint(),
                renderer.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint"),
                titleCol?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint"),
                videoId = playlistVideoId
            )
            val videoId = playlistVideoId ?: watchEndpointObj?.watchVideoId() ?: return null
            val trackTypeHint = extractTrackTypeHint(watchEndpointObj)
            val title = JsonUtils.runsToText(titleRuns).ifBlank { "Unknown Title" }
            val trackNumber = renderer.optJSONObject("index")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                ?.toIntOrNull()
                ?: renderer.optJSONObject("customIndexColumn")
                    ?.optJSONObject("musicCustomIndexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    ?.toIntOrNull()

            var duration = 0.0
            val fixedColumns = renderer.optJSONArray("fixedColumns")
            if (fixedColumns != null && fixedColumns.length() > 0) {
                val runs = fixedColumns.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs")
                if (runs != null && runs.length() > 0) {
                    val runText = runs.optJSONObject(0)?.optString("text") ?: ""
                    JsonUtils.parseDurationSeconds(runText)?.let { duration = it }
                }
            }

            // Classify runs semantically across flexColumns using pageType/endpoints and content patterns.
            val artistBuilder = StringBuilder()
            var albumId: String? = null
            var albumName: String? = null
            var playCountText: String? = null
            var playCountEstimate: Long? = null
            val extractedArtists = mutableListOf<ExtractedEntity>()

            for (colIndex in 1 until flexColumns.length()) {
                val colRuns = flexColumns.optJSONObject(colIndex)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")
                    ?.optJSONArray("runs") ?: continue

                for (j in 0 until colRuns.length()) {
                    val runObj = colRuns.optJSONObject(j) ?: continue
                    val runText = runObj.optString("text")
                    val trimmed = runText.trim()

                    val browseEndpoint = runObj.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")
                    val browseId = browseEndpoint?.optString("browseId")
                    if (!browseId.isNullOrEmpty()) {
                        if (JsonUtils.isArtistOrProfileEndpoint(browseEndpoint, browseId)) {
                            extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                            if (colIndex == 1) artistBuilder.append(runText)
                            continue
                        } else if (JsonUtils.isAlbumEndpoint(browseEndpoint, browseId)) {
                            if (albumId == null) {
                                albumId = browseId
                                albumName = runText
                            }
                            continue
                        }
                    }

                    val runDuration = JsonUtils.parseDurationSeconds(trimmed)
                    if (runDuration != null) {
                        duration = runDuration
                        continue
                    }

                    if (JsonUtils.isPlayOrViewCountText(trimmed)) {
                        if (playCountText == null) {
                            playCountText = trimmed
                            playCountEstimate = JsonUtils.parseCompactCount(trimmed)
                        }
                        continue
                    }

                    if (colIndex == 1 && !JsonUtils.isMediaKindLabel(trimmed)) {
                        artistBuilder.append(runText)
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

            val menuArtist = if (extractedArtists.isEmpty()) {
                JsonUtils.extractArtistFromMenu(renderer.optJSONObject("menu"))
            } else null

            // Fallback to parentAlbum / parentAlbumId
            if (albumId == null) {
                albumId = parentAlbumId
                albumName = parentAlbum
            }

            var artist = artistBuilder.toString()
                .replace(Regex("^(?:\\s*[•,&]\\s*)+|(?:\\s*[•,&]\\s*)+$"), "")
                .replace(Regex("\\s*•\\s*(?:•\\s*)+"), " • ")
                .trim()
            if (artist.isEmpty() || artist == "Unknown Artist") {
                artist = parentArtist ?: "Unknown Artist"
            }
            if (extractedArtists.isEmpty()) {
                resolveFallbackArtistEntity(menuArtist, artist, parentArtistId)?.let {
                    extractedArtists.add(it)
                }
            }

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
                album = albumName,
                albumId = albumId,
                duration = duration,
                artworkUrl = artworkUrl,
                isExplicit = JsonUtils.isExplicit(renderer),
                artists = extractedArtists.toTypedArray(),
                trackType = trackTypeHint,
                hasSongCredits = if (trackTypeHint == "podcast_episode") {
                    false
                } else {
                    JsonUtils.extractHasSongCreditsFromMenu(renderer.optJSONObject("menu"))
                },
                occurrenceId = occurrenceId,
                trackNumber = trackNumber,
                playCountText = playCountText,
                playCountEstimate = playCountEstimate,
                voteSortValue = voteSortValue
            )
        } catch (e: Exception) {
            Logger.w("ItemParsers: Failed to parse track item", e)
            null
        }
    }

    internal data class HeaderSubtitleMetadata(
        val typeLabel: String? = null,
        val year: String? = null,
        val itemCountText: String? = null,
        val totalDurationText: String? = null
    )

    internal fun parseHeaderSubtitleMetadata(
        subtitleRuns: JSONArray?,
        secondSubtitleRuns: JSONArray?
    ): HeaderSubtitleMetadata {
        var typeLabel: String? = null
        var year: String? = null
        var itemCountText: String? = null
        var totalDurationText: String? = null

        fun inspectRuns(runs: JSONArray?, allowTypeOrYear: Boolean) {
            if (runs == null) return
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                if (run.has("navigationEndpoint")) continue
                val text = run.optString("text").trim()
                if (text.isEmpty() || text == "•" || text == "·") continue
                when {
                    allowTypeOrYear && JsonUtils.isPlaylistYearText(text) -> year = text
                    allowTypeOrYear && typeLabel == null && JsonUtils.isMediaKindLabel(text) -> typeLabel = text
                    Regex("""(?i)^\d[\d,]*\s+(?:songs?|tracks?|episodes?|videos?)$""").matches(text) -> itemCountText = text
                    Regex("""(?i)(?:\bhour|\bmin|\bhr|\bsec)""").containsMatchIn(text) -> totalDurationText = text
                }
            }
        }

        inspectRuns(subtitleRuns, allowTypeOrYear = true)
        inspectRuns(secondSubtitleRuns, allowTypeOrYear = false)
        return HeaderSubtitleMetadata(typeLabel, year, itemCountText, totalDurationText)
    }

    internal fun extractHeaderDescription(header: JSONObject?): String? {
        val runs = header?.optJSONObject("description")
            ?.optJSONObject("musicDescriptionShelfRenderer")
            ?.optJSONObject("description")
            ?.optJSONArray("runs")
            ?: header?.optJSONObject("description")?.optJSONArray("runs")
            ?: return null
        return JsonUtils.runsToText(runs).trim().takeIf { it.isNotEmpty() }
    }

    internal fun extractPlaylistSortOptions(
        playlistShelf: JSONObject?,
        root: JSONObject?
    ): List<ExtractedSortOption> {
        val headerAlign = playlistShelf?.optJSONObject("header")?.optJSONObject("musicSideAlignedItemRenderer")
            ?: return emptyList()
        val subMenuItems = sequenceOf("startItems", "endItems")
            .mapNotNull { headerAlign.optJSONArray(it) }
            .flatMap { arr -> (0 until arr.length()).asSequence().mapNotNull { arr.optJSONObject(it) } }
            .firstNotNullOfOrNull { it.optJSONObject("sortFilterSubMenuRenderer")?.optJSONArray("subMenuItems") }
            ?: return emptyList()

        val commandMap = mutableMapOf<String, String>()
        val mutations = root?.optJSONObject("frameworkUpdates")
            ?.optJSONObject("entityBatchUpdate")
            ?.optJSONArray("mutations")
        if (mutations != null) {
            for (i in 0 until mutations.length()) {
                val m = mutations.optJSONObject(i) ?: continue
                val key = m.optString("entityKey")
                val token = m.optJSONObject("payload")
                    ?.optJSONObject("commandEntity")
                    ?.optJSONObject("command")
                    ?.optJSONObject("browseSectionListReloadEndpoint")
                    ?.optJSONObject("continuation")
                    ?.optJSONObject("reloadContinuationData")
                    ?.optString("continuation")
                if (key.isNotEmpty() && !token.isNullOrEmpty()) {
                    commandMap[key] = token
                }
            }
        }

        val options = mutableListOf<ExtractedSortOption>()
        for (i in 0 until subMenuItems.length()) {
            val item = subMenuItems.optJSONObject(i) ?: continue
            val title = item.optString("title").trim()
            if (title.isEmpty()) continue
            val navEp = item.optJSONObject("navigationEndpoint") ?: item.optJSONObject("serviceEndpoint")
            val directToken = navEp?.optJSONObject("browseSectionListReloadEndpoint")
                ?.optJSONObject("continuation")
                ?.optJSONObject("reloadContinuationData")
                ?.optString("continuation")
                ?.takeIf { it.isNotEmpty() }
            val entityKey = navEp?.optJSONObject("executeEntityCommand")?.optString("commandEntityKey")
            val resolvedToken = directToken ?: entityKey?.let { commandMap[it] }
            val canonicalId = when (title.lowercase()) {
                "default ordering", "default" -> "DEFAULT"
                "top voted" -> "TOP_VOTED"
                "newest first", "recently added" -> "NEWEST"
                "oldest first" -> "OLDEST"
                "title" -> "TITLE"
                "artist" -> "ARTIST"
                "album" -> "ALBUM"
                else -> title.uppercase().replace(" ", "_")
            }
            options.add(
                ExtractedSortOption(
                    id = canonicalId,
                    label = title,
                    isSelected = item.optBoolean("selected", false),
                    reloadToken = resolvedToken
                )
            )
        }
        return options
    }

    internal fun extractPodcastSortOptions(sectionList: JSONObject?): List<ExtractedSortOption> {
        val chips = sectionList?.optJSONObject("header")
            ?.optJSONObject("chipCloudRenderer")
            ?.optJSONArray("chips")
            ?: return emptyList()

        for (i in 0 until chips.length()) {
            val chip = chips.optJSONObject(i)?.optJSONObject("chipCloudChipRenderer") ?: continue
            val menuItems = chip.optJSONObject("navigationEndpoint")
                ?.optJSONObject("openPopupAction")
                ?.optJSONObject("popup")
                ?.optJSONObject("menuPopupRenderer")
                ?.optJSONArray("items")
                ?: continue

            val selectedLabel = JsonUtils.getTextFromContainer(chip, "text").trim()
            val options = mutableListOf<ExtractedSortOption>()
            for (k in 0 until menuItems.length()) {
                val navItem = menuItems.optJSONObject(k)?.optJSONObject("menuNavigationItemRenderer") ?: continue
                val title = JsonUtils.getTextFromContainer(navItem, "text").trim()
                if (title.isEmpty()) continue
                val token = navItem.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseSectionListReloadEndpoint")
                    ?.optJSONObject("continuation")
                    ?.optJSONObject("reloadContinuationData")
                    ?.optString("continuation")
                    ?.takeIf { it.isNotEmpty() }
                val iconSelected = navItem.optJSONObject("icon")?.optString("iconType") == "CHECK"
                val isSelected = iconSelected || (selectedLabel.isNotEmpty() && selectedLabel.equals(title, ignoreCase = true))
                val canonicalId = title.uppercase().replace(" ", "_")
                options.add(
                    ExtractedSortOption(
                        id = canonicalId,
                        label = title,
                        isSelected = isSelected,
                        reloadToken = token
                    )
                )
            }
            if (options.isNotEmpty()) return options
        }
        return emptyList()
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
                            // InnerTube encodes leftStripeColor as an unsigned ARGB integer; normalize to opaque ARGB.
                            val categoryColor = navButton.optJSONObject("solid")
                                ?.takeIf { it.has("leftStripeColor") && !it.isNull("leftStripeColor") }
                                ?.let { solid ->
                                    solid.optLong("leftStripeColor", Long.MIN_VALUE)
                                        .takeUnless { it == Long.MIN_VALUE || it == 0L }
                                        ?.let { (it and 0x00FFFFFFL) or 0xFF000000L }
                                }
                            itemsList.add(
                                BrowseItem(
                                    id = combinedId,
                                    type = "genre",
                                    title = buttonText,
                                    subtitle = "Explore",
                                    artworkUrl = "",
                                    album = null,
                                    albumId = null,
                                    artists = emptyArray(),
                                    accentColor = categoryColor
                                )
                            )
                        }
                        continue
                    }

                    val multiRow = itemContainer.optJSONObject("musicMultiRowListItemRenderer")
                    if (multiRow != null) {
                        val titleRun = multiRow.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                        val titleObj = titleRun?.optString("text") ?: "Unknown Title"
                        val secondTitleRuns = multiRow.optJSONObject("secondTitle")?.optJSONArray("runs")
                        val secondTitleText = JsonUtils.runsToText(secondTitleRuns)
                        val subtitleRuns = multiRow.optJSONObject("subtitle")?.optJSONArray("runs")
                        val rawSub = secondTitleText.ifEmpty {
                            JsonUtils.runsToText(subtitleRuns)
                        }
                        val hasEpisodePrefix = rawSub.startsWith("Episode • ") || rawSub.equals("Episode", ignoreCase = true)
                        val hasVideoPrefix = rawSub.startsWith("Video • ") || rawSub.equals("Video", ignoreCase = true)
                        val hasSongPrefix = rawSub.startsWith("Song • ") || rawSub.equals("Song", ignoreCase = true)
                        val baseSub = when {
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
                            val sourceRuns = if (secondTitleText.isNotEmpty()) secondTitleRuns else subtitleRuns
                            val sub = if (itemType == "song" || itemType == "video") {
                                cleanBrowseTrackSubtitle(sourceRuns, baseSub)
                            } else {
                                baseSub
                            }
                            val itemArtists = mutableListOf<ExtractedEntity>()
                            var itemAlbum: String? = null
                            var itemAlbumId: String? = null
                            val isTrackLike = itemType == "song" || itemType == "video"
                            if (itemType in artistCarryingTypes || isTrackLike) {
                                listOfNotNull(secondTitleRuns, subtitleRuns).forEach { candidateRuns ->
                                    for (rIdx in 0 until candidateRuns.length()) {
                                        val runObj = candidateRuns.optJSONObject(rIdx) ?: continue
                                        val ep = runObj.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                                        val bId = ep.optString("browseId")
                                        if (bId.isNotEmpty()) {
                                            if (itemType in artistCarryingTypes && JsonUtils.isArtistOrProfileEndpoint(ep, bId)) {
                                                itemArtists.add(JsonUtils.toArtistEntity(ep, bId, runObj.optString("text")))
                                            } else if (isTrackLike && itemAlbumId == null && JsonUtils.isAlbumEndpoint(ep, bId)) {
                                                itemAlbumId = bId
                                                itemAlbum = runObj.optString("text").takeIf { it.isNotBlank() }
                                            }
                                        }
                                    }
                                }
                                val menuObj = multiRow.optJSONObject("menu")
                                if (itemType in artistCarryingTypes && itemArtists.isEmpty()) {
                                    val menuArtist = JsonUtils.extractArtistFromMenu(menuObj)
                                    resolveFallbackArtistEntity(menuArtist, sub)?.let {
                                        itemArtists.add(it)
                                    }
                                }
                                if (isTrackLike && itemAlbumId == null) {
                                    val menuAlbum = JsonUtils.extractAlbumFromMenu(menuObj)
                                    if (menuAlbum != null) {
                                        itemAlbumId = menuAlbum.second
                                        if (menuAlbum.first != null) itemAlbum = menuAlbum.first
                                    }
                                }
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
                                    hasSongCredits = if (isTrackLike) {
                                        JsonUtils.extractHasSongCreditsFromMenu(multiRow.optJSONObject("menu"))
                                    } else if (itemType == "podcast_episode") {
                                        false
                                    } else {
                                        null
                                    },
                                    album = itemAlbum,
                                    albumId = itemAlbumId,
                                    artists = itemArtists.toTypedArray()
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

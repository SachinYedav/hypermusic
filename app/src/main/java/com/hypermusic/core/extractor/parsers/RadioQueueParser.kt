package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.common.ItemParsers
import com.hypermusic.core.extractor.common.JsonUtils
import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.extractor.models.ExtractedEntity
import com.hypermusic.core.extractor.models.ExtractedTrack
import com.hypermusic.core.extractor.models.WatchNextResult
import com.hypermusic.core.utils.Logger
import org.json.JSONObject
import org.json.JSONArray
import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.model.RadioEndpoint

object RadioQueueParser {

    /**
     * Reads queue tracks by renderer structure or the English title, excluding the seed video.
     * Lyrics and related tabs also use browse-ID/page-type checks.
     */
    @Throws(ParsingException::class)
    fun parseWatchNext(jsonString: String, parentVideoId: String): WatchNextResult {
        val tracks = mutableListOf<ExtractedTrack>()
        var lyricsBrowseId: String? = null
        var relatedBrowseId: String? = null

        var queue: JSONObject? = null
        try {
            val root = JSONObject(jsonString)

            val tabs = root.optJSONObject("contents")
                ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
                ?.optJSONObject("tabbedRenderer")
                ?.optJSONObject("watchNextTabbedResultsRenderer")
                ?.optJSONArray("tabs")

            var panel = root.optJSONObject("continuationContents")?.optJSONObject("playlistPanelContinuation")
            if (tabs != null) {
                for (i in 0 until tabs.length()) {
                    val tab = tabs.optJSONObject(i)?.optJSONObject("tabRenderer") ?: continue
                    val title = tab.optString("title")

                    val isQueueTab = tab.optJSONObject("content")?.optJSONObject("musicQueueRenderer") != null ||
                        title.equals("Up next", ignoreCase = true)
                    if (isQueueTab) {
                        queue = tab.optJSONObject("content")?.optJSONObject("musicQueueRenderer")
                        panel = queue?.optJSONObject("content")?.optJSONObject("playlistPanelRenderer") ?: panel
                    } else {
                        val isUnselectable = tab.optBoolean("unselectable", false)
                        val endpoint = tab.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")
                        val id = endpoint?.optString("browseId")
                        val pageType = endpoint?.optJSONObject("browseEndpointContextSupportedConfigs")
                            ?.optJSONObject("browseEndpointContextMusicConfig")
                            ?.optString("pageType")

                        val isLyricsTab = !id.isNullOrEmpty() && (
                            id.startsWith("MPLYt") ||
                            pageType == "MUSIC_PAGE_TYPE_TRACK_LYRICS" ||
                            title.equals("Lyrics", ignoreCase = true)
                        )
                        val isRelatedTab = !id.isNullOrEmpty() && (
                            id.startsWith("MPTRt") ||
                            pageType == "MUSIC_PAGE_TYPE_TRACK_RELATED" ||
                            title.equals("Related", ignoreCase = true)
                        )

                        if (isLyricsTab) {
                            if (!isUnselectable) {
                                lyricsBrowseId = id
                            }
                        } else if (isRelatedTab) {
                            if (!isUnselectable) {
                                relatedBrowseId = id
                            }
                        }
                    }
                }
            }

            if (panel == null && parentVideoId.isEmpty()) throw ParsingException("Missing watch queue")
            val contents = panel?.optJSONArray("contents")
            if (contents != null) {
                for (j in 0 until contents.length()) {
                    try {
                        val item = contents.optJSONObject(j) ?: continue
                        parsePanelTrack(item, parentVideoId)?.let { tracks.add(it) }
                    } catch (e: Exception) {
                        Logger.w("RadioQueueParser: Failed to parse radio track", e)
                    }
                }
            }
            val header = queue?.optJSONObject("header")?.optJSONObject("musicQueueHeaderRenderer")
            val chipRows = queue?.optJSONObject("subHeaderChipCloud")?.optJSONObject("chipCloudRenderer")?.optJSONArray("chips")
            val chips = chipRows?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val chip = array.optJSONObject(index)?.optJSONObject("chipCloudChipRenderer") ?: return@mapNotNull null
                    val title = label(chip.optJSONObject("text")) ?: return@mapNotNull null
                    val action = chip.optJSONObject("navigationEndpoint")?.optJSONObject("queueUpdateCommand")
                        ?.optJSONObject("fetchContentsCommand")
                    val endpoint = parseEndpoint(action)
                    val selected = chip.optBoolean("isSelected")
                    if (endpoint == null && !selected) null else RadioChip(title, endpoint, selected)
                }
            }
            val continuations = panel?.optJSONArray("continuations")
            val cursor = continuations?.let { array ->
                (0 until array.length()).firstNotNullOfOrNull { index ->
                    val wrapper = array.optJSONObject(index)
                    val data = wrapper?.optJSONObject("nextRadioContinuationData")
                        ?: wrapper?.optJSONObject("nextContinuationData")
                    data?.optString("continuation")?.takeIf(String::isNotBlank)
                }
            }
            Logger.i("RadioQueueParser: Extracted ${tracks.size} tracks, lyricsId: $lyricsBrowseId, relatedId: $relatedBrowseId")
            return WatchNextResult(
                tracks = tracks.toTypedArray(),
                lyricsBrowseId = lyricsBrowseId,
                relatedBrowseId = relatedBrowseId,
                queueTitle = label(header?.optJSONObject("subtitle")),
                cursor = cursor,
                chips = chips
            )
        } catch (e: Exception) {
            Logger.e("RadioQueueParser: Failed to parse Watch Next / Radio response", e)
            throw ParsingException("Failed to parse Watch Next response", cause = e)
        }
    }

    /** Parses one `playlistPanelVideoRenderer` wrapper into an [ExtractedTrack], skipping [parentVideoId]. */
    internal fun parsePanelTrack(item: JSONObject, parentVideoId: String = ""): ExtractedTrack? {
        val renderer = item.optJSONObject("playlistPanelVideoRenderer")
            ?: item.optJSONObject("playlistPanelVideoWrapperRenderer")?.optJSONObject("primaryRenderer")
                ?.optJSONObject("playlistPanelVideoRenderer") ?: return null

        val videoId = renderer.optString("videoId")
        if (videoId.isNullOrEmpty() || videoId == parentVideoId) return null

        val itemTitle = renderer.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Unknown Title"

        val longBylineTextRuns = renderer.optJSONObject("longBylineText")?.optJSONArray("runs")
        val artistBuilder = StringBuilder()
        var artistId: String? = null
        var albumId: String? = null
        var albumName: String? = null
        val extractedArtists = mutableListOf<ExtractedEntity>()

        if (longBylineTextRuns != null) {
            for (k in 0 until longBylineTextRuns.length()) {
                val runObj = longBylineTextRuns.optJSONObject(k) ?: continue
                val runText = runObj.optString("text")

                val browseEndpoint = runObj.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                val browseId = browseEndpoint?.optString("browseId")

                if (!browseId.isNullOrEmpty()) {
                    if (browseId.startsWith("UC")) {
                        if (artistId == null) artistId = browseId
                        artistBuilder.append(runText)
                        extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                    } else if (browseId.startsWith("MPREb")) {
                        if (albumId == null) {
                            albumId = browseId
                            albumName = runText
                        }
                        break
                    } else {
                        break
                    }
                } else if (runText == " • " || runText == " & ") {
                    artistBuilder.append(runText)
                }
            }
        }

        if (albumId == null) {
            val menuAlbum = JsonUtils.extractAlbumFromMenu(renderer.optJSONObject("menu"))
            if (menuAlbum != null) {
                albumId = menuAlbum.second
                if (menuAlbum.first != null) albumName = menuAlbum.first
            }
        }

        var artist = artistBuilder.toString().replace(Regex("^( • )|( • )$"), "").trim()
        if (artist.isEmpty()) artist = "Unknown Artist"

        val durationStr = renderer.optJSONObject("lengthText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
        var duration = 0.0
        if (durationStr.isNotEmpty()) {
            val parts = durationStr.split(":")
            if (parts.size == 2) {
                duration = (parts[0].toDoubleOrNull() ?: 0.0) * 60 + (parts[1].toDoubleOrNull() ?: 0.0)
            } else if (parts.size == 3) {
                duration = (parts[0].toDoubleOrNull() ?: 0.0) * 3600 + (parts[1].toDoubleOrNull() ?: 0.0) * 60 + (parts[2].toDoubleOrNull() ?: 0.0)
            }
        }

        val thumbnails = renderer.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails)

        val watchEndpoint = renderer.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
            ?.takeIf { it.optString("videoId").isBlank() || it.optString("videoId") == videoId }

        return ExtractedTrack(
            id = videoId,
            title = itemTitle,
            artist = artist,
            artistId = artistId,
            album = albumName,
            albumId = albumId,
            duration = duration,
            artworkUrl = artworkUrl,
            isExplicit = JsonUtils.isExplicit(renderer),
            artists = extractedArtists.toTypedArray(),
            trackType = ItemParsers.extractTrackTypeHint(watchEndpoint)
        )
    }

    private fun label(value: JSONObject?): String? {
        val runs = value?.optJSONArray("runs")
        val text = if (runs == null) value?.optString("simpleText") else
            (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
        return text?.takeIf(String::isNotBlank)
    }

    fun findEndpoint(node: Any?, accept: (RadioEndpoint) -> Boolean): RadioEndpoint? = when (node) {
        is JSONObject -> parseEndpoint(node)?.takeIf(accept)
            ?: node.keys().asSequence().firstNotNullOfOrNull { findEndpoint(node.opt(it), accept) }
        is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { findEndpoint(node.opt(it), accept) }
        else -> null
    }

    internal fun isCollectionMix(endpoint: RadioEndpoint): Boolean =
        endpoint.playlistId?.let { it.startsWith("RDAMPL") || it.startsWith("RDEM") } == true

    fun findCollectionMix(root: JSONObject): RadioEndpoint? {
        val header = root.optJSONObject("header")
        if (header != null) return findEndpoint(header, ::isCollectionMix)
        val tabs = root.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")?.optJSONArray("tabs")
        return findEndpoint(tabs, ::isCollectionMix)
    }

    fun parseEndpoint(action: JSONObject?): RadioEndpoint? {
        val value = action?.optJSONObject("watchEndpoint") ?: action?.optJSONObject("watchPlaylistEndpoint") ?: return null
        fun optional(key: String) = value.optString(key).takeIf(String::isNotBlank)
        val endpoint = RadioEndpoint(optional("videoId"), optional("playlistId"), optional("params"),
            value.optInt("index", -1).takeIf { it >= 0 }, optional("playlistSetVideoId"))
        return endpoint.takeIf { it.videoId != null || it.playlistId != null }
    }

}

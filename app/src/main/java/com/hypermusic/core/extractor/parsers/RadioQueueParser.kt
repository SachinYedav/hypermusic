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

    private data class BylineCredits(
        val artist: String,
        val albumName: String?,
        val albumId: String?,
        val artists: List<ExtractedEntity>
    )

    private val artistJoinerRegex = Regex("""^(?:&|,|/|×|feat\.?|ft\.?)$""", RegexOption.IGNORE_CASE)
    private val leadingSeparatorRegex = Regex("""^(?:\s*[•,&/×]\s*)+""")
    private val trailingSeparatorRegex = Regex("""(?:\s*(?:•|,|&|/|×|feat\.?|ft\.?)\s*)+$""", RegexOption.IGNORE_CASE)
    private val likeCountRegex = Regex("""(?i)^\s*[\d.,]+\s*[KMB]?\s*likes?\s*$""")

    private fun parseBylineRuns(runs: JSONArray?): BylineCredits {
        val artistBuilder = StringBuilder()
        var albumId: String? = null
        var albumName: String? = null
        val extractedArtists = mutableListOf<ExtractedEntity>()
        var afterBullet = false

        if (runs != null) {
            for (k in 0 until runs.length()) {
                val runObj = runs.optJSONObject(k) ?: continue
                val runText = runObj.optString("text")
                val trimmed = runText.trim()

                val browseEndpoint = runObj.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")
                val browseId = browseEndpoint?.optString("browseId")

                if (!browseId.isNullOrEmpty()) {
                    when {
                        JsonUtils.isArtistOrProfileEndpoint(browseEndpoint, browseId) -> {
                            artistBuilder.append(runText)
                            extractedArtists.add(JsonUtils.toArtistEntity(browseEndpoint, browseId, runText))
                            afterBullet = false
                        }
                        JsonUtils.isAlbumEndpoint(browseEndpoint, browseId) -> {
                            if (albumId == null) {
                                albumId = browseId
                                albumName = runText
                            }
                            break
                        }
                        else -> break
                    }
                    continue
                }

                when {
                    trimmed == "•" -> {
                        if (artistBuilder.isNotEmpty()) {
                            afterBullet = true
                            artistBuilder.append(runText)
                        }
                    }
                    artistJoinerRegex.matches(trimmed) -> {
                        if (artistBuilder.isNotEmpty() && !afterBullet) {
                            artistBuilder.append(runText)
                        }
                    }
                    afterBullet -> break
                    trimmed.isEmpty() || JsonUtils.isMediaKindLabel(trimmed) -> {
                        if (artistBuilder.isNotEmpty()) break
                    }
                    JsonUtils.isPlayOrViewCountText(trimmed) ||
                        likeCountRegex.matches(trimmed) ||
                        JsonUtils.isPlaylistYearText(trimmed) ||
                        JsonUtils.parseDurationSeconds(trimmed) != null -> break
                    else -> artistBuilder.append(runText)
                }
            }
        }

        val cleanArtist = artistBuilder.toString()
            .replace(leadingSeparatorRegex, "")
            .replace(trailingSeparatorRegex, "")
            .replace(Regex("""\s*•\s*(?:•\s*)+"""), " • ")
            .trim()

        return BylineCredits(
            artist = cleanArtist,
            albumName = albumName,
            albumId = albumId,
            artists = extractedArtists
        )
    }

    /** Parses one `playlistPanelVideoRenderer` wrapper into an [ExtractedTrack], skipping [parentVideoId]. */
    internal fun parsePanelTrack(item: JSONObject, parentVideoId: String = ""): ExtractedTrack? {
        val renderer = item.optJSONObject("playlistPanelVideoRenderer")
            ?: item.optJSONObject("playlistPanelVideoWrapperRenderer")?.optJSONObject("primaryRenderer")
                ?.optJSONObject("playlistPanelVideoRenderer") ?: return null

        val videoId = renderer.optString("videoId")
        if (videoId.isNullOrEmpty() || videoId == parentVideoId) return null

        val itemTitle = label(renderer.optJSONObject("title")) ?: "Unknown Title"

        val primaryCredits = parseBylineRuns(renderer.optJSONObject("longBylineText")?.optJSONArray("runs"))
        val fallbackCredits = if (primaryCredits.artist.isEmpty()) {
            parseBylineRuns(renderer.optJSONObject("shortBylineText")?.optJSONArray("runs"))
        } else {
            null
        }
        val artist = fallbackCredits?.artist?.takeIf { it.isNotEmpty() }
            ?: primaryCredits.artist.ifEmpty { "Unknown Artist" }
        var albumId = primaryCredits.albumId ?: fallbackCredits?.albumId
        var albumName = primaryCredits.albumName ?: fallbackCredits?.albumName
        val extractedArtists = (primaryCredits.artists.ifEmpty { fallbackCredits?.artists.orEmpty() }).toMutableList()
        if (extractedArtists.isEmpty()) {
            val menuArtist = JsonUtils.extractArtistFromMenu(renderer.optJSONObject("menu"))
            if (menuArtist != null) {
                val cleanName = artist.takeUnless { it == "Unknown Artist" }.orEmpty()
                extractedArtists.add(menuArtist.copy(name = cleanName))
            }
        }

        if (albumId == null) {
            val menuAlbum = JsonUtils.extractAlbumFromMenu(renderer.optJSONObject("menu"))
            if (menuAlbum != null) {
                albumId = menuAlbum.second
                if (menuAlbum.first != null) albumName = menuAlbum.first
            }
        }

        val duration = JsonUtils.parseDurationSeconds(label(renderer.optJSONObject("lengthText")))
            ?: extractDurationFromRuns(renderer.optJSONObject("longBylineText")?.optJSONArray("runs"))
            ?: extractDurationFromRuns(renderer.optJSONObject("shortBylineText")?.optJSONArray("runs"))
            ?: 0.0

        val thumbnails = renderer.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails)

        val watchEndpoint = renderer.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
            ?.takeIf { it.optString("videoId").isBlank() || it.optString("videoId") == videoId }
        val trackType = ItemParsers.extractTrackTypeHint(watchEndpoint)

        return ExtractedTrack(
            id = videoId,
            title = itemTitle,
            artist = artist,
            album = albumName,
            albumId = albumId,
            duration = duration,
            artworkUrl = artworkUrl,
            isExplicit = JsonUtils.isExplicit(renderer),
            artists = extractedArtists.toTypedArray(),
            trackType = trackType,
            hasSongCredits = if (trackType == "podcast_episode") {
                false
            } else {
                JsonUtils.extractHasSongCreditsFromMenu(renderer.optJSONObject("menu"))
            }
        )
    }

    private fun extractDurationFromRuns(runs: JSONArray?): Double? {
        runs ?: return null
        for (i in 0 until runs.length()) {
            JsonUtils.parseDurationSeconds(runs.optJSONObject(i)?.optString("text"))?.let { return it }
        }
        return null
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

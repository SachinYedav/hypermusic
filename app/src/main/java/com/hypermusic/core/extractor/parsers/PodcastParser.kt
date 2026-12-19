package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.common.ItemParsers
import com.hypermusic.core.extractor.common.JsonUtils
import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.extractor.models.CollectionContinuation
import com.hypermusic.core.extractor.models.ExtractedEntity
import com.hypermusic.core.extractor.models.ExtractedSortOption
import com.hypermusic.core.extractor.models.ExtractedTrack
import com.hypermusic.core.extractor.models.PodcastShowDetails
import com.hypermusic.core.utils.Logger
import org.json.JSONArray
import org.json.JSONObject

/** Parses podcast show metadata and episode rows. */
object PodcastParser {

    @Throws(ParsingException::class)
    fun parsePodcastDetails(jsonString: String): PodcastShowDetails {
        val tracks = mutableListOf<ExtractedTrack>()
        var podcastTitle = "Unknown Podcast"
        var creator = "Unknown Creator"
        var creatorId: String? = null
        var creatorIsUserProfile = false
        var artworkUrl = ""
        var continuationToken: String? = null
        var description: String? = null
        var sortOptions: List<ExtractedSortOption> = emptyList()

        try {
            val root = JSONObject(jsonString)

            var header = root.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
                ?: root.optJSONObject("header")?.optJSONObject("musicPodcastHeaderRenderer")
                ?: root.optJSONObject("header")?.optJSONObject("musicResponsiveHeaderRenderer")

            // Fallback for podcast playlists where header is inside tabs
            if (header == null) {
                header = root.optJSONObject("contents")
                    ?.optJSONObject("twoColumnBrowseResultsRenderer")
                    ?.optJSONArray("tabs")
                    ?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents")
                    ?.optJSONObject(0)
                    ?.optJSONObject("musicResponsiveHeaderRenderer")
            }

            if (header != null) {
                val headerTitle = header.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                if (headerTitle != null) podcastTitle = headerTitle

                val primaryAuthorRuns = header.optJSONObject("author")?.optJSONArray("runs")
                    ?: header.optJSONObject("straplineTextOne")?.optJSONArray("runs")
                val fallbackSubtitleRuns = header.optJSONObject("subtitle")?.optJSONArray("runs")
                val candidateArrays = listOfNotNull(primaryAuthorRuns, fallbackSubtitleRuns)

                for (authorRuns in candidateArrays) {
                    if (!creatorId.isNullOrEmpty()) break
                    for (i in 0 until authorRuns.length()) {
                        val run = authorRuns.optJSONObject(i) ?: continue
                        val text = run.optString("text")
                        val trimmed = text.trim()
                        val browseEp = run.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                        val browseId = browseEp?.optString("browseId")
                        if (!browseId.isNullOrEmpty()) {
                            creator = trimmed.ifEmpty { creator }
                            creatorId = browseId
                            creatorIsUserProfile = JsonUtils.isUserChannelEndpoint(browseEp)
                            break
                        }
                        if (trimmed.isNotEmpty() &&
                            trimmed != "•" &&
                            !JsonUtils.isMediaKindLabel(trimmed) &&
                            !JsonUtils.isPlaylistYearText(trimmed) &&
                            !Regex("""(?i)^\d[\d,]*\s+episodes?$""").matches(trimmed)
                        ) {
                            if (creator == "Unknown Creator") creator = trimmed
                        }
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
                description = ItemParsers.extractHeaderDescription(header)
            }

            val headerMeta = ItemParsers.parseHeaderSubtitleMetadata(
                header?.optJSONObject("subtitle")?.optJSONArray("runs"),
                header?.optJSONObject("secondSubtitle")?.optJSONArray("runs")
            )

            val secondarySectionList = root.optJSONObject("contents")
                ?.optJSONObject("twoColumnBrowseResultsRenderer")
                ?.optJSONObject("secondaryContents")
                ?.optJSONObject("sectionListRenderer")
            val secondaryContents = secondarySectionList?.optJSONArray("contents")
            sortOptions = ItemParsers.extractPodcastSortOptions(secondarySectionList)

            if (secondaryContents != null) {
                for (i in 0 until secondaryContents.length()) {
                    val section = secondaryContents.optJSONObject(i) ?: continue
                    val musicShelf = section.optJSONObject("musicShelfRenderer")
                    if (musicShelf != null) {
                        val shelfContents = musicShelf.optJSONArray("contents")
                        if (shelfContents != null) {
                            extractPodcastEpisodes(shelfContents, tracks, creator, creatorId, artworkUrl, creatorIsUserProfile)
                        }
                        if (continuationToken == null) {
                            continuationToken = ItemParsers.extractContinuationToken(musicShelf)
                        }
                    }
                }
            }
            if (continuationToken == null) {
                continuationToken = ItemParsers.extractContinuationToken(secondarySectionList)
            }

            return PodcastShowDetails(
                title = podcastTitle,
                creator = creator,
                creatorId = creatorId,
                artworkUrl = artworkUrl,
                episodes = tracks.toTypedArray(),
                creatorIsUserProfile = creatorIsUserProfile,
                continuationToken = continuationToken,
                description = description,
                sortOptions = sortOptions,
                collectionTypeLabel = headerMeta.typeLabel,
                year = headerMeta.year,
                itemCountText = headerMeta.itemCountText,
                totalDurationText = headerMeta.totalDurationText
            )
        } catch (e: Exception) {
            Logger.e("PodcastParser: Failed to parse Podcast Details", e)
            throw ParsingException("Failed to parse Podcast Details", cause = e)
        }
    }

    @Throws(ParsingException::class)
    fun parsePodcastContinuation(
        jsonString: String,
        parentArtist: String?,
        parentArtistId: String?,
        parentArtworkUrl: String?,
        parentCreatorIsUserProfile: Boolean = false
    ): CollectionContinuation {
        val tracks = mutableListOf<ExtractedTrack>()
        try {
            val root = JSONObject(jsonString)
            val page = ItemParsers.collectionContinuationEnvelope(jsonString, "musicShelfContinuation")
            val sectionListCont = root.optJSONObject("continuationContents")?.optJSONObject("sectionListContinuation")
            val refreshedSortOptions = ItemParsers.extractPodcastSortOptions(sectionListCont).takeIf { it.isNotEmpty() }
            var inlineToken: String? = null
            page.contents?.let { rows ->
                if (page.isSectionList) {
                    for (index in 0 until rows.length()) {
                        val shelf = rows.optJSONObject(index)?.optJSONObject("musicShelfRenderer") ?: continue
                        shelf.optJSONArray("contents")?.let {
                            extractPodcastEpisodes(it, tracks, parentArtist, parentArtistId, parentArtworkUrl, parentCreatorIsUserProfile)
                        }
                        if (inlineToken == null) inlineToken = ItemParsers.extractContinuationToken(shelf)
                    }
                } else {
                    extractPodcastEpisodes(rows, tracks, parentArtist, parentArtistId, parentArtworkUrl, parentCreatorIsUserProfile)
                }
            }
            return CollectionContinuation(
                tracks = tracks.toTypedArray(),
                continuationToken = inlineToken ?: page.nextToken,
                sortOptions = refreshedSortOptions
            )
        } catch (e: ParsingException) {
            throw e
        } catch (e: Exception) {
            Logger.e("PodcastParser: Failed to parse podcast continuation", e)
            throw ParsingException("Failed to parse podcast continuation", cause = e)
        }
    }

    private fun extractPodcastEpisodes(
        contents: JSONArray,
        tracks: MutableList<ExtractedTrack>,
        parentArtist: String?,
        parentArtistId: String?,
        parentArtworkUrl: String?,
        parentCreatorIsUserProfile: Boolean
    ) {
        for (i in 0 until contents.length()) {
            try {
                val item = contents.optJSONObject(i) ?: continue
                val renderer = item.optJSONObject("musicMultiRowListItemRenderer") ?: continue

                val videoId: String? = renderer.optJSONObject("onTap")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId")

                if (videoId.isNullOrEmpty()) continue

                val title = renderer.optJSONObject("title")
                    ?.optJSONArray("runs")
                    ?.optJSONObject(0)
                    ?.optString("text") ?: "Unknown Episode"

                var durationStr = ""
                val durationRuns = renderer.optJSONObject("playbackProgress")
                    ?.optJSONObject("musicPlaybackProgressRenderer")
                    ?.optJSONObject("durationText")
                    ?.optJSONArray("runs")

                if (durationRuns != null && durationRuns.length() > 0) {
                    val lastRun = durationRuns.optJSONObject(durationRuns.length() - 1)?.optString("text") ?: ""
                    durationStr = lastRun.replace(" • ", "").trim()
                }

                val artist = parentArtist ?: "Unknown Creator"

                var artworkUrl = parentArtworkUrl ?: ""
                val thumbnails = renderer.optJSONObject("thumbnail")
                    ?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")
                    ?.optJSONArray("thumbnails")
                if (thumbnails != null && thumbnails.length() > 0) {
                    artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails).ifEmpty { artworkUrl }
                }

                var durationSeconds = 0.0
                if (durationStr.isNotEmpty()) {
                    if (durationStr.contains(":")) {
                        val parts = durationStr.split(":")
                        if (parts.size == 2) {
                            durationSeconds = (parts[0].toDoubleOrNull() ?: 0.0) * 60 + (parts[1].toDoubleOrNull() ?: 0.0)
                        } else if (parts.size == 3) {
                            durationSeconds = (parts[0].toDoubleOrNull() ?: 0.0) * 3600 + (parts[1].toDoubleOrNull() ?: 0.0) * 60 + (parts[2].toDoubleOrNull() ?: 0.0)
                        }
                    } else {
                        val hrMatch = Regex("""(\d+)\s*hr""").find(durationStr)
                        val minMatch = Regex("""(\d+)\s*min""").find(durationStr)
                        val secMatch = Regex("""(\d+)\s*sec""").find(durationStr)
                        val hours = hrMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                        val mins = minMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                        val secs = secMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                        durationSeconds = hours * 3600 + mins * 60 + secs
                    }
                }

                val subtitleRuns = renderer.optJSONObject("subtitle")?.optJSONArray("runs")
                var playCountText: String? = null
                var playCountEstimate: Long? = null
                val dateParts = mutableListOf<String>()
                if (subtitleRuns != null) {
                    for (j in 0 until subtitleRuns.length()) {
                        val text = subtitleRuns.optJSONObject(j)?.optString("text")?.trim().orEmpty()
                        if (text.isEmpty() || text == "•" || text == "·") continue
                        if (JsonUtils.isPlayOrViewCountText(text)) {
                            if (playCountText == null) {
                                playCountText = text
                                playCountEstimate = JsonUtils.parseCompactCount(text)
                            }
                        } else if (!JsonUtils.isMediaKindLabel(text)) {
                            dateParts.add(text)
                        }
                    }
                }
                val publishedAtText = dateParts.joinToString(" • ").takeIf { it.isNotEmpty() }

                val episodeArtists = if (!parentArtistId.isNullOrBlank()) {
                    arrayOf(ExtractedEntity(id = parentArtistId, name = artist, isUserProfile = parentCreatorIsUserProfile))
                } else {
                    emptyArray()
                }
                tracks.add(
                    ExtractedTrack(
                        id = videoId,
                        title = title,
                        artist = artist,
                        album = null,
                        albumId = null,
                        duration = durationSeconds,
                        artworkUrl = artworkUrl,
                        isExplicit = JsonUtils.isExplicit(renderer),
                        artists = episodeArtists,
                        description = null,
                        releaseDate = publishedAtText,
                        playCountText = playCountText,
                        playCountEstimate = playCountEstimate,
                        publishedAtText = publishedAtText,
                        hasSongCredits = false
                    )
                )
            } catch (e: Exception) {
                Logger.e("PodcastParser: Failed to parse podcast episode, skipping", e)
            }
        }
    }
}

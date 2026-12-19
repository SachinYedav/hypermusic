package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.common.JsonUtils
import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.SongCreditSection
import com.hypermusic.core.model.SongCredits
import org.json.JSONArray
import org.json.JSONObject

/** Parses InnerTube `MPTC...` track credits browse dialog responses. */
object SongCreditsParser {

    @Throws(ParsingException::class)
    fun parseSongCredits(jsonString: String, videoId: String): SongCredits? {
        return try {
            val root = JSONObject(jsonString)
            val dialog = extractCreditsDialog(root)
            if (dialog == null) {
                if (!root.has("responseContext") && !root.has("onResponseReceivedActions")) {
                    throw ParsingException("Missing song credits dialog")
                }
                return null
            }

            val meta = dialog.optJSONObject("metadata")
                ?.optJSONObject("musicMultiRowListItemRenderer")
            val title = JsonUtils.getTextFromContainer(meta, "title").trim()
            val (artist, artists) = parseArtistCredits(meta?.optJSONObject("subtitle")?.optJSONArray("runs"))
            val metadataLine = JsonUtils.getTextFromContainer(meta, "secondTitle")
                .trim()
                .takeIf { it.isNotEmpty() }
            val thumbnails = meta?.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")
                ?.optJSONArray("thumbnails")
            val artworkUrl = JsonUtils.extractArtworkFromThumbnails(thumbnails).takeIf { it.isNotEmpty() }

            val sections = buildList {
                val rawSections = dialog.optJSONArray("sections") ?: return@buildList
                for (i in 0 until rawSections.length()) {
                    val section = rawSections.optJSONObject(i)
                        ?.optJSONObject("dismissableDialogContentSectionRenderer")
                        ?: continue
                    val role = JsonUtils.getTextFromContainer(section, "title").trim()
                    val names = JsonUtils.getTextFromContainer(section, "subtitle")
                        .split('\n')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (role.isNotEmpty() && names.isNotEmpty()) {
                        add(SongCreditSection(role = role, names = names))
                    }
                }
            }

            SongCredits(
                videoId = videoId,
                title = title,
                artist = artist,
                artworkUrl = artworkUrl,
                metadataLine = metadataLine,
                artists = artists,
                sections = sections
            )
        } catch (e: ParsingException) {
            throw e
        } catch (e: Exception) {
            throw ParsingException("Failed to parse song credits", cause = e)
        }
    }

    private fun extractCreditsDialog(root: JSONObject): JSONObject? {
        val actions = root.optJSONArray("onResponseReceivedActions")
        if (actions != null) {
            for (i in 0 until actions.length()) {
                val dialog = actions.optJSONObject(i)
                    ?.optJSONObject("openPopupAction")
                    ?.optJSONObject("popup")
                    ?.optJSONObject("dismissableDialogRenderer")
                if (dialog != null) return dialog
            }
        }
        return root.optJSONObject("contents")?.optJSONObject("dismissableDialogRenderer")
    }

    private fun parseArtistCredits(runs: JSONArray?): Pair<String, List<ArtistInfo>> {
        if (runs == null || runs.length() == 0) return "" to emptyList()
        val builder = StringBuilder()
        val credits = linkedMapOf<String, ArtistInfo>()
        for (i in 0 until runs.length()) {
            val run = runs.optJSONObject(i) ?: continue
            val text = run.optString("text")
            builder.append(text)
            val browseEp = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
            val browseId = browseEp?.optString("browseId")
            if (!browseId.isNullOrEmpty() && JsonUtils.isArtistOrProfileEndpoint(browseEp, browseId)) {
                credits.putIfAbsent(
                    browseId,
                    ArtistInfo(
                        id = browseId,
                        name = text.trim(),
                        isUserProfile = JsonUtils.isUserChannelEndpoint(browseEp)
                    )
                )
            }
        }
        return builder.toString().trim() to credits.values.toList()
    }
}

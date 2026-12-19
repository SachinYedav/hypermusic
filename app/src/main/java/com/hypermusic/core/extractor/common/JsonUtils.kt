package com.hypermusic.core.extractor.common

import com.hypermusic.core.extractor.models.ExtractedEntity
import com.hypermusic.core.extractor.models.ExtractedTextRun
import org.json.JSONArray
import org.json.JSONObject

/** Shared text, artwork and navigation helpers for InnerTube responses. */
object JsonUtils {

    /**
     * Preserves highest-resolution candidate URL from InnerTube without speculative parameter alteration.
     * Viewport-specific sizing is applied deterministically by ArtworkUrlResolver at display time.
     */
    fun extractArtworkFromThumbnails(thumbnails: JSONArray?): String {
        if (thumbnails == null || thumbnails.length() == 0) return ""
        var bestUrl: String? = null
        var maxArea = -1
        for (i in 0 until thumbnails.length()) {
            val obj = thumbnails.optJSONObject(i) ?: continue
            val width = obj.optInt("width", 0)
            val height = obj.optInt("height", 0)
            val area = width * height
            val url = obj.optString("url")
            if (area >= maxArea && !url.isNullOrEmpty()) {
                maxArea = area
                bestUrl = url
            }
        }
        if (bestUrl.isNullOrEmpty()) {
            val lastObj = thumbnails.optJSONObject(thumbnails.length() - 1)
            bestUrl = lastObj?.optString("url")
        }
        val candidate = bestUrl?.let { if (it.startsWith("//")) "https:$it" else it } ?: ""
        return candidate
    }

    /** Resolves high-resolution presentation URL using the central ArtworkUrlResolver. */
    fun getHighResArtworkUrl(url: String?): String {
        if (url.isNullOrEmpty()) return ""
        return com.hypermusic.core.utils.ArtworkUrlResolver.resolveUrl(url, com.hypermusic.core.utils.ArtworkQuality.HERO) ?: url
    }

    /** Reads text and endpoint URLs, expanding truncated URL display text when available. */
    fun runsToTextRuns(runsJson: JSONArray?): List<ExtractedTextRun> {
        if (runsJson == null || runsJson.length() == 0) return emptyList()
        val list = mutableListOf<ExtractedTextRun>()
        for (i in 0 until runsJson.length()) {
            val run = runsJson.optJSONObject(i) ?: continue
            val rawText = run.optString("text", "")
            if (rawText.isEmpty()) continue

            val navEndpoint = run.optJSONObject("navigationEndpoint")
            var url = navEndpoint?.optJSONObject("urlEndpoint")?.optString("url")
            if (url.isNullOrEmpty()) {
                url = navEndpoint?.optJSONObject("webNavigationEndpointData")?.optString("url")
            }
            if (url.isNullOrEmpty() && (rawText.startsWith("http://") || rawText.startsWith("https://"))) {
                url = rawText
            }

            val displayText = if (!url.isNullOrEmpty() && (rawText.endsWith("...") || rawText.endsWith("…"))) {
                url
            } else {
                rawText
            }

            list.add(ExtractedTextRun(text = displayText, url = if (!url.isNullOrEmpty()) url else null))
        }
        return list
    }

    /** Concatenates text from an array of runs. */
    fun runsToText(runsJson: JSONArray?): String {
        val runs = runsToTextRuns(runsJson)
        if (runs.isEmpty()) return ""
        val sb = StringBuilder()
        for (run in runs) {
            sb.append(run.text)
        }
        return sb.toString()
    }

    /** Reads runs or simpleText from a text container. */
    fun getTextFromContainer(container: JSONObject?, fieldName: String = "title"): String {
        if (container == null) return ""
        val target = container.optJSONObject(fieldName) ?: container
        val runs = target.optJSONArray("runs")
        if (runs != null) return runsToText(runs)
        return target.optString("simpleText", "")
    }

    fun extractBrowsePageType(browseEndpoint: JSONObject?): String? =
        browseEndpoint?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType")
            ?.takeIf { it.isNotEmpty() }

    fun isUserChannelEndpoint(browseEndpoint: JSONObject?): Boolean =
        extractBrowsePageType(browseEndpoint) == "MUSIC_PAGE_TYPE_USER_CHANNEL"

    fun isNavigableArtistProfileId(id: String?): Boolean =
        !id.isNullOrBlank() && (id.startsWith("UC") || id.startsWith("HC"))

    fun isArtistOrProfileEndpoint(browseEndpoint: JSONObject?, browseId: String? = null): Boolean {
        val id = browseId ?: browseEndpoint?.optString("browseId")
        val pageType = extractBrowsePageType(browseEndpoint)
        if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL") return true
        return !id.isNullOrEmpty() && (
            id.startsWith("UC") ||
                id.startsWith("UCI") ||
                id.startsWith("HC") ||
                id.startsWith("FEmusic_library_privately_owned_artist")
            )
    }

    fun isAlbumEndpoint(browseEndpoint: JSONObject?, browseId: String? = null): Boolean {
        val id = browseId ?: browseEndpoint?.optString("browseId")
        return extractBrowsePageType(browseEndpoint) == "MUSIC_PAGE_TYPE_ALBUM" ||
            (!id.isNullOrEmpty() && id.startsWith("MPREb"))
    }

    fun toArtistEntity(browseEndpoint: JSONObject?, id: String, name: String): ExtractedEntity =
        ExtractedEntity(id = id, name = name, isUserProfile = isUserChannelEndpoint(browseEndpoint))

    private val playOrViewCountRegex = Regex("""(?i)^\s*([\d.,]+)\s*([KMB])?\s*(?:plays?|views?)\s*$""")
    private val durationRegex = Regex("""^(?:\d+:)?\d+:\d{2}$""")
    private val mediaKindLabels = setOf(
        "song", "video", "album", "single", "ep", "playlist", "episode", "podcast", "profile", "artist", "chart"
    )

    fun parseDurationSeconds(text: String?): Double? {
        val trimmed = text?.trim().orEmpty()
        if (!durationRegex.matches(trimmed)) return null
        return trimmed.split(":").fold(0.0) { total, part ->
            total * 60 + (part.toDoubleOrNull() ?: return null)
        }
    }

    fun isPlayOrViewCountText(text: String?): Boolean =
        !text.isNullOrBlank() && playOrViewCountRegex.matches(text.trim())

    fun parseCompactCount(text: String?): Long? {
        val match = playOrViewCountRegex.matchEntire(text?.trim().orEmpty()) ?: return null
        val number = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val multiplier = when (match.groupValues[2].uppercase()) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        return (number * multiplier).toLong().coerceAtLeast(0L)
    }

    fun isMediaKindLabel(text: String?): Boolean =
        !text.isNullOrBlank() && text.trim().lowercase() in mediaKindLabels

    fun isPlaylistYearText(text: String?): Boolean =
        !text.isNullOrBlank() && text.trim().matches(Regex("""^\d{4}$"""))

    fun isExplicit(renderer: JSONObject): Boolean {
        val badges = renderer.optJSONArray("badges")
        if (badges != null) {
            for (i in 0 until badges.length()) {
                val badge = badges.optJSONObject(i)?.optJSONObject("musicInlineBadgeRenderer")
                val iconType = badge?.optJSONObject("icon")?.optString("iconType")
                if (iconType == "MUSIC_EXPLICIT_BADGE") return true
            }
        }
        val subtitleBadges = renderer.optJSONArray("subtitleBadges")
        if (subtitleBadges != null) {
            for (i in 0 until subtitleBadges.length()) {
                val badge = subtitleBadges.optJSONObject(i)?.optJSONObject("musicInlineBadgeRenderer")
                val iconType = badge?.optJSONObject("icon")?.optString("iconType")
                if (iconType == "MUSIC_EXPLICIT_BADGE") return true
            }
        }
        return false
    }

    private fun findMenuBrowseEndpoint(
        menuObj: JSONObject?,
        accept: (JSONObject, String) -> Boolean
    ): JSONObject? {
        if (menuObj == null) return null
        val items = menuObj.optJSONObject("menuRenderer")?.optJSONArray("items")
            ?: menuObj.optJSONArray("items")
            ?: return null

        for (i in 0 until items.length()) {
            val navItem = items.optJSONObject(i)?.optJSONObject("menuNavigationItemRenderer") ?: continue
            val endpoint = navItem.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
            val browseId = endpoint.optString("browseId")
            if (browseId.isNotEmpty() && accept(endpoint, browseId)) {
                return endpoint
            }
        }
        return null
    }

    /** Finds an MPREb album menu destination; returns (null, albumId), or null if absent. */
    fun extractAlbumFromMenu(menuObj: JSONObject?): Pair<String?, String?>? {
        val endpoint = findMenuBrowseEndpoint(menuObj) { _, browseId -> browseId.startsWith("MPREb") } ?: return null
        return Pair(null, endpoint.optString("browseId"))
    }

    /** Returns whether menu items include a credits (MPTC*) destination, or null when absent/empty. */
    fun extractHasSongCreditsFromMenu(menuObj: JSONObject?): Boolean? {
        if (menuObj == null) return null
        val items = menuObj.optJSONObject("menuRenderer")?.optJSONArray("items")
            ?: menuObj.optJSONArray("items")
            ?: return null
        if (items.length() == 0) return null
        return findMenuBrowseEndpoint(menuObj) { _, browseId -> browseId.startsWith("MPTC") } != null
    }

    /** Finds a "Go to artist" menu destination; name is left blank for row-level resolution. */
    fun extractArtistFromMenu(menuObj: JSONObject?): ExtractedEntity? {
        val endpoint = findMenuBrowseEndpoint(menuObj, ::isArtistOrProfileEndpoint) ?: return null
        val browseId = endpoint.optString("browseId")
        return ExtractedEntity(
            id = browseId,
            name = "",
            isUserProfile = isUserChannelEndpoint(endpoint)
        )
    }
}

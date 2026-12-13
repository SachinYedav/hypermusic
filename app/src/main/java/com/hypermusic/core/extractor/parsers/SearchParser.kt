package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.common.ItemParsers
import com.hypermusic.core.extractor.common.JsonUtils
import com.hypermusic.core.extractor.errors.ParsingException
import com.hypermusic.core.extractor.models.BrowseItem
import com.hypermusic.core.extractor.models.ExtractedSearchSuggestions
import com.hypermusic.core.utils.Logger
import com.hypermusic.core.model.SearchFilter
import org.json.JSONArray
import org.json.JSONObject

/** Parses autocomplete suggestions and search result layouts. */
object SearchParser {

    @Throws(ParsingException::class)
    fun parseSearchSuggestions(jsonString: String): ExtractedSearchSuggestions {
        val suggestions = mutableListOf<String>()
        val richItems = mutableListOf<BrowseItem>()
        try {
            val root = JSONObject(jsonString)
            val contentsArray = root.optJSONArray("contents")

            if (contentsArray != null) {
                for (cIndex in 0 until contentsArray.length()) {
                    val section = contentsArray.optJSONObject(cIndex)
                        ?.optJSONObject("searchSuggestionsSectionRenderer")
                        ?: continue
                    val items = section.optJSONArray("contents") ?: continue

                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue

                        val runs = item.optJSONObject("searchSuggestionRenderer")?.optJSONObject("suggestion")?.optJSONArray("runs")
                            ?: item.optJSONObject("historySuggestionRenderer")?.optJSONObject("suggestion")?.optJSONArray("runs")

                        if (runs != null) {
                            val text = JsonUtils.runsToText(runs)
                            if (text.isNotBlank()) {
                                suggestions.add(text)
                            }
                            continue
                        }

                        if (item.has("musicResponsiveListItemRenderer")) {
                            val parsed = ItemParsers.parseSearchItem(item)
                            if (parsed != null) {
                                richItems.add(parsed)
                            }
                        }
                    }
                }
            }
            return ExtractedSearchSuggestions(
                queries = suggestions.toTypedArray(),
                richItems = richItems.toTypedArray()
            )
        } catch (e: Exception) {
            Logger.e("SearchParser: Failed to parse search suggestions", e)
            throw ParsingException("Failed to parse search suggestions", cause = e)
        }
    }

    data class Result(
        val items: List<BrowseItem>,
        val filters: List<SearchFilter>,
        val selectedFilter: SearchFilter?
    )

    @Throws(ParsingException::class)
    fun parseSearchResponse(jsonString: String): Result {
        val items = mutableListOf<BrowseItem>()
        try {
            val root = JSONObject(jsonString)
            val content = root.optJSONObject("contents")
            val tabs = content?.optJSONObject("tabbedSearchResultsRenderer")?.optJSONArray("tabs")
            val tab = tabs?.let { entries ->
                (0 until entries.length()).asSequence()
                    .mapNotNull { entries.optJSONObject(it)?.optJSONObject("tabRenderer") }
                    .firstOrNull { it.optBoolean("selected") }
                    ?: entries.optJSONObject(0)?.optJSONObject("tabRenderer")
            }
            val sectionList = tab?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?: content?.optJSONObject("twoColumnSearchResultsRenderer")
                    ?.optJSONObject("primaryContents")
                    ?.optJSONObject("sectionListRenderer")
                ?: content?.optJSONObject("sectionListRenderer")
                ?: throw ParsingException("Unrecognized search response")

            val contents = sectionList.optJSONArray("contents")
            if (contents != null) {
                for (i in 0 until contents.length()) {
                    val section = contents.optJSONObject(i) ?: continue

                    val musicShelf = section.optJSONObject("musicShelfRenderer")
                    if (musicShelf != null) {
                        val shelfContents = musicShelf.optJSONArray("contents")
                        if (shelfContents != null) {
                            extractSearchItems(shelfContents, items)
                        }
                    }

                    val itemSection = section.optJSONObject("itemSectionRenderer")
                    if (itemSection != null) {
                        val sectionContents = itemSection.optJSONArray("contents")
                        if (sectionContents != null) {
                            extractSearchItems(sectionContents, items)
                        }
                    }

                    val cardShelf = section.optJSONObject("musicCardShelfRenderer")
                    if (cardShelf != null) {
                        ItemParsers.parseMusicCardShelf(cardShelf)?.let { items.add(0, it) }
                    }
                }
            }

            val chips = sectionList.optJSONObject("header")?.optJSONObject("chipCloudRenderer")
                ?.optJSONArray("chips")
            val filters = mutableListOf<SearchFilter>()
            var selectedFilter: SearchFilter? = null
            for (index in 0 until (chips?.length() ?: 0)) {
                val chip = chips?.optJSONObject(index)?.optJSONObject("chipCloudChipRenderer") ?: continue
                val endpoint = chip.optJSONObject("navigationEndpoint")?.optJSONObject("searchEndpoint")
                    ?: continue
                val query = (endpoint.opt("query") as? String)?.takeIf { it.isNotBlank() }
                val params = (endpoint.opt("params") as? String)?.takeIf { it.isNotBlank() }
                val title = JsonUtils.getTextFromContainer(chip, "text").trim()
                if (title.isBlank() || (query == null && params == null)) continue
                val filter = SearchFilter(title, query, params)
                filters.add(filter)
                if (chip.optBoolean("isSelected")) selectedFilter = filter
            }
            return Result(items, filters.distinctBy { it.query to it.params }, selectedFilter)
        } catch (e: ParsingException) {
            throw e
        } catch (e: Exception) {
            throw ParsingException("Failed to parse search response JSON", cause = e)
        }
    }

    private fun extractSearchItems(contents: JSONArray, items: MutableList<BrowseItem>) {
        for (i in 0 until contents.length()) {
            val item = contents.optJSONObject(i) ?: continue
            ItemParsers.parseSearchItem(item)?.let { items.add(it) }
        }
    }
}

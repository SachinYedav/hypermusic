package com.hypermusic.core.extractor.parsers

import com.hypermusic.core.extractor.engine.PayloadBuilder
import com.hypermusic.core.extractor.errors.ParsingException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SearchParserTest {
    @Test
    fun parsesLocalizedChipsAndPreservesSearchEndpointPayload() {
        val page = SearchParser.parseSearchResponse(
            """
            {"contents":{"tabbedSearchResultsRenderer":{"tabs":[
              {"tabRenderer":{"content":{"sectionListRenderer":{"contents":[]}}}},
              {"tabRenderer":{"selected":true,"content":{
              "sectionListRenderer":{"contents":[],"header":{"chipCloudRenderer":{"chips":[
                {"chipCloudChipRenderer":{"text":{"runs":[{"text":"Chansons"}]},"isSelected":true,
                  "navigationEndpoint":{"searchEndpoint":{"query":"server query","params":"a%2Bb%3D"}}}},
                {"chipCloudChipRenderer":{"text":{"runs":[{"text":"Albums"}]},
                  "navigationEndpoint":{"searchEndpoint":{"params":"album token"}}}},
                {"chipCloudChipRenderer":{"text":{"runs":[{"text":"Unusable"}]}}}
              ]}}}
            }}}]}}}
            """.trimIndent()
        )

        assertEquals(listOf("Chansons", "Albums"), page.filters.map { it.title })
        val selected = checkNotNull(page.selectedFilter)
        assertEquals(page.filters.first(), selected)
        val payload = JSONObject(PayloadBuilder.buildSearchPayload(checkNotNull(selected.query), params = selected.params))
        assertEquals("server query", payload.getString("query"))
        assertEquals("a%2Bb%3D", payload.getString("params"))
        assertFalse(JSONObject(PayloadBuilder.buildSearchPayload("original query")).has("params"))
    }

    @Test(expected = ParsingException::class)
    fun rejectsUnrecognizedResponseInsteadOfReturningEmptyResults() {
        SearchParser.parseSearchResponse("{}")
    }
}

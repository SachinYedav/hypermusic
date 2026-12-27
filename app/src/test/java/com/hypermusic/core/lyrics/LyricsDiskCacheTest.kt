package com.hypermusic.core.lyrics

import com.hypermusic.core.model.LyricLine
import com.hypermusic.core.model.LyricWord
import com.hypermusic.core.model.Lyrics
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsDiskCacheTest {

    @Test
    fun roundTripsWordSyncedLyricsAndTranslationFields() {
        val original = Lyrics(
            text = "Hello world",
            source = "LRCLIB",
            isSynced = true,
            hasWordSync = true,
            offsetMs = 150L,
            wordSyncCheckedAt = 1_700_000_000L,
            translatedPlainText = "Hola mundo",
            translatedLang = "es",
            lines = listOf(
                LyricLine(
                    timeMs = 1000L,
                    text = "Hello world",
                    translatedText = "Hola mundo",
                    endTimeMs = 2400L,
                    words = listOf(
                        LyricWord(text = "Hello ", startMs = 1000L, endMs = 1600L),
                        LyricWord(text = "world", startMs = 1600L, endMs = 2400L)
                    )
                )
            )
        )

        val encoded = encodeLyricsJson("track_1", original)
        assertEquals(2, encoded.getInt("schemaVersion"))
        val decoded = decodeLyricsJson(JSONObject(encoded.toString()))

        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun loadsLegacyV1JsonWithoutNewOptionalFields() {
        val legacy = JSONObject()
            .put("trackId", "legacy_track")
            .put("text", "Line one\nLine two")
            .put("source", "LRCLIB")
            .put("isSynced", true)
            .put("translatedPlainText", "Linea uno\nLinea dos")
            .put("translatedLang", "es")
            .put(
                "lines",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("timeMs", 1000L)
                            .put("text", "Line one")
                            .put("translatedText", "Linea uno")
                    )
                    .put(
                        JSONObject()
                            .put("timeMs", 3000L)
                            .put("text", "Line two")
                            .put("translatedText", "Linea dos")
                    )
            )

        val decoded = decodeLyricsJson(legacy)
        assertNotNull(decoded)
        assertTrue(decoded!!.isSynced)
        assertFalse(decoded.hasWordSync)
        assertNull(decoded.offsetMs)
        assertNull(decoded.wordSyncCheckedAt)
        assertEquals("es", decoded.translatedLang)
        assertEquals("Linea uno", decoded.lines[0].translatedText)
        assertTrue(decoded.lines[0].words.isEmpty())
    }

    @Test
    fun degradesMalformedWordsArrayAndHandlesJsonNullsWithoutDroppingEntry() {
        val json = JSONObject()
            .put("text", "Line one")
            .put("source", "LRCLIB")
            .put("isSynced", true)
            .put("hasWordSync", true)
            .put("offsetMs", JSONObject.NULL)
            .put("wordSyncCheckedAt", JSONObject.NULL)
            .put(
                "lines",
                JSONArray().put(
                    JSONObject()
                        .put("timeMs", 1000L)
                        .put("text", "Line one")
                        .put("endTimeMs", 500L)
                        .put(
                            "words",
                            JSONArray()
                                .put(JSONObject().put("text", "Line ").put("startMs", 1200L))
                                .put(JSONObject().put("text", "one").put("startMs", 1000L))
                        )
                )
            )

        val decoded = decodeLyricsJson(json)
        assertNotNull(decoded)
        assertTrue(decoded!!.isSynced)
        assertFalse(decoded.hasWordSync)
        assertNull(decoded.offsetMs)
        assertNull(decoded.wordSyncCheckedAt)
        assertNull(decoded.lines[0].endTimeMs)
        assertTrue(decoded.lines[0].words.isEmpty())
    }
}

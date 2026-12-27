package com.hypermusic.core.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsfileParserTest {

    @Test
    fun parsesDoubleQuotedWordsWithTrailingSpacesAndEndMs() {
        val yaml = """
            version: "1.0"
            metadata:
              title: Blinding Lights
              artist: The Weeknd
              album: After Hours
              duration_ms: 200040
            lines:
            - text: "I been tryna call "
              start_ms: 27395
              end_ms: 28960
              words:
              - text: "I "
                start_ms: 27395
                end_ms: 27549
              - text: "been "
                start_ms: 27549
                end_ms: 27740
              - text: "tryna "
                start_ms: 27740
                end_ms: 28077
              - text: "call "
                start_ms: 28077
                end_ms: 28960
        """.trimIndent()

        val parsed = LyricsfileParser.parse(yaml)
        assertNotNull(parsed)
        val line = parsed!!.lines.single()
        assertEquals("I been tryna call", line.text)
        assertEquals(27395L, line.timeMs)
        assertEquals(28960L, line.endTimeMs)
        assertEquals(4, line.words.size)
        assertEquals("tryna ", line.words[2].text)
        assertEquals(28960L, line.words[3].endMs)
    }

    @Test
    fun parsesSingleQuotedEscapedApostrophesAndMissingWordEndMs() {
        val yaml = """
            version: '1.0'
            metadata:
              title: The Weeknd - Blinding Lights
              artist: The Weeknd
              instrumental: false
              offset_ms: 250
            lines:
            - text: I've been tryna call
              start_ms: 27880
              end_ms: 28978
              words:
              - text: 'I''ve '
                start_ms: 27919
              - text: 'been '
                start_ms: 28308
              - text: 'tryna '
                start_ms: 28599
              - text: call
                start_ms: 28910
            plain: |
              I've been tryna call
        """.trimIndent()

        val parsed = LyricsfileParser.parse(yaml)
        assertNotNull(parsed)
        // offset_ms is stored as metadata only and must NOT shift timestamps.
        assertEquals(250L, parsed!!.offsetMs)
        assertEquals("I've been tryna call", parsed.plainText)
        val line = parsed.lines.single()
        assertEquals(27880L, line.timeMs)
        assertEquals("I've ", line.words[0].text)
        assertEquals(27919L, line.words[0].startMs)
        assertNull(line.words[0].endMs)
    }

    @Test
    fun parsesSyllablesAndMultiscriptTextWithoutInsertingSpaces() {
        val yaml = """
            version: "1.0"
            lines:
            - text: "Hello नमस्ते مرحبا 世界"
              start_ms: 1000
              words:
              - text: "Hel"
                start_ms: 1000
              - text: "lo "
                start_ms: 1200
              - text: "नमस्ते "
                start_ms: 1500
              - text: "مرحبا "
                start_ms: 1800
              - text: "世界"
                start_ms: 2100
        """.trimIndent()

        val parsed = LyricsfileParser.parse(yaml)
        assertNotNull(parsed)
        val line = parsed!!.lines.single()
        assertEquals("Hello नमस्ते مرحبا 世界", line.text)
        assertEquals(5, line.words.size)
        assertEquals("Hel", line.words[0].text)
        assertEquals("lo ", line.words[1].text)
    }

    @Test
    fun rejectsInstrumentalUnsupportedVersionMalformedAndNonWordSyncedYaml() {
        val instrumental = """
            version: '1.0'
            metadata:
              instrumental: true
            lines: []
        """.trimIndent()
        assertNull(LyricsfileParser.parse(instrumental))

        val unsupportedVersion = """
            version: "2.0"
            lines:
            - text: Hello world
              start_ms: 1000
              words:
              - text: "Hello "
                start_ms: 1000
        """.trimIndent()
        assertNull(LyricsfileParser.parse(unsupportedVersion))

        val noWords = """
            version: "1.0"
            lines:
            - text: Hello world
              start_ms: 1000
        """.trimIndent()
        assertNull(LyricsfileParser.parse(noWords))

        assertNull(LyricsfileParser.parse(":::not: [valid: yaml"))
        assertNull(LyricsfileParser.parse(""))
    }

    @Test
    fun degradesLineWordsOnDecreasingTimestampsOrTextMismatchWhileKeepingValidLines() {
        val yaml = """
            version: "1.0"
            lines:
            - text: Second valid line
              start_ms: 5000
              words:
              - text: "Second "
                start_ms: 5000
              - text: "valid "
                start_ms: 5200
              - text: "line"
                start_ms: 5400
            - text: Bad timestamps
              start_ms: 1000
              words:
              - text: "Bad "
                start_ms: 1500
              - text: "timestamps"
                start_ms: 1200
            - text: Mismatched text
              start_ms: 2000
              words:
              - text: "Wrong "
                start_ms: 2000
              - text: "words"
                start_ms: 2200
        """.trimIndent()

        val parsed = LyricsfileParser.parse(yaml)
        assertNotNull(parsed)
        assertEquals(listOf(1000L, 2000L, 5000L), parsed!!.lines.map { it.timeMs })
        assertTrue(parsed.lines[0].words.isEmpty())
        assertTrue(parsed.lines[1].words.isEmpty())
        assertEquals(3, parsed.lines[2].words.size)
    }

    @Test
    fun rejectsOversizedPayload() {
        val huge = "version: '1.0'\nlines:\n" + "a".repeat(520 * 1024)
        assertNull(LyricsfileParser.parse(huge))
    }
}

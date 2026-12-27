package com.hypermusic.core.lyrics

import com.hypermusic.core.model.LyricLine
import com.hypermusic.core.model.LyricWord
import com.hypermusic.core.model.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTranslationServiceTest {

    @Test
    fun copyingTranslatedLinePreservesWordTimingsAndMetadata() {
        val words = listOf(
            LyricWord("Hello ", 1000L, 1400L),
            LyricWord("world", 1400L, 2000L)
        )
        val original = Lyrics(
            text = "Hello world",
            source = "LRCLIB",
            isSynced = true,
            hasWordSync = true,
            offsetMs = 50L,
            wordSyncCheckedAt = 999L,
            lines = listOf(
                LyricLine(
                    timeMs = 1000L,
                    text = "Hello world",
                    endTimeMs = 2000L,
                    words = words
                )
            )
        )

        val updatedLines = original.lines.mapIndexed { _, line ->
            line.copy(translatedText = "Hola mundo")
        }
        val translated = original.copy(
            lines = updatedLines,
            translatedPlainText = "Hola mundo",
            translatedLang = "es"
        )

        assertTrue(translated.hasWordSync)
        assertEquals(50L, translated.offsetMs)
        assertEquals(999L, translated.wordSyncCheckedAt)
        assertEquals(2000L, translated.lines[0].endTimeMs)
        assertEquals(words, translated.lines[0].words)
        assertEquals("Hola mundo", translated.lines[0].translatedText)
    }
}

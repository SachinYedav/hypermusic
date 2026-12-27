package com.hypermusic.core.lyrics

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcLyricsServiceTest {

    private fun validWordSyncYaml(title: String = "Blinding Lights", artist: String = "The Weeknd"): String = """
        version: "1.0"
        metadata:
          title: "$title"
          artist: "$artist"
          duration_ms: 200000
        lines:
        - text: "I been tryna call you"
          start_ms: 1000
          end_ms: 2500
          words:
          - text: "I "
            start_ms: 1000
          - text: "been "
            start_ms: 1200
          - text: "tryna "
            start_ms: 1400
          - text: "call "
            start_ms: 1800
          - text: "you"
            start_ms: 2100
        - text: "I been on my own"
          start_ms: 3000
          words:
          - text: "I "
            start_ms: 3000
          - text: "been "
            start_ms: 3200
          - text: "on "
            start_ms: 3400
          - text: "my "
            start_ms: 3600
          - text: "own"
            start_ms: 3800
        - text: "Maybe you can show me"
          start_ms: 5000
          words:
          - text: "Maybe "
            start_ms: 5000
          - text: "you "
            start_ms: 5300
          - text: "can "
            start_ms: 5500
          - text: "show "
            start_ms: 5700
          - text: "me"
            start_ms: 6000
    """.trimIndent()

    private val validSyncedLrc = """
        [00:01.00] I been tryna call you
        [00:03.00] I been on my own
        [00:05.00] Maybe you can show me
    """.trimIndent()

    @Test
    fun parseLyricsJsonGuardsExplicitJsonNulls() {
        val json = JSONObject()
            .put("instrumental", false)
            .put("hasWordSync", JSONObject.NULL)
            .put("syncedLyrics", JSONObject.NULL)
            .put("plainLyrics", "Some plain lyrics that are definitely long enough to be valid.")
            .put("lyricsfile", JSONObject.NULL)

        val parsed = LrcLyricsService.parseLyricsJson(json, nowMs = 1234L)
        assertNotNull(parsed)
        assertFalse(parsed!!.isSynced)
        assertFalse(parsed.hasWordSync)
        assertTrue(parsed.lines.isEmpty())
        assertEquals(1234L, parsed.wordSyncCheckedAt)
    }

    @Test
    fun parseLyricsJsonFallsBackToSyncedLrcWhenLyricsfileIsInvalid() {
        val json = JSONObject()
            .put("hasWordSync", true)
            .put("lyricsfile", "version: '1.0'\nlines: [invalid")
            .put("syncedLyrics", validSyncedLrc)
            .put("plainLyrics", JSONObject.NULL)

        val parsed = LrcLyricsService.parseLyricsJson(json, nowMs = 555L)
        assertNotNull(parsed)
        assertTrue(parsed!!.isSynced)
        assertFalse(parsed.hasWordSync)
        assertEquals(3, parsed.lines.size)
        assertEquals(555L, parsed.wordSyncCheckedAt)
    }

    @Test
    fun selectBestSearchCandidatePrefersWordSyncAndRejectsWrongTrackOrDurationOrVariant() {
        val lineSyncedMatch = JSONObject()
            .put("trackName", "Blinding Lights")
            .put("artistName", "The Weeknd")
            .put("duration", 200.0)
            .put("instrumental", false)
            .put("hasWordSync", false)
            .put("syncedLyrics", validSyncedLrc)

        val wrongArtistWordSync = JSONObject()
            .put("trackName", "Blinding Lights")
            .put("artistName", "Random Cover Band")
            .put("duration", 200.0)
            .put("instrumental", false)
            .put("hasWordSync", true)
            .put("lyricsfile", validWordSyncYaml(artist = "Random Cover Band"))

        val wrongDurationWordSync = JSONObject()
            .put("trackName", "Blinding Lights")
            .put("artistName", "The Weeknd")
            .put("duration", 240.0)
            .put("instrumental", false)
            .put("hasWordSync", true)
            .put("lyricsfile", validWordSyncYaml())

        val remixVariantWordSync = JSONObject()
            .put("trackName", "Blinding Lights (Slowed)")
            .put("artistName", "The Weeknd")
            .put("duration", 201.0)
            .put("instrumental", false)
            .put("hasWordSync", true)
            .put("lyricsfile", validWordSyncYaml(title = "Blinding Lights (Slowed)"))

        val validWordSyncWithArtistPrefix = JSONObject()
            .put("trackName", "The Weeknd - Blinding Lights")
            .put("artistName", "The Weeknd")
            .put("duration", 203.0)
            .put("instrumental", false)
            .put("hasWordSync", true)
            .put("lyricsfile", validWordSyncYaml())

        val array = JSONArray()
            .put(lineSyncedMatch)
            .put(wrongArtistWordSync)
            .put(wrongDurationWordSync)
            .put(remixVariantWordSync)
            .put(validWordSyncWithArtistPrefix)

        val selected = LrcLyricsService.selectBestSearchCandidate(
            array = array,
            expectedTitle = "Blinding Lights",
            expectedArtist = "The Weeknd",
            durationSeconds = 200L,
            requireWordSync = false,
            nowMs = 999L
        )
        assertNotNull(selected)
        assertTrue(selected!!.hasWordSync)
        assertEquals(3, selected.lines.size)
        assertEquals(999L, selected.wordSyncCheckedAt)

        val mismatchedOnly = JSONArray()
            .put(lineSyncedMatch)
            .put(wrongArtistWordSync)
            .put(wrongDurationWordSync)
            .put(remixVariantWordSync)
        assertNull(
            LrcLyricsService.selectBestSearchCandidate(
                array = mismatchedOnly,
                expectedTitle = "Blinding Lights",
                expectedArtist = "The Weeknd",
                durationSeconds = 200L,
                requireWordSync = true,
                nowMs = 999L
            )
        )
    }

    @Test
    fun isCandidateTrackMatchHandlesArtistPrefixAndRejectsDifferentSongs() {
        assertTrue(
            LrcLyricsService.isCandidateTrackMatch(
                expectedCleanTitle = "Blinding Lights",
                expectedCleanArtist = "The Weeknd",
                candidateTrackName = "The Weeknd - Blinding Lights",
                candidateArtistName = "The Weeknd"
            )
        )
        assertFalse(
            LrcLyricsService.isCandidateTrackMatch(
                expectedCleanTitle = "Blinding Lights",
                expectedCleanArtist = "The Weeknd",
                candidateTrackName = "Starboy",
                candidateArtistName = "The Weeknd"
            )
        )
        assertFalse(
            LrcLyricsService.isCandidateTrackMatch(
                expectedCleanTitle = "Idol",
                expectedCleanArtist = "YOASOBI",
                candidateTrackName = "Idol",
                candidateArtistName = "Someone Else"
            )
        )
    }
}

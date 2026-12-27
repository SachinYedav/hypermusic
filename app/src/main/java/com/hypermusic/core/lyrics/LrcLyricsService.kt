package com.hypermusic.core.lyrics

import com.hypermusic.BuildConfig
import com.hypermusic.core.model.LyricLine
import com.hypermusic.core.model.Lyrics
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs

sealed interface WordSyncLookupResult {
    data class Found(val lyrics: Lyrics) : WordSyncLookupResult
    data object Unavailable : WordSyncLookupResult
}

/**
 * Service for fetching word-synced, line-synced, and plain lyrics from LRCLIB.
 */
object LrcLyricsService {

    private const val USER_AGENT = "HyperMusic/${BuildConfig.VERSION_NAME} (${BuildConfig.PROJECT_REPOSITORY_URL})"
    private const val MAX_DURATION_DELTA_SECONDS = 5.0

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val lrcRegex = Regex("""\[(\d{2}):(\d{2})(?:\.(\d{2,3}))?\](.*)""")
    private val nonWordCharsRegex = Regex("""[^\p{L}\p{N}\s]""")
    private val whitespaceRegex = Regex("""\s+""")
    private val variantKeywords = setOf(
        "slowed", "sped", "nightcore", "remix", "acoustic", "live",
        "cover", "karaoke", "instrumental", "reverb", "8d", "lofi"
    )

    fun fetchLyrics(
        title: String,
        artist: String,
        durationSeconds: Long? = null
    ): Lyrics? {
        val cleanTitle = cleanTitle(title, artist)
        val cleanArtist = cleanArtist(artist)
        val nowMs = System.currentTimeMillis()

        val exactLookup = runCatching {
            queryLrcLibGet(cleanTitle, cleanArtist, durationSeconds, nowMs, markWordSyncChecked = false)
        }
        val exactResult = exactLookup.getOrNull()
        if (exactResult != null && exactResult.isSynced) {
            return exactResult
        }

        val searchLookup = runCatching {
            queryLrcLibSearch(cleanTitle, cleanArtist, durationSeconds, requireWordSync = false, nowMs = nowMs)
        }
        val searchResult = searchLookup.getOrNull()
        if (searchResult != null && searchResult.isSynced) {
            return searchResult
        }

        // Fallback to plain lyrics if synced lyrics were unavailable
        if (exactResult != null && exactResult.text.isNotBlank()) {
            return exactResult
        }
        if (searchResult != null && searchResult.text.isNotBlank()) {
            return searchResult
        }

        exactLookup.exceptionOrNull()?.let { throw it }
        searchLookup.exceptionOrNull()?.let { throw it }
        return null
    }

    /**
     * Background upgrade lookup: checks /api/get first and also checks /api/search when
     * the exact record lacks word-level timings, enforcing duration and track-identity checks.
     * Throws on network/HTTP failures so callers leave cache entries eligible for retry.
     */
    internal fun fetchWordSyncUpgrade(
        title: String,
        artist: String,
        durationSeconds: Long? = null,
        nowMs: Long = System.currentTimeMillis()
    ): WordSyncLookupResult {
        val cleanTitle = cleanTitle(title, artist)
        val cleanArtist = cleanArtist(artist)

        val exactLookup = runCatching {
            queryLrcLibGet(cleanTitle, cleanArtist, durationSeconds, nowMs, markWordSyncChecked = true)
        }
        val exactResult = exactLookup.getOrNull()
        if (exactResult != null && exactResult.hasWordSync) {
            return WordSyncLookupResult.Found(exactResult)
        }

        val searchLookup = runCatching {
            queryLrcLibSearch(cleanTitle, cleanArtist, durationSeconds, requireWordSync = true, nowMs = nowMs)
        }
        val searchResult = searchLookup.getOrNull()
        if (searchResult != null && searchResult.hasWordSync) {
            return WordSyncLookupResult.Found(searchResult)
        }

        exactLookup.exceptionOrNull()?.let { throw it }
        searchLookup.exceptionOrNull()?.let { throw it }
        return WordSyncLookupResult.Unavailable
    }

    private fun queryLrcLibGet(
        title: String,
        artist: String,
        durationSeconds: Long?,
        nowMs: Long,
        markWordSyncChecked: Boolean = true
    ): Lyrics? {
        val queryParams = mutableListOf<String>()
        queryParams.add("track_name=${URLEncoder.encode(title, "UTF-8")}")
        queryParams.add("artist_name=${URLEncoder.encode(artist, "UTF-8")}")
        if (durationSeconds != null && durationSeconds > 0) {
            queryParams.add("duration=$durationSeconds")
        }

        val url = "https://lrclib.net/api/get?" + queryParams.joinToString("&")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        return client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("LRCLIB HTTP ${response.code}")
            val body = response.body?.string() ?: return null
            val json = JSONObject(body)
            if (json.optSafeBoolean("instrumental")) return null
            parseLyricsJson(json, nowMs, markWordSyncChecked = markWordSyncChecked)
        }
    }

    private fun queryLrcLibSearch(
        title: String,
        artist: String,
        durationSeconds: Long?,
        requireWordSync: Boolean,
        nowMs: Long
    ): Lyrics? {
        val query = "$title $artist".trim()
        val url = "https://lrclib.net/api/search?q=" + URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("LRCLIB HTTP ${response.code}")
            val body = response.body?.string() ?: return null
            val array = JSONArray(body)
            selectBestSearchCandidate(
                array = array,
                expectedTitle = title,
                expectedArtist = artist,
                durationSeconds = durationSeconds,
                requireWordSync = requireWordSync,
                nowMs = nowMs
            )
        }
    }

    internal fun selectBestSearchCandidate(
        array: JSONArray,
        expectedTitle: String,
        expectedArtist: String,
        durationSeconds: Long?,
        requireWordSync: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Lyrics? {
        val cleanExpectedTitle = cleanTitle(expectedTitle, expectedArtist)
        val cleanExpectedArtist = cleanArtist(expectedArtist)

        var bestSyncedCandidate: Lyrics? = null
        var bestPlainCandidate: Lyrics? = null

        for (i in 0 until array.length()) {
            val candidate = array.optJSONObject(i) ?: continue
            if (candidate.optSafeBoolean("instrumental")) continue

            val candidateDur = candidate.optNonNullDouble("duration")
            if (durationSeconds != null && durationSeconds > 0 && candidateDur > 0.0) {
                if (abs(candidateDur - durationSeconds) > MAX_DURATION_DELTA_SECONDS) continue
            }

            val candidateTrackName = candidate.optNonNullString("trackName")
                .ifBlank { candidate.optNonNullString("name") }
            val candidateArtistName = candidate.optNonNullString("artistName")
            if (!isCandidateTrackMatch(cleanExpectedTitle, cleanExpectedArtist, candidateTrackName, candidateArtistName)) {
                continue
            }

            val candidateHasWordSync = candidate.optSafeBoolean("hasWordSync")
            if (requireWordSync && !candidateHasWordSync) continue

            // Avoid parsing non-word-sync candidates once we already hold a line-synced fallback.
            if (!candidateHasWordSync && bestSyncedCandidate != null) continue

            val lyrics = parseLyricsJson(candidate, nowMs) ?: continue
            if (lyrics.hasWordSync) {
                return lyrics
            }
            if (!requireWordSync) {
                if (lyrics.isSynced) {
                    if (bestSyncedCandidate == null) bestSyncedCandidate = lyrics
                } else if (bestPlainCandidate == null) {
                    bestPlainCandidate = lyrics
                }
            }
        }
        return if (requireWordSync) null else (bestSyncedCandidate ?: bestPlainCandidate)
    }

    internal fun parseLyricsJson(
        json: JSONObject,
        nowMs: Long = System.currentTimeMillis(),
        markWordSyncChecked: Boolean = true
    ): Lyrics? {
        val hasWordSyncFlag = json.optSafeBoolean("hasWordSync")
        val lyricsfile = json.optNonNullString("lyricsfile")
        val syncedLyrics = json.optNonNullString("syncedLyrics").trim()
        val plainLyrics = json.optNonNullString("plainLyrics").trim()

        if (hasWordSyncFlag && lyricsfile.isNotBlank()) {
            val parsed = LyricsfileParser.parse(lyricsfile)
            if (parsed != null) {
                val rawText = plainLyrics
                    .ifEmpty { parsed.plainText.orEmpty() }
                    .ifEmpty { parsed.lines.joinToString("\n") { it.text } }
                if (isValidLyricsContent(rawText, parsed.lines)) {
                    return Lyrics(
                        text = rawText,
                        source = "LRCLIB",
                        lines = parsed.lines,
                        isSynced = true,
                        hasWordSync = true,
                        offsetMs = parsed.offsetMs,
                        wordSyncCheckedAt = nowMs
                    )
                }
            }
        }

        if (syncedLyrics.isNotEmpty()) {
            val lines = parseLrc(syncedLyrics)
            if (lines.isNotEmpty()) {
                val rawText = if (plainLyrics.isNotEmpty()) plainLyrics else lines.joinToString("\n") { it.text }
                if (isValidLyricsContent(rawText, lines)) {
                    return Lyrics(
                        text = rawText,
                        source = "LRCLIB",
                        lines = lines,
                        isSynced = true,
                        hasWordSync = false,
                        wordSyncCheckedAt = if (markWordSyncChecked) nowMs else 0L
                    )
                }
            }
        }

        if (plainLyrics.isNotEmpty() && isValidLyricsContent(plainLyrics, emptyList())) {
            return Lyrics(
                text = plainLyrics,
                source = "LRCLIB",
                lines = emptyList(),
                isSynced = false,
                hasWordSync = false,
                wordSyncCheckedAt = nowMs
            )
        }

        return null
    }

    internal fun isCandidateTrackMatch(
        expectedCleanTitle: String,
        expectedCleanArtist: String,
        candidateTrackName: String,
        candidateArtistName: String
    ): Boolean {
        val normExpectedTitle = normalizeForMatch(expectedCleanTitle)
        val normExpectedArtist = normalizeForMatch(expectedCleanArtist)
        if (normExpectedTitle.isEmpty()) return false

        val cleanedCandidateTitle = cleanTitle(candidateTrackName, candidateArtistName)
        val cleanedCandidateArtist = cleanArtist(candidateArtistName)
        val normCandidateTitle = normalizeForMatch(cleanedCandidateTitle)
        val normCandidateArtist = normalizeForMatch(cleanedCandidateArtist)

        val titleMatches = isTextMatch(normExpectedTitle, normCandidateTitle)
        if (!titleMatches) return false

        val expectedVariants = normExpectedTitle.split(' ').filter { it in variantKeywords }.toSet()
        val candidateVariants = normCandidateTitle.split(' ').filter { it in variantKeywords }.toSet()
        if (expectedVariants != candidateVariants) return false

        if (normExpectedArtist.isEmpty() || normExpectedArtist == "unknown artist") {
            return true
        }
        if (normCandidateArtist.isEmpty()) return false

        return isArtistMatch(normExpectedArtist, normCandidateArtist)
    }

    private fun isTextMatch(expected: String, candidate: String): Boolean {
        if (expected.isEmpty() || candidate.isEmpty()) return false
        if (expected == candidate) return true
        val shorter = if (expected.length <= candidate.length) expected else candidate
        val longer = if (expected.length > candidate.length) expected else candidate
        if (shorter.length < 4) return false
        val ratio = shorter.length.toDouble() / longer.length.toDouble()
        if (ratio >= 0.6 && longer.contains(shorter)) {
            return true
        }
        val expectedTokens = expected.split(' ').filter { it.isNotEmpty() }.toSet()
        val candidateTokens = candidate.split(' ').filter { it.isNotEmpty() }.toSet()
        if (expectedTokens.isEmpty() || candidateTokens.isEmpty()) return false
        return expectedTokens == candidateTokens
    }

    private fun isArtistMatch(expected: String, candidate: String): Boolean {
        if (expected == candidate) return true
        val shorter = if (expected.length <= candidate.length) expected else candidate
        val longer = if (expected.length > candidate.length) expected else candidate
        if (shorter.length >= 3 && longer.contains(shorter)) {
            return true
        }
        val expectedTokens = expected.split(' ').filter { it.length >= 2 }.toSet()
        val candidateTokens = candidate.split(' ').filter { it.length >= 2 }.toSet()
        if (expectedTokens.isEmpty() || candidateTokens.isEmpty()) return false
        return expectedTokens.all { it in candidateTokens } || candidateTokens.all { it in expectedTokens }
    }

    internal fun normalizeForMatch(raw: String): String =
        raw.lowercase()
            .replace("'", "")
            .replace("’", "")
            .replace(nonWordCharsRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()

    private fun JSONObject.optNonNullString(key: String): String =
        if (!has(key) || isNull(key)) "" else optString(key, "")

    private fun JSONObject.optSafeBoolean(key: String): Boolean =
        has(key) && !isNull(key) && optBoolean(key, false)

    private fun JSONObject.optNonNullDouble(key: String): Double {
        if (!has(key) || isNull(key)) return 0.0
        val value = optDouble(key, 0.0)
        return if (value.isFinite()) value else 0.0
    }

    fun isValidLyricsContent(text: String, lines: List<LyricLine>): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 25) return false
        val lower = trimmed.lowercase()
        if (lower == "probe" || lower == "test" || lower == "instrumental") return false
        if (lines.isNotEmpty() && lines.size < 3) return false
        return true
    }

    fun cleanTitle(rawTitle: String, artist: String? = null): String {
        var title = rawTitle.trim()

        // Strip leading "Artist - " prefix if present in the video title
        if (!artist.isNullOrBlank()) {
            val cleanArt = cleanArtist(artist)
            if (cleanArt.isNotEmpty() && title.startsWith("$cleanArt - ", ignoreCase = true)) {
                title = title.substring(cleanArt.length + 3).trim()
            } else if (title.startsWith("$artist - ", ignoreCase = true)) {
                title = title.substring(artist.length + 3).trim()
            }
        }

        val dashIndex = title.indexOf(" - ")
        if (dashIndex in 1..40 && !artist.isNullOrBlank()) {
            val prefix = title.substring(0, dashIndex).trim()
            if (artist.contains(prefix, ignoreCase = true) || prefix.contains(artist, ignoreCase = true)) {
                title = title.substring(dashIndex + 3).trim()
            }
        }

        // Strip common YouTube noise suffixes and brackets
        title = title
            .replace(Regex("""\s*[\(\[](official\s*(music\s*)?video|official\s*audio|lyric\s*video|lyrics?|audio|video|visualizer|remastered|remaster|hd|4k|hq)[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[\(\[](ft\.|feat\.)\s+[^\)\]]+[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*(ft\.|feat\.)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        return title.ifEmpty { rawTitle.trim() }
    }

    fun cleanArtist(rawArtist: String): String {
        return rawArtist.split(",", "&", "•", " feat.", " ft.", "/")[0].trim()
    }

    fun parseLrc(lrcContent: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        lrcContent.lines().forEach { line ->
            val trimmed = line.trim()
            lrcRegex.find(trimmed)?.let { match ->
                val min = match.groupValues[1].toLongOrNull() ?: 0L
                val sec = match.groupValues[2].toLongOrNull() ?: 0L
                val msStr = match.groupValues[3]
                val ms = when (msStr.length) {
                    2 -> (msStr.toLongOrNull() ?: 0L) * 10
                    3 -> msStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                val timeMs = (min * 60 + sec) * 1000 + ms
                val text = match.groupValues[4].trim()
                if (text.isNotEmpty()) {
                    lines.add(LyricLine(timeMs = timeMs, text = text))
                }
            }
        }
        return lines.sortedBy { it.timeMs }
    }
}

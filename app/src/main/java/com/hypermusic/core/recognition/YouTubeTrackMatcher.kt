package com.hypermusic.core.recognition

import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.RecognizedSongMetadata
import com.hypermusic.core.model.SearchFilter
import com.hypermusic.core.model.SearchResults
import com.hypermusic.core.model.SongRecognitionMatch
import com.hypermusic.core.model.Track
import java.util.Locale

/** Resolves recognized song metadata into the best playable YouTube Music track. */
class YouTubeTrackMatcher(
    private val searchExecutor: suspend (query: String, filter: SearchFilter?) -> Result<SearchResults>
) {
    constructor(musicService: MusicService) : this({ query, filter ->
        musicService.search(query, filter)
    })

    companion object {
        private const val MIN_ACCEPTABLE_SCORE = 0.45f
        private val PLAYABLE_TRACK_TYPES = setOf("song", "video")

        private val FEATURE_SUFFIX_REGEX = Regex(
            """(\s*[\(\[]\s*(?:feat\.?|ft\.?|with|official\s+(?:music\s+)?video|official\s+audio|audio|lyric(?:s|\s+video)?|remaster(?:ed)?(?:\s+\d{4})?|explicit|clean|version)\b[^\)\]]*[\)\]]|\s+(?:feat\.?|ft\.?)\s+[^-\u2013\u2014]+)$""",
            RegexOption.IGNORE_CASE
        )
        private val NON_ALPHANUMERIC_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
        private val WHITESPACE_REGEX = Regex("""\s+""")

        private val NOISE_PENALTY_KEYWORDS = listOf(
            "slowed", "reverb", "lo-fi", "lofi", "nightcore", "8d",
            "sped up", "speed up", "karaoke", "instrumental",
            "cover", "live", "acoustic", "remix", "mashup", "reaction", "tutorial"
        )
    }

    suspend fun match(recognized: RecognizedSongMetadata): SongRecognitionMatch {
        val searchQuery = buildSearchQuery(recognized.title, recognized.artist)
        if (searchQuery.isBlank()) {
            return SongRecognitionMatch(metadata = recognized)
        }

        val searchResult = searchExecutor(searchQuery, null).getOrElse { error ->
            recognitionWarn("YouTubeTrackMatcher", "YT Music search failed for '$searchQuery'", error)
            return SongRecognitionMatch(metadata = recognized, searchQuery = searchQuery)
        }

        val bestMatch = searchResult.tracks
            .asSequence()
            .filter(::isPlayableCandidate)
            .map { track -> track to scoreCandidate(recognized, track) }
            .filter { it.second >= MIN_ACCEPTABLE_SCORE }
            .sortedWith(
                compareByDescending<Pair<Track, Float>> { it.second }
                    .thenByDescending { albumMatchScore(recognized, it.first) }
                    .thenByDescending { it.first.trackType.equals("song", ignoreCase = true) }
            )
            .firstOrNull()
            ?.first

        return SongRecognitionMatch(
            metadata = recognized,
            matchedTrack = bestMatch,
            searchQuery = searchQuery
        )
    }

    internal fun buildSearchQuery(rawTitle: String, rawArtist: String): String {
        val cleanTitle = cleanTitleForSearch(rawTitle)
        val cleanArtist = extractPrimaryArtist(rawArtist)
        return listOf(cleanTitle, cleanArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    internal fun scoreCandidate(recognized: RecognizedSongMetadata, candidate: Track): Float {
        if (!isPlayableCandidate(candidate)) return 0f

        val titleScore = similarityScore(
            normalizeText(cleanTitleForSearch(recognized.title)),
            normalizeText(cleanTitleForSearch(candidate.title))
        )

        val normRecArtist = normalizeText(recognized.artist)
        val candArtistSource = candidate.artists
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString(" ") { it.name }
            ?: candidate.artist
        val normCandArtist = normalizeText(candArtistSource)
        val artistScore = if (normRecArtist.isBlank() || normCandArtist.isBlank()) {
            0.15f
        } else {
            similarityScore(normRecArtist, normCandArtist)
        }

        var score = (titleScore * 0.52f) + (artistScore * 0.30f)

        score += when {
            candidate.trackType.equals("song", ignoreCase = true) || candidate.isAudioTypeConfirmed -> 0.18f
            candidate.trackType.equals("video", ignoreCase = true) -> 0.02f
            else -> 0f
        }

        val lowerRawRecTitle = recognized.title.lowercase(Locale.ROOT)
        val lowerRawCandTitle = candidate.title.lowercase(Locale.ROOT)
        val lowerRawCandArtist = candidate.artist.lowercase(Locale.ROOT)
        for (keyword in NOISE_PENALTY_KEYWORDS) {
            if (!lowerRawRecTitle.contains(keyword) &&
                (lowerRawCandTitle.contains(keyword) || lowerRawCandArtist.contains(keyword))
            ) {
                score -= 0.28f
                break
            }
        }

        return score.coerceIn(0f, 1f)
    }

    private fun albumMatchScore(recognized: RecognizedSongMetadata, candidate: Track): Float {
        val normRecAlbum = normalizeText(recognized.album.orEmpty())
        val normCandAlbum = normalizeText(candidate.album.orEmpty())
        if (normRecAlbum.isBlank() || normCandAlbum.isBlank()) return 0f
        return similarityScore(normRecAlbum, normCandAlbum)
    }

    private fun isPlayableCandidate(track: Track): Boolean {
        if (track.id.isBlank()) return false
        val type = track.trackType?.lowercase(Locale.ROOT) ?: return true
        return type in PLAYABLE_TRACK_TYPES
    }

    private fun cleanTitleForSearch(raw: String): String {
        var current = raw.trim()
        repeat(3) {
            val updated = FEATURE_SUFFIX_REGEX.replace(current, "").trim()
            if (updated == current || updated.isBlank()) return current
            current = updated
        }
        return current
    }

    private fun extractPrimaryArtist(rawArtist: String): String =
        rawArtist
            .split(Regex("""\s*(?:,|&|feat\.?|ft\.?|x)\s*""", RegexOption.IGNORE_CASE), limit = 2)
            .firstOrNull()
            ?.trim()
            ?: rawArtist.trim()

    private fun normalizeText(value: String): String =
        NON_ALPHANUMERIC_REGEX.replace(value.lowercase(Locale.ROOT), " ")
            .let { WHITESPACE_REGEX.replace(it, " ") }
            .trim()

    private fun similarityScore(expected: String, actual: String): Float {
        if (expected.isBlank() || actual.isBlank()) return 0f
        if (expected == actual) return 1f
        if (actual.contains(expected) || expected.contains(actual)) {
            val shorter = minOf(expected.length, actual.length).toFloat()
            val longer = maxOf(expected.length, actual.length).toFloat()
            return (0.72f + 0.25f * (shorter / longer)).coerceAtMost(0.97f)
        }
        val expectedTokens = expected.split(' ').filter { it.isNotBlank() }.toSet()
        val actualTokens = actual.split(' ').filter { it.isNotBlank() }.toSet()
        if (expectedTokens.isEmpty() || actualTokens.isEmpty()) return 0f

        val intersection = expectedTokens.count { it in actualTokens }.toFloat()
        val expectedRecall = intersection / expectedTokens.size
        val jaccard = intersection / (expectedTokens + actualTokens).size
        return (expectedRecall * 0.65f + jaccard * 0.35f).coerceIn(0f, 1f)
    }
}

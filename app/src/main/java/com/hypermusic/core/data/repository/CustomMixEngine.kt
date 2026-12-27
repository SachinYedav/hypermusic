package com.hypermusic.core.data.repository

import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.normalizedArtistCredits
import kotlin.math.roundToInt

object CustomMixEngine {
    private const val MIN_DISCOVER_POOL = 5
    private val allowedTrackTypes = setOf(null, "song", "video")
    private val genericSubtitleTokens = setOf(
        "song", "video", "single", "ep", "album", "artist", "unknown artist", "music video"
    )
    private val artistSplitRegex = Regex("""\s*(?:,|&|\bfeat\.?\b|\bft\.?\b|\bwith\b|\bx\b)\s*""", RegexOption.IGNORE_CASE)
    private val segmentSplitRegex = Regex("""\s*[•·]\s*""")
    private val durationTokenRegex = Regex("""^\d+:\d{2}(?::\d{2})?$""")
    private val yearTokenRegex = Regex("""^(19|20)\d{2}$""")
    private val whitespaceRegex = Regex("""\s+""")

    private data class CandidateMeta(
        val track: Track,
        val originalIndex: Int,
        val isSeedArtist: Boolean,
        val isKnownTrack: Boolean,
        val isLiked: Boolean,
        val isKnownArtist: Boolean,
        val leadArtistKey: String?,
        val tier: Int
    )

    fun defaultMixTitle(seeds: List<MixSeed>): String {
        val titles = seeds.asSequence()
            .map { it.title.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .take(4)
            .toList()
        return when (titles.size) {
            0 -> "Custom Mix"
            1 -> "${titles[0]} Mix"
            2 -> "${titles[0]} & ${titles[1]}"
            else -> "${titles.dropLast(1).joinToString(", ")} & ${titles.last()}"
        }
    }

    fun mergeAvailableChips(chipLists: List<List<RadioChip>>): List<RadioChip> {
        val merged = LinkedHashMap<String, RadioChip>()
        for (list in chipLists) {
            for (chip in list) {
                val trimmed = chip.title.trim()
                val key = normalizeKey(trimmed)
                if (key.isEmpty() || key == "all") continue
                val existing = merged[key]
                if (existing == null) {
                    merged[key] = chip.copy(title = trimmed, selected = false)
                } else if (existing.endpoint == null && chip.endpoint != null) {
                    merged[key] = chip.copy(title = existing.title, selected = false)
                }
            }
        }
        return merged.values.toList()
    }

    /** Ranks tracks matching more selected chip pools first, then interleaves remaining tracks round-robin. */
    fun mergeMultiChipCandidates(chipTrackLists: List<List<Track>>): List<Track> {
        val nonEmpty = chipTrackLists.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return emptyList()
        if (nonEmpty.size == 1) return nonEmpty.first().distinctBy { it.id }

        val matchCounts = mutableMapOf<String, Int>()
        val roundRobin = mutableListOf<Track>()
        val seen = mutableSetOf<String>()

        for (list in nonEmpty) {
            val perChipSeen = mutableSetOf<String>()
            for (track in list) {
                if (perChipSeen.add(track.id)) {
                    matchCounts[track.id] = matchCounts.getOrDefault(track.id, 0) + 1
                }
            }
        }

        val maxLen = nonEmpty.maxOf { it.size }
        for (i in 0 until maxLen) {
            for (list in nonEmpty) {
                if (i < list.size) {
                    val track = list[i]
                    if (seen.add(track.id)) {
                        roundRobin.add(track)
                    }
                }
            }
        }

        return roundRobin.sortedByDescending { matchCounts.getOrDefault(it.id, 1) }
    }

    fun rankAndFilterTracks(
        candidates: List<Track>,
        seeds: List<MixSeed>,
        variety: MixVariety,
        discovery: MixDiscovery,
        knownTrackIds: Set<String>,
        likedTrackIds: Set<String>,
        knownArtistKeys: Set<String>,
        allowExplicit: Boolean,
        targetCount: Int = 35
    ): List<Track> {
        if (targetCount <= 0 || candidates.isEmpty()) return emptyList()

        val filtered = candidates.asSequence()
            .filter {
                TasteProfileScorer.isMusicSeedCandidate(it) &&
                    it.trackType in allowedTrackTypes &&
                    (allowExplicit || !it.isExplicitContent)
            }
            .distinctBy { it.id }
            .toList()
        if (filtered.isEmpty()) return emptyList()

        val (seedArtistIds, seedArtistNames) = extractSeedArtistKeys(seeds)
        val normalizedKnownArtists = knownArtistKeys.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .flatMap { sequenceOf(it, normalizeKey(it)) }
            .filter { it.isNotEmpty() }
            .toSet()

        val allKnownTrackIds = knownTrackIds + likedTrackIds

        // Avoid returning an empty/tiny unplayable Discover mix when almost every candidate is already known.
        val effectiveTracks = if (discovery == MixDiscovery.DISCOVER) {
            val unknown = filtered.filterNot { it.id in allKnownTrackIds }
            if (unknown.size >= MIN_DISCOVER_POOL) {
                unknown
            } else {
                val knownFallback = filtered
                    .filter { it.id in allKnownTrackIds }
                    .sortedBy { if (it.id in likedTrackIds) 1 else 0 }
                unknown + knownFallback
            }
        } else {
            filtered
        }

        val metas = effectiveTracks.mapIndexed { index, track ->
            val artistIds = trackArtistIds(track)
            val artistNames = trackArtistNames(track)
            val isSeed = (seedArtistIds.isNotEmpty() && artistIds.any { it in seedArtistIds }) ||
                (seedArtistNames.isNotEmpty() && artistNames.any { it in seedArtistNames })
            val isLiked = track.id in likedTrackIds
            val isKnownTrack = isLiked || track.id in knownTrackIds
            val isKnownArtist = normalizedKnownArtists.isNotEmpty() &&
                (artistIds.any { it in normalizedKnownArtists || normalizeKey(it) in normalizedKnownArtists } ||
                    artistNames.any { it in normalizedKnownArtists })
            val tier = when (discovery) {
                MixDiscovery.FAMILIAR -> when {
                    isLiked -> 0
                    isKnownTrack -> 1
                    isKnownArtist -> 2
                    else -> 3
                }
                MixDiscovery.BLEND -> when {
                    isLiked -> 0
                    isKnownTrack -> 1
                    isKnownArtist -> 2
                    else -> 3
                }
                MixDiscovery.DISCOVER -> when {
                    !isKnownTrack && !isKnownArtist -> 0
                    !isKnownTrack -> 1
                    !isLiked -> 2
                    else -> 3
                }
            }
            CandidateMeta(
                track = track,
                originalIndex = index,
                isSeedArtist = isSeed,
                isKnownTrack = isKnownTrack,
                isLiked = isLiked,
                isKnownArtist = isKnownArtist,
                leadArtistKey = leadArtistKey(track, artistIds, artistNames),
                tier = tier
            )
        }

        val sortedPool = metas.sortedWith(
            compareBy<CandidateMeta> { it.tier }.thenBy { it.originalIndex }
        ).toMutableList()

        val (seedRatio, maxPerArtist) = when (variety) {
            MixVariety.LOW -> 0.70 to 6
            MixVariety.MEDIUM -> 0.45 to 3
            MixVariety.HIGH -> 0.25 to 1
        }
        val hasSeeds = seedArtistIds.isNotEmpty() || seedArtistNames.isNotEmpty()
        val limit = minOf(targetCount, sortedPool.size)
        val desiredSeedCount = if (hasSeeds) (limit * seedRatio).roundToInt() else 0

        val selected = mutableListOf<CandidateMeta>()
        val artistCounts = mutableMapOf<String, Int>()
        var seedSelected = 0
        var knownSelected = 0
        var unknownSelected = 0
        var lastArtistKey: String? = null

        fun pickNext(enforceArtistCap: Boolean): CandidateMeta? {
            if (sortedPool.isEmpty()) return null
            val slot = selected.size
            val wantSeed = hasSeeds &&
                seedSelected < desiredSeedCount &&
                seedSelected.toDouble() < (slot + 1) * seedRatio
            val wantKnown: Boolean? = if (discovery == MixDiscovery.BLEND) {
                knownSelected <= unknownSelected
            } else {
                null
            }

            fun findMatch(
                matchSeed: Boolean?,
                matchKnown: Boolean?,
                avoidRepeat: Boolean
            ): Int {
                for (i in sortedPool.indices) {
                    val item = sortedPool[i]
                    val key = item.leadArtistKey
                    if (enforceArtistCap && key != null && artistCounts.getOrDefault(key, 0) >= maxPerArtist) {
                        continue
                    }
                    if (avoidRepeat && key != null && key == lastArtistKey) continue
                    if (matchSeed != null && item.isSeedArtist != matchSeed) continue
                    if (matchKnown != null && item.isKnownTrack != matchKnown) continue
                    return i
                }
                return -1
            }

            val preferences: List<Pair<Boolean?, Boolean?>> = when {
                wantKnown != null && hasSeeds -> listOf(
                    wantSeed to wantKnown,
                    wantSeed to !wantKnown,
                    !wantSeed to wantKnown,
                    !wantSeed to !wantKnown
                )
                wantKnown != null -> listOf(
                    null to wantKnown,
                    null to !wantKnown
                )
                hasSeeds -> listOf(
                    wantSeed to null,
                    !wantSeed to null
                )
                else -> listOf(null to null)
            }

            for ((mSeed, mKnown) in preferences) {
                val idx = findMatch(mSeed, mKnown, avoidRepeat = true)
                if (idx >= 0) return sortedPool.removeAt(idx)
            }
            for ((mSeed, mKnown) in preferences) {
                val idx = findMatch(mSeed, mKnown, avoidRepeat = false)
                if (idx >= 0) return sortedPool.removeAt(idx)
            }
            return null
        }

        // Pass 1 enforces the variety artist cap; Pass 2 fills remaining slots round-robin only if needed.
        while (selected.size < limit) {
            val next = pickNext(enforceArtistCap = true) ?: break
            selected.add(next)
            next.leadArtistKey?.let { artistCounts[it] = artistCounts.getOrDefault(it, 0) + 1 }
            lastArtistKey = next.leadArtistKey
            if (next.isSeedArtist) seedSelected++
            if (next.isKnownTrack) knownSelected++ else unknownSelected++
        }

        while (selected.size < limit) {
            val next = pickNext(enforceArtistCap = false) ?: break
            selected.add(next)
            next.leadArtistKey?.let { artistCounts[it] = artistCounts.getOrDefault(it, 0) + 1 }
            lastArtistKey = next.leadArtistKey
            if (next.isSeedArtist) seedSelected++
            if (next.isKnownTrack) knownSelected++ else unknownSelected++
        }

        return selected.map { it.track }
    }

    internal fun extractArtistTokens(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val segments = raw.split(segmentSplitRegex)
            .map { it.trim() }
            .filter { seg ->
                if (seg.isEmpty()) return@filter false
                val lower = seg.lowercase()
                lower !in genericSubtitleTokens &&
                    !durationTokenRegex.matches(seg) &&
                    !yearTokenRegex.matches(seg) &&
                    !lower.endsWith(" views") &&
                    !lower.endsWith(" plays")
            }
        if (segments.isEmpty()) return emptyList()
        return segments.asSequence()
            .flatMap { it.split(artistSplitRegex).asSequence() }
            .map(::normalizeKey)
            .filter { it.length >= 2 && it !in genericSubtitleTokens }
            .distinct()
            .toList()
    }

    private fun extractSeedArtistKeys(seeds: List<MixSeed>): Pair<Set<String>, Set<String>> {
        val ids = mutableSetOf<String>()
        val names = mutableSetOf<String>()
        for (seed in seeds) {
            if (seed.type.equals("artist", ignoreCase = true)) {
                val id = seed.id.trim()
                if (id.isNotEmpty()) ids.add(id)
                val name = normalizeKey(seed.title)
                if (name.isNotEmpty()) names.add(name)
            } else {
                names.addAll(extractArtistTokens(seed.subtitle))
            }
        }
        return ids to names
    }

    private fun trackArtistIds(track: Track): List<String> =
        track.artists.normalizedArtistCredits()
            .filterNot { it.isUserProfile }
            .map { it.id.trim() }
            .filter { it.isNotEmpty() }

    private fun trackArtistNames(track: Track): List<String> {
        val structured = track.artists.normalizedArtistCredits()
            .filterNot { it.isUserProfile }
            .map { normalizeKey(it.name) }
            .filter { it.isNotEmpty() }
        val fallback = extractArtistTokens(track.artist)
        return (structured + fallback).distinct()
    }

    private fun leadArtistKey(
        track: Track,
        artistIds: List<String>,
        artistNames: List<String>
    ): String? {
        artistIds.firstOrNull()?.let { return "id:$it" }
        artistNames.firstOrNull()?.let { return "name:$it" }
        return track.artist.trim()
            .takeIf { it.isNotEmpty() && !it.equals("Unknown Artist", ignoreCase = true) }
            ?.let { "name:${normalizeKey(it)}" }
    }

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase().replace(whitespaceRegex, " ")
}

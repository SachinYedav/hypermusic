package com.hypermusic.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

const val CUSTOM_MIX_ID_PREFIX = "custom_mix:"
const val AUTO_MIX_ID_PREFIX = "home_mix:"
const val MAX_MIX_FILTERS = 3
private const val FILTER_LABEL_DELIMITER = "\n"

fun encodeMixFilterLabels(labels: List<String>): String? {
    val cleaned = labels.asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals("all", ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .take(MAX_MIX_FILTERS)
        .toList()
    return cleaned.takeIf { it.isNotEmpty() }?.joinToString(FILTER_LABEL_DELIMITER)
}

fun decodeMixFilterLabels(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(FILTER_LABEL_DELIMITER)
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals("all", ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .take(MAX_MIX_FILTERS)
        .toList()
}

@Serializable
enum class MixVariety { LOW, MEDIUM, HIGH }

@Serializable
enum class MixDiscovery { FAMILIAR, BLEND, DISCOVER }

@Serializable
data class MixSeed(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val type: String
)

@Immutable
data class AutoMixSnapshot(
    val seedTrackId: String,
    val title: String,
    val subtitle: String,
    val seeds: List<MixSeed>,
    val artworkUrl: String?,
    val tracks: List<Track>
)

@Immutable
data class CustomMix(
    val mixId: String,
    val title: String,
    val seeds: List<MixSeed>,
    val variety: MixVariety,
    val discovery: MixDiscovery,
    val selectedFilterLabel: String?,
    val artworkUrls: List<String>,
    val tracks: List<Track>,
    val createdAt: Long,
    val updatedAt: Long
) {
    val selectedFilterLabels: List<String>
        get() = decodeMixFilterLabels(selectedFilterLabel)
}

package com.hypermusic.core.player

import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.canStartMusicMix
import kotlinx.serialization.Serializable

@Serializable
data class SavedRadioStation(
    val endpoint: RadioEndpoint,
    val tuning: RadioEndpoint? = null,
    val cursor: String? = null,
    val opened: Boolean = false
)

internal class RadioStation(
    val endpoint: RadioEndpoint,
    val intentional: Boolean,
    var tuning: RadioEndpoint? = null
) {
    var title: String? = null
    var chips: List<RadioChip> = emptyList()
    var cursor: String? = null
    var opened = false
    var emptyPages = 0
    var failed = false
    var failedTuning: RadioEndpoint? = null
    val consumedCursors = linkedSetOf<String>()
    val dismissed = linkedSetOf<String>()

    fun accepts(
        generation: Long, currentGeneration: Long, current: RadioStation?, requestedCursor: String?,
        retune: Boolean, autoplay: Boolean, repeatOff: Boolean
    ): Boolean = this === current && generation == currentGeneration && repeatOff &&
        (intentional || autoplay) && (retune || requestedCursor == cursor)

    fun advance(requested: String?, next: String?, added: Int) {
        opened = true
        requested?.let { remember(consumedCursors, it) }
        emptyPages = if (added == 0) emptyPages + 1 else 0
        cursor = next?.takeIf { it !in consumedCursors && emptyPages < 3 }
    }

    fun candidates(
        tracks: List<Track>, live: Collection<Track>, replacing: Set<String>, eligible: (Track) -> Boolean
    ): List<Track> {
        val seen = live.filterNot { it.queueEntryId in replacing }.mapTo(mutableSetOf()) { it.id }
        return tracks.filter { eligible(it) && it.id !in dismissed && seen.add(it.id) }
    }

    fun dismiss(id: String) = remember(dismissed, id)

    private fun remember(values: MutableSet<String>, value: String) {
        values.add(value)
        if (values.size > 512) values.remove(values.first())
    }
}

internal fun startMixBatch(seed: Track?, tracks: List<Track>, eligible: (Track) -> Boolean): List<Track> =
    (listOfNotNull(seed) + tracks).filter { eligible(it) && it.canStartMusicMix() }.distinctBy { it.id }

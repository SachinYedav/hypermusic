package com.hypermusic.core.data.repository

import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomMixEngineTest {

    private fun track(
        id: String,
        artistId: String,
        artistName: String,
        type: String? = "song",
        explicit: Boolean = false
    ) = Track(
        id = id,
        title = "Track $id",
        artist = artistName,
        trackType = type,
        isExplicitContent = explicit,
        artists = listOf(ArtistInfo(artistId, artistName))
    )

    private fun artistSeed(id: String, name: String) = MixSeed(
        id = id,
        title = name,
        subtitle = "Artist",
        type = "artist"
    )

    private fun songSeed(id: String, title: String, subtitle: String) = MixSeed(
        id = id,
        title = title,
        subtitle = subtitle,
        type = "song"
    )

    @Test
    fun defaultMixTitleFormatsZeroOneTwoManyAndCapsAtFour() {
        assertEquals("Custom Mix", CustomMixEngine.defaultMixTitle(emptyList()))
        assertEquals("Daft Punk Mix", CustomMixEngine.defaultMixTitle(listOf(artistSeed("UC1", "Daft Punk"))))
        assertEquals(
            "Daft Punk & Justice",
            CustomMixEngine.defaultMixTitle(listOf(artistSeed("UC1", "Daft Punk"), artistSeed("UC2", "Justice")))
        )
        assertEquals(
            "A, B, C & D",
            CustomMixEngine.defaultMixTitle(
                listOf("A", "B", "C", "D", "E").mapIndexed { idx, name -> artistSeed("UC$idx", name) }
            )
        )
        assertEquals(
            "Daft Punk Mix",
            CustomMixEngine.defaultMixTitle(listOf(artistSeed("UC1", "Daft Punk"), artistSeed("UC1", "daft punk")))
        )
    }

    @Test
    fun mergeAvailableChipsDedupesCaseInsensitiveExcludesAllAndBlankAndPrefersEndpoint() {
        val chillEp = RadioEndpoint(videoId = "v1", playlistId = "RDAMVMv1", params = "CHILL")
        val focusEp = RadioEndpoint(videoId = "v2", playlistId = "RDAMVMv2", params = "FOCUS")
        val merged = CustomMixEngine.mergeAvailableChips(
            listOf(
                listOf(
                    RadioChip("All", null, true),
                    RadioChip("  ", focusEp, false),
                    RadioChip("Chill", null, false),
                    RadioChip("Focus", focusEp, false)
                ),
                listOf(
                    RadioChip("chill ", chillEp, true),
                    RadioChip("Workout", RadioEndpoint("v3", "RDAMVMv3", "WORKOUT"), false),
                    RadioChip("ALL", chillEp, false)
                )
            )
        )

        assertEquals(listOf("Chill", "Focus", "Workout"), merged.map { it.title })
        assertEquals(chillEp, merged.first().endpoint)
        assertTrue(merged.none { it.selected })
    }

    @Test
    fun varietyLowMediumAndHighControlSeedArtistRatioAndCaps() {
        val seeds = listOf(
            artistSeed("UC_S1", "Seed One"),
            artistSeed("UC_S2", "Seed Two"),
            artistSeed("UC_S3", "Seed Three")
        )
        val candidates = buildList {
            for (s in 1..3) {
                for (i in 1..6) {
                    add(track("s${s}_$i", "UC_S$s", "Seed $s"))
                }
            }
            for (o in 1..20) {
                add(track("o_${o}_1", "UC_O$o", "Other $o"))
                add(track("o_${o}_2", "UC_O$o", "Other $o"))
            }
        }

        val low = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = seeds,
            variety = MixVariety.LOW,
            discovery = MixDiscovery.BLEND,
            knownTrackIds = emptySet(),
            likedTrackIds = emptySet(),
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 20
        )
        val medium = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = seeds,
            variety = MixVariety.MEDIUM,
            discovery = MixDiscovery.BLEND,
            knownTrackIds = emptySet(),
            likedTrackIds = emptySet(),
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 20
        )
        val high = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = seeds,
            variety = MixVariety.HIGH,
            discovery = MixDiscovery.BLEND,
            knownTrackIds = emptySet(),
            likedTrackIds = emptySet(),
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 20
        )

        val seedIds = setOf("UC_S1", "UC_S2", "UC_S3")
        val lowSeedCount = low.count { it.artists?.firstOrNull()?.id in seedIds }
        val medSeedCount = medium.count { it.artists?.firstOrNull()?.id in seedIds }
        val highSeedCount = high.count { it.artists?.firstOrNull()?.id in seedIds }

        assertEquals(14, lowSeedCount)
        assertTrue(low.groupBy { it.artists!!.first().id }.values.all { it.size <= 6 })

        assertEquals(9, medSeedCount)
        assertTrue(medium.groupBy { it.artists!!.first().id }.values.all { it.size <= 3 })

        assertTrue(highSeedCount <= 3)
        assertTrue(high.groupBy { it.artists!!.first().id }.values.all { it.size == 1 })
    }

    @Test
    fun songSeedMatchesArtistTokensFromSubtitle() {
        val seeds = listOf(songSeed("seed_song", "Midnight City", "Song • M83 • 4:03"))
        val candidates = listOf(
            track("m1", "UC_M83", "M83"),
            track("m2", "UC_M83", "M83"),
            track("o1", "UC_O1", "Other One"),
            track("o2", "UC_O2", "Other Two")
        )

        val ranked = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = seeds,
            variety = MixVariety.LOW,
            discovery = MixDiscovery.FAMILIAR,
            knownTrackIds = emptySet(),
            likedTrackIds = emptySet(),
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 3
        )

        val m83Count = ranked.count { it.artist == "M83" }
        assertEquals(2, m83Count)
    }

    @Test
    fun discoveryModesRankFamiliarBlendAndDiscoverCorrectly() {
        val candidates = (1..12).map { i ->
            track("t$i", "UC_$i", "Artist $i")
        }
        val liked = setOf("t9", "t10")
        val known = setOf("t11", "t12")

        val familiar = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = emptyList(),
            variety = MixVariety.MEDIUM,
            discovery = MixDiscovery.FAMILIAR,
            knownTrackIds = known,
            likedTrackIds = liked,
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 8
        )
        assertEquals(listOf("t9", "t10", "t11", "t12"), familiar.take(4).map { it.id })

        val blend = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = emptyList(),
            variety = MixVariety.MEDIUM,
            discovery = MixDiscovery.BLEND,
            knownTrackIds = known,
            likedTrackIds = liked,
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 8
        )
        val allKnown = liked + known
        assertEquals(4, blend.count { it.id in allKnown })
        assertEquals(4, blend.count { it.id !in allKnown })
        assertTrue(blend[0].id in allKnown)
        assertFalse(blend[1].id in allKnown)

        val discover = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = emptyList(),
            variety = MixVariety.MEDIUM,
            discovery = MixDiscovery.DISCOVER,
            knownTrackIds = known,
            likedTrackIds = liked,
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 8
        )
        assertTrue(discover.none { it.id in allKnown })
        assertEquals(8, discover.size)
    }

    @Test
    fun discoverFallsBackOnlyWhenUnknownPoolIsBelowFiveTracks() {
        val candidates = (1..6).map { i -> track("t$i", "UC_$i", "Artist $i") }
        val known = setOf("t1", "t2", "t3")
        val liked = setOf("t4")

        val discover = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = emptyList(),
            variety = MixVariety.MEDIUM,
            discovery = MixDiscovery.DISCOVER,
            knownTrackIds = known,
            likedTrackIds = liked,
            knownArtistKeys = emptySet(),
            allowExplicit = true,
            targetCount = 6
        )

        assertEquals(6, discover.size)
        assertEquals(setOf("t5", "t6"), discover.take(2).map { it.id }.toSet())
        assertEquals("t4", discover.last().id)
    }

    @Test
    fun filtersExplicitDeduplicatesExcludesNonMusicAndHandlesEmptyPools() {
        val candidates = listOf(
            track("dup", "UC_1", "Artist 1"),
            track("dup", "UC_1", "Artist 1"),
            track("exp", "UC_2", "Artist 2", explicit = true),
            track("pod", "UC_3", "Show", type = "podcast_episode"),
            track("content://media/1", "UC_4", "Local"),
            track("ok", "UC_5", "Artist 5", type = "video")
        )

        val filtered = CustomMixEngine.rankAndFilterTracks(
            candidates = candidates,
            seeds = emptyList(),
            variety = MixVariety.MEDIUM,
            discovery = MixDiscovery.BLEND,
            knownTrackIds = emptySet(),
            likedTrackIds = emptySet(),
            knownArtistKeys = emptySet(),
            allowExplicit = false,
            targetCount = 10
        )

        assertEquals(listOf("dup", "ok"), filtered.map { it.id })
        assertTrue(
            CustomMixEngine.rankAndFilterTracks(
                candidates = emptyList(),
                seeds = emptyList(),
                variety = MixVariety.LOW,
                discovery = MixDiscovery.DISCOVER,
                knownTrackIds = emptySet(),
                likedTrackIds = emptySet(),
                knownArtistKeys = emptySet(),
                allowExplicit = true
            ).isEmpty()
        )
    }

    @Test
    fun mergeMultiChipCandidatesBoostsIntersectionAndInterleavesRoundRobin() {
        val shared = track("shared", "UC_S", "Shared Artist")
        val c1a = track("c1a", "UC_1", "Artist 1")
        val c1b = track("c1b", "UC_2", "Artist 2")
        val c2a = track("c2a", "UC_3", "Artist 3")
        val c2b = track("c2b", "UC_4", "Artist 4")

        val merged = CustomMixEngine.mergeMultiChipCandidates(
            listOf(
                listOf(c1a, shared, c1b),
                listOf(c2a, c2b, shared)
            )
        )

        assertEquals(listOf("shared", "c1a", "c2a", "c2b", "c1b"), merged.map { it.id })
    }

    @Test
    fun filterLabelCodecEncodesAndDecodesMultiSelectAndCapsAtMax() {
        val encoded = com.hypermusic.core.model.encodeMixFilterLabels(
            listOf("Chill", "  ", "All", "chill", "Deep cuts", "Upbeat", "Focus")
        )
        assertEquals(
            listOf("Chill", "Deep cuts", "Upbeat"),
            com.hypermusic.core.model.decodeMixFilterLabels(encoded)
        )
        assertEquals(listOf("Romance"), com.hypermusic.core.model.decodeMixFilterLabels("Romance"))
        assertTrue(com.hypermusic.core.model.decodeMixFilterLabels(null).isEmpty())
    }
}

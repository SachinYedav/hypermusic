package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.ArtistDao
import com.hypermusic.core.data.local.dao.CustomMixDao
import com.hypermusic.core.data.local.dao.HistoryDao
import com.hypermusic.core.data.local.dao.RecentCollectionDao
import com.hypermusic.core.data.local.dao.SpeedDialDao
import com.hypermusic.core.data.local.dao.TrackDao
import com.hypermusic.core.data.local.entity.CustomMixEntity
import com.hypermusic.core.data.mapper.toDomain
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.CUSTOM_MIX_ID_PREFIX
import com.hypermusic.core.model.CustomMix
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.RadioChip
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.RadioPage
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.encodeMixFilterLabels
import com.hypermusic.core.model.normalizedArtistCredits
import com.hypermusic.core.utils.Logger
import com.hypermusic.core.utils.MixArtworkGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CustomMixRepository(
    private val customMixDao: CustomMixDao,
    private val musicService: MusicService,
    private val discoveryRepository: DiscoveryRepository,
    private val trackDao: TrackDao,
    private val historyDao: HistoryDao,
    private val artistDao: ArtistDao,
    private val recentCollectionDao: RecentCollectionDao,
    private val preferencesManager: PreferencesManager,
    private val mixArtworkGenerator: MixArtworkGenerator,
    private val speedDialDao: SpeedDialDao? = null
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val seedTrackIdCache = ConcurrentHashMap<String, String>()
    private val artistTopTracksCache = ConcurrentHashMap<String, List<Track>>()
    private val radioPageCache = ConcurrentHashMap<String, RadioPage>()
    private val keyLocks = Array(64) { Mutex() }
    private val requestPermits = Semaphore(MAX_CONCURRENT_REQUESTS)
    private val mixWrites = Mutex()

    private data class LocalTasteSets(
        val knownTrackIds: Set<String>,
        val likedTrackIds: Set<String>,
        val knownArtistKeys: Set<String>
    )

    private data class ResolvedSeedData(
        val artistTracks: List<Track>,
        val basePage: RadioPage?
    )

    fun observeAllMixes(): Flow<List<CustomMix>> =
        customMixDao.observeAllMixes().map { entities -> entities.map { it.toDomain() } }

    fun observeMixById(mixId: String): Flow<CustomMix?> =
        customMixDao.observeMixById(mixId).map { it?.toDomain() }

    suspend fun getMixById(mixId: String): CustomMix? = withContext(Dispatchers.IO) {
        customMixDao.getMixById(mixId)?.toDomain()
    }

    suspend fun loadSuggestedSeeds(limit: Int = 24): List<MixSeed> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val locale = discoveryRepository.currentLocaleSnapshot()
        val allowExplicit = preferencesManager.userSettingsFlow.first().allowExplicitContent
        val nowMs = System.currentTimeMillis()

        val signals = historyDao.getTrackSignals(limit = 200).first()
            .map { it.toTrackSignal() }
            .filter { allowExplicit || !it.track.isExplicitContent }
        val likedTracks = trackDao.getLikedTracks().first()
            .map { it.toDomain() }
            .filter { allowExplicit || !it.isExplicitContent }
        val followedArtists = artistDao.getAllArtists().first()
        val recentCollections = recentCollectionDao.getRecentCollections(limit = 20).first()

        val artistSeeds = TasteProfileScorer.scoreArtistSeeds(
            signals = signals,
            followedArtists = followedArtists,
            recentCollections = recentCollections,
            nowMs = nowMs,
            limit = limit
        ).map { artist ->
            MixSeed(
                id = artist.id,
                title = artist.name,
                subtitle = "Artist",
                artworkUrl = artist.avatarUrl?.takeIf { it.isNotBlank() }
                    ?: musicService.peekCachedArtistAvatar(artist.id),
                type = "artist"
            )
        }

        val trackSeeds = TasteProfileScorer.scoreTrackSeeds(
            signals = signals,
            likedTracks = likedTracks,
            nowMs = nowMs,
            limit = limit
        ).map { scored ->
            MixSeed(
                id = scored.track.id,
                title = scored.track.title,
                subtitle = scored.track.artist.takeIf { it.isNotBlank() },
                artworkUrl = scored.track.artwork,
                type = if (scored.track.trackType == "video") "video" else "song"
            )
        }

        val merged = LinkedHashMap<String, MixSeed>()
        var ai = 0
        var ti = 0
        while (merged.size < limit && (ai < artistSeeds.size || ti < trackSeeds.size)) {
            if (ai < artistSeeds.size) {
                val seed = artistSeeds[ai++]
                merged.putIfAbsent("${seed.type}:${seed.id}", seed)
            }
            if (merged.size < limit && ti < trackSeeds.size) {
                val seed = trackSeeds[ti++]
                merged.putIfAbsent("${seed.type}:${seed.id}", seed)
            }
        }

        if (merged.size < MIN_SUGGESTED_SEEDS) {
            try {
                val shelves = musicService.getExplorePage(
                    browseId = "FEmusic_charts",
                    countryCode = locale.gl.takeIf { it.isNotBlank() }
                ).getOrThrow()
                for (shelf in shelves) {
                    if (merged.size >= limit) break
                    for (item in shelf.items) {
                        if (merged.size >= limit) break
                        val seed = item.toMixSeedOrNull(allowExplicit) ?: continue
                        merged.putIfAbsent("${seed.type}:${seed.id}", seed)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("CustomMixRepository", "Charts fallback for seed suggestions failed", e)
            }
        }

        merged.values.take(limit)
    }

    suspend fun searchSeeds(query: String): Result<List<MixSeed>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext Result.success(emptyList())
        val allowExplicit = preferencesManager.userSettingsFlow.first().allowExplicitContent
        try {
            val results = musicService.search(trimmed).getOrThrow()
            val seeds = LinkedHashMap<String, MixSeed>()
            for (item in results.tracks) {
                val seed = item.toMixSeedOrNull(allowExplicit) ?: continue
                seeds.putIfAbsent("${seed.type}:${seed.id}", seed)
                if (seeds.size >= MAX_SEARCH_SEEDS) break
            }
            Result.success(seeds.values.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAvailableFilterChips(seeds: List<MixSeed>): List<RadioChip> = withContext(Dispatchers.IO) {
        if (seeds.isEmpty()) return@withContext emptyList()
        val locale = discoveryRepository.currentLocaleSnapshot()
        val chipLists = coroutineScope {
            seeds.take(MAX_GENERATION_SEEDS).map { seed ->
                async {
                    val data = resolveSeedData(seed, locale.key)
                    data.basePage?.chips.orEmpty()
                }
            }.awaitAll()
        }
        CustomMixEngine.mergeAvailableChips(chipLists)
    }

    suspend fun previewMixTracks(
        seeds: List<MixSeed>,
        variety: MixVariety,
        discovery: MixDiscovery,
        selectedFilterLabels: List<String>
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        if (seeds.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Select at least one artist or song"))
        }
        try {
            val locale = discoveryRepository.currentLocaleSnapshot()
            val allowExplicit = preferencesManager.userSettingsFlow.first().allowExplicitContent
            val activeFilters = selectedFilterLabels.asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("all", ignoreCase = true) }
                .distinctBy { it.lowercase() }
                .take(com.hypermusic.core.model.MAX_MIX_FILTERS)
                .toList()

            val seedDataList = coroutineScope {
                seeds.take(MAX_GENERATION_SEEDS).map { seed ->
                    async { resolveSeedData(seed, locale.key) }
                }.awaitAll()
            }

            val perFilterTrackLists = mutableListOf<List<Track>>()
            val baseRadioCandidates = mutableListOf<Track>()
            val artistShelfCandidates = mutableListOf<Track>()

            if (activeFilters.isNotEmpty()) {
                val filterResults = coroutineScope {
                    activeFilters.map { filterLabel ->
                        async {
                            val chipPages = seedDataList.mapNotNull { data ->
                                val page = data.basePage ?: return@mapNotNull null
                                val chip = page.chips.orEmpty().firstOrNull {
                                    it.title.trim().equals(filterLabel, ignoreCase = true) && it.endpoint != null
                                } ?: return@mapNotNull null
                                async {
                                    val ep = chip.endpoint ?: return@async null
                                    val cacheKey = "${locale.key}|chip:${filterLabel.lowercase()}|${ep.videoId}|${ep.playlistId}|${ep.params}"
                                    getRadioPageCached(cacheKey, ep)
                                }
                            }.awaitAll()
                            chipPages.flatMap { it?.tracks.orEmpty() }
                        }
                    }.awaitAll()
                }
                for (list in filterResults) {
                    if (list.isNotEmpty()) perFilterTrackLists.add(list)
                }
            }

            for (data in seedDataList) {
                data.basePage?.let { baseRadioCandidates.addAll(it.tracks) }
                artistShelfCandidates.addAll(data.artistTracks)
            }

            // Favor server-filtered chip pools whenever real chips matched so selected filter params take effect.
            val candidates = if (perFilterTrackLists.isNotEmpty()) {
                CustomMixEngine.mergeMultiChipCandidates(perFilterTrackLists)
            } else {
                artistShelfCandidates + baseRadioCandidates
            }

            val tasteSets = loadLocalTasteSets()
            val ranked = CustomMixEngine.rankAndFilterTracks(
                candidates = candidates,
                seeds = seeds,
                variety = variety,
                discovery = discovery,
                knownTrackIds = tasteSets.knownTrackIds,
                likedTrackIds = tasteSets.likedTrackIds,
                knownArtistKeys = tasteSets.knownArtistKeys,
                allowExplicit = allowExplicit,
                targetCount = DEFAULT_MIX_TRACK_COUNT
            )

            if (ranked.isEmpty()) {
                Result.failure(IllegalStateException("Couldn't find tracks for this mix"))
            } else {
                Result.success(ranked)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createAndSaveMix(
        seeds: List<MixSeed>,
        variety: MixVariety,
        discovery: MixDiscovery,
        selectedFilterLabels: List<String>,
        customTitle: String? = null
    ): Result<CustomMix> = mixResult { withContext(Dispatchers.IO) {
        val tracks = previewMixTracks(seeds, variety, discovery, selectedFilterLabels)
            .getOrThrow()
        val now = System.currentTimeMillis()
        val mixId = UUID.randomUUID().toString()
        val title = customTitle?.trim()?.takeIf { it.isNotEmpty() } ?: CustomMixEngine.defaultMixTitle(seeds)
        val fallbackUrls = collectArtworkUrls(seeds, tracks)
        val generatedUri = mixArtworkGenerator.generateMixCover(
            mixId = mixId,
            candidateUrls = fallbackUrls,
            versionMs = now
        )
        val artworkUrls = listOfNotNull(generatedUri).ifEmpty { fallbackUrls }
        val entity = CustomMixEntity(
            mixId = mixId,
            title = title,
            seedsJson = json.encodeToString(seeds),
            variety = variety.name,
            discovery = discovery.name,
            selectedFilterLabel = encodeMixFilterLabels(selectedFilterLabels),
            artworkUrlsJson = json.encodeToString(artworkUrls),
            cachedTracksJson = json.encodeToString(tracks),
            createdAt = now,
            updatedAt = now
        )
        customMixDao.upsertMix(entity)
        entity.toDomain()
    } }

    suspend fun updateMix(
        mixId: String,
        title: String,
        seeds: List<MixSeed>,
        variety: MixVariety,
        discovery: MixDiscovery,
        selectedFilterLabels: List<String>,
        rebuildTracks: Boolean = true
    ): Result<CustomMix> = mixResult { withContext(Dispatchers.IO) { mixWrites.withLock {
        val existing = customMixDao.getMixById(mixId)
            ?: throw NoSuchElementException("Mix not found")
        val tracks = if (rebuildTracks) {
            previewMixTracks(seeds, variety, discovery, selectedFilterLabels)
                .getOrThrow()
        } else {
            decodeTracks(existing.cachedTracksJson)
        }
        val resolvedTitle = title.trim().takeIf { it.isNotEmpty() } ?: CustomMixEngine.defaultMixTitle(seeds)
        val updatedAt = System.currentTimeMillis()
        var generatedUri: String? = null
        val artworkUrls = if (rebuildTracks || decodeSeeds(existing.seedsJson) != seeds) {
            val fallbackUrls = collectArtworkUrls(seeds, tracks)
            generatedUri = mixArtworkGenerator.generateMixCover(
                mixId = mixId,
                candidateUrls = fallbackUrls,
                versionMs = updatedAt
            )
            listOfNotNull(generatedUri).ifEmpty { fallbackUrls }
        } else {
            decodeStringList(existing.artworkUrlsJson)
        }
        val updated = existing.copy(
            title = resolvedTitle,
            seedsJson = json.encodeToString(seeds),
            variety = variety.name,
            discovery = discovery.name,
            selectedFilterLabel = encodeMixFilterLabels(selectedFilterLabels),
            artworkUrlsJson = json.encodeToString(artworkUrls),
            cachedTracksJson = json.encodeToString(tracks),
            updatedAt = updatedAt
        )
        customMixDao.upsertMix(updated)
        generatedUri?.let { mixArtworkGenerator.removeStaleMixArtwork(mixId, it) }
        updated.toDomain()
    } } }

    suspend fun deleteMix(mixId: String) = withContext(Dispatchers.IO) {
        mixWrites.withLock {
            customMixDao.deleteMix(mixId)
            speedDialDao?.deleteById("$CUSTOM_MIX_ID_PREFIX$mixId")
            mixArtworkGenerator.deleteMixArtwork(mixId)
        }
    }

    private suspend fun resolveSeedData(seed: MixSeed, localeKey: String): ResolvedSeedData {
        val trackId: String?
        val artistTracks: List<Track>
        if (seed.type.equals("artist", ignoreCase = true)) {
            val cacheKey = "$localeKey|artist:${seed.id}"
            val cachedTrackId = seedTrackIdCache[cacheKey]
            val cachedArtistTracks = artistTopTracksCache[cacheKey]
            if (cachedTrackId != null && cachedArtistTracks != null) {
                trackId = cachedTrackId
                artistTracks = cachedArtistTracks
            } else {
                val resolved = keyMutex(cacheKey).withLock {
                    val againId = seedTrackIdCache[cacheKey]
                    val againTracks = artistTopTracksCache[cacheKey]
                    if (againId != null && againTracks != null) {
                        againId to againTracks
                    } else {
                        val profile = try {
                            requestPermits.withPermit { discoveryRepository.getArtistProfileCached(seed.id, seed.title) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logger.w("CustomMixRepository", "Failed to resolve artist seed ${seed.id}", e)
                            null
                        }
                        val tracks = extractPlayableTracksFromArtistShelves(profile?.shelves.orEmpty())
                        val topId = tracks.firstOrNull()?.id
                        if (topId != null) {
                            trimCacheIfNeeded(seedTrackIdCache)
                            trimCacheIfNeeded(artistTopTracksCache)
                            seedTrackIdCache[cacheKey] = topId
                            artistTopTracksCache[cacheKey] = tracks
                        }
                        topId to tracks
                    }
                }
                trackId = resolved.first
                artistTracks = resolved.second
            }
        } else {
            trackId = seed.id.takeIf { it.isNotBlank() }
            artistTracks = emptyList()
        }

        val basePage = trackId?.let { id ->
            getRadioPageCached("$localeKey|track:$id", RadioEndpoint.track(id))
        }
        return ResolvedSeedData(artistTracks = artistTracks, basePage = basePage)
    }

    private suspend fun getRadioPageCached(cacheKey: String, endpoint: RadioEndpoint): RadioPage? {
        radioPageCache[cacheKey]?.let { return it }
        return keyMutex(cacheKey).withLock {
            radioPageCache[cacheKey]?.let { return@withLock it }
            try {
                val page = requestPermits.withPermit { musicService.getRadioPage(endpoint).getOrThrow() }
                if (page.tracks.isNotEmpty() || !page.chips.isNullOrEmpty()) {
                    trimCacheIfNeeded(radioPageCache)
                    radioPageCache[cacheKey] = page
                }
                page
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w("CustomMixRepository", "Failed to fetch radio page for $cacheKey", e)
                null
            }
        }
    }

    private fun extractPlayableTracksFromArtistShelves(
        shelves: List<com.hypermusic.core.model.BrowseShelf>
    ): List<Track> {
        val songTracks = mutableListOf<Track>()
        val videoTracks = mutableListOf<Track>()
        for (shelf in shelves) {
            if (shelf.type == "artist_bio") continue
            for (item in shelf.items) {
                if (!TasteProfileScorer.isMusicSeedCandidate(item)) continue
                when (item.trackType) {
                    null, "song" -> songTracks.add(item)
                    "video" -> videoTracks.add(item)
                }
            }
        }
        return (songTracks + videoTracks).distinctBy { it.id }.take(15)
    }

    private suspend fun loadLocalTasteSets(): LocalTasteSets {
        val signalRows = historyDao.getTrackSignals(limit = 300).first()
        val likedEntities = trackDao.getLikedTracks().first()
        val followedArtists = artistDao.getAllArtists().first()

        val likedTrackIds = likedEntities.mapTo(mutableSetOf()) { it.id }
        val knownTrackIds = buildSet {
            addAll(likedTrackIds)
            signalRows.forEach { add(it.track.id) }
        }
        val knownArtistKeys = buildSet {
            followedArtists.forEach { artist ->
                if (artist.artistId.isNotBlank()) add(artist.artistId)
                if (artist.name.isNotBlank()) add(artist.name.trim().lowercase())
            }
            fun addTrackArtists(track: Track) {
                track.artists.normalizedArtistCredits().forEach { credit ->
                    if (!credit.isUserProfile) {
                        if (credit.id.isNotBlank()) add(credit.id)
                        if (credit.name.isNotBlank()) add(credit.name.trim().lowercase())
                    }
                }
                CustomMixEngine.extractArtistTokens(track.artist).forEach(::add)
            }
            signalRows.forEach { addTrackArtists(it.track.toDomain()) }
            likedEntities.forEach { addTrackArtists(it.toDomain()) }
        }
        return LocalTasteSets(
            knownTrackIds = knownTrackIds,
            likedTrackIds = likedTrackIds,
            knownArtistKeys = knownArtistKeys
        )
    }

    private fun Track.toMixSeedOrNull(allowExplicit: Boolean): MixSeed? {
        if (id.isBlank()) return null
        return when (trackType) {
            "artist" -> {
                if (id.startsWith("MPSP") || id.startsWith("MPP") || id.startsWith("MPED")) return null
                MixSeed(
                    id = id,
                    title = title,
                    subtitle = artist.takeIf { it.isNotBlank() } ?: "Artist",
                    artworkUrl = artwork,
                    type = "artist"
                )
            }
            null, "song", "video" -> {
                if (!TasteProfileScorer.isMusicSeedCandidate(this)) return null
                if (!allowExplicit && isExplicitContent) return null
                MixSeed(
                    id = id,
                    title = title,
                    subtitle = artist.takeIf { it.isNotBlank() },
                    artworkUrl = artwork,
                    type = if (trackType == "video") "video" else "song"
                )
            }
            else -> null
        }
    }

    private fun collectArtworkUrls(seeds: List<MixSeed>, tracks: List<Track>): List<String> =
        (seeds.asSequence().mapNotNull { seed ->
            seed.artworkUrl?.takeIf { it.isNotBlank() }
                ?: if (seed.type.equals("artist", ignoreCase = true)) {
                    musicService.peekCachedArtistAvatar(seed.id)
                } else {
                    null
                }
        } + tracks.asSequence().mapNotNull { it.artwork })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(3)
            .toList()

    private fun CustomMixEntity.toDomain(): CustomMix = CustomMix(
        mixId = mixId,
        title = title,
        seeds = decodeSeeds(seedsJson),
        variety = runCatching { MixVariety.valueOf(variety) }.getOrDefault(MixVariety.MEDIUM),
        discovery = runCatching { MixDiscovery.valueOf(discovery) }.getOrDefault(MixDiscovery.BLEND),
        selectedFilterLabel = selectedFilterLabel,
        artworkUrls = decodeStringList(artworkUrlsJson),
        tracks = decodeTracks(cachedTracksJson),
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    private fun decodeSeeds(raw: String): List<MixSeed> =
        runCatching { json.decodeFromString<List<MixSeed>>(raw) }.getOrDefault(emptyList())

    private fun decodeStringList(raw: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

    private fun decodeTracks(raw: String): List<Track> =
        runCatching { json.decodeFromString<List<Track>>(raw) }.getOrDefault(emptyList())

    private fun keyMutex(key: String): Mutex = keyLocks[(key.hashCode() and Int.MAX_VALUE) % keyLocks.size]

    private suspend fun <T> mixResult(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun <V> trimCacheIfNeeded(cache: ConcurrentHashMap<String, V>) {
        if (cache.size > MAX_CACHE_ENTRIES) {
            cache.clear()
        }
    }

    companion object {
        private const val MIN_SUGGESTED_SEEDS = 6
        private const val MAX_SEARCH_SEEDS = 24
        private const val MAX_GENERATION_SEEDS = 5
        private const val MAX_CONCURRENT_REQUESTS = 4
        private const val DEFAULT_MIX_TRACK_COUNT = 50
        private const val MAX_CACHE_ENTRIES = 128
    }
}

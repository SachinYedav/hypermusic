package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.DiscoveryCacheDao
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.DiscoveryCacheEntity
import com.hypermusic.core.data.local.entity.RecentCollectionEntity
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.ArtistDetails
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.UserSettings
import com.hypermusic.core.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Home and the player share discovery results for the same language, region and explicit-content setting. */
class DiscoveryRepository private constructor(
    private val musicService: MusicService,
    private val cacheDao: DiscoveryCacheDao,
    private val localeSnapshotProvider: suspend () -> LocaleSnapshot,
    private val logWarning: (String, Throwable) -> Unit = { message, error -> Logger.w(message, error) }
) {
    constructor(
        musicService: MusicService,
        cacheDao: DiscoveryCacheDao,
        preferencesManager: PreferencesManager
    ) : this(
        musicService = musicService,
        cacheDao = cacheDao,
        localeSnapshotProvider = { resolveLocaleSnapshot(preferencesManager) }
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val cacheWriteMutex = Mutex()
    private val keyLocks = ConcurrentHashMap<String, Mutex>()
    private val _generationFlow = MutableStateFlow(0L)
    val generationFlow: StateFlow<Long> = _generationFlow.asStateFlow()

    val generation: Long get() = _generationFlow.value

    @Serializable
    private data class CachedArtistPayload(
        val title: String,
        val subtitle: String,
        val artworkUrl: String,
        val shelves: List<BrowseShelf>
    )

    data class LocaleSnapshot(
        val hl: String,
        val gl: String,
        val allowExplicit: Boolean
    ) {
        val key: String get() = "$hl|$gl|$allowExplicit"
    }

    suspend fun currentLocaleSnapshot(): LocaleSnapshot = localeSnapshotProvider()

    suspend fun getTrackRelated(trackId: String, force: Boolean = false): List<BrowseShelf> =
        withContext(Dispatchers.IO) {
            val requestGeneration = _generationFlow.value
            val locale = currentLocaleSnapshot()
            val key = trackCacheKey(trackId, locale)
            keyMutex(key).withLock {
                val now = System.currentTimeMillis()
                if (!force) {
                    val cached = readValidEntry(key, locale.key, now)
                    if (cached != null) {
                        if (cached.isFailure) return@withLock emptyList()
                        decodeShelves(cached.payloadJson)?.let { return@withLock it }
                    }
                }
                try {
                    val shelves = musicService.getRelated(trackId).getOrThrow()
                    val filtered = filterShelvesByExplicit(shelves, locale.allowExplicit)
                    persistEntrySafely(
                        cacheKey = key,
                        seedId = trackId,
                        seedType = SEED_TRACK,
                        seedTitle = "",
                        localeKey = locale.key,
                        payloadJson = json.encodeToString(filtered),
                        isFailure = filtered.isEmpty(),
                        expectedGeneration = requestGeneration
                    )
                    filtered
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    writeFailureCooldown(key, trackId, SEED_TRACK, locale.key, requestGeneration)
                    throw e
                }
            }
        }

    suspend fun getArtistProfileCached(
        artistId: String,
        artistName: String = "",
        force: Boolean = false
    ): ArtistDetails? = withContext(Dispatchers.IO) {
        val requestGeneration = _generationFlow.value
        val locale = currentLocaleSnapshot()
        val key = artistCacheKey(artistId, locale)
        keyMutex(key).withLock {
            val now = System.currentTimeMillis()
            if (!force) {
                val cached = readValidEntry(key, locale.key, now)
                if (cached != null) {
                    if (cached.isFailure) return@withLock null
                    decodeArtistPayload(cached.payloadJson)?.let { payload ->
                        return@withLock ArtistDetails(
                            title = payload.title,
                            subtitle = payload.subtitle,
                            artworkUrl = payload.artworkUrl,
                            shelves = payload.shelves
                        )
                    }
                }
            }
            try {
                val profile = musicService.getArtistProfile(artistId).getOrThrow()
                val trimmedShelves = filterShelvesByExplicit(profile.shelves, locale.allowExplicit)
                    .filter { it.type != "artist_bio" && it.items.isNotEmpty() }
                val payload = CachedArtistPayload(
                    title = profile.title,
                    subtitle = profile.subtitle,
                    artworkUrl = profile.artworkUrl,
                    shelves = trimmedShelves
                )
                persistEntrySafely(
                    cacheKey = key,
                    seedId = artistId,
                    seedType = SEED_ARTIST,
                    seedTitle = artistName.ifBlank { profile.title },
                    localeKey = locale.key,
                    payloadJson = json.encodeToString(payload),
                    isFailure = trimmedShelves.isEmpty(),
                    expectedGeneration = requestGeneration
                )
                ArtistDetails(
                    title = payload.title,
                    subtitle = payload.subtitle,
                    artworkUrl = payload.artworkUrl,
                    shelves = trimmedShelves,
                    description = profile.description,
                    descriptionRuns = profile.descriptionRuns
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                writeFailureCooldown(key, artistId, SEED_ARTIST, locale.key, requestGeneration)
                throw e
            }
        }
    }

    private sealed interface CachedLookup {
        data object Miss : CachedLookup
        data object Skip : CachedLookup
        data class Hit(val shelf: BrowseShelf) : CachedLookup
    }

    suspend fun loadCachedHomeDiscoveryShelves(
        trackSignals: List<TrackSignal>,
        likedTracks: List<Track>,
        followedArtists: List<ArtistEntity>,
        recentCollections: List<RecentCollectionEntity>,
        playAgainIds: Set<String>,
        precomputedTrackSeeds: List<ScoredTrackSeed>? = null,
        precomputedArtistSeeds: List<ScoredArtistSeed>? = null
    ): List<BrowseShelf> = withContext(Dispatchers.IO) {
        val requestGeneration = _generationFlow.value
        val now = System.currentTimeMillis()
        val locale = currentLocaleSnapshot()
        val trackSeeds = precomputedTrackSeeds
            ?: TasteProfileScorer.scoreTrackSeeds(trackSignals, likedTracks, now, limit = 8)
        val artistSeeds = precomputedArtistSeeds
            ?: TasteProfileScorer.scoreArtistSeeds(
                signals = trackSignals,
                followedArtists = followedArtists,
                recentCollections = recentCollections,
                nowMs = now,
                limit = 8
            )

        val trackShelf = pickCachedTrackShelf(trackSeeds, locale, now, playAgainIds)
        val primaryArtistShelf = pickCachedArtistShelf(
            seeds = artistSeeds,
            locale = locale,
            now = now,
            preferPlaylists = false,
            shelfIdPrefix = "home_seed_artist_primary"
        )
        val usedPrimaryId = primaryArtistShelf?.id?.substringAfter(":")?.takeIf { it.isNotBlank() }
        val secondaryArtistShelf = pickCachedArtistShelf(
            seeds = artistSeeds,
            locale = locale,
            now = now,
            excludedArtistIds = setOfNotNull(usedPrimaryId),
            preferPlaylists = !isMostlyPlaylists(primaryArtistShelf),
            shelfIdPrefix = "home_seed_artist_secondary"
        )
        if (_generationFlow.value != requestGeneration) emptyList()
        else listOfNotNull(trackShelf, primaryArtistShelf, secondaryArtistShelf)
    }

    suspend fun refreshHomeDiscoveryShelves(
        trackSignals: List<TrackSignal>,
        likedTracks: List<Track>,
        followedArtists: List<ArtistEntity>,
        recentCollections: List<RecentCollectionEntity>,
        playAgainIds: Set<String>,
        force: Boolean = false,
        precomputedTrackSeeds: List<ScoredTrackSeed>? = null,
        precomputedArtistSeeds: List<ScoredArtistSeed>? = null
    ): List<BrowseShelf> = withContext(Dispatchers.IO) {
        val requestGeneration = _generationFlow.value
        val now = System.currentTimeMillis()
        val locale = currentLocaleSnapshot()
        val trackSeeds = precomputedTrackSeeds
            ?: TasteProfileScorer.scoreTrackSeeds(trackSignals, likedTracks, now, limit = 8)
        val artistSeeds = precomputedArtistSeeds
            ?: TasteProfileScorer.scoreArtistSeeds(
                signals = trackSignals,
                followedArtists = followedArtists,
                recentCollections = recentCollections,
                nowMs = now,
                limit = 8
            )
        val sharedNetworkBudget = AtomicInteger(MAX_DISCOVERY_NETWORK_FETCHES_PER_REFRESH)

        coroutineScope {
            val trackDeferred = async {
                resolveFirstEligibleTrackShelf(
                    seeds = trackSeeds,
                    locale = locale,
                    now = now,
                    playAgainIds = playAgainIds,
                    force = force,
                    sharedBudget = sharedNetworkBudget
                )
            }
            val primaryArtistDeferred = async {
                resolveFirstEligibleArtistShelf(
                    seeds = artistSeeds,
                    locale = locale,
                    now = now,
                    force = force,
                    preferPlaylists = false,
                    shelfIdPrefix = "home_seed_artist_primary",
                    sharedBudget = sharedNetworkBudget
                )
            }
            val trackShelf = trackDeferred.await()
            val primaryArtistShelf = primaryArtistDeferred.await()
            val usedPrimaryId = primaryArtistShelf?.id?.substringAfter(":")?.takeIf { it.isNotBlank() }
            val secondaryArtistShelf = resolveFirstEligibleArtistShelf(
                seeds = artistSeeds,
                locale = locale,
                now = now,
                force = force,
                excludedArtistIds = setOfNotNull(usedPrimaryId),
                preferPlaylists = !isMostlyPlaylists(primaryArtistShelf),
                shelfIdPrefix = "home_seed_artist_secondary",
                sharedBudget = sharedNetworkBudget
            )
            if (_generationFlow.value != requestGeneration) emptyList()
            else listOfNotNull(trackShelf, primaryArtistShelf, secondaryArtistShelf)
        }
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        cacheWriteMutex.withLock {
            _generationFlow.value = _generationFlow.value + 1L
            cacheDao.clearAll()
        }
    }

    private suspend fun lookupCachedTrackShelf(
        seed: ScoredTrackSeed,
        locale: LocaleSnapshot,
        now: Long,
        playAgainIds: Set<String>
    ): CachedLookup {
        val cached = readValidEntry(trackCacheKey(seed.track.id, locale), locale.key, now)
            ?: return CachedLookup.Miss
        if (cached.isFailure) return CachedLookup.Skip
        val shelves = decodeShelves(cached.payloadJson) ?: return CachedLookup.Miss
        val built = TasteProfileScorer.selectTrackDiscoveryShelf(
            seed = seed.track,
            rawShelves = shelves,
            playAgainIds = playAgainIds,
            allowExplicit = locale.allowExplicit
        )
        return if (built != null) CachedLookup.Hit(built) else CachedLookup.Skip
    }

    private suspend fun pickCachedTrackShelf(
        seeds: List<ScoredTrackSeed>,
        locale: LocaleSnapshot,
        now: Long,
        playAgainIds: Set<String>
    ): BrowseShelf? {
        for (seed in seeds) {
            when (val result = lookupCachedTrackShelf(seed, locale, now, playAgainIds)) {
                is CachedLookup.Hit -> return result.shelf
                else -> Unit
            }
        }
        return null
    }

    private fun isMostlyPlaylists(shelf: BrowseShelf?): Boolean {
        val items = shelf?.items ?: return false
        return items.isNotEmpty() && items.count { it.trackType == "playlist" } >= (items.size + 1) / 2
    }

    private suspend fun lookupCachedArtistShelf(
        seed: ScoredArtistSeed,
        locale: LocaleSnapshot,
        now: Long,
        preferPlaylists: Boolean,
        shelfIdPrefix: String
    ): CachedLookup {
        val cached = readValidEntry(artistCacheKey(seed.id, locale), locale.key, now)
            ?: return CachedLookup.Miss
        if (cached.isFailure) return CachedLookup.Skip
        val payload = decodeArtistPayload(cached.payloadJson) ?: return CachedLookup.Miss
        val built = TasteProfileScorer.selectArtistDiscoveryShelf(
            artistId = seed.id,
            artistTitle = seed.name,
            profile = ArtistDetails(
                title = payload.title,
                subtitle = payload.subtitle,
                artworkUrl = payload.artworkUrl,
                shelves = payload.shelves
            ),
            allowExplicit = locale.allowExplicit,
            preferPlaylists = preferPlaylists,
            shelfIdPrefix = shelfIdPrefix,
            fallbackAvatarUrl = seed.avatarUrl
        )
        return if (built != null) CachedLookup.Hit(built) else CachedLookup.Skip
    }

    private suspend fun pickCachedArtistShelf(
        seeds: List<ScoredArtistSeed>,
        locale: LocaleSnapshot,
        now: Long,
        excludedArtistIds: Set<String> = emptySet(),
        preferPlaylists: Boolean = false,
        shelfIdPrefix: String = "home_seed_artist"
    ): BrowseShelf? {
        for (seed in seeds) {
            if (seed.id in excludedArtistIds) continue
            when (val result = lookupCachedArtistShelf(seed, locale, now, preferPlaylists, shelfIdPrefix)) {
                is CachedLookup.Hit -> return result.shelf
                else -> Unit
            }
        }
        return null
    }

    private fun tryConsumeBudget(budget: AtomicInteger): Boolean {
        while (true) {
            val remaining = budget.get()
            if (remaining <= 0) return false
            if (budget.compareAndSet(remaining, remaining - 1)) return true
        }
    }

    private sealed interface FetchOutcome {
        data class Ready(val shelf: BrowseShelf) : FetchOutcome
        data object Empty : FetchOutcome
        data object Failed : FetchOutcome
    }

    private suspend fun <S> resolveSeedWithFallback(
        seeds: List<S>,
        force: Boolean,
        slotNetworkLimit: Int,
        sharedBudget: AtomicInteger,
        lookupCache: suspend (S) -> CachedLookup,
        fetchAndSelect: suspend (S) -> FetchOutcome
    ): BrowseShelf? {
        var slotAttempts = 0
        val resolvedInPass = HashSet<Int>()
        for ((index, seed) in seeds.withIndex()) {
            if (!force) {
                when (val cached = lookupCache(seed)) {
                    is CachedLookup.Hit -> return cached.shelf
                    is CachedLookup.Skip -> {
                        resolvedInPass.add(index)
                        continue
                    }
                    is CachedLookup.Miss -> Unit
                }
            }
            if (slotAttempts >= slotNetworkLimit) continue
            if (!tryConsumeBudget(sharedBudget)) continue
            slotAttempts++
            resolvedInPass.add(index)
            when (val outcome = fetchAndSelect(seed)) {
                is FetchOutcome.Ready -> return outcome.shelf
                FetchOutcome.Failed -> {
                    if (force) {
                        when (val fallback = lookupCache(seed)) {
                            is CachedLookup.Hit -> return fallback.shelf
                            else -> Unit
                        }
                    }
                }
                FetchOutcome.Empty -> Unit
            }
            if (!force) {
                for (altIndex in (index + 1) until seeds.size) {
                    if (altIndex in resolvedInPass) continue
                    when (val alt = lookupCache(seeds[altIndex])) {
                        is CachedLookup.Hit -> return alt.shelf
                        is CachedLookup.Skip -> resolvedInPass.add(altIndex)
                        is CachedLookup.Miss -> Unit
                    }
                }
            }
        }
        return null
    }

    private suspend fun resolveFirstEligibleTrackShelf(
        seeds: List<ScoredTrackSeed>,
        locale: LocaleSnapshot,
        now: Long,
        playAgainIds: Set<String>,
        force: Boolean,
        sharedBudget: AtomicInteger
    ): BrowseShelf? = resolveSeedWithFallback(
        seeds = seeds,
        force = force,
        slotNetworkLimit = MAX_NETWORK_ATTEMPTS_PER_SLOT,
        sharedBudget = sharedBudget,
        lookupCache = { seed -> lookupCachedTrackShelf(seed, locale, now, playAgainIds) },
        fetchAndSelect = { seed ->
            val fetchedResult = runCatching { getTrackRelated(seed.track.id, force = force) }
            val error = fetchedResult.exceptionOrNull()
            if (error != null) {
                if (error is CancellationException) throw error
                logWarning("DiscoveryRepository: Track seed failed (${seed.track.id})", error)
                FetchOutcome.Failed
            } else {
                val shelf = TasteProfileScorer.selectTrackDiscoveryShelf(
                    seed = seed.track,
                    rawShelves = fetchedResult.getOrThrow(),
                    playAgainIds = playAgainIds,
                    allowExplicit = locale.allowExplicit
                )
                if (shelf != null) FetchOutcome.Ready(shelf) else FetchOutcome.Empty
            }
        }
    )

    private suspend fun resolveFirstEligibleArtistShelf(
        seeds: List<ScoredArtistSeed>,
        locale: LocaleSnapshot,
        now: Long,
        force: Boolean,
        excludedArtistIds: Set<String> = emptySet(),
        preferPlaylists: Boolean = false,
        shelfIdPrefix: String = "home_seed_artist",
        sharedBudget: AtomicInteger
    ): BrowseShelf? = resolveSeedWithFallback(
        seeds = seeds.filterNot { it.id in excludedArtistIds },
        force = force,
        slotNetworkLimit = MAX_NETWORK_ATTEMPTS_PER_SLOT,
        sharedBudget = sharedBudget,
        lookupCache = { seed -> lookupCachedArtistShelf(seed, locale, now, preferPlaylists, shelfIdPrefix) },
        fetchAndSelect = { seed ->
            val profileResult = runCatching { getArtistProfileCached(seed.id, seed.name, force = force) }
            val error = profileResult.exceptionOrNull()
            if (error != null) {
                if (error is CancellationException) throw error
                logWarning("DiscoveryRepository: Artist seed failed (${seed.id})", error)
                FetchOutcome.Failed
            } else {
                val profile = profileResult.getOrNull()
                val shelf = profile?.let {
                    TasteProfileScorer.selectArtistDiscoveryShelf(
                        artistId = seed.id,
                        artistTitle = seed.name,
                        profile = it,
                        allowExplicit = locale.allowExplicit,
                        preferPlaylists = preferPlaylists,
                        shelfIdPrefix = shelfIdPrefix,
                        fallbackAvatarUrl = seed.avatarUrl
                    )
                }
                if (shelf != null) FetchOutcome.Ready(shelf) else FetchOutcome.Empty
            }
        }
    )

    private fun keyMutex(key: String): Mutex {
        if (keyLocks.size > 128) {
            keyLocks.entries.removeIf { !it.value.isLocked }
        }
        return keyLocks.computeIfAbsent(key) { Mutex() }
    }

    private suspend fun readValidEntry(
        cacheKey: String,
        expectedLocaleKey: String,
        now: Long
    ): DiscoveryCacheEntity? {
        val entry = cacheDao.getEntry(cacheKey) ?: return null
        if (entry.localeKey != expectedLocaleKey) return null
        val ttl = if (entry.isFailure) FAILURE_COOLDOWN_MS else CACHE_TTL_MS
        if (now - entry.updatedAt >= ttl) return null
        if (now - entry.accessedAt >= TOUCH_THROTTLE_MS) {
            runCatching { cacheDao.touch(cacheKey, now) }
        }
        return entry
    }

    private suspend fun writeEntry(
        cacheKey: String,
        seedId: String,
        seedType: String,
        seedTitle: String,
        localeKey: String,
        payloadJson: String,
        isFailure: Boolean,
        expectedGeneration: Long
    ) {
        cacheWriteMutex.withLock {
            if (_generationFlow.value != expectedGeneration) return
            val now = System.currentTimeMillis()
            cacheDao.upsert(
                DiscoveryCacheEntity(
                    cacheKey = cacheKey,
                    seedId = seedId,
                    seedType = seedType,
                    seedTitle = seedTitle,
                    localeKey = localeKey,
                    payloadJson = payloadJson,
                    updatedAt = now,
                    isFailure = isFailure,
                    accessedAt = now
                )
            )
            cacheDao.pruneExpired(now - CACHE_TTL_MS)
            cacheDao.trimToSize(MAX_CACHE_ENTRIES)
        }
    }

    private suspend fun hasValidPayload(cacheKey: String, localeKey: String, now: Long): Boolean {
        val existing = cacheDao.getEntry(cacheKey) ?: return false
        return !existing.isFailure &&
            existing.localeKey == localeKey &&
            now - existing.updatedAt < CACHE_TTL_MS &&
            existing.payloadJson.isNotBlank()
    }

    private suspend fun persistEntrySafely(
        cacheKey: String,
        seedId: String,
        seedType: String,
        seedTitle: String,
        localeKey: String,
        payloadJson: String,
        isFailure: Boolean,
        expectedGeneration: Long
    ) {
        try {
            if (isFailure && hasValidPayload(cacheKey, localeKey, System.currentTimeMillis())) return
            writeEntry(
                cacheKey = cacheKey,
                seedId = seedId,
                seedType = seedType,
                seedTitle = seedTitle,
                localeKey = localeKey,
                payloadJson = payloadJson,
                isFailure = isFailure,
                expectedGeneration = expectedGeneration
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logWarning("DiscoveryRepository: Cache write failed ($cacheKey)", e)
        }
    }

    private suspend fun writeFailureCooldown(
        cacheKey: String,
        seedId: String,
        seedType: String,
        localeKey: String,
        expectedGeneration: Long
    ) {
        runCatching {
            if (hasValidPayload(cacheKey, localeKey, System.currentTimeMillis())) return
            writeEntry(
                cacheKey = cacheKey,
                seedId = seedId,
                seedType = seedType,
                seedTitle = "",
                localeKey = localeKey,
                payloadJson = "",
                isFailure = true,
                expectedGeneration = expectedGeneration
            )
        }
    }

    private fun filterShelvesByExplicit(
        shelves: List<BrowseShelf>,
        allowExplicit: Boolean
    ): List<BrowseShelf> {
        if (allowExplicit) return shelves
        return shelves.map { shelf ->
            shelf.copy(items = shelf.items.filter { !it.isExplicitContent })
        }.filter { it.items.isNotEmpty() || !it.description.isNullOrBlank() }
    }

    private fun decodeShelves(payloadJson: String): List<BrowseShelf>? {
        if (payloadJson.isBlank()) return null
        return runCatching { json.decodeFromString<List<BrowseShelf>>(payloadJson) }.getOrNull()
    }

    private fun decodeArtistPayload(payloadJson: String): CachedArtistPayload? {
        if (payloadJson.isBlank()) return null
        return runCatching { json.decodeFromString<CachedArtistPayload>(payloadJson) }.getOrNull()
    }

    private fun trackCacheKey(trackId: String, locale: LocaleSnapshot): String =
        "$SEED_TRACK|$trackId|${locale.key}"

    private fun artistCacheKey(artistId: String, locale: LocaleSnapshot): String =
        "$SEED_ARTIST|$artistId|${locale.key}"

    companion object {
        private const val SEED_TRACK = "track"
        private const val SEED_ARTIST = "artist"
        const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
        const val FAILURE_COOLDOWN_MS = 60L * 60L * 1000L
        const val TOUCH_THROTTLE_MS = 15L * 60L * 1000L
        const val MAX_NETWORK_ATTEMPTS_PER_SLOT = 2
        const val MAX_DISCOVERY_NETWORK_FETCHES_PER_REFRESH = 4
        const val MAX_CACHE_ENTRIES = 60

        internal fun forTesting(
            musicService: MusicService,
            cacheDao: DiscoveryCacheDao,
            localeSnapshotProvider: suspend () -> LocaleSnapshot
        ): DiscoveryRepository = DiscoveryRepository(
            musicService = musicService,
            cacheDao = cacheDao,
            localeSnapshotProvider = localeSnapshotProvider,
            logWarning = { _, _ -> }
        )

        private suspend fun resolveLocaleSnapshot(preferencesManager: PreferencesManager): LocaleSnapshot {
            val settings: UserSettings = preferencesManager.userSettingsFlow.first()
            val hl = if (settings.contentLanguage == "auto") {
                Locale.getDefault().language.ifBlank { "en" }
            } else {
                settings.contentLanguage
            }
            val gl = if (settings.contentRegion == "auto") {
                Locale.getDefault().country.ifBlank { "IN" }
            } else {
                settings.contentRegion
            }
            return LocaleSnapshot(hl, gl, settings.allowExplicitContent)
        }
    }
}

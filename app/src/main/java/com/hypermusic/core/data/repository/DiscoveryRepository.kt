package com.hypermusic.core.data.repository

import com.hypermusic.core.data.local.dao.DiscoveryCacheDao
import com.hypermusic.core.data.local.entity.ArtistEntity
import com.hypermusic.core.data.local.entity.DiscoveryCacheEntity
import com.hypermusic.core.data.local.entity.RecentCollectionEntity
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.ArtistDetails
import com.hypermusic.core.model.AutoMixSnapshot
import com.hypermusic.core.model.BrowseShelf
import com.hypermusic.core.model.MixDiscovery
import com.hypermusic.core.model.MixSeed
import com.hypermusic.core.model.MixVariety
import com.hypermusic.core.model.RadioEndpoint
import com.hypermusic.core.model.Track
import com.hypermusic.core.model.UserSettings
import com.hypermusic.core.model.normalizedArtistCredits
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
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Home and the player share discovery results for the same language, region and explicit-content setting. */
class DiscoveryRepository private constructor(
    private val musicService: MusicService,
    private val cacheDao: DiscoveryCacheDao,
    private val localeSnapshotProvider: suspend () -> LocaleSnapshot,
    private val logWarning: (String, Throwable) -> Unit = { message, error -> Logger.w(message, error) },
    private val clockMs: () -> Long = { System.currentTimeMillis() }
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
    private val autoMixSnapshots = ConcurrentHashMap<String, Pair<String, AutoMixSnapshot>>()
    private val _generationFlow = MutableStateFlow(0L)
    private val refreshRotationOffset = AtomicInteger(0)
    val generationFlow: StateFlow<Long> = _generationFlow.asStateFlow()

    val generation: Long get() = _generationFlow.value

    @Serializable
    private data class CachedArtistPayload(
        val title: String,
        val subtitle: String,
        val artworkUrl: String,
        val shelves: List<BrowseShelf>
    )

    @Serializable
    private data class CachedMixPayload(
        val seedTitle: String,
        val endpoint: RadioEndpoint,
        val tracks: List<Track>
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
                val now = clockMs()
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
            val now = clockMs()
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
        val now = clockMs()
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

        val knownItemIds = buildKnownDiscoveryItemIds(recentCollections, likedTracks, playAgainIds)
        val artistRotation = currentArtistRotationSeed(now)
        val primaryPreferPlaylists = (artistRotation and 1) != 0
        val primarySubSeed = artistRotation ushr 1

        val trackShelf = pickCachedTrackShelf(trackSeeds, locale, now, playAgainIds)
        val primaryArtistShelf = pickCachedArtistShelf(
            seeds = artistSeeds,
            locale = locale,
            now = now,
            preferPlaylists = primaryPreferPlaylists,
            shelfIdPrefix = "home_seed_artist_primary",
            rotationSeed = primarySubSeed,
            excludedItemIds = knownItemIds
        )
        val usedPrimaryId = primaryArtistShelf?.id?.substringAfter(":")?.takeIf { it.isNotBlank() }
        val primaryItemIds = primaryArtistShelf?.items?.map { it.id }.orEmpty()
        val secondaryArtistShelf = pickCachedArtistShelf(
            seeds = artistSeeds,
            locale = locale,
            now = now,
            excludedArtistIds = setOfNotNull(usedPrimaryId),
            preferPlaylists = if (primaryArtistShelf != null) !isMostlyPlaylists(primaryArtistShelf) else !primaryPreferPlaylists,
            shelfIdPrefix = "home_seed_artist_secondary",
            rotationSeed = (primarySubSeed + 1) and 0x7fffffff,
            excludedItemIds = knownItemIds + primaryItemIds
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
        val now = clockMs()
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
        if (force) {
            refreshRotationOffset.incrementAndGet()
        }
        val knownItemIds = buildKnownDiscoveryItemIds(recentCollections, likedTracks, playAgainIds)
        val artistRotation = currentArtistRotationSeed(now)
        val primaryPreferPlaylists = (artistRotation and 1) != 0
        val primarySubSeed = artistRotation ushr 1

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
                    preferPlaylists = primaryPreferPlaylists,
                    shelfIdPrefix = "home_seed_artist_primary",
                    sharedBudget = sharedNetworkBudget,
                    rotationSeed = primarySubSeed,
                    excludedItemIds = knownItemIds
                )
            }
            val trackShelf = trackDeferred.await()
            val primaryArtistShelf = primaryArtistDeferred.await()
            val usedPrimaryId = primaryArtistShelf?.id?.substringAfter(":")?.takeIf { it.isNotBlank() }
            val primaryItemIds = primaryArtistShelf?.items?.map { it.id }.orEmpty()
            val secondaryArtistShelf = resolveFirstEligibleArtistShelf(
                seeds = artistSeeds,
                locale = locale,
                now = now,
                force = force,
                excludedArtistIds = setOfNotNull(usedPrimaryId),
                preferPlaylists = if (primaryArtistShelf != null) !isMostlyPlaylists(primaryArtistShelf) else !primaryPreferPlaylists,
                shelfIdPrefix = "home_seed_artist_secondary",
                sharedBudget = sharedNetworkBudget,
                rotationSeed = (primarySubSeed + 1) and 0x7fffffff,
                excludedItemIds = knownItemIds + primaryItemIds
            )
            if (_generationFlow.value != requestGeneration) emptyList()
            else listOfNotNull(trackShelf, primaryArtistShelf, secondaryArtistShelf)
        }
    }

    suspend fun getTrackMixCached(
        seedTrackId: String,
        seedTitle: String = "",
        force: Boolean = false
    ): List<Track> = withContext(Dispatchers.IO) {
        val requestGeneration = _generationFlow.value
        val locale = currentLocaleSnapshot()
        val key = mixCacheKey(seedTrackId, locale)
        keyMutex(key).withLock {
            val now = clockMs()
            if (!force) {
                val cached = readValidEntry(key, locale.key, now)
                if (cached != null) {
                    if (cached.isFailure) return@withLock emptyList()
                    decodeMixPayload(cached.payloadJson)?.let { payload ->
                        return@withLock filterTracksByExplicit(payload.tracks, locale.allowExplicit)
                    }
                }
            }
            try {
                val endpoint = RadioEndpoint.track(seedTrackId)
                val page = musicService.getRadioPage(endpoint).getOrThrow()
                val filtered = filterTracksByExplicit(page.tracks, locale.allowExplicit).asSequence()
                    .filter { it.id != seedTrackId && TasteProfileScorer.isMusicSeedCandidate(it) }
                    .distinctBy { it.id }
                    .take(25)
                    .toList()
                val tooShort = filtered.size < 3
                val previous = if (tooShort) {
                    readValidEntry(key, locale.key, now)
                        ?.takeUnless { it.isFailure }
                        ?.let { decodeCachedMixTracks(it, locale) }
                } else null
                val payload = CachedMixPayload(
                    seedTitle = seedTitle,
                    endpoint = endpoint,
                    tracks = filtered
                )
                persistEntrySafely(
                    cacheKey = key,
                    seedId = seedTrackId,
                    seedType = SEED_MIX,
                    seedTitle = seedTitle,
                    localeKey = locale.key,
                    payloadJson = json.encodeToString(payload),
                    isFailure = tooShort,
                    expectedGeneration = requestGeneration
                )
                previous ?: filtered
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                writeFailureCooldown(key, seedTrackId, SEED_MIX, locale.key, requestGeneration)
                throw e
            }
        }
    }

    suspend fun loadCachedHomeMixShelves(
        trackSignals: List<TrackSignal>,
        likedTracks: List<Track>,
        playAgainIds: Set<String>,
        precomputedTrackSeeds: List<ScoredTrackSeed>? = null
    ): List<BrowseShelf> = withContext(Dispatchers.IO) {
        val requestGeneration = _generationFlow.value
        val now = clockMs()
        val locale = currentLocaleSnapshot()
        val dayOffset = (now / DAY_MS).toInt() + refreshRotationOffset.get()
        val vibeLabel = currentVibeLabel(now)
        val knownTrackIds = buildKnownMixTrackIds(trackSignals, playAgainIds)
        val likedTrackIds = likedTracks.mapTo(mutableSetOf()) { it.id }
        val trackSeeds = precomputedTrackSeeds
            ?: TasteProfileScorer.scoreTrackSeeds(trackSignals, likedTracks, now, limit = 8)
        val mixSeeds = TasteProfileScorer.pickMixSeeds(
            trackSeeds = trackSeeds,
            limit = MAX_MIX_CANDIDATE_SEEDS,
            rotationOffset = dayOffset
        )

        val mixCards = mutableListOf<Track>()
        val pool = mutableListOf<Track>()
        for (seed in mixSeeds) {
            val cached = readValidEntry(mixCacheKey(seed.track.id, locale), locale.key, now) ?: continue
            if (cached.isFailure) continue
            val tracks = decodeCachedMixTracks(cached, locale).orEmpty()
            pool.addAll(tracks)
            if (mixCards.size < MAX_MIX_CARDS && tracks.isNotEmpty()) {
                buildAndCacheHomeMixCard(
                    seedTrack = seed.track,
                    rawTracks = tracks,
                    knownTrackIds = knownTrackIds,
                    likedTrackIds = likedTrackIds,
                    locale = locale,
                    vibeLabel = vibeLabel
                )?.let(mixCards::add)
            }
        }
        collectCachedTrackDiscoveryPool(trackSeeds, locale, now, pool)

        if (_generationFlow.value != requestGeneration) return@withContext emptyList()
        buildMixAndDiscoverShelves(mixCards, pool, trackSignals, likedTracks, playAgainIds, locale.allowExplicit)
    }

    suspend fun refreshHomeMixShelves(
        trackSignals: List<TrackSignal>,
        likedTracks: List<Track>,
        playAgainIds: Set<String>,
        force: Boolean = false,
        precomputedTrackSeeds: List<ScoredTrackSeed>? = null
    ): List<BrowseShelf> = withContext(Dispatchers.IO) {
        val requestGeneration = _generationFlow.value
        val now = clockMs()
        val locale = currentLocaleSnapshot()
        val dayOffset = (now / DAY_MS).toInt() + refreshRotationOffset.get()
        val vibeLabel = currentVibeLabel(now)
        val knownTrackIds = buildKnownMixTrackIds(trackSignals, playAgainIds)
        val likedTrackIds = likedTracks.mapTo(mutableSetOf()) { it.id }
        val trackSeeds = precomputedTrackSeeds
            ?: TasteProfileScorer.scoreTrackSeeds(trackSignals, likedTracks, now, limit = 8)
        val mixSeeds = TasteProfileScorer.pickMixSeeds(
            trackSeeds = trackSeeds,
            limit = MAX_MIX_CANDIDATE_SEEDS,
            rotationOffset = dayOffset
        )

        val mixCards = mutableListOf<Track>()
        val pool = mutableListOf<Track>()
        var networkAttempts = 0
        for (seed in mixSeeds) {
            if (mixCards.size >= MAX_MIX_CARDS) break
            var tracks: List<Track>? = null
            if (!force) {
                val cached = readValidEntry(mixCacheKey(seed.track.id, locale), locale.key, now)
                if (cached != null) {
                    if (cached.isFailure) continue
                    tracks = decodeCachedMixTracks(cached, locale)
                }
            }
            if (tracks == null && networkAttempts < MAX_MIX_NETWORK_FETCHES_PER_REFRESH) {
                networkAttempts++
                val fetched = runCatching { getTrackMixCached(seed.track.id, seed.track.title, force = force) }
                val error = fetched.exceptionOrNull()
                if (error is CancellationException) throw error
                if (error != null) {
                    logWarning("DiscoveryRepository: Mix seed failed (${seed.track.id})", error)
                } else {
                    tracks = fetched.getOrNull()
                }
            }
            if (tracks == null && force) {
                val fallback = readValidEntry(mixCacheKey(seed.track.id, locale), locale.key, now)
                if (fallback != null && !fallback.isFailure) {
                    tracks = decodeCachedMixTracks(fallback, locale)
                }
            }
            if (!tracks.isNullOrEmpty()) {
                pool.addAll(tracks)
                buildAndCacheHomeMixCard(
                    seedTrack = seed.track,
                    rawTracks = tracks,
                    knownTrackIds = knownTrackIds,
                    likedTrackIds = likedTrackIds,
                    locale = locale,
                    vibeLabel = vibeLabel
                )?.let(mixCards::add)
            }
        }
        collectCachedTrackDiscoveryPool(trackSeeds, locale, now, pool)

        if (_generationFlow.value != requestGeneration) return@withContext emptyList()
        buildMixAndDiscoverShelves(mixCards, pool, trackSignals, likedTracks, playAgainIds, locale.allowExplicit)
    }

    suspend fun getAutoMixSnapshot(seedTrackId: String): AutoMixSnapshot? = withContext(Dispatchers.IO) {
        if (seedTrackId.isBlank()) return@withContext null
        val locale = currentLocaleSnapshot()
        autoMixSnapshots[seedTrackId]?.takeIf { it.first == locale.key }?.second?.let { cachedSnap ->
            return@withContext cachedSnap
        }
        val now = clockMs()
        val key = mixCacheKey(seedTrackId, locale)
        var entry = readValidEntry(key, locale.key, now)
        if (entry == null || entry.isFailure) {
            val fetched = runCatching { getTrackMixCached(seedTrackId) }
            val error = fetched.exceptionOrNull()
            if (error is CancellationException) throw error
            if (error != null) {
                logWarning("DiscoveryRepository: Auto mix snapshot fetch failed ($seedTrackId)", error)
            }
            entry = readValidEntry(key, locale.key, clockMs())
        }
        if (entry == null || entry.isFailure) return@withContext null
        val payload = decodeMixPayload(entry.payloadJson) ?: return@withContext null
        val cleanSeedTitle = payload.seedTitle.ifBlank { entry.seedTitle }.trim()
        buildAutoMixResult(
            seedTrack = payload.tracks.firstOrNull { it.id == seedTrackId },
            seedTrackId = seedTrackId,
            cleanSeedTitle = cleanSeedTitle,
            rawTracks = payload.tracks,
            knownTrackIds = emptySet(),
            likedTrackIds = emptySet(),
            allowExplicit = locale.allowExplicit,
            vibeLabel = currentVibeLabel(now)
        )?.also { autoMixSnapshots[seedTrackId] = locale.key to it }
    }

    private fun currentVibeLabel(nowMs: Long): String {
        val hour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "Morning"
            in 12..16 -> "Focus"
            in 17..21 -> "Evening"
            else -> "Late night"
        }
    }

    private fun buildKnownMixTrackIds(
        trackSignals: List<TrackSignal>,
        playAgainIds: Set<String>
    ): Set<String> = buildSet {
        trackSignals.forEach { add(it.track.id) }
        addAll(playAgainIds)
    }

    private fun buildAndCacheHomeMixCard(
        seedTrack: Track,
        rawTracks: List<Track>,
        knownTrackIds: Set<String>,
        likedTrackIds: Set<String>,
        locale: LocaleSnapshot,
        vibeLabel: String
    ): Track? {
        val prepared = buildAutoMixResult(
            seedTrack = seedTrack,
            seedTrackId = seedTrack.id,
            cleanSeedTitle = seedTrack.title,
            rawTracks = rawTracks,
            knownTrackIds = knownTrackIds,
            likedTrackIds = likedTrackIds,
            allowExplicit = locale.allowExplicit,
            vibeLabel = vibeLabel
        ) ?: return null
        return TasteProfileScorer.buildMixCardTrack(
            seed = seedTrack,
            rawTracks = prepared.tracks,
            allowExplicit = locale.allowExplicit,
            vibeLabel = vibeLabel
        )?.also { autoMixSnapshots[seedTrack.id] = locale.key to prepared }
    }

    private fun buildAutoMixResult(
        seedTrack: Track?,
        seedTrackId: String,
        cleanSeedTitle: String,
        rawTracks: List<Track>,
        knownTrackIds: Set<String>,
        likedTrackIds: Set<String>,
        allowExplicit: Boolean,
        vibeLabel: String
    ): AutoMixSnapshot? {
        val filtered = filterTracksByExplicit(rawTracks, allowExplicit)
            .filter { TasteProfileScorer.isMusicSeedCandidate(it) && it.id != seedTrackId }
            .distinctBy { it.id }
        if (filtered.isEmpty()) return null

        val seedTitle = cleanSeedTitle.ifBlank { seedTrack?.title.orEmpty() }.trim()
        val firstTrack = filtered.firstOrNull()
        val seeds = if (seedTrack != null || seedTitle.isNotEmpty()) {
            listOf(
                MixSeed(
                    id = seedTrackId,
                    title = seedTitle.ifBlank { seedTrack?.artist.orEmpty().ifBlank { "Mix" } },
                    subtitle = seedTrack?.artist?.takeIf { it.isNotBlank() },
                    artworkUrl = seedTrack?.artwork,
                    type = seedTrack?.trackType ?: "song"
                )
            )
        } else {
            val primaryArtist = firstTrack?.artists.normalizedArtistCredits().firstOrNull { !it.isUserProfile }
            val artistName = primaryArtist?.name?.takeIf { it.isNotBlank() }
                ?: firstTrack?.artist?.takeIf { it.isNotBlank() }
                ?: "Mix"
            listOf(
                MixSeed(
                    id = primaryArtist?.id?.takeIf { it.isNotBlank() } ?: seedTrackId,
                    title = artistName,
                    subtitle = if (primaryArtist != null) "Artist" else null,
                    artworkUrl = firstTrack?.artwork,
                    type = if (primaryArtist != null) "artist" else (firstTrack?.trackType ?: "song")
                )
            )
        }

        val ranked = CustomMixEngine.rankAndFilterTracks(
            candidates = filtered,
            seeds = seeds,
            variety = MixVariety.MEDIUM,
            discovery = MixDiscovery.BLEND,
            knownTrackIds = knownTrackIds,
            likedTrackIds = likedTrackIds,
            knownArtistKeys = emptySet(),
            allowExplicit = allowExplicit
        )
        val baseTracks = if (ranked.size >= 3) ranked else filtered
        val tracks = TasteProfileScorer.applySoftArtistDiversity(
            items = baseTracks,
            maxPerArtist = 2,
            targetCount = 15
        )
        if (tracks.size < 3) return null

        val leadArtist = seedTrack?.let { TasteProfileScorer.leadArtistDisplayName(it) }.orEmpty()
        val title = when {
            leadArtist.isNotBlank() -> "$leadArtist & more"
            seedTitle.isNotEmpty() -> "$seedTitle Mix"
            else -> "${seeds.first().title} Mix"
        }
        val subtitle = if (seedTitle.isNotEmpty()) {
            "$vibeLabel Mix • Based on $seedTitle"
        } else {
            "$vibeLabel Mix"
        }
        val artworkUrl = tracks.firstOrNull { !it.artwork.isNullOrBlank() }?.artwork ?: seedTrack?.artwork

        return AutoMixSnapshot(
            seedTrackId = seedTrackId,
            title = title,
            subtitle = subtitle,
            seeds = seeds,
            artworkUrl = artworkUrl,
            tracks = tracks
        )
    }

    private suspend fun collectCachedTrackDiscoveryPool(
        trackSeeds: List<ScoredTrackSeed>,
        locale: LocaleSnapshot,
        now: Long,
        out: MutableList<Track>
    ) {
        for (seed in trackSeeds) {
            val cached = readValidEntry(trackCacheKey(seed.track.id, locale), locale.key, now) ?: continue
            if (cached.isFailure) continue
            val shelves = decodeShelves(cached.payloadJson) ?: continue
            for (shelf in shelves) {
                if (shelf.type == "artist_bio") continue
                out.addAll(filterTracksByExplicit(shelf.items, locale.allowExplicit))
            }
        }
    }

    private fun buildMixAndDiscoverShelves(
        mixCards: List<Track>,
        pool: List<Track>,
        trackSignals: List<TrackSignal>,
        likedTracks: List<Track>,
        playAgainIds: Set<String>,
        allowExplicit: Boolean
    ): List<BrowseShelf> {
        val mixShelf = mixCards.takeIf { it.isNotEmpty() }?.let { cards ->
            BrowseShelf(
                id = "home_mixed_for_you",
                title = "Mixed for you",
                type = "collection_cards",
                items = cards
            )
        }
        val excludedIds = buildSet {
            trackSignals.forEach { add(it.track.id) }
            likedTracks.forEach { add(it.id) }
            addAll(playAgainIds)
        }
        val discoverShelf = TasteProfileScorer.buildDailyDiscoverShelf(
            candidateTracks = pool,
            excludedTrackIds = excludedIds,
            allowExplicit = allowExplicit
        )
        return listOfNotNull(mixShelf, discoverShelf)
    }

    private fun filterTracksByExplicit(tracks: List<Track>, allowExplicit: Boolean): List<Track> =
        if (allowExplicit) tracks else tracks.filterNot { it.isExplicitContent }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        cacheWriteMutex.withLock {
            _generationFlow.value = _generationFlow.value + 1L
            refreshRotationOffset.set(0)
            autoMixSnapshots.clear()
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

    private fun currentArtistRotationSeed(now: Long): Int {
        val bucket = (now / ARTIST_ROTATION_BUCKET_MS).toInt()
        return (bucket + refreshRotationOffset.get()) and 0x7fffffff
    }

    private fun buildKnownDiscoveryItemIds(
        recentCollections: List<RecentCollectionEntity>,
        likedTracks: List<Track>,
        playAgainIds: Set<String>
    ): Set<String> = buildSet {
        recentCollections.forEach { if (it.type == "album" || it.type == "playlist") add(it.id) }
        likedTracks.forEach { add(it.id) }
        addAll(playAgainIds)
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
        shelfIdPrefix: String,
        rotationSeed: Int,
        excludedItemIds: Set<String>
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
            fallbackAvatarUrl = seed.avatarUrl,
            rotationSeed = rotationSeed,
            excludedItemIds = excludedItemIds
        )
        return if (built != null) CachedLookup.Hit(built) else CachedLookup.Skip
    }

    private suspend fun pickCachedArtistShelf(
        seeds: List<ScoredArtistSeed>,
        locale: LocaleSnapshot,
        now: Long,
        excludedArtistIds: Set<String> = emptySet(),
        preferPlaylists: Boolean = false,
        shelfIdPrefix: String = "home_seed_artist",
        rotationSeed: Int = 0,
        excludedItemIds: Set<String> = emptySet()
    ): BrowseShelf? {
        for (seed in seeds) {
            if (seed.id in excludedArtistIds) continue
            when (val result = lookupCachedArtistShelf(seed, locale, now, preferPlaylists, shelfIdPrefix, rotationSeed, excludedItemIds)) {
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
        sharedBudget: AtomicInteger,
        rotationSeed: Int = 0,
        excludedItemIds: Set<String> = emptySet()
    ): BrowseShelf? = resolveSeedWithFallback(
        seeds = seeds.filterNot { it.id in excludedArtistIds },
        force = force,
        slotNetworkLimit = MAX_NETWORK_ATTEMPTS_PER_SLOT,
        sharedBudget = sharedBudget,
        lookupCache = { seed -> lookupCachedArtistShelf(seed, locale, now, preferPlaylists, shelfIdPrefix, rotationSeed, excludedItemIds) },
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
                        fallbackAvatarUrl = seed.avatarUrl,
                        rotationSeed = rotationSeed,
                        excludedItemIds = excludedItemIds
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
            val now = clockMs()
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
            if (isFailure && hasValidPayload(cacheKey, localeKey, clockMs())) return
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
            if (hasValidPayload(cacheKey, localeKey, clockMs())) return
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

    private fun decodeCachedMixTracks(entry: DiscoveryCacheEntity, locale: LocaleSnapshot): List<Track>? =
        decodeMixPayload(entry.payloadJson)?.let { filterTracksByExplicit(it.tracks, locale.allowExplicit) }

    private fun decodeMixPayload(payloadJson: String): CachedMixPayload? {
        if (payloadJson.isBlank()) return null
        return runCatching { json.decodeFromString<CachedMixPayload>(payloadJson) }.getOrNull()
    }

    private fun trackCacheKey(trackId: String, locale: LocaleSnapshot): String =
        "$SEED_TRACK|$trackId|${locale.key}"

    private fun artistCacheKey(artistId: String, locale: LocaleSnapshot): String =
        "$SEED_ARTIST|$artistId|${locale.key}"

    private fun mixCacheKey(trackId: String, locale: LocaleSnapshot): String =
        "$SEED_MIX|$trackId|${locale.key}"

    companion object {
        private const val SEED_TRACK = "track"
        private const val SEED_ARTIST = "artist"
        private const val SEED_MIX = "mix"
        const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
        const val DAY_MS = 86_400_000L
        const val ARTIST_ROTATION_BUCKET_MS = 6L * 60L * 60L * 1000L
        const val FAILURE_COOLDOWN_MS = 60L * 60L * 1000L
        const val TOUCH_THROTTLE_MS = 15L * 60L * 1000L
        const val MAX_NETWORK_ATTEMPTS_PER_SLOT = 2
        const val MAX_DISCOVERY_NETWORK_FETCHES_PER_REFRESH = 4
        const val MAX_MIX_NETWORK_FETCHES_PER_REFRESH = 2
        const val MAX_MIX_CARDS = 3
        private const val MAX_MIX_CANDIDATE_SEEDS = 6
        const val MAX_CACHE_ENTRIES = 60

        internal fun forTesting(
            musicService: MusicService,
            cacheDao: DiscoveryCacheDao,
            clockMs: () -> Long = { System.currentTimeMillis() },
            localeSnapshotProvider: suspend () -> LocaleSnapshot
        ): DiscoveryRepository = DiscoveryRepository(
            musicService = musicService,
            cacheDao = cacheDao,
            localeSnapshotProvider = localeSnapshotProvider,
            logWarning = { _, _ -> },
            clockMs = clockMs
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

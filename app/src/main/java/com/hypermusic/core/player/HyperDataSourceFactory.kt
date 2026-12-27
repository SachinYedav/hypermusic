@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.hypermusic.core.player

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.*
import com.hypermusic.core.data.repository.DownloadAvailability
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.UserSettings
import com.hypermusic.core.utils.NetworkUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.koin.java.KoinJavaComponent.getKoin
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Immutable resource for one loading attempt. URL renewal starts a new byte namespace. */
data class ResolvedSource(val uri: Uri, val cacheKey: String?, val local: Boolean,
    val localLength: Long? = null, val localModifiedAt: Long? = null,
    val representation: com.hypermusic.core.domain.StreamDescriptor? = null,
    val isCacheOnly: Boolean = false,
    val cachedLength: Long? = null,
    val completeCopyType: String? = null,
    val splitAudio: ResolvedSource? = null) {
    companion object {
        fun localFile(file: File) = ResolvedSource(Uri.fromFile(file), null, true, file.length(), file.lastModified())
        fun cacheOnly(request: Uri, cacheKey: String, totalLength: Long, type: String) =
            ResolvedSource(request, cacheKey, false, isCacheOnly = true, cachedLength = totalLength, completeCopyType = type)
        fun remote(url: String): ResolvedSource = ResolvedSource(url.toUri(), remoteKey(url), false)
        fun remote(source: com.hypermusic.core.domain.StreamDescriptor): ResolvedSource =
            ResolvedSource(source.url.toUri(), remoteKey(source.url), false, representation = source)
        fun remoteKey(url: String): String = "hyper:" + MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

/** Bounded lookup used only to repair the resource from a failed loading attempt. */
object SourceAttempts {
    private val sources = object : LinkedHashMap<String, ResolvedSource>(200, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResolvedSource>?) = size > 200
    }
    @Synchronized fun remember(request: Uri, source: ResolvedSource) { sources[request.toString()] = source }
    @Synchronized fun find(request: Uri): ResolvedSource? = sources[request.toString()]
}

internal class VideoUnavailable(val availability: VideoAvailability) : IOException()

internal fun resolveEffectiveStreamQuality(
    context: Context,
    streamQuality: String,
    cellularStreamQuality: String,
    dataSaverEnabled: Boolean
): String {
    if (dataSaverEnabled) return "data_saver"
    val isUnmetered = NetworkUtils.isUnmeteredConnection(context)
    return if (!isUnmetered && cellularStreamQuality != "same") {
        cellularStreamQuality
    } else {
        streamQuality
    }
}

internal fun resolveEffectiveStreamQuality(context: Context, settings: UserSettings): String =
    resolveEffectiveStreamQuality(
        context = context,
        streamQuality = settings.streamQuality,
        cellularStreamQuality = settings.cellularStreamQuality,
        dataSaverEnabled = settings.dataSaverEnabled
    )

/** Chooses a compatible resource without changing the current player or downloading alternate bytes. */
internal suspend fun resolvePlaybackSource(
    context: Context, request: Uri, quality: String, downloads: DownloadAvailability, music: MusicService,
    prefetch: Boolean = false,
    allowSplit: Boolean = true
): ResolvedSource {
    val id = request.host ?: throw IOException("Missing media identity")
    val video = request.pathSegments.firstOrNull() == "video"
    val allowAudioFallback = request.getQueryParameter("fallback") == "audio"
    val type = if (video) "video" else "audio"
    val download = downloads.find(id)
    fun localSource(wanted: String): ResolvedSource? {
        val file = if (wanted == "video") download.fileForVideo() else download.file
        if (file != null) {
            if (wanted != "video" || download.splitVideoFile == null) return ResolvedSource.localFile(file)
            if (allowSplit) {
                val audio = checkNotNull(download.file)
                return ResolvedSource.localFile(file).copy(splitAudio = ResolvedSource.localFile(audio))
            }
        }
        val copy = CompleteCopyLookup.compatible(id, wanted, quality, context) ?: return null
        return ResolvedSource.cacheOnly(request, copy.cacheKey, copy.totalLength, wanted)
    }

    return choosePlaybackResource(
        type, allowAudioFallback,
        connected = com.hypermusic.core.utils.NetworkUtils.isConnected(context),
        localSource = ::localSource,
        remote = {
            StreamResolutionCoordinator.resolveRepresentations(id, music, checkVideo = video, prefetch = prefetch)
        },
        quality = quality,
        toRemoteSource = { ResolvedSource.remote(it) },
        toSplitSource = if (allowSplit) { video, audio ->
            ResolvedSource.remote(video).copy(splitAudio = ResolvedSource.remote(audio), cacheKey = null)
        } else null
    )
}

internal suspend fun <T : Any> choosePlaybackResource(
    type: String,
    allowAudioFallback: Boolean,
    connected: Boolean,
    localSource: (String) -> T?,
    remote: suspend () -> Result<com.hypermusic.core.domain.StreamRepresentations>,
    quality: String,
    toRemoteSource: (com.hypermusic.core.domain.StreamDescriptor) -> T,
    toSplitSource: ((com.hypermusic.core.domain.StreamDescriptor, com.hypermusic.core.domain.StreamDescriptor) -> T)? = null
): T {
    localSource(type)?.let { return it }
    val video = type == "video"
    val fallback = if (video && allowAudioFallback) localSource("audio") else if (!video) localSource("video") else null
    if (!connected) {
        fallback?.let { return it }
        if (video) throw VideoUnavailable(VideoAvailability.OFFLINE)
        throw IOException("Audio unavailable offline")
    }
    val streams = remote().getOrElse {
        if (it is kotlinx.coroutines.CancellationException) throw it
        return fallback ?: throw it
    }
    if (video && toSplitSource != null) {
        val splitVideo = streams.splitVideo
        val audio = streams.selectAudio(quality)
        if (splitVideo != null && audio != null) return toSplitSource(splitVideo, audio)
    }
    streams.select(quality, type)?.let { return toRemoteSource(it) }
    fallback?.let { return it }
    if (video && allowAudioFallback) {
        streams.select(quality, "audio")?.let { return toRemoteSource(it) }
    }
    if (video) throw VideoUnavailable(when {
        !streams.videoChecked -> VideoAvailability.FAILED
        streams.hasUnsupportedVideo -> VideoAvailability.UNSUPPORTED
        else -> VideoAvailability.NO_VIDEO
    })
    throw IOException("No compatible audio stream")
}

/** Prefers a valid download or complete cached copy before remote resolution; pins the selected resource per attempt. */
class HyperDataSource(
    private val context: Context,
    private val preferences: PreferencesManager,
    private val music: MusicService,
    private val downloads: DownloadAvailability,
    private val resolvedRequest: Pair<Uri, ResolvedSource>? = null
) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var opened: DataSource? = null
    private var pinned: ResolvedSource? = null
    private var pinnedRequest: Uri? = null
    /** Set when this instance opened via a complete-copy cache-only path. */
    private var cacheOnly = false
    /** Track identity, type, effective quality for complete-copy registration. */
    private var openedTrackId: String? = null
    private var openedType: String? = null
    private var openedQuality: String? = null
    /** Generation at the time open was initiated. */
    private var openedGeneration: Long = 0L

    override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener }

    override fun open(dataSpec: DataSpec): Long {
        val request = dataSpec.uri
        openedTrackId = null
        openedType = null
        openedQuality = null
        cacheOnly = false
        openedGeneration = CompleteCopyLookup.generation

        val source = if (request.scheme != "hyper") {
            resolvedRequest?.takeIf { it.first == request }?.second ?: ResolvedSource(request, null, true)
        } else {
            val id = request.host ?: throw IOException("Missing media identity")
            val type = request.pathSegments.firstOrNull() ?: "audio"
            val settings = runBlocking { preferences.userSettingsFlow.first() }
            val quality = resolveEffectiveStreamQuality(context, settings)

            openedTrackId = id
            openedType = type
            openedQuality = quality

            if (pinnedRequest != request || pinned == null) {
                val selected = try {
                    resolvedRequest?.takeIf { it.first == request }?.second
                        ?: runBlocking { resolvePlaybackSource(context, request, quality, downloads, music, allowSplit = false) }
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.io.InterruptedIOException("Stream resolution interrupted").apply { initCause(e) }
                } catch (e: Exception) {
                    if (e is IOException) throw e
                    throw IOException("Stream resolution failed", e)
                }
                pinned = selected
                pinnedRequest = request
            }
            val selected = checkNotNull(pinned)
            openedType = selected.completeCopyType ?: selected.representation?.let {
                if (it.hasVideo) "video" else "audio"
            } ?: type
            selected
        }

        cacheOnly = source.isCacheOnly

        if (source.localLength != null) {
            val file = File(source.uri.path ?: throw IOException("Local media path unavailable"))
            if (!file.isFile || file.length() != source.localLength || file.lastModified() != source.localModifiedAt) {
                throw java.io.FileNotFoundException("Selected local resource changed; a new playback attempt is required")
            }
        }
        val remaining = source.cachedLength?.minus(dataSpec.position)
        if (cacheOnly && remaining != null) {
            if (remaining < 0) throw DataSourceException(androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            if (remaining == 0L) return 0L
        }
        val delegate = if (source.local) upstreamFactory(context).createDataSource()
            else if (cacheOnly) cacheOnlyFactory(context).createDataSource()
            else cacheFactory(context).createDataSource()
        SourceAttempts.remember(request, source)
        listeners.forEach(delegate::addTransferListener)
        opened = delegate
        try {
            val builder = dataSpec.buildUpon().setUri(source.uri).setKey(source.cacheKey)
            if (cacheOnly && remaining != null) {
                val length = dataSpec.length.takeIf { it > 0 } ?: remaining
                builder.setLength(minOf(length, remaining))
            }
            return delegate.open(builder.build())
        } catch (e: Exception) {
            if (cacheOnly) {
                val tId = openedTrackId
                pinned?.cacheKey?.let { CompleteCopyLookup.invalidateResource(it, context) }
                pinned = null
                pinnedRequest = null
                cacheOnly = false
                runCatching { delegate.close() }
                opened = null
                throw Cache.CacheException("Cache-only open failed for track $tId", e)
            }
            runCatching { delegate.close() }
            opened = null
            throw e
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        try {
            return opened?.read(buffer, offset, length) ?: -1
        } catch (e: Exception) {
            if (cacheOnly) {
                val tId = openedTrackId
                pinned?.cacheKey?.let { CompleteCopyLookup.invalidateResource(it, context) }
                pinned = null
                pinnedRequest = null
                cacheOnly = false
                runCatching { opened?.close() }
                opened = null
                throw Cache.CacheException("Cache-only read failed for track $tId", e)
            }
            throw e
        }
    }
    override fun getUri(): Uri? = opened?.uri ?: pinned?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = opened?.responseHeaders ?: emptyMap()
    override fun close() {
        try { opened?.close() }
        finally {
            if (!cacheOnly) {
                val tId = openedTrackId; val tType = openedType; val tQuality = openedQuality
                val key = pinned?.cacheKey
                if (tId != null && tType != null && tQuality != null && key != null) {
                    val metaLen = ContentMetadata.getContentLength(HyperCache.getInstance(context).getContentMetadata(key))
                    if (metaLen > 0L) {
                        CompleteCopyLookup.register(tId, tType, tQuality, key, metaLen, context, openedGeneration)
                    }
                }
            }
            openedTrackId = null
            openedType = null
            openedQuality = null
            cacheOnly = false
            opened = null
        }
    }

    companion object {
        fun upstreamFactory(context: Context) = DefaultDataSource.Factory(
            context,
            DataSource.Factory { ClientMatchedHttpDataSource() }
        )
        fun cacheFactory(context: Context) = CacheDataSource.Factory()
            .setCache(HyperCache.getInstance(context))
            .setUpstreamDataSourceFactory(upstreamFactory(context))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        /** Cache-only factory: no upstream, reads only from cached spans. */
        fun cacheOnlyFactory(context: Context) = CacheDataSource.Factory()
            .setCache(HyperCache.getInstance(context))
            .setFlags(0)
    }
}

private class ClientMatchedHttpDataSource : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var delegate: DefaultHttpDataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        delegate?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val userAgent = com.hypermusic.core.extractor.engine.StreamHttpHeaders.userAgentForStream(dataSpec.uri.toString())
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(8_000)
            .setAllowCrossProtocolRedirects(false)
            .createDataSource()
        listeners.forEach(http::addTransferListener)
        delegate = http
        return try {
            http.open(dataSpec)
        } catch (t: Throwable) {
            runCatching { http.close() }
            delegate = null
            throw t
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate?.read(buffer, offset, length) ?: -1

    override fun getUri(): Uri? = delegate?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        delegate?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            delegate?.close()
        } finally {
            delegate = null
        }
    }
}

object HyperCache {
    @Volatile private var instance: SimpleCache? = null
    /** Releases the shared cache after foreground data sources have closed. */
    internal suspend fun release() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        BytePreloader.withSuspendedWrites {
            synchronized(this@HyperCache) { instance?.release(); instance = null }
        }
    }
    fun getInstance(context: Context): SimpleCache = instance ?: synchronized(this) {
        instance ?: SimpleCache(File(context.cacheDir, "hyper_media_cache"),
            LeastRecentlyUsedCacheEvictor(PreferencesManager.getCachedMediaCacheLimitMb(context).toLong() * 1024L * 1024L),
            StandaloneDatabaseProvider(context.applicationContext)).also { instance = it }
    }
    suspend fun clearCache(context: Context) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        BytePreloader.withSuspendedWrites {
            StreamUrlCache.clear()
            CompleteCopyLookup.clear(context)
            val cache = getInstance(context)
            cache.keys.toList().forEach { cache.removeResource(it) }
        }
    }
}

class HyperDataSourceFactory(
    private val context: Context,
    private val preferences: PreferencesManager = getKoin().get(),
    private val music: MusicService = getKoin().get(),
    private val downloads: DownloadAvailability = getKoin().get()
) : DataSource.Factory {
    override fun createDataSource(): DataSource = HyperDataSource(context.applicationContext, preferences, music, downloads)

    internal fun forResolved(request: Uri, source: ResolvedSource): DataSource.Factory = DataSource.Factory {
        HyperDataSource(context.applicationContext, preferences, music, downloads, request to source)
    }
}

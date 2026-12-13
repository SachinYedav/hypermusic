package com.hypermusic.core.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.hypermusic.R
import com.hypermusic.core.utils.ArtworkFileStore
import com.hypermusic.core.utils.ArtworkQuality
import com.hypermusic.core.utils.ArtworkUrlResolver
import com.hypermusic.core.utils.Logger
import coil.size.Precision
import com.hypermusic.core.data.local.dao.DownloadDao
import com.hypermusic.core.data.local.dao.TrackDao
import com.hypermusic.core.data.local.entity.DownloadEntity
import com.hypermusic.core.data.local.entity.DownloadQueueEntity
import com.hypermusic.core.data.local.entity.TrackEntity
import com.hypermusic.core.data.repository.DownloadRepository
import com.hypermusic.core.data.repository.isDownloadTempFor
import com.hypermusic.core.datastore.PreferencesManager
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.domain.StreamDescriptor
import com.hypermusic.core.extractor.engine.StreamHttpHeaders
import com.hypermusic.core.player.ResolvedSource
import com.hypermusic.core.player.StreamUrlCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class LowStorageException(message: String) : java.io.IOException(message)
private class HttpDownloadException(val statusCode: Int, message: String) : java.io.IOException(message)
private enum class TrackDownloadOutcome { COMPLETED, PAUSED, RETRY, INACTIVE, FAILED }

private fun strongEntityTag(value: String?): String? =
    value?.trim()?.takeIf { it.length >= 2 && it.first() == '"' && it.last() == '"' }

internal fun mediaPartResumeKey(source: StreamDescriptor, length: Long, entityTag: String?): String {
    val validator = strongEntityTag(entityTag)
    val identity = if (validator != null && !source.formatId.isNullOrBlank()) {
        listOf("etag", source.url.substringBefore('?'), source.formatId, source.audioTrackId,
            source.mimeType, validator, length).joinToString("\n")
    } else {
        listOf("url", source.url, length).joinToString("\n")
    }
    return ResolvedSource.remoteKey(identity).substringAfter(":").take(16)
}

class DownloadWorker(
    private val appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams), KoinComponent {

    private val trackDao: TrackDao by inject()
    private val downloadDao: DownloadDao by inject()
    private val downloadRepository: DownloadRepository by inject()
    private val musicService: MusicService by inject()
    private val preferencesManager: PreferencesManager by inject()

    companion object {
        private const val CHANNEL_ID = "hypermusic_downloads"
        private const val GROUP_KEY_DOWNLOADS = "com.hypermusic.DOWNLOADS"
        private const val MAX_CONCURRENT_DOWNLOADS = 2
        private val mediaTransfers = Semaphore(2)
        private val extractionMutex = Mutex()
        private val downloadClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
                .build()
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(2001) // Dismiss the paused-summary notification.
        notificationManager.cancel(2002) // Dismiss the completed-summary notification.
        setupNotificationChannel(notificationManager)

        appContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let {
            com.hypermusic.core.data.repository.DownloadFinalizer(it, trackDao, downloadDao).recover()
        }
        downloadDao.resetDownloadingToPending()

        // Set initial foreground info so worker is safely promoted as group summary
        setForeground(createSummaryForegroundInfo("Preparing downloads...", 0))

        val activeJobs = ConcurrentHashMap<String, Job>()
        val activeProgress = ConcurrentHashMap<String, Int>()
        val preparingVideos = ConcurrentHashMap.newKeySet<String>()
        val activeTitles = ConcurrentHashMap<String, String>()
        val activeTrackIds = ConcurrentHashMap<String, String>()

        var totalProcessed = 0
        var totalFailed = 0
        var wasPaused = false
        var lastNotificationTime = 0L

        suspend fun updateSummaryNotification(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastNotificationTime < 1000L) return
            lastNotificationTime = now

            val activeCount = activeJobs.size
            if (activeCount == 0) return

            val avgProgress = if (activeProgress.isNotEmpty()) {
                activeProgress.values.average().toInt().coerceIn(0, 100)
            } else 0

            val isPreparingVideo = activeCount == 1 && preparingVideos.isNotEmpty()
            val contentText = if (isPreparingVideo) {
                appContext.getString(R.string.download_preparing_offline_video)
            } else if (activeCount > 1) {
                "$avgProgress% • $activeCount active downloads"
            } else {
                "$avgProgress% • ${activeTitles.values.firstOrNull() ?: "Downloading"}"
            }

            try {
                setForeground(createSummaryForegroundInfo(contentText, avgProgress, indeterminate = isPreparingVideo))
            } catch (_: Exception) {}
        }

        coroutineScope {
            while (!isStopped) {
                val totalActiveAndPending = downloadDao.getActiveQueueCount()
                if (totalActiveAndPending == 0 && activeJobs.isEmpty()) {
                    break
                }

                val availableSlots = MAX_CONCURRENT_DOWNLOADS - activeJobs.size
                if (availableSlots > 0) {
                    val pendingItems = downloadDao.getNextPendingDownloads(MAX_CONCURRENT_DOWNLOADS)
                        .filterNot { activeJobs.containsKey(it.id) }.take(availableSlots)
                    if (pendingItems.isNotEmpty()) {
                        for (item in pendingItems) {
                            if (isStopped) break
                            val queueId = item.id
                            val trackId = item.trackId

                            if (downloadDao.startQueueItem(queueId, item.addedAt) == 0) continue
                            activeProgress[queueId] = item.progress
                            activeTrackIds[queueId] = trackId

                            val job = launch(start = CoroutineStart.LAZY) {
                                try {
                                    val track = trackDao.getTrackById(trackId)
                                    if (track == null) {
                                        downloadDao.updateActiveQueueStatus(queueId, item.addedAt, "FAILED")
                                        totalFailed++
                                        return@launch
                                    }
                                    activeTitles[queueId] = track.title
                                    updateSummaryNotification(force = true)

                                    when (
                                        processSingleTrack(
                                            queueItem = item,
                                            track = track,
                                            notificationManager = notificationManager
                                        ) { progress, preparing ->
                                            activeProgress[queueId] = progress
                                            if (preparing) preparingVideos.add(queueId)
                                            updateSummaryNotification(force = preparing)
                                        }
                                    ) {
                                        TrackDownloadOutcome.COMPLETED -> totalProcessed++
                                        TrackDownloadOutcome.FAILED -> totalFailed++
                                        TrackDownloadOutcome.PAUSED,
                                        TrackDownloadOutcome.RETRY,
                                        TrackDownloadOutcome.INACTIVE -> Unit
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (e is LowStorageException || isStopped) {
                                        wasPaused = true
                                        downloadDao.updateActiveQueueStatus(queueId, item.addedAt, "PAUSED")
                                    } else {
                                        totalFailed++
                                    }
                                } finally {
                                    activeProgress.remove(queueId)
                                    preparingVideos.remove(queueId)
                                    activeTitles.remove(queueId)
                                    activeTrackIds.remove(queueId)
                                    activeJobs.remove(queueId)
                                    updateSummaryNotification(force = true)
                                }
                            }
                            activeJobs[queueId] = job
                            job.start()
                        }
                    } else if (activeJobs.isEmpty()) {
                        break
                    }
                }

                delay(300)
            }

            if (isStopped) {
                activeJobs.values.forEach { it.cancel() }
                wasPaused = true
                downloadDao.resetDownloadingToPending()
            }
        }

        activeTrackIds.values.forEach { tId ->
            notificationManager.cancel(tId.hashCode())
        }

        if (!wasPaused && totalProcessed > 0) {
            val failedText = if (totalFailed > 0) " ($totalFailed failed)" else ""
            val trackWord = if (totalProcessed == 1) "track" else "tracks"
            showStaticNotification(
                "Download Complete",
                "Successfully downloaded $totalProcessed $trackWord$failedText • Tap to view downloads"
            )
        }

        Result.success()
    }

    private suspend fun processSingleTrack(
        queueItem: DownloadQueueEntity,
        track: TrackEntity,
        notificationManager: NotificationManager,
        onProgress: suspend (Int, Boolean) -> Unit
    ): TrackDownloadOutcome {
        val trackId = queueItem.trackId
        val queueId = queueItem.id
        var transferInputs: List<File> = emptyList()
        var discardInputs = false
        var audioFallbackAvailable = false

        val artworkBitmap = loadArtworkBitmap(appContext, track.localArtworkPath ?: track.artworkUrl)

        val cancelIntent = Intent(appContext, DownloadActionReceiver::class.java).apply {
            action = "ACTION_CANCEL_TRACK"
            putExtra("track_id", trackId)
        }
        val cancelPendingIntent = PendingIntent.getBroadcast(
            appContext,
            trackId.hashCode(),
            cancelIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val manageIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val managePendingIntent = PendingIntent.getActivity(
            appContext,
            CHANNEL_ID.hashCode(),
            manageIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val openDownloadsIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "downloads")
        }
        val openDownloadsPendingIntent = openDownloadsIntent?.let {
            PendingIntent.getActivity(
                appContext,
                11,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        fun postOrUpdateChildNotification(progress: Int, preparing: Boolean = false) {
            try {
                val childNotification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                    .setContentTitle(track.title)
                    .setContentText(if (preparing) appContext.getString(R.string.download_preparing_offline_video)
                        else "$progress% • ${track.artist}")
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setProgress(100, progress, preparing)
                    .setGroup(GROUP_KEY_DOWNLOADS)
                    .setGroupSummary(false)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .apply {
                        if (artworkBitmap != null) {
                            setLargeIcon(artworkBitmap)
                        }
                        if (openDownloadsPendingIntent != null) {
                            setContentIntent(openDownloadsPendingIntent)
                        }
                    }
                    .addAction(0, "Cancel", cancelPendingIntent)
                    .addAction(0, "Manage notification", managePendingIntent)
                    .build()

                notificationManager.notify(trackId.hashCode(), childNotification)
            } catch (_: Exception) {}
        }

        suspend fun showPreparingVideo() {
            ensureCurrentDownload(queueItem)
            downloadRepository.setPreparingOfflineVideo(queueItem, true)
            postOrUpdateChildNotification(100, preparing = true)
            onProgress(100, true)
        }

        try {
            val settings = preferencesManager.userSettingsFlow.first()
            val isPodcastVideo = !queueItem.audioOnly && settings.downloadPodcastsAsVideo &&
                track.trackType in setOf("podcast", "podcast_episode", "episode")
            val extractionType = if (isPodcastVideo) "video" else "audio"

            postOrUpdateChildNotification(queueItem.progress)

            // Serialize download stream resolution to reduce request bursts.
            val resolution = extractionMutex.withLock {
                delay(1_200) // Space requests to reduce rate-limit pressure.
                com.hypermusic.core.player.StreamResolutionCoordinator.resolveRepresentations(
                    trackId, musicService, checkVideo = isPodcastVideo, backgroundDownload = true
                )
            }
            val resolutionError = resolution.exceptionOrNull()
            if (resolutionError != null && isRateLimitOrBotError(resolutionError)) {
                downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "PAUSED")
                return TrackDownloadOutcome.PAUSED
            }
            val streams = resolution.getOrNull()
            val audio = streams?.selectAudio(settings.downloadQuality)
            val splitAudio = audio?.takeIf { isPodcastVideo && !it.isAlternateAudio }
            val splitVideo = streams?.splitVideo?.takeIf { splitAudio != null }
            val source = when {
                splitVideo != null -> splitVideo
                queueItem.audioOnly -> audio
                else -> streams?.select(settings.downloadQuality, extractionType)
            }
            audioFallbackAvailable = isPodcastVideo && audio != null

            if (source == null) {
                return if (audioFallbackAvailable && streams != null && (streams.videoChecked || streams.splitVideo != null)
                ) {
                    downloadDao.markVideoUnavailable(queueId, queueItem.addedAt)
                    TrackDownloadOutcome.FAILED
                } else if (queueItem.retryCount < 2) {
                    downloadDao.retryActiveQueueItem(queueId, queueItem.addedAt)
                    TrackDownloadOutcome.RETRY
                } else {
                    downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "FAILED")
                    TrackDownloadOutcome.FAILED
                }
            }

            val musicDir = appContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: throw java.io.IOException("Download storage unavailable")
            if (!musicDir.exists()) {
                musicDir.mkdirs()
            }
            val prefix = "${trackId}.${queueItem.addedAt}."
            val primary = if (splitVideo != null) checkNotNull(splitAudio) else source
            val descriptors = if (splitVideo != null) listOf(primary to "split-audio", splitVideo to "split-video")
                else listOf(primary to "media")
            val parts = coroutineScope {
                descriptors.map { (descriptor, role) ->
                    async {
                        mediaTransfers.withPermit {
                            ensureCurrentDownload(queueItem)
                            prepareMediaPart(descriptor, musicDir, prefix, role)
                        }
                    }
                }.awaitAll()
            }
            val currentTemp = parts.first().file
            val videoPart = parts.getOrNull(1)?.file
            transferInputs = parts.map { it.file }
            musicDir.listFiles().orEmpty().filter {
                it.isDownloadTempFor(trackId, queueItem.addedAt) && it !in transferInputs
            }.forEach { it.delete() }
            val fileExtension = primary.suffix?.takeIf { it.matches(Regex("[a-z0-9]+")) } ?: "media"
            val resourceVersion = ResolvedSource.remoteKey(transferInputs.joinToString("\n") { it.name })
                .substringAfter(":").take(16)
            val target = File(musicDir, "${trackId}.${resourceVersion}.${fileExtension}")

            val picturesDir = appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            if (picturesDir != null && !picturesDir.exists()) {
                picturesDir.mkdirs()
            }
            val artworkFile = picturesDir?.let { File(it, "${trackId}_art.jpg") }

            val reportProgress: suspend (Int) -> Unit = { progress ->
                postOrUpdateChildNotification(progress)
                onProgress(progress, false)
            }
            var savedArtworkPath = track.localArtworkPath?.let(::File)
                ?.takeIf { it.isFile && it.length() > 0L }?.absolutePath
                ?: artworkFile?.takeIf { it.isFile && it.length() > 0L }?.absolutePath
            val (downloadedBytes, coverBitmap) = coroutineScope {
                val cover = async {
                    if (artworkFile == null || savedArtworkPath != null) null
                    else loadArtworkBitmap(appContext, ArtworkUrlResolver.resolveUrl(track.artworkUrl, ArtworkQuality.HERO), 1200)
                }
                val bytes = downloadMediaParts(queueItem, parts, reportProgress)
                if (isPodcastVideo && !cover.isCompleted) {
                    cover.cancel()
                    bytes to artworkBitmap
                } else bytes to (cover.await() ?: artworkBitmap)
            }
            if (isPodcastVideo) {
                showPreparingVideo()
                try {
                    PodcastVideoVerifier.verify(currentTemp, videoPart)
                } catch (_: Exception) {
                    ensureCurrentDownload(queueItem)
                    discardInputs = true
                    if (audioFallbackAvailable) downloadDao.markVideoUnavailable(queueId, queueItem.addedAt)
                    else downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "FAILED")
                    return TrackDownloadOutcome.FAILED
                }
            }

            ensureCurrentDownload(queueItem)

            if (artworkFile != null && savedArtworkPath == null && coverBitmap != null) {
                var tempArtworkFile: File? = null
                try {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (isStopped) {
                        downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "PAUSED")
                        return TrackDownloadOutcome.PAUSED
                    }
                    tempArtworkFile = File.createTempFile("${trackId}_art_", ".tmp", artworkFile.parentFile)
                    FileOutputStream(tempArtworkFile).use { output ->
                        if (!coverBitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)) {
                            throw java.io.IOException("Artwork could not be saved")
                        }
                        output.flush()
                        output.fd.sync()
                    }
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    savedArtworkPath = ArtworkFileStore.install(tempArtworkFile, artworkFile)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.w("Keeping existing artwork after an optional cover download failed", e)
                    if (isStopped) {
                        downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "PAUSED")
                        return TrackDownloadOutcome.PAUSED
                    }
                } finally {
                    tempArtworkFile?.delete()
                }
            }

            val finished = com.hypermusic.core.data.repository.DownloadFinalizer(
                musicDir, trackDao, downloadDao
            ).finish(currentTemp, target,
                record = DownloadEntity(
                    trackId = trackId,
                    downloadedAt = System.currentTimeMillis(),
                    sizeBytes = downloadedBytes,
                    status = "COMPLETED",
                    mimeType = primary.mimeType,
                    formatId = if (videoPart != null) null else source.formatId,
                    hasVideo = videoPart != null || source.hasVideo,
                    videoSizeBytes = videoPart?.length()
                ),
                queue = queueItem,
                artwork = savedArtworkPath,
                videoTemp = videoPart
            )
            return if (finished) TrackDownloadOutcome.COMPLETED else TrackDownloadOutcome.INACTIVE

        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            if (e is LowStorageException) {
                throw e
            } else if (isStopped) {
                downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "PAUSED")
                return TrackDownloadOutcome.PAUSED
            } else if (isRateLimitOrBotError(e)) {
                downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "PAUSED")
                return TrackDownloadOutcome.PAUSED
            } else {
                val current = downloadDao.getQueueItem(queueId)
                if (current?.addedAt != queueItem.addedAt || current.status != "DOWNLOADING") {
                    discardInputs = current?.addedAt != queueItem.addedAt
                    return TrackDownloadOutcome.INACTIVE
                }
                if (e is HttpDownloadException && e.statusCode == 403) {
                    StreamUrlCache.remove(trackId)
                }
                return if (queueItem.retryCount < 2) {
                    downloadDao.retryActiveQueueItem(queueId, queueItem.addedAt)
                    TrackDownloadOutcome.RETRY
                } else if (audioFallbackAvailable) {
                    discardInputs = true
                    downloadDao.markVideoUnavailable(queueId, queueItem.addedAt)
                    TrackDownloadOutcome.FAILED
                } else {
                    discardInputs = true
                    downloadDao.updateActiveQueueStatus(queueId, queueItem.addedAt, "FAILED")
                    TrackDownloadOutcome.FAILED
                }
            }
        } finally {
            downloadRepository.setPreparingOfflineVideo(queueItem, false)
            if (discardInputs) transferInputs.forEach { it.delete() }
            notificationManager.cancel(trackId.hashCode())
        }
    }

    private suspend fun ensureCurrentDownload(queue: DownloadQueueEntity) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val current = downloadDao.getQueueItem(queue.id)
        if (isStopped || current?.addedAt != queue.addedAt || current.status != "DOWNLOADING") {
            throw java.io.IOException("Download no longer active")
        }
    }

    private fun ensureFreeSpace(directory: File, requiredBytes: Long) {
        val available = android.os.StatFs(directory.path).availableBytes
        if (available < requiredBytes + (50L * 1024 * 1024)) {
            throw LowStorageException("Not enough storage space available")
        }
    }

    private fun isRateLimitOrBotError(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(16).any {
            it is SignInConfirmNotBotException ||
                it is ReCaptchaException ||
                (it is HttpDownloadException && it.statusCode == 429)
        }

    private data class MediaPart(val url: String, val file: File, val length: Long, val entityTag: String?)

    private suspend fun downloadMediaParts(
        queue: DownloadQueueEntity,
        parts: List<MediaPart>,
        onProgress: suspend (Int) -> Unit
    ): Long = coroutineScope {
        val totalLength = parts.sumOf { it.length }
        val transferred = parts.map { it.file.length().takeIf { size -> size <= it.length } ?: 0L }.toLongArray()
        ensureFreeSpace(parts.first().file.parentFile ?: appContext.filesDir, totalLength - transferred.sum())

        val progressLock = Mutex()
        var lastProgress = -1
        var lastUpdate = 0L
        suspend fun publishProgress(force: Boolean = false) {
            val progress = (transferred.sum() * 100 / totalLength).toInt()
            val now = SystemClock.elapsedRealtime()
            if (progress == lastProgress || (!force && now - lastUpdate < 1000L)) return
            ensureCurrentDownload(queue)
            downloadDao.updateQueueProgress(queue.id, queue.addedAt, progress)
            onProgress(progress)
            lastProgress = progress
            lastUpdate = now
        }

        publishProgress(force = true)
        val remainingParts = parts.indices.filter { transferred[it] < parts[it].length }
        remainingParts.map { index ->
            async {
                mediaTransfers.withPermit {
                    ensureCurrentDownload(queue)
                    downloadFileChunkedResumable(parts[index], queue) { bytes ->
                        progressLock.withLock {
                            transferred[index] = bytes
                            publishProgress()
                        }
                    }
                }
            }
        }.awaitAll()
        publishProgress(force = true)
        totalLength
    }

    private suspend fun <T> executeDownloadCall(request: Request, block: suspend (okhttp3.Response) -> T): T {
        val call = downloadClient.newCall(request)
        val cancellationHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        return try {
            call.execute().use { block(it) }
        } catch (e: java.io.IOException) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            cancellationHandle?.dispose()
        }
    }

    private suspend fun prepareMediaPart(source: StreamDescriptor, directory: File, prefix: String, role: String): MediaPart {
        val request = Request.Builder()
            .url(source.url)
            .head()
            .header("Accept-Encoding", "identity")
            .header("User-Agent", StreamHttpHeaders.userAgentForStream(source.url))
            .build()
        return executeDownloadCall(request) { response ->
            if (!response.isSuccessful) throw HttpDownloadException(response.code, "Download HEAD request failed: ${response.code}")
            val length = response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
                ?: throw java.io.IOException("Download length unavailable")
            val etag = strongEntityTag(response.header("ETag"))
            val key = mediaPartResumeKey(source, length, etag)
            MediaPart(source.url, File(directory, "$prefix$key.$role.tmp"), length, etag)
        }
    }

    private suspend fun downloadFileChunkedResumable(
        part: MediaPart,
        queue: DownloadQueueEntity,
        onBytesTransferred: suspend (Long) -> Unit
    ) {
        val chunkSize = 8L * 1024 * 1024 // 8 MiB chunks over pooled connections.
        val buffer = ByteArray(8 * 1024)
        val userAgent = StreamHttpHeaders.userAgentForStream(part.url)
        var lastCheckpoint = SystemClock.elapsedRealtime()

        RandomAccessFile(part.file, "rw").use { raf ->
            if (raf.length() > part.length) raf.setLength(0)
            var downloadedBytes = raf.length()
            raf.seek(downloadedBytes)

            while (downloadedBytes < part.length) {
                ensureCurrentDownload(queue)

                val endByte = minOf(downloadedBytes + chunkSize - 1, part.length - 1)

                val request = Request.Builder()
                    .url(part.url)
                    .get()
                    .header("Range", "bytes=$downloadedBytes-$endByte")
                    .header("Accept-Encoding", "identity")
                    .header("User-Agent", userAgent)
                    .apply { part.entityTag?.let { header("If-Range", it) } }
                    .build()

                executeDownloadCall(request) { response ->
                    val status = response.code
                    if (status != 200 && status != 206) {
                        throw HttpDownloadException(status, "Download HTTP request failed: $status")
                    }
                    val responseTag = response.header("ETag")
                    if (part.entityTag != null && (responseTag != null || status == 200) &&
                        strongEntityTag(responseTag) != part.entityTag
                    ) {
                        throw java.io.IOException("Download representation changed")
                    }
                    if (status == 200) {
                        // A range-ignoring server sends the entire resource.
                        raf.setLength(0)
                        raf.seek(0)
                        downloadedBytes = 0
                        onBytesTransferred(0)
                    } else {
                        val range = response.header("Content-Range")
                        if (range != "bytes $downloadedBytes-$endByte/${part.length}") {
                            throw java.io.IOException("Mismatched download range")
                        }
                    }
                    val responseEnd = if (status == 200) part.length else endByte + 1
                    val body = response.body ?: throw java.io.IOException("Empty download response")
                    body.byteStream().use { input ->
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            currentCoroutineContext().ensureActive()
                            if (downloadedBytes + bytesRead > responseEnd) throw java.io.IOException("Oversized download response")
                            raf.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastCheckpoint >= 500L) {
                                ensureCurrentDownload(queue)
                                onBytesTransferred(downloadedBytes)
                                lastCheckpoint = now
                            }
                        }
                        if (downloadedBytes != responseEnd) throw java.io.IOException("Truncated download response")
                    }
                }
                onBytesTransferred(downloadedBytes)
            }
        }
    }

    private suspend fun loadArtworkBitmap(context: Context, url: String?, size: Int = 192): Bitmap? {
        if (url.isNullOrBlank()) return null
        return try {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(size, size)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .build()
            val result = Coil.imageLoader(context).execute(request)
            (result.drawable as? BitmapDrawable)?.bitmap
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun setupNotificationChannel(notificationManager: NotificationManager) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "HyperMusic Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Download progress and status notifications"
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun showStaticNotification(title: String, content: String) {
        val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        setupNotificationChannel(notificationManager)

        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "library")
            putExtra("library_filter", "Downloads")
        }
        val viewPendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                appContext, 2002, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val manageIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val managePendingIntent = PendingIntent.getActivity(
            appContext,
            CHANNEL_ID.hashCode() + 1,
            manageIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notificationBuilder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (viewPendingIntent != null) {
                    setContentIntent(viewPendingIntent)
                    addAction(0, "View", viewPendingIntent)
                }
                addAction(0, "Manage notification", managePendingIntent)
            }

        notificationManager.notify(2002, notificationBuilder.build())
    }

    private fun createSummaryForegroundInfo(
        content: String,
        progress: Int,
        indeterminate: Boolean = false
    ): ForegroundInfo {
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "downloads")
        }
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                appContext, 10, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val summaryNotification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setContentTitle("HyperMusic Downloads")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, progress, indeterminate)
            .setGroup(GROUP_KEY_DOWNLOADS)
            .setGroupSummary(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (pendingIntent != null) {
                    setContentIntent(pendingIntent)
                }
            }
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return ForegroundInfo(
                this.id.hashCode(),
                summaryNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            return ForegroundInfo(this.id.hashCode(), summaryNotification)
        }
    }
}

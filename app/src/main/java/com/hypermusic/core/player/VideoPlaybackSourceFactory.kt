@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.hypermusic.core.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal class VideoPlaybackSourceFactory(
    private val delegate: MediaSource.Factory,
    private val dataSourceFactory: HyperDataSourceFactory,
    private val context: Context,
    private val resolve: suspend (Uri) -> ResolvedSource
) : MediaSource.Factory by delegate {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val uri = mediaItem.localConfiguration?.uri
        if (uri?.scheme != "hyper" || uri.pathSegments.firstOrNull() != "video") {
            return delegate.createMediaSource(mediaItem)
        }
        return VideoPlaybackSource(mediaItem, uri)
    }

    private inner class VideoPlaybackSource(
        private val item: MediaItem,
        private val request: Uri
    ) : CompositeMediaSource<Unit>() {
        private var resolution: CoroutineScope? = null
        private var failure: IOException? = null
        private var child: MediaSource? = null

        override fun getMediaItem(): MediaItem = item

        override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
            super.prepareSourceInternal(mediaTransferListener)
            val handler = Handler(checkNotNull(Looper.myLooper()))
            val scope = CoroutineScope(Dispatchers.IO)
            resolution = scope
            scope.launch {
                try {
                    val selected = resolve(request)
                    handler.post {
                        if (resolution !== scope) return@post
                        val audio = selected.splitAudio
                        val source = if (audio != null) {
                            SourceAttempts.remember(request, selected)
                            fun splitPart(source: ResolvedSource, mediaItem: MediaItem): MediaSource {
                                val factory = if (source.local) dataSourceFactory.forResolved(source.uri, source)
                                    else HyperDataSource.cacheFactory(context)
                                return ProgressiveMediaSource.Factory(factory).createMediaSource(mediaItem)
                            }
                            MergingMediaSource(
                                true, true,
                                splitPart(selected, item.buildUpon().setUri(selected.uri)
                                    .setCustomCacheKey(if (selected.local) null else ResolvedSource.remoteKey(selected.uri.toString()))
                                    .build()),
                                splitPart(audio, MediaItem.Builder().setUri(audio.uri)
                                    .setCustomCacheKey(audio.cacheKey).build())
                            )
                        } else {
                            ProgressiveMediaSource.Factory(dataSourceFactory.forResolved(request, selected))
                                .createMediaSource(item)
                        }
                        child = source
                        prepareChildSource(Unit, source)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    handler.post {
                        if (resolution === scope) {
                            failure = error as? IOException ?: IOException("Video source resolution failed", error)
                        }
                    }
                }
            }
        }

        override fun maybeThrowSourceInfoRefreshError() {
            failure?.let { throw it }
            super.maybeThrowSourceInfoRefreshError()
        }

        override fun onChildSourceInfoRefreshed(id: Unit, mediaSource: MediaSource, timeline: Timeline) {
            refreshSourceInfo(object : ForwardingTimeline(timeline) {
                override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
                    super.getWindow(windowIndex, window, defaultPositionProjectionUs).apply { mediaItem = item }
            })
        }

        override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
            checkNotNull(child).createPeriod(id, allocator, startPositionUs)

        override fun releasePeriod(mediaPeriod: MediaPeriod) {
            checkNotNull(child).releasePeriod(mediaPeriod)
        }

        override fun releaseSourceInternal() {
            resolution?.cancel()
            resolution = null
            super.releaseSourceInternal()
            child = null
            failure = null
        }
    }
}

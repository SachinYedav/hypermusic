package com.hypermusic.core.player

import com.hypermusic.core.data.repository.AvailableDownload
import com.hypermusic.core.data.repository.DownloadState
import com.hypermusic.core.data.repository.PlaybackSnapshotCodec
import com.hypermusic.core.data.repository.PlaybackStateSnapshot
import com.hypermusic.core.data.repository.restoreQueue
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.domain.StreamDescriptor
import com.hypermusic.core.domain.StreamRepresentations
import com.hypermusic.core.model.Track
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class PlaybackModeTest {
    private val audio = StreamDescriptor("https://example.test/audio?expire=4000")
    private val video = StreamDescriptor("https://example.test/video?expire=5000", hasVideo = true)
    private val audioOnly = StreamRepresentations(mapOf("normal" to audio), null)
    private val both = audioOnly.copy(video = video)

    @Test
    fun audioAndVideoUseOneFlightAndTheSameCachedExtraction() = runBlocking {
        withTimeout(5_000) {
            val playableAudio = audio.copy(url = "https://example.test/audio")
            val playableVideo = video.copy(url = "https://example.test/video")
            val playable = StreamRepresentations(mapOf("normal" to playableAudio), playableVideo)
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            val music = extractionService {
                calls.incrementAndGet()
                started.complete(Unit)
                finish.await()
                Result.success(playable)
            }
            val id = UUID.randomUUID().toString()
            val first = async { StreamResolutionCoordinator.resolveStreamSource(id, "normal", "audio", music) }
            started.await()
            // Enter the second request while the first extraction is still suspended.
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                StreamResolutionCoordinator.resolveStreamSource(id, "high", "video", music)
            }
            finish.complete(Unit)
            assertEquals(playableAudio, first.await().getOrThrow())
            assertEquals(playableVideo, second.await().getOrThrow())
            assertEquals(playable, StreamResolutionCoordinator.resolveRepresentations(id, music, checkVideo = true).getOrThrow())
            assertEquals(1, calls.get())
        }
    }

    @Test
    fun expiresAtSignedUrlMarginAndRejectsStaleCachePublication() {
        var time = 0L
        val cache = RepresentationCache { time }
        val original = cache.generation
        cache.put("id", both, original)
        assertEquals(video, cache.get("id", checkVideo = true)?.video)
        time = 3_400_000
        assertNull(cache.get("id", checkVideo = false))
        cache.clear()
        cache.put("id", both, original)
        assertNull(cache.get("id", checkVideo = true))
    }

    @Test
    fun videoFailureKeepsWorkingAudioAndPartialFailureRemainsRetryable() {
        val cache = RepresentationCache { 0L }
        cache.put("id", both, cache.generation)
        cache.remove("id", video)
        assertEquals(audio, cache.get("id", checkVideo = false)?.select("normal", "audio"))
        assertNull(cache.get("id", checkVideo = true))
        cache.put("id", audioOnly.copy(videoChecked = false), cache.generation)
        assertNull(cache.get("id", checkVideo = true))
        assertEquals(audio, cache.get("id", checkVideo = false)?.select("normal", "audio"))
        cache.put("id", audioOnly, cache.generation)
        assertEquals(audioOnly, cache.get("id", checkVideo = true))
        assertEquals(video, StreamRepresentations(emptyMap(), video).select("high", "audio"))
    }

    @Test
    fun knownDownloadsUseTheirFlagAndLegacyDownloadsInspectTheirFile() {
        val file = File("episode.mp4")
        val download = AvailableDownload(DownloadState.VALID, file, true)
        assertEquals(file, download.fileForVideo { error("Known video needs no inspection") })
        assertNull(download.copy(hasVideo = false).fileForVideo { error("Known audio needs no inspection") })
        assertEquals(file, download.copy(hasVideo = null).fileForVideo { it == file })
        assertNull(download.copy(hasVideo = null).fileForVideo { false })
        assertNull(download.copy(file = null).fileForVideo { error("Missing file needs no inspection") })
    }

    @Test
    fun audioDownloadDoesNotShadowVideoAndCompleteVideoWorksOffline() = runBlocking {
        assertEquals(video.url, choosePlaybackResource(
            "video", false, true, { if (it == "audio") "audio download" else null },
            { Result.success(both) }, "normal", StreamDescriptor::url
        ))
        assertEquals("complete video copy", choosePlaybackResource(
            "video", false, false, { if (it == "video") "complete video copy" else "audio download" },
            { error("Offline copy must avoid extraction") }, "normal", StreamDescriptor::url
        ))
        val failure = runCatching {
            choosePlaybackResource("video", false, false, { if (it == "audio") "audio download" else null },
                { error("Offline lookup must avoid extraction") }, "normal", StreamDescriptor::url)
        }.exceptionOrNull()
        assertEquals(VideoAvailability.OFFLINE, (failure as VideoUnavailable).availability)
    }

    @Test
    fun podcastDefaultFallsBackToAudioAndStrictVideoReportsAbsenceOrFailure() = runBlocking {
        assertEquals(audio.url, choosePlaybackResource(
            "video", true, true, { null }, { Result.success(audioOnly) }, "normal", StreamDescriptor::url
        ))
        for ((checked, expected) in listOf(true to VideoAvailability.NO_VIDEO, false to VideoAvailability.FAILED)) {
            val failure = runCatching {
                choosePlaybackResource(
                    "video", false, true, { null }, { Result.success(audioOnly.copy(videoChecked = checked)) },
                    "normal", StreamDescriptor::url
                )
            }.exceptionOrNull()
            assertEquals(expected, (failure as VideoUnavailable).availability)
        }
        assertEquals("working downloaded audio", choosePlaybackResource(
            "video", true, true, { if (it == "audio") "working downloaded audio" else null },
            { Result.failure(IOException("Video failed")) }, "normal", StreamDescriptor::url
        ))
    }

    @Test
    fun commandsAreScopedToAnOccurrenceAndGenerationAndMuxedSwitchesStayOnSource() {
        val current = PlaybackModeState(entryId = "first", effective = PlaybackMode.VIDEO, generation = 7)
        assertTrue(current.accepts("first", 7))
        assertFalse(current.accepts("duplicate", 7))
        assertFalse(current.accepts("first", 6))
        assertEquals(ModeChange.RENDER_AUDIO, modeChange(PlaybackMode.AUDIO, hasMuxedTracks = true))
        assertEquals(ModeChange.RENDER_VIDEO, modeChange(PlaybackMode.VIDEO, hasMuxedTracks = true))
        assertEquals(ModeChange.RESOLVE_VIDEO, modeChange(PlaybackMode.VIDEO, hasMuxedTracks = false))
    }

    @Test
    fun resourceReplacementRestoresTraversalPositionAndPlaybackIntent() {
        val calls = mutableListOf<String>()
        fun change(resource: String, resumeAt: Long, playing: Boolean) {
            replacePlaybackResource(
                resumeAt, playing, listOf("second", "first", "third"),
                replace = { calls += resource },
                restoreTraversal = { calls += it.joinToString(",") },
                seek = { calls += "seek $it" },
                prepare = { calls += "prepare" },
                restorePlayIntent = { calls += "playing $it" }
            )
        }
        change("video", 12_400, true)
        change("audio", 12_400, false)
        assertEquals(listOf(
            "video", "second,first,third", "seek 12400", "prepare", "playing true",
            "audio", "second,first,third", "seek 12400", "prepare", "playing false"
        ), calls)
    }

    @Test
    fun snapshotRestoresExplicitChoiceForOnlyOneDuplicateAndIgnoresLegacyVideoBoolean() {
        val first = Track("same", title = "Episode", artist = "Host", trackType = "podcast_episode", queueEntryId = "first")
        val second = first.copy(queueEntryId = "duplicate")
        val snapshot = PlaybackStateSnapshot(
            listOf(first, second), 0, 42, 90, false, 0, true,
            modeOverrides = mapOf("first" to PlaybackMode.AUDIO, "removed" to PlaybackMode.VIDEO)
        )
        val restored = requireNotNull(PlaybackSnapshotCodec.decode(PlaybackSnapshotCodec.encode(snapshot)))
            .restoreQueue(allowExplicit = true)
        assertEquals(mapOf("first" to PlaybackMode.AUDIO), restored.modeOverrides)
        assertEquals(PlaybackMode.VIDEO, defaultPlaybackMode(second))
        assertEquals(PlaybackMode.AUDIO, defaultPlaybackMode(second.copy(trackType = null)))
        val legacy = """{"version":2,"isVideoMode":true,"queueTracks":[{"id":"same","title":"Song","artist":"Artist","queueEntryId":"first"}]}"""
        assertTrue(requireNotNull(PlaybackSnapshotCodec.decode(legacy)).restoreQueue(true).modeOverrides.isEmpty())
    }

    @Test
    fun initialModeAvoidsAudioFlashForVideoAndHonorsCachedAbsenceAndOverrides() {
        assertEquals(
            InitialModeDecision(PlaybackMode.AUDIO, VideoAvailability.NO_VIDEO),
            resolveInitialMode(supportsVideo = false, PlaybackMode.AUDIO, overrideMode = null, cached = null)
        )
        assertEquals(
            InitialModeDecision(PlaybackMode.VIDEO, VideoAvailability.UNKNOWN),
            resolveInitialMode(supportsVideo = true, PlaybackMode.VIDEO, overrideMode = null, cached = null)
        )
        assertEquals(
            InitialModeDecision(PlaybackMode.AUDIO, VideoAvailability.NO_VIDEO),
            resolveInitialMode(supportsVideo = true, PlaybackMode.VIDEO, overrideMode = null, cached = audioOnly)
        )
        assertEquals(
            InitialModeDecision(PlaybackMode.AUDIO, VideoAvailability.UNSUPPORTED),
            resolveInitialMode(
                supportsVideo = true,
                PlaybackMode.VIDEO,
                overrideMode = null,
                cached = audioOnly.copy(hasUnsupportedVideo = true)
            )
        )
        assertEquals(
            InitialModeDecision(PlaybackMode.AUDIO, VideoAvailability.AVAILABLE),
            resolveInitialMode(supportsVideo = true, PlaybackMode.VIDEO, overrideMode = PlaybackMode.AUDIO, cached = both)
        )
        assertEquals(
            InitialModeDecision(PlaybackMode.VIDEO, VideoAvailability.UNKNOWN),
            resolveInitialMode(supportsVideo = true, PlaybackMode.AUDIO, overrideMode = PlaybackMode.VIDEO, cached = null)
        )
        assertEquals(
            InitialModeDecision(PlaybackMode.VIDEO, VideoAvailability.AVAILABLE),
            resolveInitialMode(
                supportsVideo = true,
                PlaybackMode.VIDEO,
                overrideMode = null,
                cached = audioOnly.copy(hasUnsupportedVideo = true),
                hasLocalVideo = true
            )
        )
        assertEquals(
            InitialModeDecision(PlaybackMode.AUDIO, VideoAvailability.AVAILABLE),
            resolveInitialMode(
                supportsVideo = true,
                PlaybackMode.VIDEO,
                overrideMode = PlaybackMode.AUDIO,
                cached = audioOnly,
                hasLocalVideo = true
            )
        )
    }

    private fun extractionService(extract: suspend (String) -> Result<StreamRepresentations>): MusicService {
        val delegate = Proxy.newProxyInstance(MusicService::class.java.classLoader, arrayOf(MusicService::class.java)) {
                _, method, _ -> error("Unexpected call: " + method.name)
        } as MusicService
        return object : MusicService by delegate {
            override suspend fun getStreamRepresentations(videoId: String): Result<StreamRepresentations> = extract(videoId)
        }
    }
}

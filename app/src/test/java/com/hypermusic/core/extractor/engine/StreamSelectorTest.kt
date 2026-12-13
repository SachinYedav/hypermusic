package com.hypermusic.core.extractor.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.VideoStream

class StreamSelectorTest {
    @Test
    fun eachQualityStaysOnTheOriginalAudioTrack() {
        val streams = listOf(
            stream("dub", AudioTrackType.DUBBED, 48),
            stream("dub", AudioTrackType.DUBBED, 256),
            stream("original", AudioTrackType.ORIGINAL, 64),
            stream("original", AudioTrackType.ORIGINAL, 128),
            stream("original", AudioTrackType.ORIGINAL, 160),
            stream("alternate-original", AudioTrackType.ORIGINAL, 192)
        )

        assertEquals(64, StreamSelector.audio(streams, "data_saver")?.averageBitrate)
        assertEquals(128, StreamSelector.audio(streams, "normal")?.averageBitrate)
        assertEquals(160, StreamSelector.audio(streams, "high")?.averageBitrate)
    }

    @Test
    fun keepsPlaybackAvailableWithoutAnOriginalTrack() {
        val dub = stream("dub", AudioTrackType.DUBBED, 128)
        assertEquals(dub, StreamSelector.audio(listOf(dub), "normal"))
    }

    @Test
    fun selectsOriginalOpusEvenWhenThereIsNoAacEncode() {
        val aac = stream("original", AudioTrackType.ORIGINAL, 128)
        val opus = stream("original", AudioTrackType.ORIGINAL, 160, MediaFormat.WEBMA_OPUS)
        val dub = stream("dub", AudioTrackType.DUBBED, 256)

        assertEquals(opus, StreamSelector.audio(listOf(dub, opus, aac), "high"))
        assertEquals(opus, StreamSelector.audio(listOf(dub, opus), "high"))
    }

    @Test
    fun splitVideoPrefersLowResolutionAvcAndKeepsAv1AsFallback() {
        val av1 = video("av01.0.04M.08", 360)
        val avc = video("avc1.4d401e", 480)
        val hdAvc = video("avc1.640028", 1080)

        assertEquals(avc, StreamSelector.splitVideo(listOf(av1, avc)))
        assertEquals(av1, StreamSelector.splitVideo(listOf(av1, hdAvc)))
        assertEquals(av1, StreamSelector.splitVideo(listOf(av1)))
    }

    private fun stream(track: String, type: AudioTrackType, bitrate: Int, format: MediaFormat = MediaFormat.M4A): AudioStream =
        AudioStream.Builder()
            .setId("$track-$bitrate")
            .setContent("https://example.test/$track/$bitrate", true)
            .setMediaFormat(format)
            .setAudioTrackId(track)
            .setAudioTrackType(type)
            .setAverageBitrate(bitrate)
            .build()

    private fun video(codec: String, height: Int): VideoStream {
        val resolution = "${height}p"
        val itag = ItagItem(1, ItagItem.ItagType.VIDEO_ONLY, MediaFormat.MPEG_4, resolution)
            .apply { this.codec = codec }
        return VideoStream.Builder()
            .setId("$codec-$height")
            .setContent("https://example.test/$codec/$height", true)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setIsVideoOnly(true)
            .setResolution(resolution)
            .setItagItem(itag)
            .build()
    }
}

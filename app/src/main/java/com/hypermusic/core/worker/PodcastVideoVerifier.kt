package com.hypermusic.core.worker

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException

internal object PodcastVideoVerifier {
    fun verify(primary: File, video: File?) {
        if (video == null) {
            verifyTracks(primary, audio = true, video = true)
        } else {
            verifyTracks(primary, audio = true, video = false)
            verifyTracks(video, audio = false, video = true)
        }
    }

    private fun verifyTracks(file: File, audio: Boolean, video: Boolean) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val formats = (0 until extractor.trackCount).map { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME).orEmpty()
            }
            val audioIndex = formats.indexOfFirst { it.startsWith("audio/") }
            val videoIndex = formats.indexOfFirst { it.startsWith("video/") }
            if ((audioIndex >= 0) != audio || (videoIndex >= 0) != video) {
                throw IOException("Unexpected downloaded podcast tracks")
            }
            for (index in listOf(audioIndex, videoIndex).filter { it >= 0 }) {
                extractor.selectTrack(index)
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                if (extractor.sampleTrackIndex != index || extractor.sampleTime < 0) {
                    throw IOException("Downloaded podcast is missing media samples")
                }
                extractor.unselectTrack(index)
            }
        } finally {
            extractor.release()
        }
    }
}

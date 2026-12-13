package com.hypermusic.core.worker

import com.hypermusic.core.data.repository.isDownloadTempFor
import com.hypermusic.core.domain.StreamDescriptor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadResumeTest {
    @Test
    fun cleanupMatchesOnlyTheTrackAndQueueGeneration() {
        assertTrue(File("abc.1700000000000.0123456789abcdef.media.tmp").isDownloadTempFor("abc", 1700000000000))
        assertTrue(File("abc.0123456789abcdef.m4a.tmp").isDownloadTempFor("abc", 1700000000000))
        assertFalse(File("abc123.1700000000000.0123456789abcdef.media.tmp").isDownloadTempFor("abc", 1700000000000))
        assertFalse(File("abc.1700000000001.0123456789abcdef.media.tmp").isDownloadTempFor("abc", 1700000000000))
        assertFalse(File("abc.0123456789abcdef.m4a").isDownloadTempFor("abc", 1700000000000))
    }

    @Test
    fun changedSigningQueryReusesPartialBytesOnlyWithAStableValidator() {
        val source = StreamDescriptor("https://example.test/audio?expire=1", formatId = "251", audioTrackId = "original")
        val refreshed = source.copy(url = "https://example.test/audio?expire=2")
        val tag = "\"media-v1\""
        val first = mediaPartResumeKey(source, 1024, tag)

        assertEquals(first, mediaPartResumeKey(refreshed, 1024, tag))
        assertNotEquals(first, mediaPartResumeKey(refreshed, 2048, tag))
        assertNotEquals(first, mediaPartResumeKey(refreshed, 1024, "\"media-v2\""))
        assertNotEquals(first, mediaPartResumeKey(refreshed.copy(audioTrackId = "alternate"), 1024, tag))
        assertNotEquals(first, mediaPartResumeKey(refreshed.copy(url = "https://another.test/audio"), 1024, tag))
        assertNotEquals(
            mediaPartResumeKey(source, 1024, "W/$tag"),
            mediaPartResumeKey(refreshed, 1024, "W/$tag")
        )
    }
}

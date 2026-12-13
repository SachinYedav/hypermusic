package com.hypermusic.core.extractor.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.localization.Localization

class StreamHttpHeadersTest {
    @Test
    fun selectsVisionOsUserAgentForVisionOsStreamsAndChromeForOthers() {
        val localization = Localization("en", "GB")
        val visionUrl = "https://rr1---sn.googlevideo.com/videoplayback?expire=123&c=VISIONOS&itag=140"
        val webUrl = "https://rr1---sn.googlevideo.com/videoplayback?expire=123&c=WEB&itag=140"
        val plainUrl = "https://example.test/media.m4a"

        val visionUa = StreamHttpHeaders.userAgentForStream(visionUrl, localization)
        assertTrue(visionUa.contains("visionOS", ignoreCase = true))
        assertEquals(StreamHttpHeaders.CHROME_USER_AGENT, StreamHttpHeaders.userAgentForStream(webUrl, localization))
        assertEquals(StreamHttpHeaders.CHROME_USER_AGENT, StreamHttpHeaders.userAgentForStream(plainUrl, localization))
    }
}

package com.hypermusic.core.extractor.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCookieJarTest {
    @Test
    fun persistsAuthoritativeCookiesAndReplacesSeededDefaultsWithoutDuplicates() {
        var now = 1_000L
        val jar = SessionCookieJar(maxEntries = 10) { now }
        val url = "https://www.youtube.com/youtubei/v1/player".toHttpUrl()

        jar.seedDefaultsIfAbsent(url, listOf("SOCS=CAE=; CONSENT=PENDING+1"))
        val seeded = jar.loadForRequest(url).associate { it.name to it.value }
        assertEquals("CAE=", seeded["SOCS"])
        assertEquals("PENDING+1", seeded["CONSENT"])

        val serverCookies = listOf(
            Cookie.Builder().domain("youtube.com").path("/").name("SOCS").value("real-socs").expiresAt(now + 10_000L).secure().build(),
            Cookie.Builder().domain("youtube.com").path("/").name("VISITOR_INFO1_LIVE").value("abc").expiresAt(now + 10_000L).secure().build()
        )
        jar.saveFromResponse(url, serverCookies)

        // Subsequent seeding must not overwrite or duplicate server-provided cookies.
        jar.seedDefaultsIfAbsent(url, listOf("SOCS=CAE="))

        val active = jar.loadForRequest(url)
        assertEquals(1, active.count { it.name == "SOCS" })
        assertEquals("real-socs", active.first { it.name == "SOCS" }.value)
        assertEquals("abc", active.first { it.name == "VISITOR_INFO1_LIVE" }.value)

        now += 20_000L
        assertTrue(jar.loadForRequest(url).none { it.name == "SOCS" || it.name == "VISITOR_INFO1_LIVE" })
    }
}

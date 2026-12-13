package com.hypermusic.core.extractor.engine

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** Selects a transport User-Agent from the client identifier in a stream URL. */
object StreamHttpHeaders {
    const val CHROME_USER_AGENT: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun userAgentForStream(url: String, localization: Localization = preferredLocalization()): String {
        val client = extractQueryParam(url, "c")?.uppercase(Locale.ROOT)
        return when (client) {
            "VISIONOS" -> YoutubeParsingHelper.getVisionOsUserAgent(localization)
            "WEB", "WEB_REMIX", "MWEB", "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> CHROME_USER_AGENT
            else -> CHROME_USER_AGENT
        }
    }

    private fun preferredLocalization(): Localization =
        runCatching { NewPipe.getPreferredLocalization() }.getOrDefault(Localization.DEFAULT)

    internal fun extractQueryParam(url: String, name: String): String? {
        val query = runCatching { URI(url).rawQuery }.getOrNull()
            ?: url.substringAfter('?', "").substringBefore('#').takeIf { it.isNotEmpty() }
            ?: return null
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            if (decode(key) == name) {
                return if (eq >= 0) decode(pair.substring(eq + 1)) else ""
            }
        }
        return null
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, Charsets.UTF_8.name()) }.getOrDefault(value)
}

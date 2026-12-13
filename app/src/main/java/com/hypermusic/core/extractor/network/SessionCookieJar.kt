package com.hypermusic.core.extractor.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.LinkedHashMap

/** Thread-safe, bounded in-memory cookie jar for reusing cookies across requests. */
class SessionCookieJar(
    private val maxEntries: Int = 256,
    private val nowMs: () -> Long = System::currentTimeMillis
) : CookieJar {
    private data class Key(val domain: String, val path: String, val name: String)
    private data class Stored(val cookie: Cookie, val seeded: Boolean)

    private val cookies = object : LinkedHashMap<Key, Stored>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Stored>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = nowMs()
        pruneExpiredLocked(now)
        for (cookie in cookies) {
            // Replace any synthetic default cookie of the same name when the server sets an authoritative one.
            val iterator = this.cookies.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next().value
                if (entry.seeded && entry.cookie.name == cookie.name && entry.cookie.matches(url)) {
                    iterator.remove()
                }
            }
            val key = Key(cookie.domain, cookie.path, cookie.name)
            if (cookie.expiresAt <= now) {
                this.cookies.remove(key)
            } else {
                this.cookies[key] = Stored(cookie, seeded = false)
            }
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = nowMs()
        pruneExpiredLocked(now)
        return cookies.values.asSequence()
            .map { it.cookie }
            .filter { it.matches(url) }
            .toList()
    }

    /** Seeds caller-supplied default cookies when no matching cookie is already stored for the URL. */
    @Synchronized
    fun seedDefaultsIfAbsent(url: HttpUrl, rawCookieHeaders: List<String>, ttlMs: Long = 3_600_000L) {
        if (rawCookieHeaders.isEmpty()) return
        val now = nowMs()
        pruneExpiredLocked(now)
        val existingNames = cookies.values.asSequence()
            .map { it.cookie }
            .filter { it.matches(url) }
            .mapTo(mutableSetOf()) { it.name }
        for (header in rawCookieHeaders) {
            for (part in header.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isEmpty() || name in existingNames) continue
                val cookie = runCatching {
                    Cookie.Builder()
                        .hostOnlyDomain(url.host)
                        .path("/")
                        .name(name)
                        .value(value)
                        .expiresAt(now + ttlMs)
                        .apply { if (url.isHttps) secure() }
                        .build()
                }.getOrNull() ?: continue
                cookies[Key(cookie.domain, cookie.path, cookie.name)] = Stored(cookie, seeded = true)
                existingNames += name
            }
        }
    }

    private fun pruneExpiredLocked(now: Long) {
        val iterator = cookies.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.cookie.expiresAt <= now) iterator.remove()
        }
    }
}

package com.hypermusic.core.ringtone

import java.security.MessageDigest

object RingtonePolicy {
    const val MAX_WAVEFORM_MS = 120_000L
    const val MIN_CLIP_MS = 1_000L
    const val MAX_CLIP_MS = 40_000L

    fun isMedia(type: String?): Boolean = type in setOf(null, "song", "video", "device_local")

    fun selection(startMs: Long, endMs: Long, durationMs: Long): LongRange {
        require(durationMs >= MIN_CLIP_MS)
        val start = startMs.coerceIn(0L, durationMs - MIN_CLIP_MS)
        val end = endMs.coerceIn(start + MIN_CLIP_MS, minOf(durationMs, start + MAX_CLIP_MS))
        return start..end
    }

    fun clipId(trackId: String, startMs: Long, endMs: Long): String =
        // The trailing flags are part of the clip ID used in saved filenames.
        digest("v2|$trackId|$startMs|$endMs|false|false").take(24)

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

}

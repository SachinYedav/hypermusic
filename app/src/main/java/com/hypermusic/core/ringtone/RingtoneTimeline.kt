package com.hypermusic.core.ringtone

import kotlin.math.roundToLong

/** Drawing and gestures share the same inset coordinate space. */
data class RingtoneTimeline(val startMs: Long, val spanMs: Long, val widthPx: Float, val insetPx: Float) {
    val contentWidth: Float get() = (widthPx - 2 * insetPx).coerceAtLeast(1f)
    fun x(timeMs: Long): Float = insetPx + (timeMs - startMs).toFloat() / spanMs.coerceAtLeast(1) * contentWidth
    fun time(x: Float): Long = startMs + ((x - insetPx) / contentWidth * spanMs).roundToLong()
    fun delta(pixels: Float): Long = (pixels / contentWidth * spanMs).roundToLong()
}

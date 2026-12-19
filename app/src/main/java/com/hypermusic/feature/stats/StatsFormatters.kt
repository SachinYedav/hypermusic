package com.hypermusic.feature.stats

import com.hypermusic.core.model.StatsPeriod
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Formats listening durations, counts, hours, and calendar periods for stats and recaps. */
internal object StatsFormatters {
    private val shortDateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    private val shortYearDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
    private val fullDateFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH)

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0m"
        val totalMinutes = durationMs / 60_000L
        if (totalMinutes == 0L) {
            val secs = (durationMs / 1000L).coerceAtLeast(1L)
            return "${secs}s"
        }
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return when {
            hours > 0L && mins > 0L -> "${hours}h ${mins}m"
            hours > 0L -> "${hours}h"
            else -> "${mins}m"
        }
    }

    fun formatCompactDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    fun formatPlayCount(count: Int): String = if (count == 1) "1 play" else "$count plays"

    fun formatHourLabel(hour24: Int): String {
        val h = ((hour24 % 24) + 24) % 24
        return when {
            h == 0 -> "12:00 AM"
            h < 12 -> "$h:00 AM"
            h == 12 -> "12:00 PM"
            else -> "${h - 12}:00 PM"
        }
    }

    fun formatShortDate(date: LocalDate): String = date.format(shortDateFormatter)

    fun formatFullDate(date: LocalDate): String = date.format(fullDateFormatter)

    fun formatMonthLabel(year: Int, month: Int, fullMonth: Boolean = false): String {
        val m = Month.of(month.coerceIn(1, 12))
        val name = m.getDisplayName(if (fullMonth) TextStyle.FULL else TextStyle.SHORT, Locale.ENGLISH)
        return "$name $year"
    }

    fun formatPeriodLabel(period: StatsPeriod, referenceYear: Int = LocalDate.now().year): String = when (period) {
        is StatsPeriod.Preset -> period.timeframe.label
        is StatsPeriod.Year -> "${period.year}"
        is StatsPeriod.Month -> formatMonthLabel(period.year, period.month, fullMonth = false)
        is StatsPeriod.CustomRange -> {
            val start = minOf(period.startDate, period.endDate)
            val end = maxOf(period.startDate, period.endDate)
            when {
                start == end -> {
                    if (start.year == referenceYear) start.format(shortDateFormatter)
                    else start.format(shortYearDateFormatter)
                }
                start.year == end.year && start.year == referenceYear -> {
                    "${start.format(shortDateFormatter)} – ${end.format(shortDateFormatter)}"
                }
                else -> {
                    "${start.format(shortYearDateFormatter)} – ${end.format(shortYearDateFormatter)}"
                }
            }
        }
    }
}

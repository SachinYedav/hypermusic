package com.hypermusic.feature.stats

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StatsFormattersTest {

    @Test
    fun formatDurationHandlesZeroSecondsMinutesAndHours() {
        assertEquals("0m", StatsFormatters.formatDuration(0L))
        assertEquals("1s", StatsFormatters.formatDuration(400L))
        assertEquals("45s", StatsFormatters.formatDuration(45_000L))
        assertEquals("5m", StatsFormatters.formatDuration(5 * 60_000L))
        assertEquals("2h", StatsFormatters.formatDuration(2 * 3_600_000L))
        assertEquals("2h 15m", StatsFormatters.formatDuration(2 * 3_600_000L + 15 * 60_000L))
    }

    @Test
    fun formatCompactDurationFormatsMinutesAndHours() {
        assertEquals("0:00", StatsFormatters.formatCompactDuration(0L))
        assertEquals("0:57", StatsFormatters.formatCompactDuration(57_000L))
        assertEquals("1:05:09", StatsFormatters.formatCompactDuration(3_600_000L + 5 * 60_000L + 9_000L))
    }

    @Test
    fun formatHourLabelHandlesMidnightNoonAndWrapping() {
        assertEquals("12:00 AM", StatsFormatters.formatHourLabel(0))
        assertEquals("9:00 AM", StatsFormatters.formatHourLabel(9))
        assertEquals("12:00 PM", StatsFormatters.formatHourLabel(12))
        assertEquals("10:00 PM", StatsFormatters.formatHourLabel(22))
        assertEquals("11:00 PM", StatsFormatters.formatHourLabel(-1))
    }

    @Test
    fun formatPlayCountAndDatesUseCleanReadableLabels() {
        assertEquals("1 play", StatsFormatters.formatPlayCount(1))
        assertEquals("14 plays", StatsFormatters.formatPlayCount(14))
        val date = LocalDate.of(2026, 12, 13)
        assertEquals("Dec 13", StatsFormatters.formatShortDate(date))
        assertEquals("Sun, Dec 13, 2026", StatsFormatters.formatFullDate(date))
    }
}

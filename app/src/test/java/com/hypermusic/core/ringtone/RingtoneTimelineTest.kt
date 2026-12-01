package com.hypermusic.core.ringtone

import org.junit.Assert.*
import org.junit.Test

class RingtoneTimelineTest {
    @Test fun drawnEdgesAndPointerEdgesRepresentTheSameTimes() {
        val timeline = RingtoneTimeline(120_000, 60_000, 360f, 16f)
        assertEquals(16f, timeline.x(120_000), 0.001f)
        assertEquals(344f, timeline.x(180_000), 0.001f)
        assertEquals(120_000L, timeline.time(16f))
        assertEquals(180_000L, timeline.time(344f))
        assertEquals(150_000L, timeline.time(180f))
    }

    @Test fun narrowAndWideScreensPreserveTimeAcrossVisibleWindows() {
        for (width in listOf(240f, 360f, 720f)) for (span in listOf(5_000L, 60_000L, 120_000L)) {
            val timeline = RingtoneTimeline(3_000_000, span, width, 16f)
            for (time in listOf(timeline.startMs, timeline.startMs + span / 2, timeline.startMs + span)) {
                assertTrue(kotlin.math.abs(time - timeline.time(timeline.x(time))) <= 1)
            }
        }
    }
}

package com.hypermusic.core.recognition

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PcmWindowAssemblerTest {

    @Test
    fun `sanitizes window schedule by filtering bounds, deduplicating, and sorting`() {
        val assembler = PcmWindowAssembler(
            sampleRateHz = 16_000,
            maxDurationMs = 12_000L,
            windowScheduleMs = listOf(500L, 999L, 6_500L, 1_000L, 3_500L, 3_500L, 12_001L, 15_000L, 12_000L)
        )

        assertEquals(listOf(1_000L, 3_500L, 6_500L, 12_000L), assembler.sortedScheduleMs)
    }

    @Test
    fun `ring buffer wraparound returns exact trailing chronological samples`() {
        val sampleRate = 16_000
        val trailingSamples = 64_000
        val totalToFeed = 80_000 // 5.0 s -> wraps past trailing window by 16_000 samples
        val chunkSize = 1_000
        val assembler = PcmWindowAssembler(
            sampleRateHz = sampleRate,
            maxDurationMs = 6_000L,
            trailingWindowSamples = trailingSamples,
            windowScheduleMs = listOf(5_000L)
        )

        var emitted: PcmCaptureEvent.WindowReady? = null
        var offset = 0
        while (offset < totalToFeed) {
            val paddedChunk = ShortArray(chunkSize + 200) { Short.MIN_VALUE }
            for (i in 0 until chunkSize) {
                paddedChunk[i] = ((offset + i) % 20_000).toShort()
            }
            val result = assembler.processChunk(paddedChunk, length = chunkSize)
            if (result.windows.isNotEmpty()) {
                emitted = result.windows.single()
            }
            offset += chunkSize
        }

        val window = requireNotNull(emitted)
        val expected = ShortArray(trailingSamples) { j ->
            ((totalToFeed - trailingSamples + j) % 20_000).toShort()
        }
        assertEquals(trailingSamples, window.samples.size)
        assertArrayEquals(expected, window.samples)
        assertEquals(totalToFeed.toLong(), assembler.totalSamplesRead)
    }

    @Test
    fun `emits progressive windows with sequential attempt numbering`() {
        val assembler = PcmWindowAssembler(
            sampleRateHz = 16_000,
            maxDurationMs = 12_000L,
            trailingWindowSamples = 64_000,
            windowScheduleMs = listOf(3_500L, 6_500L, 9_500L, 12_000L)
        )
        val chunk = ShortArray(8_000)
        val emitted = mutableListOf<PcmCaptureEvent.WindowReady>()
        val completeFlags = mutableListOf<Boolean>()

        repeat(24) {
            val result = assembler.processChunk(chunk)
            emitted.addAll(result.windows)
            completeFlags.add(result.isComplete)
        }

        assertEquals(4, emitted.size)
        assertEquals(4, assembler.emittedWindowCount)
        assertEquals(192_000L, assembler.totalSamplesRead)
        assertEquals(listOf(1, 2, 3, 4), emitted.map { it.attempt })
        assertEquals(listOf(3_500L, 6_500L, 9_500L, 12_000L), emitted.map { it.elapsedMs })
        assertEquals(listOf(56_000, 64_000, 64_000, 64_000), emitted.map { it.samples.size })
        assertTrue(completeFlags.dropLast(1).none { it })
        assertTrue(completeFlags.last())
    }

    @Test
    fun `isComplete becomes true after last scheduled window before maxDurationMs`() {
        val assembler = PcmWindowAssembler(
            sampleRateHz = 16_000,
            maxDurationMs = 12_000L,
            windowScheduleMs = listOf(2_000L)
        )
        val chunk = ShortArray(16_000)

        val first = assembler.processChunk(chunk)
        val second = assembler.processChunk(chunk)

        assertFalse(first.isComplete)
        assertTrue(first.windows.isEmpty())
        assertTrue(second.isComplete)
        assertEquals(1, second.windows.size)
        assertEquals(2_000L, second.elapsedMs)
    }

    @Test
    fun `isComplete becomes true upon reaching maxDurationMs`() {
        val assembler = PcmWindowAssembler(
            sampleRateHz = 16_000,
            maxDurationMs = 2_000L,
            windowScheduleMs = listOf(2_000L)
        )
        val chunk = ShortArray(8_000)

        assertFalse(assembler.processChunk(chunk).isComplete)
        assertFalse(assembler.processChunk(chunk).isComplete)
        assertFalse(assembler.processChunk(chunk).isComplete)
        assertTrue(assembler.processChunk(chunk).isComplete)
    }

    @Test
    fun `computeNormalizedRms maps silence to 0, loud tone to 1, and mid tone inside unit interval`() {
        val assembler = PcmWindowAssembler(sampleRateHz = 16_000)
        val sampleRate = 16_000

        val silence = ShortArray(800)
        val loud = ShortArray(800) { i ->
            (20_000.0 * sin(2.0 * PI * 440.0 * i / sampleRate)).toInt().toShort()
        }
        val mid = ShortArray(800) { i ->
            (1_500.0 * sin(2.0 * PI * 440.0 * i / sampleRate)).toInt().toShort()
        }
        val silentPrefixThenLoud = ShortArray(1_600) { i ->
            if (i < 800) 0 else 20_000
        }

        assertEquals(0f, assembler.computeNormalizedRms(ShortArray(0)), 0f)
        assertEquals(0f, assembler.computeNormalizedRms(silence), 0f)
        assertEquals(0f, assembler.computeNormalizedRms(silentPrefixThenLoud, length = 800), 0f)
        assertEquals(1f, assembler.computeNormalizedRms(loud), 0f)

        val midRms = assembler.computeNormalizedRms(mid)
        assertTrue("Expected mid RMS in (0f, 1f), got $midRms", midRms > 0f && midRms < 1f)
    }

    @Test
    fun `ReadStallTracker resets on non-zero reads and triggers strictly at maxStallMs`() {
        val tracker = ReadStallTracker(maxStallMs = 2_500L)

        assertFalse(tracker.onRead(sampleCount = 800, nowMs = 0L))
        assertFalse(tracker.onRead(sampleCount = 800, nowMs = 5_000L))

        assertFalse(tracker.onRead(sampleCount = 0, nowMs = 10_000L))
        assertFalse(tracker.onRead(sampleCount = 0, nowMs = 12_499L))
        assertTrue(tracker.onRead(sampleCount = 0, nowMs = 12_500L))

        assertFalse(tracker.onRead(sampleCount = 400, nowMs = 13_000L))
        assertFalse(tracker.onRead(sampleCount = 0, nowMs = 14_000L))
        assertFalse(tracker.onRead(sampleCount = 0, nowMs = 16_499L))
        assertTrue(tracker.onRead(sampleCount = 0, nowMs = 16_500L))
    }
}

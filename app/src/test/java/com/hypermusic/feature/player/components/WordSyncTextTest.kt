package com.hypermusic.feature.player.components

import com.hypermusic.core.model.LyricWord
import com.hypermusic.core.player.PlaybackPositionSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordSyncTextTest {

    @Test
    fun buildWordSpansHandlesTrailingSpacesSyllablesAndMismatchFallback() {
        val trailing = buildWordSpans(
            lineText = "I been call",
            words = listOf(
                LyricWord("I ", 1000L),
                LyricWord("been ", 1200L),
                LyricWord("call ", 1500L)
            )
        )
        assertEquals(3, trailing.size)
        assertEquals(0, trailing[0].start)
        assertEquals(1, trailing[0].end)
        assertEquals(1000L, trailing[0].startMs)
        assertEquals(2, trailing[1].start)
        assertEquals(6, trailing[1].end)
        assertEquals(7, trailing[2].start)
        assertEquals(11, trailing[2].end)

        val syllables = buildWordSpans(
            lineText = "Hello مرحبا",
            words = listOf(
                LyricWord("Hel", 100L),
                LyricWord("lo ", 300L),
                LyricWord("مرحبا", 600L)
            )
        )
        assertEquals(3, syllables.size)
        assertEquals("Hel", "Hello مرحبا".substring(syllables[0].start, syllables[0].end))
        assertEquals("lo", "Hello مرحبا".substring(syllables[1].start, syllables[1].end))
        assertEquals("مرحبا", "Hello مرحبا".substring(syllables[2].start, syllables[2].end))

        val mismatch = buildWordSpans(
            lineText = "Expected line",
            words = listOf(LyricWord("Wrong ", 100L), LyricWord("words", 300L))
        )
        assertTrue(mismatch.isEmpty())
    }

    @Test
    fun advanceWordClockHandlesReanchoringSpeedSeekPauseBufferingAndTrackChange() {
        val t0 = 1_000_000_000L
        val s0 = advanceWordClock(
            WordClockState(),
            PlaybackPositionSample("tr1", positionMs = 10_000L, capturedAtNanos = t0, playbackSpeed = 1f, isPlaying = true, discontinuitySeq = 1),
            nowNanos = t0
        )
        assertEquals(10_000L, s0.renderedPosMs)

        val sFrame = advanceWordClock(
            s0,
            PlaybackPositionSample("tr1", positionMs = 10_000L, capturedAtNanos = t0, playbackSpeed = 1f, isPlaying = true, discontinuitySeq = 1),
            nowNanos = t0 + 100_000_000L
        )
        assertEquals(10_100L, sFrame.renderedPosMs)

        val sStalled = advanceWordClock(
            sFrame,
            PlaybackPositionSample("tr1", positionMs = 10_000L, capturedAtNanos = t0, playbackSpeed = 1f, isPlaying = true, discontinuitySeq = 1),
            nowNanos = t0 + 2_000_000_000L
        )
        assertEquals(10_500L, sStalled.renderedPosMs)

        val t250 = t0 + 250_000_000L
        val sReanchored = advanceWordClock(
            s0,
            PlaybackPositionSample("tr1", positionMs = 10_250L, capturedAtNanos = t250, playbackSpeed = 1f, isPlaying = true, discontinuitySeq = 1),
            nowNanos = t250
        )
        assertEquals(10_250L, sReanchored.renderedPosMs)
        assertEquals(10_250L, sReanchored.anchorPosMs)

        val sSpeed = advanceWordClock(
            sReanchored,
            PlaybackPositionSample("tr1", positionMs = 10_250L, capturedAtNanos = t250, playbackSpeed = 2f, isPlaying = true, discontinuitySeq = 1),
            nowNanos = t250 + 100_000_000L
        )
        assertEquals(10_450L, sSpeed.renderedPosMs)

        val tSeek = t250 + 300_000_000L
        val sSeek = advanceWordClock(
            sSpeed,
            PlaybackPositionSample("tr1", positionMs = 2_000L, capturedAtNanos = tSeek, playbackSpeed = 2f, isPlaying = true, discontinuitySeq = 2),
            nowNanos = tSeek
        )
        assertEquals(2_000L, sSeek.renderedPosMs)

        val tJump = tSeek + 250_000_000L
        val sJump = advanceWordClock(
            sSeek,
            PlaybackPositionSample("tr1", positionMs = 5_000L, capturedAtNanos = tJump, playbackSpeed = 2f, isPlaying = true, discontinuitySeq = 2),
            nowNanos = tJump
        )
        assertEquals(5_000L, sJump.renderedPosMs)

        val sPaused = advanceWordClock(
            sJump,
            PlaybackPositionSample("tr1", positionMs = 5_100L, capturedAtNanos = tJump, playbackSpeed = 2f, isPlaying = false, discontinuitySeq = 2),
            nowNanos = tJump + 400_000_000L
        )
        assertEquals(5_100L, sPaused.renderedPosMs)

        val sBuffering = advanceWordClock(
            sJump,
            PlaybackPositionSample("tr1", positionMs = 5_120L, capturedAtNanos = tJump, playbackSpeed = 2f, isPlaying = true, isBuffering = true, discontinuitySeq = 2),
            nowNanos = tJump + 400_000_000L
        )
        assertEquals(5_120L, sBuffering.renderedPosMs)

        val sTrackChange = advanceWordClock(
            sJump,
            PlaybackPositionSample("tr2", positionMs = 0L, capturedAtNanos = tJump + 500_000_000L, playbackSpeed = 1f, isPlaying = true, discontinuitySeq = 2),
            nowNanos = tJump + 500_000_000L
        )
        assertEquals("tr2", sTrackChange.trackId)
        assertEquals(0L, sTrackChange.renderedPosMs)
    }

    @Test
    fun resolveActiveWordIndexTracksDiscreteTransitions() {
        val spans = listOf(
            WordSpan(0, 1, 1000L),
            WordSpan(2, 6, 1200L),
            WordSpan(7, 11, 1600L)
        )
        assertEquals(-1, resolveActiveWordIndex(spans, 950L))
        assertEquals(0, resolveActiveWordIndex(spans, 1000L))
        assertEquals(0, resolveActiveWordIndex(spans, 1199L))
        assertEquals(1, resolveActiveWordIndex(spans, 1200L))
        assertEquals(2, resolveActiveWordIndex(spans, 1900L))
        assertEquals(2, resolveActiveWordIndex(spans, 5000L))
    }
}

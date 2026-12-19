package com.hypermusic.feature.search.recognition

import com.hypermusic.core.model.RecognitionStage
import com.hypermusic.core.model.RecognizedSongMetadata
import com.hypermusic.core.model.SongRecognitionError
import com.hypermusic.core.model.SongRecognitionMatch
import com.hypermusic.core.model.Track
import com.hypermusic.core.recognition.SongRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongRecognitionViewModelTest {

    private class FakePlaybackHandler(private var playing: Boolean = true) : RecognitionPlaybackHandler {
        var pausedCalls = 0
        var resumeCalls = 0
        var clearCalls = 0
        var pausedByUs = false
        var playedTracks = mutableListOf<Track>()

        override fun pauseIfPlaying() {
            if (playing) {
                pausedCalls++
                pausedByUs = true
                playing = false
            }
        }

        override fun resumeIfPausedByUs() {
            if (pausedByUs) {
                resumeCalls++
                pausedByUs = false
                playing = true
            }
        }

        override fun clearPendingResume() {
            clearCalls++
            pausedByUs = false
        }

        override fun playTrack(track: Track) {
            pausedByUs = false
            playing = true
            playedTracks.add(track)
        }
    }

    @Test
    fun `startListening pauses active playback, records match, plays track, and resets cleanly`() {
        val track = Track(id = "abc", title = "Levels", artist = "Avicii", trackType = "song")
        val match = SongRecognitionMatch(
            metadata = RecognizedSongMetadata(shazamTrackKey = "10", title = "Levels", artist = "Avicii"),
            matchedTrack = track
        )
        val recognizer = SongRecognizer {
            flowOf(
                RecognitionStage.Preparing,
                RecognitionStage.Listening(amplitude = 0.6f, elapsedMs = 2_000L, maxDurationMs = 12_000L, attempt = 1),
                RecognitionStage.Matched(match)
            )
        }
        val playback = FakePlaybackHandler(playing = true)
        val recordedMatches = mutableListOf<SongRecognitionMatch>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        try {
            val viewModel = SongRecognitionViewModel(
                recognizer = recognizer,
                playbackHandler = playback,
                onMatchRecorded = { recordedMatches.add(it) },
                externalScope = scope
            )

            viewModel.startListening()

            assertEquals(1, playback.pausedCalls)
            assertTrue(viewModel.uiState.value is SongRecognitionUiState.Matched)
            assertEquals(listOf(match), recordedMatches)

            viewModel.playTrack(track)
            assertEquals(listOf(track), playback.playedTracks)

            viewModel.finishSessionAndResume()
            assertEquals(0, playback.resumeCalls)

            viewModel.reset()
            assertEquals(SongRecognitionUiState.Idle, viewModel.uiState.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `finishSessionAndResume resumes paused playback when exiting without playing a match`() {
        val playback = FakePlaybackHandler(playing = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val viewModel = SongRecognitionViewModel(
                recognizer = SongRecognizer { flowOf(RecognitionStage.Failed(SongRecognitionError.NO_MATCH)) },
                playbackHandler = playback,
                externalScope = scope
            )

            viewModel.startListening()
            assertEquals(1, playback.pausedCalls)

            viewModel.stopListening()
            assertEquals(0, playback.resumeCalls)

            viewModel.startListening()
            assertEquals(1, playback.pausedCalls)

            viewModel.finishSessionAndResume()
            assertEquals(1, playback.resumeCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `maps repository failure stages to inline error state`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val offlineVm = SongRecognitionViewModel(
                recognizer = SongRecognizer { flowOf(RecognitionStage.Failed(SongRecognitionError.OFFLINE)) },
                playbackHandler = FakePlaybackHandler(playing = false),
                externalScope = scope
            )
            offlineVm.startListening()
            assertEquals(SongRecognitionUiState.Error(SongRecognitionError.OFFLINE), offlineVm.uiState.value)

            val missVm = SongRecognitionViewModel(
                recognizer = SongRecognizer { flowOf(RecognitionStage.Failed(SongRecognitionError.NO_MATCH)) },
                playbackHandler = FakePlaybackHandler(playing = false),
                externalScope = scope
            )
            missVm.startListening()
            assertEquals(SongRecognitionUiState.Error(SongRecognitionError.NO_MATCH), missVm.uiState.value)

            val permVm = SongRecognitionViewModel(
                recognizer = SongRecognizer { flowOf(RecognitionStage.Failed(SongRecognitionError.PERMISSION_DENIED)) },
                playbackHandler = FakePlaybackHandler(playing = false),
                externalScope = scope
            )
            permVm.startListening()
            assertEquals(SongRecognitionUiState.Error(SongRecognitionError.PERMISSION_DENIED), permVm.uiState.value)
        } finally {
            scope.cancel()
        }
    }
}

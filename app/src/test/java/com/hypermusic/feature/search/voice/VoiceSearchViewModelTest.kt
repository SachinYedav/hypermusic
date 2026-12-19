package com.hypermusic.feature.search.voice

import com.hypermusic.core.model.Track
import com.hypermusic.feature.search.recognition.RecognitionPlaybackHandler
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceSearchViewModelTest {

    private class FakePlaybackHandler(private var playing: Boolean = true) : RecognitionPlaybackHandler {
        var pauseCalls = 0
        var resumeCalls = 0
        var clearCalls = 0
        var pausedByUs = false
        override fun pauseIfPlaying() {
            if (playing) {
                pauseCalls++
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
        override fun playTrack(track: Track) = Unit
    }

    private class FakeSpeechCaptureClient : SpeechCaptureClient {
        var startCalls = 0
        var stopCalls = 0
        var destroyCalls = 0
        var activeCallback: ((SpeechCaptureEvent) -> Unit)? = null

        override fun isAvailable(): Boolean = true

        override fun start(onEvent: (SpeechCaptureEvent) -> Unit) {
            startCalls++
            activeCallback = onEvent
        }

        override fun stop() {
            stopCalls++
            activeCallback = null
        }

        override fun destroy() {
            destroyCalls++
            activeCallback = null
        }

        fun emit(event: SpeechCaptureEvent) {
            activeCallback?.invoke(event)
        }
    }

    @Test
    fun `startListening pauses playback, updates live partial text, and emits Recognized query`() {
        val speechClient = FakeSpeechCaptureClient()
        val playback = FakePlaybackHandler(playing = true)
        val viewModel = VoiceSearchViewModel(
            speechClient = speechClient,
            playbackHandler = playback
        )

        viewModel.startListening()

        assertEquals(1, playback.pauseCalls)
        assertEquals(1, speechClient.startCalls)
        assertEquals(VoiceSearchUiState.Listening(), viewModel.uiState.value)

        speechClient.emit(SpeechCaptureEvent.Ready)
        speechClient.emit(SpeechCaptureEvent.RmsChanged(0.75f))
        speechClient.emit(SpeechCaptureEvent.PartialText("Kesariya"))

        assertEquals(
            VoiceSearchUiState.Listening(partialText = "Kesariya", amplitude = 0.75f),
            viewModel.uiState.value
        )

        speechClient.emit(SpeechCaptureEvent.FinalResult("Kesariya Arijit Singh"))
        assertEquals(
            VoiceSearchUiState.Recognized("Kesariya Arijit Singh"),
            viewModel.uiState.value
        )

        viewModel.reset()
        assertEquals(VoiceSearchUiState.Idle, viewModel.uiState.value)
    }

    @Test
    fun `errors map cleanly and stopListening transitions active listening back to Idle`() {
        val speechClient = FakeSpeechCaptureClient()
        val playback = FakePlaybackHandler(playing = false)
        val viewModel = VoiceSearchViewModel(
            speechClient = speechClient,
            playbackHandler = playback
        )

        viewModel.startListening()
        viewModel.stopListening()
        assertEquals(VoiceSearchUiState.Idle, viewModel.uiState.value)

        viewModel.startListening()
        speechClient.emit(SpeechCaptureEvent.Failed(VoiceSearchError.NO_SPEECH))
        assertEquals(VoiceSearchUiState.Error(VoiceSearchError.NO_SPEECH), viewModel.uiState.value)

        viewModel.stopListening()
        assertEquals(VoiceSearchUiState.Error(VoiceSearchError.NO_SPEECH), viewModel.uiState.value)
    }

    @Test
    fun `finishSessionAndResume resumes playback unless clearPendingResume was called`() {
        val speechClient = FakeSpeechCaptureClient()
        val playback = FakePlaybackHandler(playing = true)
        val viewModel = VoiceSearchViewModel(
            speechClient = speechClient,
            playbackHandler = playback
        )

        viewModel.startListening()
        viewModel.stopListening()
        assertEquals(0, playback.resumeCalls)

        viewModel.finishSessionAndResume()
        assertEquals(1, playback.resumeCalls)

        viewModel.startListening()
        assertEquals(2, playback.pauseCalls)
        viewModel.clearPendingResume()
        viewModel.finishSessionAndResume()
        assertEquals(1, playback.clearCalls)
        assertEquals(1, playback.resumeCalls)
    }
}

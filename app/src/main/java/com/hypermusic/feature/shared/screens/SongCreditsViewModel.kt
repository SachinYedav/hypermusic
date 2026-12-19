package com.hypermusic.feature.shared.screens

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hypermusic.core.data.mapper.decodeArtistsJson
import com.hypermusic.core.domain.MusicService
import com.hypermusic.core.model.ArtistInfo
import com.hypermusic.core.model.SongCredits
import com.hypermusic.core.model.normalizedArtistCredits
import com.hypermusic.core.utils.ErrorClassifier
import com.hypermusic.core.utils.FriendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Immutable
data class SongCreditsHeader(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val artworkUrl: String? = null,
    val trackType: String = "song",
    val artists: List<ArtistInfo> = emptyList(),
    val metadataLine: String? = null
)

@Immutable
sealed interface SongCreditsUiState {
    val header: SongCreditsHeader

    data class Loading(override val header: SongCreditsHeader) : SongCreditsUiState
    data class Ready(
        override val header: SongCreditsHeader,
        val credits: SongCredits
    ) : SongCreditsUiState

    data class Empty(override val header: SongCreditsHeader) : SongCreditsUiState
    data class Error(
        override val header: SongCreditsHeader,
        val error: FriendlyError
    ) : SongCreditsUiState
}

internal fun mergeSongCreditsMetadata(album: String?, metadataLine: String?): String? {
    val ordered = linkedMapOf<String, String>()
    fun addTokens(raw: String?) {
        raw?.split("•")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.forEach { token -> ordered.putIfAbsent(token.lowercase(), token) }
    }
    addTokens(album)
    addTokens(metadataLine)
    return ordered.values.joinToString(" • ").takeIf { it.isNotEmpty() }
}

class SongCreditsViewModel(
    savedStateHandle: SavedStateHandle,
    private val musicService: MusicService
) : ViewModel() {

    private val initialHeader = parseInitialHeader(savedStateHandle)

    private val _uiState = MutableStateFlow<SongCreditsUiState>(SongCreditsUiState.Loading(initialHeader))
    val uiState: StateFlow<SongCreditsUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        loadCredits()
    }

    fun retry() = loadCredits()

    fun loadCredits() {
        loadJob?.cancel()
        _uiState.value = SongCreditsUiState.Loading(initialHeader)
        loadJob = viewModelScope.launch {
            val result = musicService.getSongCredits(initialHeader.videoId)
            result.exceptionOrNull()?.let { throwable ->
                if (throwable is CancellationException) throw throwable
            }
            _uiState.value = reduceResult(initialHeader, result)
        }
    }

    internal companion object {
        fun parseInitialHeader(savedStateHandle: SavedStateHandle): SongCreditsHeader {
            val trackId: String = checkNotNull(savedStateHandle["trackId"])
            return SongCreditsHeader(
                videoId = trackId,
                title = savedStateHandle.get<String>("title")?.takeIf { it.isNotBlank() }.orEmpty(),
                artist = savedStateHandle.get<String>("artist")?.takeIf { it.isNotBlank() }.orEmpty(),
                album = savedStateHandle.get<String>("album")?.takeIf { it.isNotBlank() },
                artworkUrl = savedStateHandle.get<String>("artworkUrl")?.takeIf { it.isNotBlank() },
                trackType = savedStateHandle.get<String>("trackType")?.takeIf { it.isNotBlank() } ?: "song",
                artists = decodeArtistsJson(savedStateHandle.get<String>("artistsJson")).normalizedArtistCredits()
            )
        }

        fun reduceResult(
            initialHeader: SongCreditsHeader,
            result: Result<SongCredits?>
        ): SongCreditsUiState {
            return result.fold(
                onSuccess = { credits ->
                    val resolvedHeader = if (credits == null) {
                        initialHeader
                    } else {
                        initialHeader.copy(
                            title = credits.title.takeIf { it.isNotBlank() } ?: initialHeader.title,
                            artist = credits.artist.takeIf { it.isNotBlank() } ?: initialHeader.artist,
                            artworkUrl = credits.artworkUrl?.takeIf { it.isNotBlank() } ?: initialHeader.artworkUrl,
                            artists = (credits.artists.ifEmpty { initialHeader.artists }).normalizedArtistCredits(),
                            metadataLine = credits.metadataLine?.takeIf { it.isNotBlank() }
                        )
                    }
                    if (credits == null || credits.sections.isEmpty()) {
                        SongCreditsUiState.Empty(resolvedHeader)
                    } else {
                        SongCreditsUiState.Ready(resolvedHeader, credits)
                    }
                },
                onFailure = { throwable ->
                    SongCreditsUiState.Error(
                        header = initialHeader,
                        error = ErrorClassifier.classify(throwable)
                    )
                }
            )
        }
    }
}

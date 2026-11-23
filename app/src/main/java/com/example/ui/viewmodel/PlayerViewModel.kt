package com.example.ui.viewmodel

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.PlaybackController
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.CoverArtUpdate
import com.example.model.LrcDocument
import com.example.model.PlaybackUiState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * ViewModel para el Mini Reproductor, pantalla "Reproduciendo ahora", letras LRC,
 * cola editable, visualizador y extracción de color de portada.
 */
class PlayerViewModel(
    private val context: Context,
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val eqRepository: EqRepository
) : ViewModel() {

    val playbackState: StateFlow<PlaybackUiState> = playbackController.uiState
    val visualizerBars: StateFlow<FloatArray> = playbackController.visualizerBars
    val playbackEvents: SharedFlow<String> = playbackController.playbackEvents

    private val _editorFeedback = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val editorFeedback: SharedFlow<String> = _editorFeedback.asSharedFlow()

    private val _lyrics = MutableStateFlow(LrcDocument())
    val lyrics: StateFlow<LrcDocument> = _lyrics.asStateFlow()

    private val _albumAccentColor = MutableStateFlow<Color?>(null)
    val albumAccentColor: StateFlow<Color?> = _albumAccentColor.asStateFlow()

    init {
        // Aplicar Auto-EQ por pista o álbum al cambiar de canción
        playbackController.setOnTrackChangedListener { song ->
            eqRepository.applyAutoEqForSong(song)
        }

        // Observar cambios de canción para cargar .lrc y extraer color de carátula
        viewModelScope.launch {
            playbackState
                .map { it.currentSong }
                .distinctUntilChanged { a, b -> a?.id == b?.id }
                .collect { song ->
                    if (song == null) {
                        _lyrics.value = LrcDocument()
                        _albumAccentColor.value = null
                    } else {
                        _lyrics.value = libraryRepository.loadLyricsForSong(song)
                        _albumAccentColor.value = AudioArtworkFetcher.extractAccentColor(context, song.uri)
                    }
                }
        }
    }

    fun togglePlayPause() = playbackController.togglePlayPause()
    fun next() = playbackController.next()
    fun previous() = playbackController.previous()
    fun seekTo(ms: Long) = playbackController.seekTo(ms)
    fun toggleShuffle() = playbackController.toggleShuffle()
    fun cycleRepeat() = playbackController.cycleRepeatMode()

    fun jumpToQueueIndex(index: Int) = playbackController.jumpToQueueIndex(index)
    fun removeFromQueue(index: Int) = playbackController.removeFromQueue(index)
    fun moveQueueItem(from: Int, to: Int) = playbackController.moveQueueItem(from, to)
    fun clearQueue() = playbackController.clearQueue()

    fun startSleepTimer(minutes: Int) = playbackController.startSleepTimer(minutes)
    fun setSleepAfterCurrentTrack(enabled: Boolean) = playbackController.setSleepAfterCurrentTrack(enabled)

    fun toggleFavoriteCurrent() {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val updated = libraryRepository.setFavoriteStatus(current.id, !current.isFavorite)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun toggleSingleCurrent() {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val updated = libraryRepository.setSingleStatus(current.id, !current.isSingle)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun editCurrentSongMetadata(edit: AudioMetadataEdit) {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val (updated, outcome) = libraryRepository.editSongMetadata(current, edit)
            if (updated != null) {
                playbackController.updateSongInQueue(updated)
                if (edit.coverArt !is CoverArtUpdate.Keep) {
                    _albumAccentColor.value = AudioArtworkFetcher.extractAccentColor(context, updated.uri)
                }
            }
            _editorFeedback.tryEmit(outcome.message)
        }
    }
}

package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioDeviceMonitor
import com.example.audio.DspLiveTelemetry
import com.example.audio.OfflineLufsReport
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.data.coil.AlbumThemePalette
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.CoverArtUpdate
import com.example.model.AudioDiagnosticsReport
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.LrcDocument
import com.example.model.LufsTelemetry
import com.example.model.PlaybackUiState
import com.example.shortcut.ZephyrShortcutManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel para el Mini Reproductor, pantalla "Reproduciendo ahora", letras LRC,
 * diagnóstico de audio Hi-Res, telemetría LUFS/PCM de Zephyr Lab y paleta de portada.
 */
class PlayerViewModel(
    private val context: Context,
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val eqRepository: EqRepository,
    private val settingsRepository: SettingsRepository,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val dspCoordinator: ZephyrDspCoordinator
) : ViewModel() {

    val playbackState: StateFlow<PlaybackUiState> = playbackController.uiState

    /**
     * Estado de metadatos y controles sin `positionMs` para aislar recomposiciones del layout raíz
     * y evitar re-renderizados cada 200ms durante la reproducción.
     */
    val playbackMetaState: StateFlow<PlaybackUiState> = playbackController.uiState
        .map { it.copy(positionMs = 0L) }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = playbackController.uiState.value.copy(positionMs = 0L)
        )

    /**
     * Flujo aislado de posición actual en ms, consumido únicamente por barras de progreso,
     * contadores de tiempo y sincronizador de letras.
     */
    val playbackPositionMs: StateFlow<Long> = playbackController.uiState
        .map { it.positionMs }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = playbackController.uiState.value.positionMs
        )

    val visualizerBars: StateFlow<FloatArray> = playbackController.visualizerBars
    val waveformSamples: StateFlow<FloatArray> = playbackController.waveformSamples
    val lufsTelemetry: StateFlow<LufsTelemetry> = playbackController.lufsTelemetry
    val playbackEvents: SharedFlow<String> = playbackController.playbackEvents
    val dspSettings: StateFlow<AudioDspSettings> = playbackController.dspSettings
    val dspTelemetry: StateFlow<DspLiveTelemetry> = playbackController.dspTelemetry
    val activeDevice: StateFlow<DetectedAudioDeviceInfo?> = playbackController.activeOutputDevice
    val connectedDevices: StateFlow<List<DetectedAudioDeviceInfo>> = playbackController.connectedOutputDevices
    val deviceEvents: SharedFlow<String> = playbackController.deviceEvents

    private val _editorFeedback = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val editorFeedback: SharedFlow<String> = _editorFeedback.asSharedFlow()

    private val _lyrics = MutableStateFlow(LrcDocument())
    val lyrics: StateFlow<LrcDocument> = _lyrics.asStateFlow()

    private val _albumAccentColor = MutableStateFlow<Color?>(null)
    val albumAccentColor: StateFlow<Color?> = _albumAccentColor.asStateFlow()

    private val _albumPalette = MutableStateFlow<AlbumThemePalette?>(null)
    val albumPalette: StateFlow<AlbumThemePalette?> = _albumPalette.asStateFlow()

    private val _offlineLufsReport = MutableStateFlow<OfflineLufsReport?>(null)
    val offlineLufsReport: StateFlow<OfflineLufsReport?> = _offlineLufsReport.asStateFlow()

    private val _isAnalyzingLufs = MutableStateFlow(false)
    val isAnalyzingLufs: StateFlow<Boolean> = _isAnalyzingLufs.asStateFlow()

    init {
        // Aplicar Auto-EQ por pista o álbum al cambiar de canción
        playbackController.setOnTrackChangedListener { song ->
            eqRepository.applyAutoEqForSong(song)
        }

        // Observar cambios de canción para cargar .lrc y extraer paleta de carátula
        viewModelScope.launch {
            playbackState
                .map { it.currentSong }
                .distinctUntilChanged { a, b -> a?.id == b?.id && a?.uri == b?.uri }
                .collect { song ->
                    _offlineLufsReport.value = null
                    if (song == null) {
                        _lyrics.value = LrcDocument()
                        _albumAccentColor.value = null
                        _albumPalette.value = null
                    } else {
                        _lyrics.value = libraryRepository.loadLyricsForSong(song)
                        val palette = AudioArtworkFetcher.extractAlbumPalette(context, song.uri)
                        _albumPalette.value = palette
                        _albumAccentColor.value = palette?.primary
                            ?: AudioArtworkFetcher.extractAccentColor(context, song.uri)
                    }
                }
        }

        // Mantener actualizados los App Shortcuts dinámicos con las playlists locales
        viewModelScope.launch {
            libraryRepository.observePlaylists().collect { playlists ->
                ZephyrShortcutManager.updateDynamicShortcuts(context, playlists)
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

    fun buildDiagnosticsReport(): AudioDiagnosticsReport = playbackController.getDiagnosticsReport()

    fun refreshAudioDevices() {
        audioDeviceMonitor.refreshDevices(applyProfileOnChange = false)
    }

    fun updateAudioDsp(transform: (AudioDspSettings) -> AudioDspSettings) {
        viewModelScope.launch {
            settingsRepository.updateAudioDsp(transform)
        }
    }

    fun saveCurrentAsDeviceProfile(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            audioDeviceMonitor.saveCurrentAsProfile(type)
        }
    }

    fun applyProfileForDevice(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            audioDeviceMonitor.applyProfileForDevice(type)
        }
    }

    fun analyzeCurrentTrackLufs() {
        val current = playbackState.value.currentSong ?: return
        if (_isAnalyzingLufs.value) return
        viewModelScope.launch {
            _isAnalyzingLufs.value = true
            val report = dspCoordinator.zephyrLabProcessor.analyzeTrackLufsOffline(
                context = context,
                uri = Uri.parse(current.uri)
            )
            _offlineLufsReport.value = report
            _isAnalyzingLufs.value = false
            if (report == null) {
                _editorFeedback.tryEmit("No se pudo analizar LUFS de '${current.title}'.")
            }
        }
    }

    fun playPlaylistById(playlistId: Long) {
        if (playlistId <= 0L) return
        viewModelScope.launch {
            val songs = libraryRepository.getPlaylistSongsSnapshot(playlistId)
            if (songs.isNotEmpty()) {
                playbackController.playQueue(songs, 0)
            } else {
                _editorFeedback.tryEmit("La playlist seleccionada está vacía.")
            }
        }
    }

    fun toggleFavoriteCurrent() {
        val current = playbackState.value.currentSong ?: return
        if (current.id <= 0L) {
            _editorFeedback.tryEmit("Archivo externo no indexado: añade su carpeta para marcar favoritos.")
            return
        }
        viewModelScope.launch {
            val updated = libraryRepository.setFavoriteStatus(current.id, !current.isFavorite)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun toggleSingleCurrent() {
        val current = playbackState.value.currentSong ?: return
        if (current.id <= 0L) {
            _editorFeedback.tryEmit("Archivo externo no indexado: añade su carpeta para marcar como Sencillo.")
            return
        }
        viewModelScope.launch {
            val updated = libraryRepository.setSingleStatus(current.id, !current.isSingle)
            if (updated != null) playbackController.updateSongInQueue(updated)
        }
    }

    fun editCurrentSongMetadata(edit: AudioMetadataEdit) {
        val current = playbackState.value.currentSong ?: return
        if (current.id <= 0L) {
            _editorFeedback.tryEmit("La edición de tags está disponible para canciones indexadas en tu biblioteca.")
            return
        }
        viewModelScope.launch {
            val (updated, outcome) = libraryRepository.editSongMetadata(current, edit)
            if (updated != null) {
                playbackController.updateSongInQueue(updated)
                if (edit.coverArt !is CoverArtUpdate.Keep) {
                    val palette = AudioArtworkFetcher.extractAlbumPalette(context, updated.uri)
                    _albumPalette.value = palette
                    _albumAccentColor.value = palette?.primary
                        ?: AudioArtworkFetcher.extractAccentColor(context, updated.uri)
                }
            }
            _editorFeedback.tryEmit(outcome.message)
        }
    }
}

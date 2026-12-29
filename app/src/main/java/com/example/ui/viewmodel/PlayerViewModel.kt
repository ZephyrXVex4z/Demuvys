package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioDeviceMonitor
import com.example.audio.DspLiveTelemetry
import com.example.audio.HearingProtectionManager
import com.example.audio.OfflineLufsReport
import com.example.audio.PlayabilityAttemptPrompt
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.cast.ZephyrCastManager
import com.example.data.coil.AlbumThemePalette
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.repository.LrclibLyricsCandidate
import com.example.data.repository.LyricsResolutionResult
import com.example.data.repository.OnlineLyricsDisabledException
import com.example.data.repository.OnlineLyricsNetworkBlockedException
import com.example.data.repository.OnlineLyricsRepository
import com.example.data.repository.OnlineRatingsRepository
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.CoverArtUpdate
import com.example.data.scanner.PlaybackFailureNotice
import com.example.dj.mix.AutoDjPlanner
import com.example.dj.mix.MixedPlaylistPlaybackController
import com.example.dj.model.AutoDjSortMode
import com.example.lyrics.LyricsImportPreview
import com.example.model.AudioDiagnosticsReport
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.AutoMixIntensity
import com.example.model.CastDiscoveredDevice
import com.example.model.CastUiState
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.HearingActionResult
import com.example.model.HearingProtectionUiState
import com.example.model.SafeVolumePreset
import com.example.model.LrcDocument
import com.example.model.LrcParser
import com.example.model.LufsTelemetry
import com.example.model.LyricsPanelSize
import com.example.model.LyricsVersionChoice
import com.example.model.MixedPlaybackUiState
import com.example.model.OnlineMatchCandidate
import com.example.model.OnlineRatingKeyHelper
import com.example.model.OnlineRatingLookup
import com.example.model.OnlineRatingRecord
import com.example.model.OnlineRatingSettings
import com.example.model.OnlineRatingTargetType
import com.example.model.PlaybackUiState
import com.example.model.PlaylistSummary
import com.example.model.RatingKeyHelper
import com.example.model.RatingLookup
import com.example.model.RatingSettings
import com.example.model.Song
import com.example.model.TransitionSettings
import com.example.shortcut.ZephyrShortcutManager
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel para el Mini Reproductor, pantalla "Reproduciendo ahora", letras LRC,
 * diagnóstico de audio Hi-Res, telemetría LUFS/PCM de Demuvys Lab y paleta de portada.
 */
class PlayerViewModel(
    private val context: Context,
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val eqRepository: EqRepository,
    private val settingsRepository: SettingsRepository,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val dspCoordinator: ZephyrDspCoordinator,
    private val onlineLyricsRepository: OnlineLyricsRepository? = null,
    private val onlineRatingsRepository: OnlineRatingsRepository? = null,
    private val castManager: ZephyrCastManager? = null,
    private val hearingProtectionManager: HearingProtectionManager? = null,
    private val mixedPlaylistPlaybackController: MixedPlaylistPlaybackController? = null,
    private val autoDjPlanner: AutoDjPlanner? = null
) : ViewModel() {

    val playbackState: StateFlow<PlaybackUiState> = playbackController.uiState

    /**
     * Estado de metadatos y controles libre de `positionMs` para aislar recomposiciones del layout raíz
     * y evitar re-renderizados cada 200 ms durante la reproducción.
     */
    val playbackMetaState: StateFlow<PlaybackUiState> = playbackController.uiState

    /**
     * Flujo aislado de posición actual en ms, consumido únicamente por barras de progreso,
     * contadores de tiempo y sincronizador de letras.
     */
    val playbackPositionMs: StateFlow<Long> = playbackController.playbackPositionMs

    val activeOutputLatencyMs: StateFlow<Long> = combine(
        playbackController.activeOutputDevice,
        settingsRepository.settingsFlow
    ) { device, settings ->
        settings.lyricsLatencyFor(device?.deviceType ?: AudioOutputDeviceType.SPEAKER)
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0L
        )

    val visualizerBars: StateFlow<FloatArray> = playbackController.visualizerBars
    val waveformSamples: StateFlow<FloatArray> = playbackController.waveformSamples
    val lufsTelemetry: StateFlow<LufsTelemetry> = playbackController.lufsTelemetry

    fun acquireVisualizer() = playbackController.acquireVisualizer()
    fun releaseVisualizer() = playbackController.releaseVisualizer()
    fun updateVisualizerPolicy(
        masterEnabled: Boolean,
        foreground: Boolean,
        powerSave: Boolean,
        effectsAllowed: Boolean,
        minIntervalMs: Long
    ) = playbackController.updateVisualizerPolicy(
        masterEnabled = masterEnabled,
        foreground = foreground,
        powerSave = powerSave,
        effectsAllowed = effectsAllowed,
        minIntervalMs = minIntervalMs
    )
    fun setExternalVisualizerPlaying(playing: Boolean) =
        playbackController.setExternalVisualizerPlaying(playing)
    val playbackEvents: SharedFlow<String> = playbackController.playbackEvents
    val playbackFailureNotices: SharedFlow<PlaybackFailureNotice> = playbackController.playbackFailureNotices
    val playabilityPromptRequests: SharedFlow<PlayabilityAttemptPrompt> = playbackController.playabilityPromptRequests
    val dspAutoBypassNotices: SharedFlow<String> = playbackController.dspAutoBypassNotices
    val dspBypassedActive: StateFlow<Boolean> = playbackController.dspBypassedActive
    val dspSettings: StateFlow<AudioDspSettings> = playbackController.dspSettings
    val dspTelemetry: StateFlow<DspLiveTelemetry> = playbackController.dspTelemetry
    val activeDevice: StateFlow<DetectedAudioDeviceInfo?> = playbackController.activeOutputDevice
    val connectedDevices: StateFlow<List<DetectedAudioDeviceInfo>> = playbackController.connectedOutputDevices
    val deviceEvents: SharedFlow<String> = playbackController.deviceEvents

    val castUiState: StateFlow<CastUiState> =
        castManager?.uiState ?: MutableStateFlow(CastUiState(isPlayServicesAvailable = false)).asStateFlow()

    val castEvents: SharedFlow<String> =
        castManager?.events ?: MutableSharedFlow<String>(extraBufferCapacity = 1).asSharedFlow()

    val hearingProtectionState: StateFlow<HearingProtectionUiState> =
        hearingProtectionManager?.uiState ?: MutableStateFlow(HearingProtectionUiState()).asStateFlow()

    val hearingProtectionEvents: SharedFlow<String> =
        hearingProtectionManager?.events ?: MutableSharedFlow<String>(extraBufferCapacity = 1).asSharedFlow()

    val mixedPlaybackState: StateFlow<MixedPlaybackUiState> =
        mixedPlaylistPlaybackController?.uiState ?: MutableStateFlow(MixedPlaybackUiState()).asStateFlow()

    val transitionSettings: StateFlow<TransitionSettings> = settingsRepository.settingsFlow
        .map { it.transition }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TransitionSettings())

    val ratingSettings: StateFlow<RatingSettings> = settingsRepository.settingsFlow
        .map { it.ratingSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RatingSettings())

    val currentSongRating: StateFlow<Float> = combine(
        playbackMetaState.map { it.currentSong },
        libraryRepository.observeRatingLookup()
    ) { song, lookup ->
        if (song == null) 0f else lookup.ratingFor(song)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0f)

    val onlineRatingSettings: StateFlow<OnlineRatingSettings> = settingsRepository.settingsFlow
        .map { it.onlineRatingSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OnlineRatingSettings())

    val currentSongOnlineRating: StateFlow<OnlineRatingRecord?> = combine(
        playbackMetaState.map { it.currentSong },
        onlineRatingsRepository?.observeAllCachedRatings() ?: flowOf(emptyList())
    ) { song, records ->
        if (song == null) null
        else {
            val key = OnlineRatingKeyHelper.songCacheKey(song)
            records.firstOrNull { it.cacheKey == key }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _isOnlineRatingLoading = MutableStateFlow(false)
    val isOnlineRatingLoading: StateFlow<Boolean> = _isOnlineRatingLoading.asStateFlow()

    private val _editorFeedback = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val editorFeedback: SharedFlow<String> = _editorFeedback.asSharedFlow()

    private val _lyrics = MutableStateFlow(LrcDocument())
    val lyrics: StateFlow<LrcDocument> = _lyrics.asStateFlow()

    private val _lyricsRawText = MutableStateFlow<String?>(null)
    val lyricsRawText: StateFlow<String?> = _lyricsRawText.asStateFlow()

    private val _lyricsResolution = MutableStateFlow(LyricsResolutionResult())
    val lyricsResolution: StateFlow<LyricsResolutionResult> = _lyricsResolution.asStateFlow()

    private val _onlineSearchResults = MutableStateFlow<List<LrclibLyricsCandidate>>(emptyList())
    val onlineSearchResults: StateFlow<List<LrclibLyricsCandidate>> = _onlineSearchResults.asStateFlow()

    private val _isSearchingOnlineLyrics = MutableStateFlow(false)
    val isSearchingOnlineLyrics: StateFlow<Boolean> = _isSearchingOnlineLyrics.asStateFlow()

    private val _onlineLyricsError = MutableStateFlow<String?>(null)
    val onlineLyricsError: StateFlow<String?> = _onlineLyricsError.asStateFlow()

    private val _lyricsImportPreview = MutableStateFlow<LyricsImportPreview?>(null)
    val lyricsImportPreview: StateFlow<LyricsImportPreview?> = _lyricsImportPreview.asStateFlow()

    private val _lyricsImportError = MutableStateFlow<String?>(null)
    val lyricsImportError: StateFlow<String?> = _lyricsImportError.asStateFlow()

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

        // Observar cambios de canción para cargar letras y extraer paleta de carátula
        viewModelScope.launch {
            playbackState
                .map { it.currentSong }
                .distinctUntilChanged { a, b -> a?.id == b?.id && a?.uri == b?.uri }
                .collect { song ->
                    _offlineLufsReport.value = null
                    _onlineSearchResults.value = emptyList()
                    _onlineLyricsError.value = null
                    if (song == null) {
                        _lyrics.value = LrcDocument()
                        _lyricsRawText.value = null
                        _lyricsResolution.value = LyricsResolutionResult()
                        _albumAccentColor.value = null
                        _albumPalette.value = null
                    } else {
                        val resolution = libraryRepository.resolveLyricsForSong(song, triggerBackgroundAuto = true)
                        _lyricsResolution.value = resolution
                        _lyrics.value = resolution.document
                        _lyricsRawText.value = resolution.rawText
                        val palette = AudioArtworkFetcher.extractAlbumPalette(context, song.uri)
                        _albumPalette.value = palette
                        _albumAccentColor.value = palette?.primary
                            ?: AudioArtworkFetcher.extractAccentColor(context, song.uri)
                    }
                }
        }

        // Actualizar letras automáticamente si terminó una búsqueda/auto-mejora en segundo plano
        if (onlineLyricsRepository != null) {
            viewModelScope.launch {
                onlineLyricsRepository.lyricsUpdatedEvents.collect { updatedUri ->
                    val current = playbackState.value.currentSong ?: return@collect
                    if (current.uri == updatedUri) {
                        val resolution = libraryRepository.resolveLyricsForSong(current, triggerBackgroundAuto = false)
                        _lyricsResolution.value = resolution
                        _lyrics.value = resolution.document
                        _lyricsRawText.value = resolution.rawText
                    }
                }
            }
        }

        // Re-evaluar resolución de letras si el usuario cambia el modo online o interruptor en vivo
        viewModelScope.launch {
            settingsRepository.settingsFlow
                .map { it.onlineLyricsMode to it.onlineLyricsSearchEnabled }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    val current = playbackState.value.currentSong ?: return@collect
                    val resolution = libraryRepository.resolveLyricsForSong(current, triggerBackgroundAuto = true)
                    _lyricsResolution.value = resolution
                    _lyrics.value = resolution.document
                    _lyricsRawText.value = resolution.rawText
                }
        }

        // Mantener actualizados los App Shortcuts dinámicos con las playlists locales
        viewModelScope.launch {
            libraryRepository.observePlaylists().collect { playlists ->
                ZephyrShortcutManager.updateDynamicShortcuts(context, playlists)
            }
        }

        // Reenviar avisos del reproductor de mezcla hacia la UI
        if (mixedPlaylistPlaybackController != null) {
            viewModelScope.launch {
                mixedPlaylistPlaybackController.events.collect { msg ->
                    _editorFeedback.tryEmit(msg)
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
    fun confirmPlayMarkedSong(prompt: PlayabilityAttemptPrompt) = playbackController.confirmPlayMarkedSong(prompt)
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

    fun reactivateDspAfterError() {
        playbackController.reactivateDspAfterError()
    }

    fun setAudioSafeModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAudioSafeModeEnabled(enabled)
            if (!enabled) {
                playbackController.reactivateDspAfterError()
            }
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

    fun rateCurrentSong(stars: Float) {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val res = libraryRepository.rateSong(current, stars)
            _editorFeedback.tryEmit(res.message)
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

    // ==========================================
    // Letras: Recarga, Versiones, Búsqueda Online y Guardado .lrc
    // ==========================================

    fun reloadCurrentLyrics() {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val resolution = libraryRepository.resolveLyricsForSong(current, triggerBackgroundAuto = false)
            _lyricsResolution.value = resolution
            _lyrics.value = resolution.document
            _lyricsRawText.value = resolution.rawText
        }
    }

    fun switchLyricsVersion(choice: LyricsVersionChoice) {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val resolution = libraryRepository.switchLyricsVersion(current, choice)
            _lyricsResolution.value = resolution
            _lyrics.value = resolution.document
            _lyricsRawText.value = resolution.rawText
            _editorFeedback.tryEmit("Mostrando versión ${choice.label}.")
        }
    }

    fun setLyricsPanelSize(panelSize: LyricsPanelSize) {
        viewModelScope.launch {
            settingsRepository.setLyricsPanelSize(panelSize)
        }
    }

    fun searchOnlineLyrics(title: String, artist: String, album: String) {
        val repo = onlineLyricsRepository ?: return
        val durationMs = playbackState.value.currentSong?.durationMs ?: 0L
        viewModelScope.launch {
            _isSearchingOnlineLyrics.value = true
            _onlineLyricsError.value = null
            runCatching {
                repo.searchCandidates(title, artist, album, durationMs = durationMs)
            }.onSuccess { list ->
                _onlineSearchResults.value = list
                if (list.isEmpty()) {
                    _onlineLyricsError.value = "No se encontraron letras en LRCLIB para esa búsqueda."
                }
            }.onFailure { err ->
                _onlineSearchResults.value = emptyList()
                _onlineLyricsError.value = when (err) {
                    is OnlineLyricsDisabledException -> err.message
                    is OnlineLyricsNetworkBlockedException -> err.message
                    else -> "Sin conexión o error consultando LRCLIB: ${err.message ?: "revisa tu red"}"
                }
            }
            _isSearchingOnlineLyrics.value = false
        }
    }

    fun enableOnlineLyricsAndSearch(title: String, artist: String, album: String) {
        viewModelScope.launch {
            settingsRepository.setOnlineLyricsSearchEnabled(true)
            searchOnlineLyrics(title, artist, album)
        }
    }

    fun clearOnlineLyricsSearch() {
        _onlineSearchResults.value = emptyList()
        _onlineLyricsError.value = null
    }

    fun applyOnlineLyrics(song: Song, candidate: LrclibLyricsCandidate, alsoSaveBesideSong: Boolean = false) {
        val repo = onlineLyricsRepository ?: return
        viewModelScope.launch {
            val saved = repo.applyCandidateToSong(song, candidate)
            if (alsoSaveBesideSong) {
                val exportRaw = if (LrcParser.looksLikeTtml(saved.rawLrc)) {
                    LrcParser.toEnhancedLrc(LrcParser.parseOrPlain(saved.rawLrc, sourceLabel = saved.source))
                } else {
                    saved.rawLrc
                }
                val res = libraryRepository.saveLyricsBesideSong(song, exportRaw)
                res.onSuccess { lrcUri ->
                    if (song.id > 0L) {
                        playbackController.updateSongInQueue(song.copy(lrcUri = lrcUri))
                    }
                    _editorFeedback.tryEmit("Letra guardada en Room y como archivo .lrc junto a la canción.")
                }.onFailure { err ->
                    _editorFeedback.tryEmit("Guardada en Room, pero no se pudo escribir .lrc local: ${err.message}")
                }
            } else {
                _editorFeedback.tryEmit("Letra (${candidate.qualityType.badgeLabel}) aplicada y guardada offline en Room.")
            }
            if (playbackState.value.currentSong?.uri == song.uri) {
                val resolution = libraryRepository.resolveLyricsForSong(song, triggerBackgroundAuto = false)
                _lyricsResolution.value = resolution
                _lyrics.value = resolution.document
                _lyricsRawText.value = resolution.rawText
            }
        }
    }

    fun saveCurrentLyricsBesideSong(rawOverride: String? = null) {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val rawCandidate = rawOverride?.takeIf { it.isNotBlank() }
                ?: _lyricsRawText.value
                ?: libraryRepository.getRawLyricsForSong(current)
            val raw = when {
                rawCandidate.isNullOrBlank() -> LrcParser.toEnhancedLrc(_lyrics.value)
                LrcParser.looksLikeTtml(rawCandidate) -> LrcParser.toEnhancedLrc(LrcParser.parseOrPlain(rawCandidate))
                else -> rawCandidate
            }
            val result = libraryRepository.saveLyricsBesideSong(current, raw)
            result.onSuccess { lrcUri ->
                val updatedSong = if (current.id > 0L) current.copy(lrcUri = lrcUri) else current
                if (current.id > 0L) {
                    playbackController.updateSongInQueue(updatedSong)
                }
                val resolution = libraryRepository.resolveLyricsForSong(updatedSong, triggerBackgroundAuto = false)
                _lyricsResolution.value = resolution
                _lyrics.value = resolution.document
                _lyricsRawText.value = resolution.rawText
                _editorFeedback.tryEmit("Archivo .lrc guardado junto a la canción.")
            }.onFailure { err ->
                _editorFeedback.tryEmit(err.message ?: "No se pudo guardar el archivo .lrc.")
            }
        }
    }

    fun inspectLyricsImport(uri: Uri) {
        viewModelScope.launch {
            _lyricsImportError.value = null
            val res = libraryRepository.inspectLyricsUri(uri)
            res.onSuccess { preview ->
                _lyricsImportPreview.value = preview
            }.onFailure { err ->
                _lyricsImportPreview.value = null
                _lyricsImportError.value = err.message ?: "No se pudo leer el archivo de letras."
            }
        }
    }

    fun dismissLyricsImportPreview() {
        _lyricsImportPreview.value = null
    }

    fun clearLyricsImportError() {
        _lyricsImportError.value = null
    }

    fun confirmLyricsImport(preview: LyricsImportPreview, alsoSaveLrcBesideSong: Boolean = false) {
        val current = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            val res = libraryRepository.applyImportedLyricsToSong(current, preview, alsoSaveLrcBesideSong)
            _lyricsImportPreview.value = null
            res.onSuccess {
                val resolution = libraryRepository.resolveLyricsForSong(current, triggerBackgroundAuto = false)
                _lyricsResolution.value = resolution
                _lyrics.value = resolution.document
                _lyricsRawText.value = resolution.rawText
                val extra = if (alsoSaveLrcBesideSong) " y exportada como .lrc" else ""
                _editorFeedback.tryEmit("Letra (${preview.format.displayLabel}) asociada a '${current.title}'$extra.")
            }.onFailure { err ->
                _lyricsImportError.value = err.message ?: "No se pudo aplicar la letra importada."
            }
        }
    }

    fun loadOrRefreshOnlineRating(song: Song, forceRefresh: Boolean = false) {
        val repo = onlineRatingsRepository ?: return
        viewModelScope.launch {
            _isOnlineRatingLoading.value = true
            try {
                val res = repo.getOrFetchSongRating(song, forceRefresh = forceRefresh)
                if (forceRefresh && res.message.isNotBlank()) {
                    _editorFeedback.tryEmit(res.message)
                }
            } finally {
                _isOnlineRatingLoading.value = false
            }
        }
    }

    suspend fun searchManualOnlineCandidates(
        song: Song,
        customQuery: String = ""
    ): Result<List<OnlineMatchCandidate>> {
        val repo = onlineRatingsRepository
            ?: return Result.failure(IllegalStateException("Repositorio de valoraciones online no disponible."))
        return repo.searchManualCandidates(
            targetType = OnlineRatingTargetType.SONG,
            titleOrAlbum = song.title,
            artist = song.artist,
            durationMs = song.durationMs,
            customQuery = customQuery
        )
    }

    fun applyManualOnlineMatch(song: Song, candidate: OnlineMatchCandidate) {
        val repo = onlineRatingsRepository ?: return
        viewModelScope.launch {
            _isOnlineRatingLoading.value = true
            try {
                val res = repo.applyManualMatch(
                    cacheKey = OnlineRatingKeyHelper.songCacheKey(song),
                    targetType = OnlineRatingTargetType.SONG,
                    stableKey = RatingKeyHelper.computeStableKey(song),
                    displayTitle = song.title,
                    displayArtist = song.artist,
                    displayAlbum = song.album,
                    source = candidate.source,
                    externalId = candidate.externalId,
                    matchedLabel = listOfNotNull(
                        candidate.title.takeIf { it.isNotBlank() },
                        candidate.subtitle.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                )
                if (res.message.isNotBlank()) {
                    _editorFeedback.tryEmit(res.message)
                }
            } finally {
                _isOnlineRatingLoading.value = false
            }
        }
    }

    // ==========================================
    // Google Cast / Chromecast
    // ==========================================

    fun refreshCastDevices() {
        castManager?.refreshDevices()
    }

    fun connectToCastDevice(device: CastDiscoveredDevice) {
        val state = playbackController.uiState.value
        castManager?.connectToDevice(
            device = device,
            currentPositionMs = playbackController.playbackPositionMs.value,
            currentIndex = state.currentIndex
        )
    }

    fun disconnectCast() {
        castManager?.disconnect()
    }

    fun setCastVolume(volume: Float) {
        castManager?.setVolume(volume)
    }

    fun toggleCastMute() {
        castManager?.toggleMute()
    }

    fun resolveCastCompatibility(transcodeWithBeta: Boolean, skipIncompatible: Boolean) {
        castManager?.resolveCompatibilityPrompt(
            transcodeWithBeta = transcodeWithBeta,
            skipIncompatible = skipIncompatible
        )
    }

    fun dismissCastCompatibility() {
        castManager?.dismissCompatibilityPrompt()
    }

    fun retryCastConnection() {
        castManager?.retryLastConnection()
    }

    fun dismissCastError() {
        castManager?.dismissError()
    }

    // ==========================================
    // Protección Auditiva ("Volumen seguro")
    // ==========================================

    fun refreshSystemVolume() {
        hearingProtectionManager?.refreshSystemVolumeSnapshot()
    }

    fun setPlayerVolumePercent(percent: Int) {
        hearingProtectionManager?.setStreamVolumePercentFromPlayer(percent)
    }

    fun dismissHearingCapPrompt() {
        hearingProtectionManager?.dismissCapPrompt()
    }

    fun dismissHearingExposureAlert() {
        hearingProtectionManager?.dismissExposureAlert()
    }

    fun muteHearingAlertsToday() {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            mgr.muteExposureAlertsToday()
        }
    }

    fun confirmTenMinuteOverride(
        pinAttempt: String? = null,
        onResult: (HearingActionResult) -> Unit = {}
    ) {
        val mgr = hearingProtectionManager ?: return
        val res = mgr.grantTenMinuteOverride(confirmed = true, pinAttempt = pinAttempt)
        onResult(res)
    }

    fun cancelTenMinuteOverride() {
        hearingProtectionManager?.cancelTenMinuteOverride()
    }

    fun applySafeVolumePreset(
        preset: SafeVolumePreset,
        confirmedUnlimited: Boolean = false,
        pinAttempt: String? = null,
        onResult: (HearingActionResult) -> Unit = {}
    ) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.applyPreset(
                preset = preset,
                confirmedUnlimited = confirmedUnlimited,
                pinAttempt = pinAttempt
            )
            onResult(res)
        }
    }

    // ==========================================
    // Reproductor de Mezcla y Mezcla Automática de Cola (BETA)
    // ==========================================

    fun toggleMixedPlayPause() = mixedPlaylistPlaybackController?.togglePlayPause()
    fun nextMixedTrack() = mixedPlaylistPlaybackController?.skipToNextTrack()
    fun prevMixedTrack() = mixedPlaylistPlaybackController?.skipToPrevTrack()
    fun seekMixedPosition(ms: Long) = mixedPlaylistPlaybackController?.seekToMixPosition(ms)
    fun jumpToMixedPair(pairIndex: Int) = mixedPlaylistPlaybackController?.jumpToPairTransition(pairIndex)
    fun stopMixedPlayback() = mixedPlaylistPlaybackController?.stop(detachSession = true)

    fun applyAutoMixToCurrentQueue(
        sortMode: AutoDjSortMode = AutoDjSortMode.HARMONIC_BPM,
        intensity: AutoMixIntensity = transitionSettings.value.autoMixDefaultIntensity,
        maxTransitionSec: Int = transitionSettings.value.autoMixMaxSeconds,
        startMixedPlayback: Boolean = true
    ) {
        val planner = autoDjPlanner ?: run {
            _editorFeedback.tryEmit("El planificador AutoMix no está disponible en esta sesión.")
            return
        }
        val queue = playbackState.value.queue
        if (queue.size < 2) {
            _editorFeedback.tryEmit("La cola necesita al menos 2 canciones para generar mezcla automática.")
            return
        }
        viewModelScope.launch {
            _editorFeedback.tryEmit("Analizando cola (${queue.size} pistas) para mezcla automática...")
            val result = planner.generatePlaylistAutoMix(
                playlistId = -1L,
                songs = queue,
                sortMode = sortMode,
                intensity = intensity,
                maxTransitionSec = maxTransitionSec
            )
            if (startMixedPlayback && mixedPlaylistPlaybackController != null) {
                val queuePlaylist = PlaylistSummary(
                    id = -1L,
                    name = "Cola AutoMix",
                    songCount = result.orderedSongs.size,
                    createdAt = System.currentTimeMillis(),
                    isMixed = true,
                    autoMixEnabled = true,
                    autoMixSortModeKey = sortMode.key
                )
                mixedPlaylistPlaybackController.playPlaylistMix(
                    playlist = queuePlaylist,
                    songs = result.orderedSongs,
                    transitions = result.pairs,
                    startIndex = 0
                )
                _editorFeedback.tryEmit("Mezcla automática activa (${result.orderedSongs.size} pistas • ${intensity.label}).")
            } else {
                playbackController.playQueue(result.orderedSongs, 0)
                _editorFeedback.tryEmit("Cola reordenada armónicamente (${sortMode.label}).")
            }
        }
    }
}

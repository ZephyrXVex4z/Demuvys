package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.DjDao
import com.example.data.db.MixProjectEntity
import com.example.data.repository.LibraryRepository
import com.example.dj.audio.DjAudioEngine
import com.example.dj.mix.AutoDjPlanner
import com.example.dj.mix.DjMixRenderService
import com.example.dj.mix.MixRenderCoordinator
import com.example.dj.model.AutoDjSortMode
import com.example.dj.model.CrossfaderCurve
import com.example.dj.model.DeckId
import com.example.dj.model.DeckUiState
import com.example.dj.model.DjBufferPreset
import com.example.dj.model.DjEffectSettings
import com.example.dj.model.DjExportFormat
import com.example.dj.model.DjMixerState
import com.example.dj.model.DjRecordingState
import com.example.dj.model.DjTempoRange
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixProject
import com.example.dj.model.MixProjectCodec
import com.example.dj.model.MixRenderState
import com.example.dj.model.MixTimelineTrack
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.model.PlaylistSummary
import com.example.model.Song
import com.example.model.SortField
import com.example.model.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel dedicado exclusivamente al Modo DJ (BETA) y Constructor de Mezclas + AutoDJ.
 * Totalmente aislado de PlayerViewModel / EqualizerViewModel.
 */
class DjViewModel(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val djDao: DjDao,
    private val djEngine: DjAudioEngine,
    private val autoDjPlanner: AutoDjPlanner,
    private val mixRenderCoordinator: MixRenderCoordinator
) : ViewModel() {

    val deckA: StateFlow<DeckUiState> = djEngine.deckA
    val deckB: StateFlow<DeckUiState> = djEngine.deckB
    val mixer: StateFlow<DjMixerState> = djEngine.mixer
    val recordingState: StateFlow<DjRecordingState> = djEngine.recordingState
    val renderState: StateFlow<MixRenderState> = mixRenderCoordinator.renderState

    val songs: StateFlow<List<Song>> = libraryRepository
        .observeSongsSorted("", SortField.TITLE, SortOrder.ASC)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistSummary>> = libraryRepository
        .observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedMixProjects: StateFlow<List<MixProject>> = djDao
        .observeMixProjects()
        .map { list -> list.map { it.toDomain() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _trackAnalyses = MutableStateFlow<Map<String, DjTrackAnalysis>>(emptyMap())
    val trackAnalyses: StateFlow<Map<String, DjTrackAnalysis>> = _trackAnalyses.asStateFlow()

    private val _activeMixProject = MutableStateFlow(
        MixProject(name = "Nueva Mezcla DJ")
    )
    val activeMixProject: StateFlow<MixProject> = _activeMixProject.asStateFlow()

    private val _autoDjBuildingStatus = MutableStateFlow<String?>(null)
    val autoDjBuildingStatus: StateFlow<String?> = _autoDjBuildingStatus.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        refreshCachedAnalyses()
        viewModelScope.launch {
            djEngine.events.collect { msg ->
                _events.tryEmit(msg)
            }
        }
    }

    fun refreshCachedAnalyses() {
        viewModelScope.launch(Dispatchers.IO) {
            val all = djDao.getAllTrackAnalyses().associate { it.songUri to it.toDomain() }
            _trackAnalyses.value = all
        }
    }

    // === Controles de Deck ===

    fun loadSongToDeck(deckId: DeckId, song: Song) {
        viewModelScope.launch {
            djEngine.loadTrackToDeck(deckId, song)
            refreshCachedAnalyses()
        }
    }

    fun togglePlayPause(deckId: DeckId) = djEngine.togglePlayPause(deckId)
    fun seekToMs(deckId: DeckId, posMs: Long) = djEngine.seekToMs(deckId, posMs)
    fun nudgePitchBend(deckId: DeckId, deltaMs: Long) = djEngine.nudgePitchBend(deckId, deltaMs)
    fun cueDeck(deckId: DeckId, setIfPaused: Boolean = false) = djEngine.cueDeck(deckId, setIfPaused)
    fun setCuePointAtCurrent(deckId: DeckId) = djEngine.setCuePointAtCurrent(deckId)

    fun setTempoRange(deckId: DeckId, range: DjTempoRange) = djEngine.setTempoRange(deckId, range)
    fun setTempoPercent(deckId: DeckId, tempoFraction: Float) = djEngine.setTempoPercent(deckId, tempoFraction)
    fun setKeyLock(deckId: DeckId, enabled: Boolean) = djEngine.setKeyLock(deckId, enabled)
    fun setPitchSemitones(deckId: DeckId, semitones: Float) = djEngine.setPitchSemitones(deckId, semitones)
    fun syncDeck(deckId: DeckId) = djEngine.syncDeck(deckId)

    fun setGainDb(deckId: DeckId, gainDb: Float) = djEngine.setGainDb(deckId, gainDb)
    fun setVolumeFader(deckId: DeckId, value: Float) = djEngine.setVolumeFader(deckId, value)
    fun setEq(deckId: DeckId, low: Float? = null, mid: Float? = null, high: Float? = null) =
        djEngine.setEq(deckId, low, mid, high)

    fun toggleKill(deckId: DeckId, band: String) = djEngine.toggleKill(deckId, band)
    fun setFilterSweep(deckId: DeckId, sweep: Float) = djEngine.setFilterSweep(deckId, sweep)
    fun updateEffects(deckId: DeckId, transform: (DjEffectSettings) -> DjEffectSettings) =
        djEngine.updateEffects(deckId, transform)

    fun triggerOrSetHotCue(deckId: DeckId, index: Int) = djEngine.triggerOrSetHotCue(deckId, index)
    fun clearHotCue(deckId: DeckId, index: Int) = djEngine.clearHotCue(deckId, index)

    fun toggleAutoLoop(deckId: DeckId, beats: Float) = djEngine.toggleAutoLoop(deckId, beats)
    fun setManualLoopIn(deckId: DeckId) = djEngine.setManualLoopIn(deckId)
    fun setManualLoopOut(deckId: DeckId) = djEngine.setManualLoopOut(deckId)
    fun clearLoop(deckId: DeckId) = djEngine.clearLoop(deckId)

    // === Controles de Mezclador & Motor ===

    fun setCrossfader(value: Float) = djEngine.setCrossfader(value)
    fun setCrossfaderCurve(curve: CrossfaderCurve) = djEngine.setCrossfaderCurve(curve)
    fun setMasterGainDb(db: Float) = djEngine.setMasterGainDb(db)
    fun setWaveformZoom(zoom: Float) = djEngine.setWaveformZoom(zoom)
    fun setShowTurntables(show: Boolean) = djEngine.setShowTurntables(show)
    fun setHapticsEnabled(enabled: Boolean) = djEngine.setHapticsEnabled(enabled)
    fun setLowLoadMode(enabled: Boolean) = djEngine.setLowLoadMode(enabled)
    fun setBufferProfile(preset: DjBufferPreset, sampleRateHz: Int = mixer.value.bufferProfile.sampleRateHz) =
        djEngine.setBufferProfile(preset, sampleRateHz)

    fun setOutputFolderUri(treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        djEngine.setOutputFolderUri(treeUri.toString())
        _events.tryEmit("Carpeta SAF de exportación configurada.")
    }

    fun clearOutputFolderUri() {
        djEngine.setOutputFolderUri("")
        _events.tryEmit("Exportación restablecida a Music/Mixes.")
    }

    // === Grabación en vivo ===

    fun toggleLiveRecording(format: DjExportFormat) {
        viewModelScope.launch {
            if (recordingState.value.isRecording) {
                djEngine.stopRecording().fold(
                    onSuccess = { _events.tryEmit(it) },
                    onFailure = { _events.tryEmit(it.message ?: "Error al detener grabación.") }
                )
            } else {
                djEngine.startRecording(format).fold(
                    onSuccess = { _events.tryEmit(it) },
                    onFailure = { _events.tryEmit(it.message ?: "No se pudo iniciar grabación.") }
                )
            }
        }
    }

    // === Constructor de Mezclas Pregrabadas & AutoDJ ===

    fun newEmptyMixProject() {
        _activeMixProject.value = MixProject(
            id = 0L,
            name = "Mezcla ${(savedMixProjects.value.size + 1)}",
            targetSampleRateHz = mixer.value.bufferProfile.sampleRateHz
        )
    }

    fun loadMixProject(project: MixProject) {
        _activeMixProject.value = project
    }

    fun deleteSavedMixProject(projectId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            djDao.deleteMixProject(projectId)
            if (_activeMixProject.value.id == projectId) {
                _activeMixProject.value = MixProject(name = "Nueva Mezcla DJ")
            }
        }
    }

    fun updateActiveMixProject(transform: (MixProject) -> MixProject) {
        _activeMixProject.update { transform(it).copy(updatedAtMs = System.currentTimeMillis()) }
    }

    fun saveActiveMixProject() {
        viewModelScope.launch(Dispatchers.IO) {
            val proj = _activeMixProject.value
            val insertedId = djDao.upsertMixProject(MixProjectEntity.fromDomain(proj))
            val savedId = if (proj.id > 0L) proj.id else insertedId
            _activeMixProject.update { it.copy(id = savedId) }
            _events.tryEmit("Proyecto '${proj.name}' guardado en Room.")
        }
    }

    fun addSongToActiveMix(song: Song) {
        viewModelScope.launch {
            val analysis = autoDjPlanner.ensureAnalysis(song, _activeMixProject.value.targetSampleRateHz)
            refreshCachedAnalyses()
            val dur = analysis.durationMs.coerceAtLeast(song.durationMs).coerceAtLeast(10_000L)
            val newTrack = MixTimelineTrack(
                id = "tr_${song.id}_${System.nanoTime()}",
                songUri = song.uri,
                title = song.title,
                artist = song.artist,
                durationMs = dur,
                bpm = analysis.bpm,
                musicalKey = analysis.musicalKey,
                energyScore = analysis.energyScore,
                cueInMs = analysis.firstBeatMs.coerceIn(0L, (dur * 0.15f).toLong()),
                cueOutMs = dur
            )
            _activeMixProject.update { cur ->
                cur.copy(tracks = cur.tracks + newTrack, updatedAtMs = System.currentTimeMillis())
            }
        }
    }

    fun moveMixTrack(fromIndex: Int, toIndex: Int) {
        _activeMixProject.update { cur ->
            val list = cur.tracks.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices) return@update cur
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            cur.copy(tracks = list, updatedAtMs = System.currentTimeMillis())
        }
    }

    fun removeMixTrack(trackId: String) {
        _activeMixProject.update { cur ->
            cur.copy(tracks = cur.tracks.filterNot { it.id == trackId }, updatedAtMs = System.currentTimeMillis())
        }
    }

    fun updateMixTrack(trackId: String, transform: (MixTimelineTrack) -> MixTimelineTrack) {
        _activeMixProject.update { cur ->
            cur.copy(
                tracks = cur.tracks.map { if (it.id == trackId) transform(it) else it },
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun updateMixTrackTransition(
        trackId: String,
        type: MixTransitionType? = null,
        curve: MixTransitionCurve? = null,
        beats: Float? = null,
        durationMs: Long? = null,
        useBeats: Boolean? = null,
        cueInMs: Long? = null,
        cueOutMs: Long? = null,
        effectKey: String? = null,
        effectParam: Float? = null,
        matchBpm: Boolean? = null
    ) {
        updateMixTrack(trackId) { t ->
            val nextCueIn = (cueInMs ?: t.cueInMs).coerceIn(0L, t.durationMs - 2_000L)
            val nextCueOut = (cueOutMs ?: t.cueOutMs).coerceIn(nextCueIn + 2_000L, t.durationMs)
            t.copy(
                transitionType = type ?: t.transitionType,
                transitionCurve = curve ?: t.transitionCurve,
                transitionBeats = beats?.coerceIn(2f, 32f) ?: t.transitionBeats,
                transitionDurationMs = durationMs?.coerceIn(500L, 32_000L) ?: t.transitionDurationMs,
                useBeatsForTransition = useBeats ?: t.useBeatsForTransition,
                cueInMs = nextCueIn,
                cueOutMs = nextCueOut,
                transitionEffectKey = effectKey ?: t.transitionEffectKey,
                transitionEffectParam = effectParam?.coerceIn(0f, 1f) ?: t.transitionEffectParam,
                matchBpm = matchBpm ?: t.matchBpm
            )
        }
    }

    fun applyTransitionToAllTracks(template: MixTimelineTrack) {
        _activeMixProject.update { cur ->
            val updated = cur.tracks.map { tr ->
                tr.copy(
                    transitionType = template.transitionType,
                    transitionCurve = template.transitionCurve,
                    transitionBeats = template.transitionBeats,
                    transitionDurationMs = template.transitionDurationMs,
                    useBeatsForTransition = template.useBeatsForTransition,
                    transitionEffectKey = template.transitionEffectKey,
                    transitionEffectParam = template.transitionEffectParam,
                    matchBpm = template.matchBpm
                )
            }
            cur.copy(tracks = updated, updatedAtMs = System.currentTimeMillis())
        }
        _events.tryEmit("Transición aplicada a todas las pistas del set.")
    }

    fun generateAutoDjFromPlaylist(playlist: PlaylistSummary, sortMode: AutoDjSortMode) {
        viewModelScope.launch {
            _autoDjBuildingStatus.value = "Cargando playlist '${playlist.name}'..."
            val playlistSongs = libraryRepository.getPlaylistSongsSnapshot(playlist.id)
            if (playlistSongs.size < 2) {
                _autoDjBuildingStatus.value = null
                _events.tryEmit("La playlist '${playlist.name}' necesita al menos 2 canciones.")
                return@launch
            }
            val built = autoDjPlanner.buildAutoMixProject(
                projectName = "AutoDJ_${playlist.name}",
                songs = playlistSongs,
                sortMode = sortMode,
                targetSampleRateHz = mixer.value.bufferProfile.sampleRateHz,
                exportFormat = _activeMixProject.value.exportFormat,
                onProgress = { _, msg -> _autoDjBuildingStatus.value = msg }
            )
            val savedId = withContext(Dispatchers.IO) {
                djDao.upsertMixProject(MixProjectEntity.fromDomain(built))
            }
            _activeMixProject.value = built.copy(id = savedId)
            refreshCachedAnalyses()
            _autoDjBuildingStatus.value = null
            _events.tryEmit("AutoDJ preparado: ${built.tracks.size} pistas (${sortMode.label}).")
        }
    }

    fun generateAutoDjFromSelection(projectTitle: String, selectedSongs: List<Song>, sortMode: AutoDjSortMode) {
        if (selectedSongs.size < 2) {
            _events.tryEmit("Selecciona al menos 2 canciones para AutoDJ.")
            return
        }
        viewModelScope.launch {
            val built = autoDjPlanner.buildAutoMixProject(
                projectName = projectTitle.ifBlank { "AutoDJ_Mix" },
                songs = selectedSongs,
                sortMode = sortMode,
                targetSampleRateHz = mixer.value.bufferProfile.sampleRateHz,
                exportFormat = _activeMixProject.value.exportFormat,
                onProgress = { _, msg -> _autoDjBuildingStatus.value = msg }
            )
            val savedId = withContext(Dispatchers.IO) {
                djDao.upsertMixProject(MixProjectEntity.fromDomain(built))
            }
            _activeMixProject.value = built.copy(id = savedId)
            refreshCachedAnalyses()
            _autoDjBuildingStatus.value = null
            _events.tryEmit("AutoDJ preparado con ${built.tracks.size} pistas.")
        }
    }

    fun previewTransition(index: Int) {
        if (renderState.value.isPreviewingTransition) {
            mixRenderCoordinator.stopPreview()
        } else {
            mixRenderCoordinator.previewTransition(_activeMixProject.value, index)
        }
    }

    fun stopTransitionPreview() = mixRenderCoordinator.stopPreview()

    fun startOfflineMixRenderService() {
        val project = _activeMixProject.value
        if (project.tracks.isEmpty()) {
            _events.tryEmit("Añade canciones a la línea temporal antes de renderizar.")
            return
        }
        if (renderState.value.isRendering) {
            _events.tryEmit("Ya hay un renderizado en progreso.")
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val id = djDao.upsertMixProject(MixProjectEntity.fromDomain(project))
                if (project.id <= 0L) _activeMixProject.update { it.copy(id = id) }
            }
            mixRenderCoordinator.prepareRender(_activeMixProject.value, mixer.value.outputFolderUri)
            DjMixRenderService.startRender(context)
        }
    }

    fun cancelMixRender() = mixRenderCoordinator.requestCancel()

    fun exportProjectJsonToUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching {
                val json = MixProjectCodec.exportProjectJson(_activeMixProject.value)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: false
            }.isSuccess
            _events.tryEmit(if (ok) "Proyecto JSON exportado." else "No se pudo exportar el JSON.")
        }
    }

    fun importProjectJsonFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val imported = text?.let { MixProjectCodec.importProjectJson(it) }
            if (imported != null) {
                val id = djDao.upsertMixProject(MixProjectEntity.fromDomain(imported))
                _activeMixProject.value = imported.copy(id = id)
                _events.tryEmit("Proyecto '${imported.name}' importado (${imported.tracks.size} pistas).")
            } else {
                _events.tryEmit("El archivo JSON no corresponde a un proyecto de mezcla válido.")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        mixRenderCoordinator.stopPreview()
    }
}

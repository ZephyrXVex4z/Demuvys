package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioDeviceMonitor
import com.example.audio.DspLiveTelemetry
import com.example.audio.OfflineLufsReport
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.data.backup.ZephyrBackupManager
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.db.SavedLyricsEntity
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.BulkLyricsProgress
import com.example.data.repository.LibraryRepository
import com.example.data.repository.OnlineLyricsRepository
import com.example.experience.CapabilityManager
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceMode
import com.example.experience.ExperienceSwitchResult
import com.example.logging.ZephyrLogEntry
import com.example.logging.ZephyrLogManager
import com.example.model.AccentMode
import com.example.model.AnimationLevel
import com.example.model.AppThemeMode
import com.example.model.AudioDiagnosticsReport
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.CavaVisualizerConfig
import com.example.model.ConfigSnapshotSummary
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.DetailCoverStyle
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.EffectsLevel
import com.example.model.FontStyle
import com.example.model.LibraryTab
import com.example.model.LufsTelemetry
import com.example.model.LyricsAlignment
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsLineTransition
import com.example.model.LyricsPreset
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsWordEffect
import com.example.model.NotificationCustomizationSettings
import com.example.model.PersonalizationSettings
import com.example.model.PlayerBackgroundMode
import com.example.model.PlayerStyle
import com.example.model.UiDensity
import com.example.model.UserSettings
import com.example.model.ViewMode
import com.example.model.ZephyrLabSettings
import com.example.widget.ZephyrWidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel de Ajustes, Personalización visual/audio/letras, DSP 32-bit, Dispositivos,
 * Zephyr Lab (LUFS, Convolver IR, Visualizadores), Widgets, Respaldo JSON y caché.
 */
class SettingsViewModel(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val backupManager: ZephyrBackupManager,
    private val playbackController: PlaybackController,
    private val audioDeviceMonitor: AudioDeviceMonitor,
    private val dspCoordinator: ZephyrDspCoordinator,
    private val capabilityManager: CapabilityManager,
    private val scriptRepository: ScriptRepository,
    private val logManager: ZephyrLogManager,
    private val libraryRepository: LibraryRepository,
    private val onlineLyricsRepository: OnlineLyricsRepository? = null
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val capabilities: StateFlow<CapabilitySnapshot?> = capabilityManager.capabilitiesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _experienceSwitchResult = MutableStateFlow<ExperienceSwitchResult?>(null)
    val experienceSwitchResult: StateFlow<ExperienceSwitchResult?> = _experienceSwitchResult.asStateFlow()

    val dspTelemetry: StateFlow<DspLiveTelemetry> = playbackController.dspTelemetry
    val lufsTelemetry: StateFlow<LufsTelemetry> = playbackController.lufsTelemetry
    val activeDevice: StateFlow<DetectedAudioDeviceInfo?> = playbackController.activeOutputDevice
    val connectedDevices: StateFlow<List<DetectedAudioDeviceInfo>> = playbackController.connectedOutputDevices
    val playbackUiState = playbackController.uiState

    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus: StateFlow<String?> = _backupStatus.asStateFlow()

    private val _localBackups = MutableStateFlow<List<String>>(emptyList())
    val localBackups: StateFlow<List<String>> = _localBackups.asStateFlow()

    private val _configSnapshots = MutableStateFlow<List<ConfigSnapshotSummary>>(emptyList())
    val configSnapshots: StateFlow<List<ConfigSnapshotSummary>> = _configSnapshots.asStateFlow()

    val liveLogs: StateFlow<List<ZephyrLogEntry>> = logManager.liveLogs
    val persistedErrorLogs: StateFlow<List<ZephyrLogEntry>> = logManager.persistedErrorLogs
    val scrobbleCount: StateFlow<Int> = libraryRepository.observeScrobbleCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val savedLyrics: StateFlow<List<SavedLyricsEntity>> = libraryRepository.observeSavedLyrics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedLyricsCount: StateFlow<Int> = libraryRepository.observeSavedLyricsCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val bulkLyricsProgress: StateFlow<BulkLyricsProgress> =
        onlineLyricsRepository?.bulkProgress ?: MutableStateFlow(BulkLyricsProgress())

    private val _artworkCacheSizeBytes = MutableStateFlow(0L)
    val artworkCacheSizeBytes: StateFlow<Long> = _artworkCacheSizeBytes.asStateFlow()

    private val _offlineLufsReport = MutableStateFlow<OfflineLufsReport?>(null)
    val offlineLufsReport: StateFlow<OfflineLufsReport?> = _offlineLufsReport.asStateFlow()

    private val _isAnalyzingLufs = MutableStateFlow(false)
    val isAnalyzingLufs: StateFlow<Boolean> = _isAnalyzingLufs.asStateFlow()

    init {
        refreshBackupAndCacheInfo()
    }

    fun refreshBackupAndCacheInfo() {
        viewModelScope.launch {
            _localBackups.value = backupManager.listLocalBackups().map { it.name }
            _configSnapshots.value = backupManager.listConfigSnapshots()
            _artworkCacheSizeBytes.value = AudioArtworkFetcher.getDiskCacheSizeBytes(context)
        }
    }

    // Experiencia MuZicBit / Administrador de capacidades
    fun completeInitialExperience(mode: ExperienceMode) {
        viewModelScope.launch {
            capabilityManager.completeInitialSelection(mode)
        }
    }

    fun switchExperienceMode(mode: ExperienceMode) {
        viewModelScope.launch {
            backupManager.saveConfigSnapshot("Antes de cambiar a ${mode.shortLabel}", capabilityManager)
            val startupName = settings.value.startupScriptName.trim()
            val hasCustomStartup = startupName.isNotBlank() &&
                !startupName.equals("none", ignoreCase = true) &&
                !scriptRepository.readScript(startupName).isNullOrBlank()
            val res = capabilityManager.switchExperience(mode, hasCustomStartup)
            _experienceSwitchResult.value = res
            _configSnapshots.value = backupManager.listConfigSnapshots()
        }
    }

    fun dismissExperienceSwitchNotice() {
        _experienceSwitchResult.value = null
    }

    fun acknowledgeBetaWarning(capabilityId: String) {
        viewModelScope.launch {
            capabilityManager.acknowledgeWarning(capabilityId)
        }
    }

    fun togglePluginCapability(capabilityId: String, enabled: Boolean) {
        viewModelScope.launch {
            val title = capabilityManager.getCurrentSnapshot().descriptor(capabilityId)?.title ?: capabilityId
            backupManager.saveConfigSnapshot(
                reason = "Antes de ${if (enabled) "activar" else "desactivar"} '$title'",
                capabilityManager = capabilityManager
            )
            val result = capabilityManager.setCapabilityEnabled(capabilityId, enabled)
            _backupStatus.value = result.fold(
                onSuccess = { "$it La reproducción principal sigue intacta." },
                onFailure = { it.message ?: "No se pudo cambiar el estado del plugin." }
            )
            _configSnapshots.value = backupManager.listConfigSnapshots()
        }
    }

    fun saveManualConfigSnapshot(reason: String = "Punto manual desde Ajustes") {
        viewModelScope.launch {
            val snap = backupManager.saveConfigSnapshot(reason, capabilityManager)
            _configSnapshots.value = backupManager.listConfigSnapshots()
            _backupStatus.value = "Configuración guardada (${snap.reason})."
        }
    }

    fun restoreConfigSnapshot(snapshotIdOrLatest: String = "latest") {
        viewModelScope.launch {
            val report = backupManager.restoreConfigSnapshot(snapshotIdOrLatest, capabilityManager)
            _configSnapshots.value = backupManager.listConfigSnapshots()
            _backupStatus.value = report.message
        }
    }

    fun clearLiveLogs() {
        logManager.clearLiveLogs()
    }

    fun clearPersistedErrors() {
        logManager.clearPersistedErrors()
        _backupStatus.value = "Archivo histórico de errores limpiado."
    }

    fun exportLogsOffline() {
        viewModelScope.launch {
            val fileName = "zephyr_logs_${System.currentTimeMillis()}.txt"
            val out = backupManager.exportTextToLocalFile(fileName, logManager.formatForExport())
            _backupStatus.value = "Logs exportados offline: ${out.name}"
        }
    }

    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    fun setAccentMode(mode: AccentMode) = viewModelScope.launch { settingsRepository.setAccentMode(mode) }
    fun setCustomAccentHex(hex: String) = viewModelScope.launch { settingsRepository.setCustomAccentHex(hex) }
    fun setCoverSize(size: CoverSize) = viewModelScope.launch { settingsRepository.setCoverSize(size) }
    fun setDetailCoverStyle(style: DetailCoverStyle) = viewModelScope.launch { settingsRepository.setDetailCoverStyle(style) }
    fun setShowQualityBadges(show: Boolean) = viewModelScope.launch { settingsRepository.setShowQualityBadges(show) }
    fun setViewMode(mode: ViewMode) = viewModelScope.launch { settingsRepository.setViewMode(mode) }
    fun setGridColumns(cols: Int) = viewModelScope.launch { settingsRepository.setGridColumns(cols) }
    fun setUiDensity(density: UiDensity) = viewModelScope.launch { settingsRepository.setUiDensity(density) }
    fun setFontStyle(font: FontStyle) = viewModelScope.launch { settingsRepository.setFontStyle(font) }
    fun setAnimationsEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAnimationsEnabled(enabled) }
    fun setAnimationLevel(level: AnimationLevel) = viewModelScope.launch { settingsRepository.setAnimationLevel(level) }
    fun setEffectsLevel(level: EffectsLevel) = viewModelScope.launch { settingsRepository.setEffectsLevel(level) }
    fun setHapticsEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setHapticsEnabled(enabled) }
    fun setOnlineLyricsSearchEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setOnlineLyricsSearchEnabled(enabled) }
    fun setPlayerStyle(style: PlayerStyle) = viewModelScope.launch { settingsRepository.setPlayerStyle(style) }
    fun setCornerStyle(style: CornerStyle) = viewModelScope.launch { settingsRepository.setCornerStyle(style) }
    fun setVisibleTabs(tabs: List<LibraryTab>) = viewModelScope.launch { settingsRepository.setVisibleTabs(tabs) }
    fun setCrossfadeSeconds(seconds: Int) = viewModelScope.launch { settingsRepository.setCrossfadeSeconds(seconds) }
    fun setGaplessEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setGaplessEnabled(enabled) }
    fun setAutoScanOnLaunch(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoScanOnLaunch(enabled) }
    fun setShowVisualizer(enabled: Boolean) = viewModelScope.launch { settingsRepository.setShowVisualizer(enabled) }
    fun setStartupScriptName(name: String) = viewModelScope.launch { settingsRepository.setStartupScriptName(name) }

    // Personalización avanzada (forma de onda, gestos, swipe en filas, fondo, tema por portada)
    fun updatePersonalization(transform: (PersonalizationSettings) -> PersonalizationSettings) {
        viewModelScope.launch { settingsRepository.updatePersonalization(transform) }
    }

    fun resetCavaConfig() {
        viewModelScope.launch {
            settingsRepository.updatePersonalization { it.copy(cava = CavaVisualizerConfig()) }
        }
    }

    fun setCustomBackgroundImage(uri: Uri) {
        viewModelScope.launch {
            val savedPath = settingsRepository.copyCustomBackgroundImage(uri)
            if (savedPath != null) {
                _backupStatus.value = "Imagen de fondo personalizada guardada offline."
            } else {
                _backupStatus.value = "No se pudo leer la imagen seleccionada."
            }
        }
    }

    fun clearCustomBackgroundImage() {
        viewModelScope.launch {
            settingsRepository.clearCustomBackgroundImage()
            settingsRepository.updatePersonalization {
                if (it.playerBackgroundMode == PlayerBackgroundMode.CUSTOM_IMAGE) {
                    it.copy(playerBackgroundMode = PlayerBackgroundMode.COVER_GRADIENT)
                } else it
            }
            _backupStatus.value = "Fondo personalizado eliminado."
        }
    }

    // Zephyr Lab (Experimental: LUFS, Convolver IR, Visualizadores)
    fun updateZephyrLab(transform: (ZephyrLabSettings) -> ZephyrLabSettings) {
        viewModelScope.launch { settingsRepository.updateZephyrLab(transform) }
    }

    fun loadConvolverIrFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveDocumentName(uri) ?: "Impulso.wav"
            val result = dspCoordinator.zephyrLabProcessor.loadImpulseResponseFromUri(context, uri, displayName)
            result.fold(
                onSuccess = { msg ->
                    settingsRepository.updateZephyrLab {
                        it.copy(
                            convolverEnabled = true,
                            convolverIrUri = uri.toString(),
                            convolverIrName = displayName
                        )
                    }
                    _backupStatus.value = msg
                },
                onFailure = { err ->
                    _backupStatus.value = err.message ?: "Archivo IR inválido."
                }
            )
        }
    }

    fun loadSyntheticConvolverIr(presetKey: String) {
        viewModelScope.launch {
            val label = dspCoordinator.zephyrLabProcessor.loadSyntheticPresetIr(presetKey)
            settingsRepository.updateZephyrLab {
                it.copy(
                    convolverEnabled = true,
                    convolverIrUri = "builtin://$presetKey",
                    convolverIrName = label
                )
            }
            _backupStatus.value = "Convolver activado con $label."
        }
    }

    fun clearConvolverIr() {
        viewModelScope.launch {
            dspCoordinator.zephyrLabProcessor.clearImpulseResponse()
            settingsRepository.updateZephyrLab {
                it.copy(
                    convolverEnabled = false,
                    convolverIrUri = "",
                    convolverIrName = "Sin archivo IR"
                )
            }
            _backupStatus.value = "Impulso IR eliminado del convolver."
        }
    }

    fun analyzeCurrentTrackLufs() {
        val current = playbackUiState.value.currentSong ?: run {
            _backupStatus.value = "Reproduce una pista para analizar su sonoridad LUFS."
            return
        }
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
                _backupStatus.value = "No se pudo analizar LUFS de '${current.title}'."
            }
        }
    }

    private fun resolveDocumentName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) return c.getString(0) }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    // Personalización de letras (.lrc)
    fun setLyricsFontSize(sizeSp: Float) = viewModelScope.launch { settingsRepository.setLyricsFontSize(sizeSp) }
    fun setLyricsFontOption(option: LyricsFontOption) = viewModelScope.launch { settingsRepository.setLyricsFontOption(option) }
    fun setLyricsFontWeight(weight: LyricsFontWeight) = viewModelScope.launch { settingsRepository.setLyricsFontWeight(weight) }
    fun setLyricsAlignment(alignment: LyricsAlignment) = viewModelScope.launch { settingsRepository.setLyricsAlignment(alignment) }
    fun setLyricsLineSpacing(spacingDp: Int) = viewModelScope.launch { settingsRepository.setLyricsLineSpacing(spacingDp) }
    fun setLyricsColorSource(source: LyricsColorSource) = viewModelScope.launch { settingsRepository.setLyricsColorSource(source) }
    fun setLyricsActiveColorHex(hex: String) = viewModelScope.launch { settingsRepository.setLyricsActiveColorHex(hex) }
    fun setLyricsActiveWordColorHex(hexOrAuto: String) = viewModelScope.launch { settingsRepository.setLyricsActiveWordColorHex(hexOrAuto) }
    fun setLyricsSungWordColorHex(hexOrAuto: String) = viewModelScope.launch { settingsRepository.setLyricsSungWordColorHex(hexOrAuto) }
    fun setLyricsInactiveColorHex(hexOrAuto: String) = viewModelScope.launch { settingsRepository.setLyricsInactiveColorHex(hexOrAuto) }
    fun setLyricsPastColorHex(hexOrAuto: String) = viewModelScope.launch { settingsRepository.setLyricsPastColorHex(hexOrAuto) }
    fun setLyricsGradientEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsGradientEnabled(enabled) }
    fun setLyricsSecondaryGradientHex(hex: String) = viewModelScope.launch { settingsRepository.setLyricsSecondaryGradientHex(hex) }
    fun setLyricsInactiveOpacity(opacity: Float) = viewModelScope.launch { settingsRepository.setLyricsInactiveOpacity(opacity) }
    fun setLyricsInactiveBlur(blurDp: Float) = viewModelScope.launch { settingsRepository.setLyricsInactiveBlur(blurDp) }
    fun setLyricsActiveScale(scale: Float) = viewModelScope.launch { settingsRepository.setLyricsActiveScale(scale) }
    fun setLyricsAnimationType(type: LyricsAnimationType) = viewModelScope.launch { settingsRepository.setLyricsAnimationType(type) }
    fun setLyricsLineTransition(transition: LyricsLineTransition) = viewModelScope.launch { settingsRepository.setLyricsLineTransition(transition) }
    fun setLyricsWordByWordHighlight(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsWordByWordHighlight(enabled) }
    fun setLyricsWordEffect(effect: LyricsWordEffect) = viewModelScope.launch { settingsRepository.setLyricsWordEffect(effect) }
    fun setLyricsWordEffectIntensity(intensity: Float) = viewModelScope.launch { settingsRepository.setLyricsWordEffectIntensity(intensity) }
    fun setLyricsWordEffectDurationMs(durationMs: Int) = viewModelScope.launch { settingsRepository.setLyricsWordEffectDurationMs(durationMs) }
    fun setLyricsShowTranslated(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsShowTranslated(enabled) }
    fun setLyricsBackgroundMode(mode: LyricsBackgroundMode) = viewModelScope.launch { settingsRepository.setLyricsBackgroundMode(mode) }
    fun setLyricsSolidBackgroundHex(hex: String) = viewModelScope.launch { settingsRepository.setLyricsSolidBackgroundHex(hex) }
    fun setLyricsAutoScroll(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsAutoScroll(enabled) }
    fun setLyricsTapToSeek(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsTapToSeek(enabled) }
    fun setLyricsKeepScreenOn(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsKeepScreenOn(enabled) }
    fun setLyricsSmoothClockEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsSmoothClockEnabled(enabled) }
    fun setLyricsScrollSpeed(speed: LyricsScrollSpeed) = viewModelScope.launch { settingsRepository.setLyricsScrollSpeed(speed) }
    fun setLyricsStaggerEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setLyricsStaggerEnabled(enabled) }
    fun applyLyricsPreset(preset: LyricsPreset) = viewModelScope.launch { settingsRepository.applyLyricsPreset(preset) }
    fun saveCustomLyricsPreset(name: String) = viewModelScope.launch { settingsRepository.saveCustomLyricsPreset(name) }
    fun deleteCustomLyricsPreset(name: String) = viewModelScope.launch { settingsRepository.deleteCustomLyricsPreset(name) }
    fun setSongLyricsOffset(songUri: String, offsetMs: Long) = viewModelScope.launch { settingsRepository.setSongLyricsOffset(songUri, offsetMs) }
    fun adjustSongLyricsOffset(songUri: String, deltaMs: Long) = viewModelScope.launch { settingsRepository.adjustSongLyricsOffset(songUri, deltaMs) }
    fun resetLyricsSettings() = viewModelScope.launch { settingsRepository.resetLyricsSettings() }

    // Gestor de letras guardadas y descarga masiva LRCLIB
    fun startBulkLyricsDownload() {
        val repo = onlineLyricsRepository ?: return
        viewModelScope.launch {
            val allSongs = libraryRepository.getAllSongsSnapshot()
            repo.startBulkDownload(allSongs, viewModelScope)
        }
    }

    fun cancelBulkLyricsDownload() {
        onlineLyricsRepository?.cancelBulkDownload()
    }

    fun saveEditedSavedLyrics(entry: SavedLyricsEntity, newRawLrc: String) {
        viewModelScope.launch {
            libraryRepository.saveSavedLyrics(
                songUri = entry.songUri,
                title = entry.title,
                artist = entry.artist,
                album = entry.album,
                durationMs = entry.durationMs,
                rawLrc = newRawLrc,
                source = "manual"
            )
            _backupStatus.value = "Letra de '${entry.title}' actualizada en Room."
        }
    }

    fun exportSavedLyricsBesideSong(entry: SavedLyricsEntity) {
        viewModelScope.launch {
            val songs = libraryRepository.resolveSongsByUris(listOf(entry.songUri))
            val song = songs.firstOrNull()
            if (song == null) {
                _backupStatus.value = "No se encontró el archivo original en las carpetas SAF."
                return@launch
            }
            val res = libraryRepository.saveLyricsBesideSong(song, entry.rawLrc)
            _backupStatus.value = res.fold(
                onSuccess = { "Archivo .lrc guardado junto a '${song.title}'." },
                onFailure = { it.message ?: "No se pudo guardar .lrc junto a la canción." }
            )
        }
    }

    fun deleteSavedLyrics(songUri: String) {
        viewModelScope.launch {
            libraryRepository.deleteSavedLyrics(songUri)
            _backupStatus.value = "Letra eliminada del almacenamiento local."
        }
    }

    // Respaldo y restauración JSON
    fun createLocalBackup() {
        viewModelScope.launch {
            val file = backupManager.saveBackupToLocalFile()
            _backupStatus.value = "Respaldo guardado: ${file.name}"
            _localBackups.value = backupManager.listLocalBackups().map { it.name }
        }
    }

    fun restoreLocalBackup(fileName: String) {
        viewModelScope.launch {
            val report = backupManager.restoreBackupFromLocalFile(fileName)
            _backupStatus.value = report.message
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            val ok = backupManager.writeBackupToUri(uri)
            _backupStatus.value = if (ok) {
                "Respaldo JSON exportado correctamente."
            } else {
                "No se pudo escribir el archivo de respaldo."
            }
        }
    }

    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val report = backupManager.readBackupFromUri(uri)
            _backupStatus.value = report.message
        }
    }

    fun clearBackupStatus() {
        _backupStatus.value = null
    }

    // Cadena DSP 32-bit, Dispositivos, Notificación multimedia y Widgets
    fun updateAudioDsp(transform: (AudioDspSettings) -> AudioDspSettings) {
        viewModelScope.launch { settingsRepository.updateAudioDsp(transform) }
    }

    fun updateNotificationSettings(transform: (NotificationCustomizationSettings) -> NotificationCustomizationSettings) {
        viewModelScope.launch { settingsRepository.updateNotificationSettings(transform) }
    }

    fun setDeviceProfilesAutoSwitch(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDeviceProfilesAutoSwitch(enabled) }
    }

    fun saveProfileForDevice(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            audioDeviceMonitor.saveCurrentAsProfile(type)
            _backupStatus.value = "Perfil EQ+DSP guardado para ${type.label}."
        }
    }

    fun applyProfileForDevice(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            val ok = audioDeviceMonitor.applyProfileForDevice(type)
            _backupStatus.value = if (ok) "Perfil de ${type.label} aplicado." else "Sin perfil para ${type.label}."
        }
    }

    fun resetProfileForDevice(type: AudioOutputDeviceType) {
        viewModelScope.launch {
            settingsRepository.resetDeviceProfile(type)
            _backupStatus.value = "Perfil de ${type.label} restablecido."
        }
    }

    fun refreshDevices() {
        audioDeviceMonitor.refreshDevices(applyProfileOnChange = false)
    }

    fun buildDiagnosticsReport(): AudioDiagnosticsReport = playbackController.getDiagnosticsReport()

    fun requestPinWidget(isExpanded: Boolean) {
        val requested = ZephyrWidgetUpdater.requestPinWidget(context, isExpanded)
        _backupStatus.value = if (requested) {
            "Solicitud enviada al launcher para fijar el widget ${if (isExpanded) "4×2" else "4×1"}."
        } else {
            "Tu launcher no permite fijar widgets automáticamente; añádelo manualmente desde Widgets."
        }
    }

    // Caché de portadas y RAM
    fun clearArtworkCache() {
        viewModelScope.launch {
            AudioArtworkFetcher.clearAllArtworkCache(context)
            _artworkCacheSizeBytes.value = AudioArtworkFetcher.getDiskCacheSizeBytes(context)
            _backupStatus.value = "Caché de portadas y paleta limpiada."
        }
    }

    // Exportación offline de scrobbles (.scrobbler.log)
    fun exportScrobblerLogToUri(uri: Uri) {
        viewModelScope.launch {
            val content = libraryRepository.exportScrobblerLogContent()
            val count = libraryRepository.getScrobbleEntriesSnapshot().size
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: false
            }.isSuccess
            _backupStatus.value = if (ok) {
                "Archivo .scrobbler.log exportado ($count scrobbles)."
            } else {
                "No se pudo escribir el archivo .scrobbler.log."
            }
        }
    }

    fun exportScrobblerLogInternal() {
        viewModelScope.launch {
            val content = libraryRepository.exportScrobblerLogContent()
            val count = libraryRepository.getScrobbleEntriesSnapshot().size
            val dir = java.io.File(context.filesDir, "exports").apply { mkdirs() }
            val outFile = java.io.File(dir, ".scrobbler.log")
            outFile.writeText(content, Charsets.UTF_8)
            _backupStatus.value = "Copia interna guardada: exports/${outFile.name} ($count scrobbles)."
        }
    }
}

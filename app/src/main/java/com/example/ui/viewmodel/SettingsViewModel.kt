package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiAssistantRepository
import com.example.audio.AudioDeviceMonitor
import com.example.audio.DspLiveTelemetry
import com.example.audio.HearingProtectionManager
import com.example.audio.OfflineLufsReport
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.cast.ZephyrCastManager
import com.example.data.backup.ZephyrBackupManager
import com.example.ZephyrApp
import com.example.data.coil.ArtworkCacheMetrics
import com.example.data.coil.ArtworkCacheMetricsSnapshot
import com.example.data.coil.AudioArtworkFetcher
import com.example.data.db.HiddenSongEntity
import com.example.data.db.SavedLyricsEntity
import com.example.data.icons.IconPackData
import com.example.data.icons.IconPackManager
import com.example.data.memory.UiMemoryStore
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.FontsourceCatalogSnapshot
import com.example.data.repository.AudioDeleteTarget
import com.example.data.repository.AppUpdateRepository
import com.example.data.repository.BatchDeleteResult
import com.example.data.repository.BulkLyricsProgress
import com.example.data.repository.FontRepository
import com.example.data.repository.LibraryRepository
import com.example.data.repository.LyricsProviderConfigUiState
import com.example.data.repository.OnlineLyricsRepository
import com.example.data.repository.OnlineRatingsRepository
import com.example.lyrics.BatchLyricsImportReport
import java.io.File
import com.example.experience.CapabilityManager
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceMode
import com.example.experience.ExperienceSwitchResult
import com.example.logging.ZephyrLogEntry
import com.example.logging.ZephyrLogManager
import com.example.model.AccentMode
import com.example.model.AiAssistantSettings
import com.example.model.AiCatalogStatus
import com.example.model.AiChatAppearanceCodec
import com.example.model.AiCredentialStatus
import com.example.model.AiPricingConfig
import com.example.model.AiProviderTestResult
import com.example.model.AiUsageStats
import com.example.model.AlphaIndexMode
import com.example.model.ArtworkMemoryCacheMode
import com.example.model.AnimationLevel
import com.example.model.AppThemeMode
import com.example.model.AppUpdateManifest
import com.example.model.AppUpdateUiState
import com.example.model.AudioDiagnosticsReport
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.CastSettingsCodec
import com.example.model.ThinkingOrbsMode
import com.example.model.CastStreamingQuality
import com.example.model.CastTranscodeFormat
import com.example.model.CastUiState
import com.example.model.CavaVisualizerConfig
import com.example.model.ConfigSnapshotSummary
import com.example.model.CornerStyle
import com.example.model.CoverSize
import com.example.model.DecoderPreference
import com.example.model.DetailCoverStyle
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.EffectsLevel
import com.example.model.BuiltInFontCatalog
import com.example.model.FontDownloadState
import com.example.model.FontFamilyRecord
import com.example.model.FontStyle
import com.example.model.FontZone
import com.example.model.FontsourceDetail
import com.example.model.GlassStyle
import com.example.model.HearingActionResult
import com.example.model.HearingProtectionUiState
import com.example.model.AppIconStyle
import com.example.model.IconCustomizationSettings
import com.example.model.SafeVolumePreset
import com.example.model.TypographyPreset
import com.example.model.ZoneTypographyStyle
import com.example.model.LibraryTab
import com.example.model.LibraryToolbarAction
import com.example.model.LufsTelemetry
import com.example.model.LyricsAlignment
import com.example.data.repository.LastFmRepository
import com.example.model.LastFmActivityData
import com.example.model.LastFmCredentialStatus
import com.example.model.LastFmDiscoverData
import com.example.model.LastFmPeriod
import com.example.model.LastFmQueueSummary
import com.example.model.LastFmSettings
import com.example.model.LyricsAnimationType
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsColorSource
import com.example.model.LyricsFontOption
import com.example.model.LyricsFontWeight
import com.example.model.LyricsLineTransition
import com.example.model.LyricsPanelSize
import com.example.model.LyricsPreset
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsWordEffect
import com.example.model.DiscogsCredentialStatus
import com.example.model.LibraryOnlineRefreshProgress
import com.example.model.NotificationCustomizationSettings
import com.example.model.OnlineLyricsMode
import com.example.model.PerformanceMode
import com.example.model.PersonalizationSettings
import com.example.model.PlayerBackgroundMode
import com.example.model.PlayerStyle
import com.example.model.RatingDisplayMode
import com.example.model.UiDensity
import com.example.model.UiMemoryMode
import com.example.model.AppStartDestination
import com.example.model.BackToExitMode
import com.example.model.SectionTransitionMode
import com.example.model.UserSettings
import com.example.model.ViewMode
import com.example.model.VisualizerQuality
import com.example.dj.model.MixTransitionCurve
import com.example.model.AutoMixIntensity
import com.example.model.ManualTransitionMode
import com.example.model.NaturalTransitionMode
import com.example.model.TransitionSettings
import com.example.model.ZephyrLabSettings
import com.example.performance.PerformanceTelemetrySnapshot
import com.example.performance.ZephyrPerformanceMonitor
import com.example.ui.icons.AppLauncherIconManager
import com.example.ui.icons.AppLauncherIconVariant
import com.example.widget.ZephyrWidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    private val onlineLyricsRepository: OnlineLyricsRepository? = null,
    private val lastFmRepository: LastFmRepository? = null,
    private val iconPackManager: IconPackManager? = null,
    private val fontRepository: FontRepository? = null,
    private val onlineRatingsRepository: OnlineRatingsRepository? = null,
    private val castManager: ZephyrCastManager? = null,
    private val performanceMonitor: ZephyrPerformanceMonitor? = null,
    private val hearingProtectionManager: HearingProtectionManager? = null,
    private val appUpdateRepository: AppUpdateRepository? = null,
    private val aiAssistantRepository: AiAssistantRepository? = null,
    private val uiMemoryStore: UiMemoryStore? = null
) : ViewModel() {

    val performanceSnapshot: StateFlow<PerformanceTelemetrySnapshot> =
        performanceMonitor?.snapshot ?: MutableStateFlow(PerformanceTelemetrySnapshot()).asStateFlow()

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val settingsLoaded: StateFlow<Boolean> = settingsRepository.settingsFlow
        .map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val capabilities: StateFlow<CapabilitySnapshot?> = capabilityManager.capabilitiesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val appUpdateUiState: StateFlow<AppUpdateUiState> =
        appUpdateRepository?.uiState ?: MutableStateFlow(AppUpdateUiState()).asStateFlow()

    val aiCredentialStatus: StateFlow<AiCredentialStatus> =
        aiAssistantRepository?.credentialStatus ?: MutableStateFlow(AiCredentialStatus()).asStateFlow()

    val aiCatalogStatus: StateFlow<AiCatalogStatus> =
        aiAssistantRepository?.catalogStatus ?: MutableStateFlow(AiCatalogStatus()).asStateFlow()

    val aiUsageStats: StateFlow<AiUsageStats> =
        aiAssistantRepository?.usageStats ?: MutableStateFlow(AiUsageStats()).asStateFlow()

    val aiIsTestingConnection: StateFlow<Boolean> =
        aiAssistantRepository?.isTestingConnection ?: MutableStateFlow(false).asStateFlow()

    val aiLastTestResult: StateFlow<AiProviderTestResult?> =
        aiAssistantRepository?.lastTestResult ?: MutableStateFlow<AiProviderTestResult?>(null).asStateFlow()

    private val _aiFeedback = MutableStateFlow<String?>(null)
    val aiFeedback: StateFlow<String?> = _aiFeedback.asStateFlow()

    private val _aiPromptPreview = MutableStateFlow<String?>(null)
    val aiPromptPreview: StateFlow<String?> = _aiPromptPreview.asStateFlow()

    private val _experienceSwitchResult = MutableStateFlow<ExperienceSwitchResult?>(null)
    val experienceSwitchResult: StateFlow<ExperienceSwitchResult?> = _experienceSwitchResult.asStateFlow()

    val dspTelemetry: StateFlow<DspLiveTelemetry> = playbackController.dspTelemetry
    val dspBypassedActive: StateFlow<Boolean> = playbackController.dspBypassedActive
    val lufsTelemetry: StateFlow<LufsTelemetry> = playbackController.lufsTelemetry
    val activeDevice: StateFlow<DetectedAudioDeviceInfo?> = playbackController.activeOutputDevice
    val connectedDevices: StateFlow<List<DetectedAudioDeviceInfo>> = playbackController.connectedOutputDevices
    val playbackUiState = playbackController.uiState

    val castUiState: StateFlow<CastUiState> =
        castManager?.uiState ?: MutableStateFlow(CastUiState(isPlayServicesAvailable = false)).asStateFlow()

    val hearingProtectionState: StateFlow<HearingProtectionUiState> =
        hearingProtectionManager?.uiState ?: MutableStateFlow(HearingProtectionUiState()).asStateFlow()

    private val _hearingFeedback = MutableStateFlow<String?>(null)
    val hearingFeedback: StateFlow<String?> = _hearingFeedback.asStateFlow()

    val discogsCredentialStatus: StateFlow<DiscogsCredentialStatus> =
        onlineRatingsRepository?.discogsCredentialStatus
            ?: MutableStateFlow(DiscogsCredentialStatus()).asStateFlow()

    val onlineLibraryRefreshProgress: StateFlow<LibraryOnlineRefreshProgress> =
        onlineRatingsRepository?.libraryRefreshProgress
            ?: MutableStateFlow(LibraryOnlineRefreshProgress()).asStateFlow()

    val onlineRatingsCachedCount: StateFlow<Int> =
        (onlineRatingsRepository?.observeCachedCount() ?: flowOf(0))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _onlineRatingsFeedback = MutableStateFlow<String?>(null)
    val onlineRatingsFeedback: StateFlow<String?> = _onlineRatingsFeedback.asStateFlow()

    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus: StateFlow<String?> = _backupStatus.asStateFlow()

    private val _libraryPlayabilityResetStatus = MutableStateFlow<String?>(null)
    val libraryPlayabilityResetStatus: StateFlow<String?> = _libraryPlayabilityResetStatus.asStateFlow()

    private val _isResettingPlayability = MutableStateFlow(false)
    val isResettingPlayability: StateFlow<Boolean> = _isResettingPlayability.asStateFlow()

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

    val pendingLyricsJobsCount: StateFlow<Int> =
        (onlineLyricsRepository?.observePendingJobsCount() ?: flowOf(0))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val lyricsProvidersUiState: StateFlow<List<LyricsProviderConfigUiState>> =
        settingsRepository.settingsFlow
            .map { s ->
                onlineLyricsRepository?.getConfiguredProvidersUiState(s.lyricsProviderPrefs)
                    ?: s.lyricsProviderPrefs.map {
                        LyricsProviderConfigUiState(
                            id = it.id,
                            displayName = if (it.id == "lrclib") "LRCLIB" else it.id.uppercase(),
                            description = "Proveedor de letras online configurable.",
                            supportedFormatsLabel = "Línea (.lrc), Texto",
                            enabled = it.enabled,
                            priority = it.priority,
                            isBuiltInOfficial = true
                        )
                    }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = onlineLyricsRepository?.getConfiguredProvidersUiState(emptyList()) ?: emptyList()
            )

    private val _batchLyricsImportReport = MutableStateFlow<BatchLyricsImportReport?>(null)
    val batchLyricsImportReport: StateFlow<BatchLyricsImportReport?> = _batchLyricsImportReport.asStateFlow()

    private val _isBatchImportingLyrics = MutableStateFlow(false)
    val isBatchImportingLyrics: StateFlow<Boolean> = _isBatchImportingLyrics.asStateFlow()

    val lastFmCredentialStatus: StateFlow<LastFmCredentialStatus> =
        lastFmRepository?.credentialStatus ?: MutableStateFlow(LastFmCredentialStatus())

    val lastFmQueueSummary: StateFlow<LastFmQueueSummary> =
        (lastFmRepository?.queueSummary ?: kotlinx.coroutines.flow.flowOf(LastFmQueueSummary()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LastFmQueueSummary())

    val lastFmIsSyncing: StateFlow<Boolean> =
        lastFmRepository?.isSyncing ?: MutableStateFlow(false)

    val activeIconPack: StateFlow<IconPackData?> =
        iconPackManager?.activePack ?: MutableStateFlow(null)

    val installedIconPacks: StateFlow<List<String>> =
        iconPackManager?.installedPacks ?: MutableStateFlow(emptyList())

    private val _lastFmFeedback = MutableStateFlow<String?>(null)
    val lastFmFeedback: StateFlow<String?> = _lastFmFeedback.asStateFlow()

    private val _lastFmAuthLaunchUrl = MutableStateFlow<String?>(null)
    val lastFmAuthLaunchUrl: StateFlow<String?> = _lastFmAuthLaunchUrl.asStateFlow()

    data class LastFmUiContentState<T>(
        val loading: Boolean = false,
        val data: T? = null,
        val error: String? = null
    )

    private val _lastFmActivityState = MutableStateFlow(LastFmUiContentState<LastFmActivityData>())
    val lastFmActivityState: StateFlow<LastFmUiContentState<LastFmActivityData>> = _lastFmActivityState.asStateFlow()

    private val _lastFmDiscoverState = MutableStateFlow(LastFmUiContentState<LastFmDiscoverData>())
    val lastFmDiscoverState: StateFlow<LastFmUiContentState<LastFmDiscoverData>> = _lastFmDiscoverState.asStateFlow()

    private val _artworkCacheSizeBytes = MutableStateFlow(0L)
    val artworkCacheSizeBytes: StateFlow<Long> = _artworkCacheSizeBytes.asStateFlow()

    val artworkCacheMetrics: StateFlow<ArtworkCacheMetricsSnapshot> = ArtworkCacheMetrics.snapshotFlow

    private val _offlineLufsReport = MutableStateFlow<OfflineLufsReport?>(null)
    val offlineLufsReport: StateFlow<OfflineLufsReport?> = _offlineLufsReport.asStateFlow()

    private val _isAnalyzingLufs = MutableStateFlow(false)
    val isAnalyzingLufs: StateFlow<Boolean> = _isAnalyzingLufs.asStateFlow()

    val installedFonts: StateFlow<List<FontFamilyRecord>> =
        (fontRepository?.observeAllFonts() ?: flowOf(BuiltInFontCatalog.entries))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BuiltInFontCatalog.entries)

    val fontsourceCatalog: StateFlow<FontsourceCatalogSnapshot?> =
        fontRepository?.catalogSnapshot ?: MutableStateFlow(null)

    val isFontCatalogLoading: StateFlow<Boolean> =
        fontRepository?.isCatalogLoading ?: MutableStateFlow(false)

    val fontCatalogError: StateFlow<String?> =
        fontRepository?.catalogError ?: MutableStateFlow(null)

    val fontDownloadState: StateFlow<FontDownloadState> =
        fontRepository?.downloadState ?: MutableStateFlow(FontDownloadState())

    private val _fontFeedback = MutableStateFlow<String?>(null)
    val fontFeedback: StateFlow<String?> = _fontFeedback.asStateFlow()

    val fontSafImportRequests = fontRepository?.safImportRequests

    init {
        refreshBackupAndCacheInfo()
        viewModelScope.launch {
            iconPackManager?.loadActivePackFromSettings()
            fontRepository?.ensureSeeded()
        }
    }

    fun refreshBackupAndCacheInfo() {
        viewModelScope.launch {
            _localBackups.value = backupManager.listLocalBackups().map { it.name }
            _configSnapshots.value = backupManager.listConfigSnapshots()
            _artworkCacheSizeBytes.value = AudioArtworkFetcher.getDiskCacheSizeBytes(context)
            ArtworkCacheMetrics.snapshot(context)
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

    fun setLauncherIconVariant(variant: AppLauncherIconVariant) = viewModelScope.launch {
        settingsRepository.setLauncherIconVariant(variant.key)
        val applied = AppLauncherIconManager.applyVariant(context, variant)
        _backupStatus.value = if (applied) {
            "Icono de la app cambiado a ${variant.label}. Puede tardar unos segundos en actualizarse."
        } else {
            "No se pudo cambiar el icono de la app."
        }
    }
    fun setAccentMode(mode: AccentMode) = viewModelScope.launch { settingsRepository.setAccentMode(mode) }
    fun setCustomAccentHex(hex: String) = viewModelScope.launch { settingsRepository.setCustomAccentHex(hex) }
    fun setCoverSize(size: CoverSize) = viewModelScope.launch { settingsRepository.setCoverSize(size) }
    fun setDetailCoverStyle(style: DetailCoverStyle) = viewModelScope.launch { settingsRepository.setDetailCoverStyle(style) }
    fun setShowQualityBadges(show: Boolean) = viewModelScope.launch { settingsRepository.setShowQualityBadges(show) }
    fun setShowBottomNavBar(show: Boolean) = viewModelScope.launch { settingsRepository.setShowBottomNavBar(show) }
    fun setPinnedLibraryToolbarActions(actions: List<LibraryToolbarAction>) = viewModelScope.launch {
        settingsRepository.setPinnedLibraryToolbarActions(actions)
    }
    fun togglePinnedLibraryToolbarAction(action: LibraryToolbarAction) = viewModelScope.launch {
        settingsRepository.togglePinnedLibraryToolbarAction(action)
    }
    fun resetPinnedLibraryToolbarActions() = viewModelScope.launch {
        settingsRepository.resetPinnedLibraryToolbarActions()
    }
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
    fun setGlassStyle(style: GlassStyle) = viewModelScope.launch { settingsRepository.setGlassStyle(style) }
    fun setThinkingOrbsMode(mode: ThinkingOrbsMode) = viewModelScope.launch { settingsRepository.setThinkingOrbsMode(mode) }
    fun setUiMemoryMode(mode: UiMemoryMode) = viewModelScope.launch {
        settingsRepository.setUiMemoryMode(mode)
        val cur = settingsRepository.getCurrentSettings()
        uiMemoryStore?.configure(mode, cur.uiMemoryTtlHours, cur.appStartDestination)
    }
    fun setUiMemoryTtlHours(hours: Int) = viewModelScope.launch {
        settingsRepository.setUiMemoryTtlHours(hours)
        val cur = settingsRepository.getCurrentSettings()
        uiMemoryStore?.configure(cur.uiMemoryMode, hours, cur.appStartDestination)
    }
    fun setAppStartDestination(destination: AppStartDestination) = viewModelScope.launch {
        settingsRepository.setAppStartDestination(destination)
        val cur = settingsRepository.getCurrentSettings()
        uiMemoryStore?.configure(cur.uiMemoryMode, cur.uiMemoryTtlHours, destination)
    }
    fun clearUiMemory() = viewModelScope.launch {
        uiMemoryStore?.clearAll()
        _backupStatus.value = "Memoria de posición borrada."
    }
    fun setSectionTransitionMode(mode: SectionTransitionMode) = viewModelScope.launch {
        settingsRepository.setSectionTransitionMode(mode)
    }
    fun setBackToExitMode(mode: BackToExitMode) = viewModelScope.launch {
        settingsRepository.setBackToExitMode(mode)
    }
    fun setBackToInitialLibraryTab(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.setBackToInitialLibraryTab(enabled)
    }
    fun setVisibleTabs(tabs: List<LibraryTab>) = viewModelScope.launch { settingsRepository.setVisibleTabs(tabs) }
    fun setCrossfadeSeconds(seconds: Int) = viewModelScope.launch {
        val safe = seconds.coerceIn(0, 12)
        settingsRepository.updateTransitionSettings { cur ->
            if (safe == 0) {
                cur.copy(naturalMode = NaturalTransitionMode.OFF, realCrossfadeEnabled = false)
            } else {
                val nextMode = if (cur.naturalMode == NaturalTransitionMode.OFF) {
                    NaturalTransitionMode.SIMPLE_FADE
                } else {
                    cur.naturalMode
                }
                cur.copy(naturalMode = nextMode, realCrossfadeSeconds = safe)
            }
        }
    }

    fun updateTransitionSettings(transform: (TransitionSettings) -> TransitionSettings) = viewModelScope.launch {
        settingsRepository.updateTransitionSettings(transform)
    }

    fun setManualTransitionMode(mode: ManualTransitionMode) = updateTransitionSettings { cur ->
        cur.copy(
            manualMode = mode,
            manualFadeOutMs = if (mode == ManualTransitionMode.CUSTOM) cur.manualFadeOutMs else mode.defaultFadeOutMs.coerceAtLeast(50),
            manualFadeInMs = if (mode == ManualTransitionMode.CUSTOM) cur.manualFadeInMs else mode.defaultFadeInMs.coerceAtLeast(50)
        )
    }

    fun setManualFadeDurations(fadeOutMs: Int, fadeInMs: Int) = updateTransitionSettings { cur ->
        cur.copy(
            manualMode = ManualTransitionMode.CUSTOM,
            manualFadeOutMs = fadeOutMs.coerceIn(50, 1500),
            manualFadeInMs = fadeInMs.coerceIn(50, 1500)
        )
    }

    fun setManualTransitionCurve(curve: MixTransitionCurve) = updateTransitionSettings { cur ->
        cur.copy(manualCurve = curve)
    }

    fun setVisualCoverTransitionEnabled(enabled: Boolean) = updateTransitionSettings { cur ->
        cur.copy(visualCoverTransitionEnabled = enabled)
    }

    fun setNaturalTransitionMode(mode: NaturalTransitionMode) = updateTransitionSettings { cur ->
        cur.copy(
            naturalMode = mode,
            realCrossfadeEnabled = mode == NaturalTransitionMode.REAL_CROSSFADE
        )
    }

    fun setRealCrossfadeSeconds(seconds: Int) = updateTransitionSettings { cur ->
        cur.copy(realCrossfadeSeconds = seconds.coerceIn(1, 12))
    }

    fun setRealCrossfadeOnManualSkip(enabled: Boolean) = updateTransitionSettings { cur ->
        cur.copy(realCrossfadeOnManualSkip = enabled)
    }

    fun setRealCrossfadeSkipIntroSilence(enabled: Boolean) = updateTransitionSettings { cur ->
        cur.copy(realCrossfadeSkipIntroSilence = enabled)
    }

    fun setAutoMixDefaults(intensity: AutoMixIntensity, maxSeconds: Int) = updateTransitionSettings { cur ->
        cur.copy(
            autoMixDefaultIntensity = intensity,
            autoMixMaxSeconds = maxSeconds.coerceIn(2, 16)
        )
    }

    fun setGaplessEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setGaplessEnabled(enabled) }
    fun setDecoderPreference(pref: DecoderPreference) = viewModelScope.launch {
        settingsRepository.updateAudioDsp { it.copy(decoderPreference = pref) }
    }
    fun setAutoScanOnLaunch(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoScanOnLaunch(enabled) }
    fun setAlphaIndexMode(mode: AlphaIndexMode) = viewModelScope.launch { settingsRepository.setAlphaIndexMode(mode) }
    fun setShowVisualizer(enabled: Boolean) = viewModelScope.launch { settingsRepository.setShowVisualizer(enabled) }
    fun setVisualizerMasterEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setVisualizerMasterEnabled(enabled) }
    fun setVisualizerQuality(quality: VisualizerQuality) = viewModelScope.launch { settingsRepository.setVisualizerQuality(quality) }
    fun setStartupScriptName(name: String) = viewModelScope.launch { settingsRepository.setStartupScriptName(name) }

    // Personalización avanzada (forma de onda, gestos, swipe en filas, fondo, tema por portada)
    fun updatePersonalization(transform: (PersonalizationSettings) -> PersonalizationSettings) {
        viewModelScope.launch { settingsRepository.updatePersonalization(transform) }
    }

    // Sistema de iconos vectoriales (AppIcons + paquetes SVG/JSON)
    fun updateIconSettings(transform: (IconCustomizationSettings) -> IconCustomizationSettings) {
        viewModelScope.launch { settingsRepository.updateIconSettings(transform) }
    }

    fun setIconStyle(style: AppIconStyle) {
        viewModelScope.launch {
            settingsRepository.updateIconSettings { it.copy(style = style) }
        }
    }

    fun resetIconSettings() {
        viewModelScope.launch {
            settingsRepository.resetIconSettings()
            iconPackManager?.activatePack(IconCustomizationSettings.PACK_BUILTIN)
            _backupStatus.value = "Iconos restablecidos al estilo integrado."
        }
    }

    fun activateIconPack(packName: String) {
        val mgr = iconPackManager ?: return
        viewModelScope.launch {
            mgr.activatePack(packName).fold(
                onSuccess = { _backupStatus.value = it },
                onFailure = { _backupStatus.value = it.message ?: "No se pudo activar el paquete." }
            )
        }
    }

    fun deleteIconPack(packName: String) {
        val mgr = iconPackManager ?: return
        viewModelScope.launch {
            val ok = mgr.deletePack(packName)
            _backupStatus.value = if (ok) "Paquete '$packName' eliminado." else "No se encontró '$packName'."
        }
    }

    fun importIconPackFromJson(uri: Uri) {
        val mgr = iconPackManager ?: return
        viewModelScope.launch {
            val report = mgr.importFromJsonUri(uri)
            _backupStatus.value = report.message
        }
    }

    fun importIconPackFromSvgFolder(treeUri: Uri) {
        val mgr = iconPackManager ?: return
        viewModelScope.launch {
            val report = mgr.importFromSvgFolder(treeUri)
            _backupStatus.value = report.message
        }
    }

    fun exportActiveIconPackToUri(uri: Uri) {
        val mgr = iconPackManager ?: return
        viewModelScope.launch {
            val ok = mgr.exportActivePackToUri(uri)
            _backupStatus.value = if (ok) {
                "Paquete de iconos exportado en JSON."
            } else {
                "No se pudo exportar el paquete de iconos."
            }
        }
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
    fun setLyricsPanelSize(panelSize: LyricsPanelSize) = viewModelScope.launch { settingsRepository.setLyricsPanelSize(panelSize) }
    fun setLyricsWordOffsetMs(offsetMs: Int) = viewModelScope.launch { settingsRepository.setLyricsWordOffsetMs(offsetMs) }
    fun setOnlineLyricsMode(mode: OnlineLyricsMode) = viewModelScope.launch { settingsRepository.setOnlineLyricsMode(mode) }
    fun setOnlineLyricsWifiOnly(wifiOnly: Boolean) = viewModelScope.launch { settingsRepository.setOnlineLyricsWifiOnly(wifiOnly) }
    fun applyLyricsPreset(preset: LyricsPreset) = viewModelScope.launch { settingsRepository.applyLyricsPreset(preset) }
    fun saveCustomLyricsPreset(name: String) = viewModelScope.launch { settingsRepository.saveCustomLyricsPreset(name) }
    fun deleteCustomLyricsPreset(name: String) = viewModelScope.launch { settingsRepository.deleteCustomLyricsPreset(name) }
    fun setSongLyricsOffset(songUri: String, offsetMs: Long) = viewModelScope.launch { settingsRepository.setSongLyricsOffset(songUri, offsetMs) }
    fun adjustSongLyricsOffset(songUri: String, deltaMs: Long) = viewModelScope.launch { settingsRepository.adjustSongLyricsOffset(songUri, deltaMs) }
    fun setLyricsOutputLatency(deviceType: AudioOutputDeviceType, latencyMs: Long) = viewModelScope.launch {
        settingsRepository.setLyricsOutputLatency(deviceType, latencyMs)
    }
    fun resetLyricsOutputLatency(deviceType: AudioOutputDeviceType? = null) = viewModelScope.launch {
        settingsRepository.resetLyricsOutputLatency(deviceType)
    }
    fun resetLyricsSettings() = viewModelScope.launch { settingsRepository.resetLyricsSettings() }

    fun setPerformanceMode(mode: PerformanceMode) = viewModelScope.launch {
        settingsRepository.setPerformanceMode(mode)
        performanceMonitor?.setMonitoring(settings.value.zephyrLab.perfMonitorEnabled, mode)
    }

    fun setPerfMonitorEnabled(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.setPerfMonitorEnabled(enabled)
        performanceMonitor?.setMonitoring(enabled, settings.value.zephyrLab.performanceMode)
    }

    fun setDebugInsetsOverlayEnabled(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.setDebugInsetsOverlayEnabled(enabled)
    }

    fun resetAutoPerformanceDowngrade() {
        performanceMonitor?.resetAutoDowngrade()
    }

    fun topSlowestRoutes(limit: Int = 10): List<com.example.performance.RoutePerfStat> =
        performanceMonitor?.topSlowestRoutes(limit).orEmpty()

    // Gestor de letras guardadas, descarga masiva y mejora masiva de calidad
    fun startBulkLyricsDownload() {
        val repo = onlineLyricsRepository ?: return
        viewModelScope.launch {
            val allSongs = libraryRepository.getAllSongsSnapshot()
            repo.startBulkDownload(allSongs, viewModelScope)
        }
    }

    fun startBulkLyricsUpgrade() {
        val repo = onlineLyricsRepository ?: return
        viewModelScope.launch {
            val allSongs = libraryRepository.getAllSongsSnapshot()
            repo.startBulkUpgrade(allSongs, viewModelScope)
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

    fun revertSavedLyricsToOriginal(entry: SavedLyricsEntity) {
        if (entry.previousRawLrc.isBlank()) return
        viewModelScope.launch {
            val prevSrc = entry.previousSource.ifBlank { "local" }
            libraryRepository.saveSavedLyrics(
                songUri = entry.songUri,
                title = entry.title,
                artist = entry.artist,
                album = entry.album,
                durationMs = entry.durationMs,
                rawLrc = entry.previousRawLrc,
                source = prevSrc
            )
            _backupStatus.value = "Letra de '${entry.title}' restaurada a su versión original."
        }
    }

    fun setLyricsProviderEnabled(providerId: String, enabled: Boolean) {
        val item = lyricsProvidersUiState.value.find { it.id == providerId }
        viewModelScope.launch {
            settingsRepository.setLyricsProviderEnabled(
                providerId = providerId,
                enabled = enabled,
                defaultPriority = item?.priority ?: 100
            )
        }
    }

    fun setLyricsProviderPriority(providerId: String, priority: Int) {
        val item = lyricsProvidersUiState.value.find { it.id == providerId }
        viewModelScope.launch {
            settingsRepository.setLyricsProviderPriority(
                providerId = providerId,
                priority = priority,
                defaultEnabled = item?.enabled ?: true
            )
        }
    }

    fun moveLyricsProviderPriority(providerId: String, delta: Int) {
        val current = lyricsProvidersUiState.value.find { it.id == providerId } ?: return
        viewModelScope.launch {
            settingsRepository.setLyricsProviderPriority(
                providerId = providerId,
                priority = current.priority + delta,
                defaultEnabled = current.enabled
            )
        }
    }

    fun importBatchLyrics(uris: List<Uri>) {
        if (uris.isEmpty() || _isBatchImportingLyrics.value) return
        viewModelScope.launch {
            _isBatchImportingLyrics.value = true
            val report = libraryRepository.importLyricsBatch(uris)
            _batchLyricsImportReport.value = report
            _isBatchImportingLyrics.value = false
            _backupStatus.value =
                "Importación de letras: ${report.importedCount}/${report.totalFiles} aplicadas" +
                    if (report.encryptedCount > 0) " (${report.encryptedCount} cifrada(s) rechazada(s))" else "."
        }
    }

    fun dismissBatchLyricsReport() {
        _batchLyricsImportReport.value = null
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

    fun setAudioSafeModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAudioSafeModeEnabled(enabled)
            if (!enabled) {
                playbackController.reactivateDspAfterError()
            }
        }
    }

    fun reactivateDspAfterError() {
        playbackController.reactivateDspAfterError()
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
    fun refreshArtworkCacheMetrics() {
        viewModelScope.launch {
            val snap = ArtworkCacheMetrics.snapshot(context)
            _artworkCacheSizeBytes.value = snap.diskBytes
        }
    }

    fun setArtworkMemoryCacheMode(mode: ArtworkMemoryCacheMode) {
        viewModelScope.launch {
            settingsRepository.setArtworkMemoryCacheMode(mode)
            val diskMb = settings.value.artworkDiskCacheMb
            ZephyrApp.rebuildImageLoader(context, mode.percent, diskMb)
            _artworkCacheSizeBytes.value = ArtworkCacheMetrics.snapshot(context).diskBytes
        }
    }

    fun setArtworkDiskCacheMb(maxMb: Int) {
        viewModelScope.launch {
            val safeMb = maxMb.coerceIn(20, 1024)
            settingsRepository.setArtworkDiskCacheMb(safeMb)
            val memPct = settings.value.artworkMemoryCacheMode.percent
            ZephyrApp.rebuildImageLoader(context, memPct, safeMb)
            AudioArtworkFetcher.setDiskCacheMaxBytes(context, safeMb * 1024L * 1024L)
            _artworkCacheSizeBytes.value = ArtworkCacheMetrics.snapshot(context).diskBytes
        }
    }

    fun setTextFallbackEncoding(encoding: com.example.text.TextFallbackEncoding) {
        viewModelScope.launch {
            settingsRepository.setTextFallbackEncoding(encoding)
        }
    }

    fun setId3WriteVersion(version: com.example.text.Id3WriteVersion) {
        viewModelScope.launch {
            settingsRepository.setId3WriteVersion(version)
        }
    }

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

    // ==========================================
    // Integración opcional Last.fm / Audioscrobbler
    // ==========================================

    fun updateLastFmSettings(transform: (LastFmSettings) -> LastFmSettings) {
        viewModelScope.launch {
            settingsRepository.updateLastFmSettings(transform)
            val updated = settingsRepository.getCurrentSettings().lastFm
            if (updated.enabled && updated.networkEnabled && updated.autoSyncOnReconnect &&
                lastFmCredentialStatus.value.isConnected
            ) {
                lastFmRepository?.syncPendingQueue()
            }
        }
    }

    fun getLastFmUserApiKeyForDisplay(): String =
        lastFmRepository?.getUserApiKeyForDisplay().orEmpty()

    fun saveLastFmUserCredentials(apiKey: String, apiSecret: String) {
        lastFmRepository?.saveUserApiCredentials(apiKey, apiSecret)
        _lastFmFeedback.value = "Credenciales de API guardadas de forma cifrada."
    }

    fun clearLastFmUserCredentials() {
        lastFmRepository?.clearUserApiCredentials()
        _lastFmFeedback.value = "Credenciales personalizadas borradas."
    }

    fun startLastFmWebAuth() {
        val repo = lastFmRepository ?: return
        viewModelScope.launch {
            _lastFmFeedback.value = "Solicitando token de autorización a Last.fm..."
            repo.startWebAuth()
                .onSuccess { auth ->
                    _lastFmAuthLaunchUrl.value = auth.authUrl
                    _lastFmFeedback.value = "Autoriza MuZicBit en el navegador y vuelve aquí para completar la sesión."
                }
                .onFailure { err ->
                    _lastFmFeedback.value = err.message ?: "No se pudo iniciar la autorización."
                }
        }
    }

    fun consumeLastFmAuthLaunchUrl() {
        _lastFmAuthLaunchUrl.value = null
    }

    fun completeLastFmWebAuth(silentIfNotPending: Boolean = false) {
        val repo = lastFmRepository ?: return
        if (silentIfNotPending && !lastFmCredentialStatus.value.hasPendingToken) return
        viewModelScope.launch {
            repo.completePendingWebAuth()
                .onSuccess { username ->
                    _lastFmFeedback.value = "Conectado a Last.fm como $username."
                }
                .onFailure { err ->
                    if (!silentIfNotPending) {
                        _lastFmFeedback.value = err.message ?: "No se pudo completar el inicio de sesión."
                    }
                }
        }
    }

    fun logoutLastFm() {
        lastFmRepository?.logout()
        _lastFmActivityState.value = LastFmUiContentState()
        _lastFmFeedback.value = "Sesión de Last.fm cerrada."
    }

    fun syncLastFmQueueNow() {
        val repo = lastFmRepository ?: return
        viewModelScope.launch {
            val res = repo.syncPendingQueue()
            _lastFmFeedback.value = res.message
        }
    }

    fun clearLastFmFeedback() {
        _lastFmFeedback.value = null
    }

    fun loadLastFmActivity(period: LastFmPeriod, forceRefresh: Boolean = true) {
        val repo = lastFmRepository ?: return
        viewModelScope.launch {
            val previous = _lastFmActivityState.value.data
            _lastFmActivityState.value = LastFmUiContentState(loading = true, data = previous)
            repo.loadActivity(period, forceRefresh = forceRefresh)
                .onSuccess { activity ->
                    _lastFmActivityState.value = LastFmUiContentState(loading = false, data = activity)
                }
                .onFailure { err ->
                    _lastFmActivityState.value = LastFmUiContentState(
                        loading = false,
                        data = previous,
                        error = err.message ?: "No se pudo cargar Tu actividad."
                    )
                }
        }
    }

    fun loadLastFmDiscover(seedArtist: String, seedTrack: String) {
        val repo = lastFmRepository ?: return
        viewModelScope.launch {
            val previous = _lastFmDiscoverState.value.data
            _lastFmDiscoverState.value = LastFmUiContentState(loading = true, data = previous)
            repo.loadDiscover(seedArtist, seedTrack)
                .onSuccess { data ->
                    _lastFmDiscoverState.value = LastFmUiContentState(loading = false, data = data)
                }
                .onFailure { err ->
                    _lastFmDiscoverState.value = LastFmUiContentState(
                        loading = false,
                        data = previous,
                        error = err.message ?: "No se pudieron cargar recomendaciones."
                    )
                }
        }
    }

    // ==========================================
    // Gestión de Canciones ocultas (Ajustes → Biblioteca → Canciones ocultas)
    // ==========================================

    private val _hiddenSearchQuery = MutableStateFlow("")
    val hiddenSearchQuery: StateFlow<String> = _hiddenSearchQuery.asStateFlow()

    private val _selectedHiddenIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedHiddenIds: StateFlow<Set<Long>> = _selectedHiddenIds.asStateFlow()

    private val _hiddenDeleteResult = MutableStateFlow<BatchDeleteResult?>(null)
    val hiddenDeleteResult: StateFlow<BatchDeleteResult?> = _hiddenDeleteResult.asStateFlow()

    private val _hiddenFeedback = MutableStateFlow<String?>(null)
    val hiddenFeedback: StateFlow<String?> = _hiddenFeedback.asStateFlow()

    val hiddenSongsCount: StateFlow<Int> = libraryRepository.observeHiddenSongsCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val hiddenSongs: StateFlow<List<HiddenSongEntity>> = combine(
        libraryRepository.observeHiddenSongs(),
        _hiddenSearchQuery
    ) { all, query ->
        val clean = query.trim()
        if (clean.isEmpty()) {
            all
        } else {
            all.filter { item ->
                item.title.contains(clean, ignoreCase = true) ||
                    item.artist.contains(clean, ignoreCase = true) ||
                    item.album.contains(clean, ignoreCase = true) ||
                    item.fileName.contains(clean, ignoreCase = true) ||
                    item.folderPath.contains(clean, ignoreCase = true)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setHiddenSearchQuery(query: String) {
        _hiddenSearchQuery.value = query
    }

    fun toggleHiddenSelection(hiddenId: Long) {
        _selectedHiddenIds.update { cur ->
            if (hiddenId in cur) cur - hiddenId else cur + hiddenId
        }
    }

    fun selectAllVisibleHidden() {
        _selectedHiddenIds.value = hiddenSongs.value.map { it.id }.toSet()
    }

    fun clearHiddenSelection() {
        _selectedHiddenIds.value = emptySet()
    }

    fun restoreHiddenSongs(hiddenIds: List<Long>) {
        if (hiddenIds.isEmpty()) return
        viewModelScope.launch {
            val restored = libraryRepository.restoreHiddenSongs(hiddenIds)
            _selectedHiddenIds.update { it - hiddenIds.toSet() }
            _hiddenFeedback.value = if (restored.size == 1) {
                "'${restored.first().title}' mostrada de nuevo en la biblioteca."
            } else {
                "${restored.size} canciones mostradas de nuevo en la biblioteca."
            }
        }
    }

    fun restoreAllHiddenSongs() {
        viewModelScope.launch {
            val restored = libraryRepository.restoreAllHiddenSongs()
            _selectedHiddenIds.value = emptySet()
            _hiddenFeedback.value = if (restored.isEmpty()) {
                "No había canciones ocultas para restaurar."
            } else {
                "${restored.size} canciones restauradas en la biblioteca."
            }
        }
    }

    fun deleteHiddenSongFiles(items: List<HiddenSongEntity>, deleteCompanionLrc: Boolean) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val targets = items.map { item ->
                AudioDeleteTarget(
                    song = item.toDomainSong(),
                    hiddenEntityId = item.id
                )
            }
            val result = libraryRepository.deleteSongFiles(targets, deleteCompanionLrc = deleteCompanionLrc)
            val deletedHiddenIds = items.filter { it.uri in result.deletedUris }.map { it.id }.toSet()
            _selectedHiddenIds.update { it - deletedHiddenIds }
            _hiddenDeleteResult.value = result
        }
    }

    fun dismissHiddenDeleteResult() {
        _hiddenDeleteResult.value = null
    }

    fun clearHiddenFeedback() {
        _hiddenFeedback.value = null
    }

    // ==========================================
    // Sistema completo de Fuentes tipográficas
    // ==========================================

    fun importLocalFonts(uris: List<Uri>) {
        val repo = fontRepository ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val report = repo.importLocalFonts(uris)
            _fontFeedback.value = report.summaryMessage
        }
    }

    fun toggleFontFavorite(fontId: String) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.toggleFavorite(fontId)
        }
    }

    fun renameFont(fontId: String, newName: String) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.renameFont(fontId, newName)
                .onSuccess { clean -> _fontFeedback.value = "Fuente renombrada a '$clean'." }
                .onFailure { err -> _fontFeedback.value = err.message ?: "No se pudo renombrar la fuente." }
        }
    }

    fun deleteFont(fontId: String) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.deleteFont(fontId)
                .onSuccess { msg -> _fontFeedback.value = msg }
                .onFailure { err -> _fontFeedback.value = err.message ?: "No se pudo eliminar la fuente." }
        }
    }

    fun setFontInternetSearchEnabled(enabled: Boolean) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.setInternetSearchEnabled(enabled)
            if (enabled) {
                repo.loadInternetCatalog(forceRefresh = false)
            }
        }
    }

    fun refreshFontCatalog(forceRefresh: Boolean = true) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.loadInternetCatalog(forceRefresh = forceRefresh)
        }
    }

    suspend fun fetchInternetFontDetail(fontId: String): FontsourceDetail? =
        fontRepository?.fetchInternetFontDetail(fontId)?.getOrNull()

    suspend fun loadPreviewFontFile(
        fontId: String,
        subset: String = "latin",
        weight: Int = 400,
        isVariable: Boolean = false
    ): File? = fontRepository?.getOrDownloadPreviewFile(fontId, subset, weight, isVariable)?.getOrNull()

    fun downloadInternetFont(
        fontId: String,
        familyDisplayName: String? = null,
        weights: List<Int> = listOf(400, 700),
        includeItalic: Boolean = false,
        subset: String = "latin"
    ) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.downloadInternetFont(
                fontId = fontId,
                familyDisplayName = familyDisplayName,
                weights = weights,
                includeItalic = includeItalic,
                subset = subset
            ).onSuccess { rec ->
                _fontFeedback.value = "${rec.displayName} instalada offline (${rec.weights.size} variante(s))."
            }.onFailure { err ->
                _fontFeedback.value = err.message ?: "Error al descargar la fuente."
            }
        }
    }

    fun applyFontToZone(zone: FontZone, font: FontFamilyRecord) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.applyFontToZone(zone, font)
            _fontFeedback.value = "'${font.displayName}' aplicada en ${zone.label}."
        }
    }

    fun setUseSameFontForAll(useSame: Boolean) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.setUseSameForAll(useSame)
        }
    }

    fun updateZoneTypographyStyle(zone: FontZone, transform: (ZoneTypographyStyle) -> ZoneTypographyStyle) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.updateZoneStyle(zone, transform)
        }
    }

    fun setGlobalFontScalePercent(percent: Int) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.setGlobalScalePercent(percent)
        }
    }

    fun setFollowSystemFontScale(follow: Boolean) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.setFollowSystemFontScale(follow)
        }
    }

    fun applyTypographyPreset(preset: TypographyPreset) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.applyPreset(preset)
            _fontFeedback.value = "Preset '${preset.name}' aplicado."
        }
    }

    fun saveCustomTypographyPreset(name: String) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.saveCustomPreset(name)
                .onSuccess { p -> _fontFeedback.value = "Preset '${p.name}' guardado." }
                .onFailure { err -> _fontFeedback.value = err.message ?: "No se pudo guardar el preset." }
        }
    }

    fun deleteCustomTypographyPreset(name: String) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.deleteCustomPreset(name)
        }
    }

    fun resetTypography() {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.resetTypography()
            _fontFeedback.value = "Tipografía restablecida a la fuente del sistema."
        }
    }

    fun exportTypographyPackageToUri(uri: Uri) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.exportTypographyPackageToUri(uri)
                .onSuccess { _fontFeedback.value = it }
                .onFailure { _fontFeedback.value = it.message ?: "No se pudo exportar el paquete JSON." }
        }
    }

    fun importTypographyPackageFromUri(uri: Uri) {
        val repo = fontRepository ?: return
        viewModelScope.launch {
            repo.importTypographyPackageFromUri(uri)
                .onSuccess { _fontFeedback.value = it }
                .onFailure { _fontFeedback.value = it.message ?: "No se pudo importar el paquete JSON." }
        }
    }

    fun clearFontFeedback() {
        _fontFeedback.value = null
    }

    fun setAllowHalfStars(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAllowHalfStars(enabled)
        }
    }

    fun setRatingDisplayMode(mode: RatingDisplayMode) {
        viewModelScope.launch {
            settingsRepository.setRatingDisplayMode(mode)
        }
    }

    fun setWriteRatingToFileTags(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWriteRatingToFileTags(enabled)
        }
    }

    fun setOnlineRatingsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setOnlineRatingsEnabled(enabled)
            if (!enabled) {
                onlineRatingsRepository?.cancelLibraryRefresh()
            }
            _onlineRatingsFeedback.value = if (enabled) {
                "Valoraciones y popularidad online activadas (con caché local de ${settings.value.onlineRatingSettings.cacheTtlDays} días)."
            } else {
                "Valoraciones online desactivadas (0 peticiones de red)."
            }
        }
    }

    fun setOnlineRatingsMusicBrainzEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateOnlineRatingSettings { it.copy(musicBrainzEnabled = enabled) }
        }
    }

    fun setOnlineRatingsLastFmEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateOnlineRatingSettings { it.copy(lastFmEnabled = enabled) }
        }
    }

    fun setOnlineRatingsDiscogsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateOnlineRatingSettings { it.copy(discogsEnabled = enabled) }
        }
    }

    fun setOnlineRatingsWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateOnlineRatingSettings { it.copy(wifiOnly = wifiOnly) }
        }
    }

    fun setOnlineRatingsCacheTtlDays(days: Int) {
        viewModelScope.launch {
            settingsRepository.updateOnlineRatingSettings { it.copy(cacheTtlDays = days.coerceIn(1, 365)) }
        }
    }

    fun saveDiscogsToken(token: String) {
        val repo = onlineRatingsRepository ?: return
        val clean = token.trim()
        if (clean.isBlank()) {
            _onlineRatingsFeedback.value = "Ingresa un token personal válido de Discogs."
            return
        }
        repo.saveDiscogsToken(clean)
        _onlineRatingsFeedback.value = "Token de Discogs guardado de forma cifrada."
    }

    fun clearDiscogsToken() {
        val repo = onlineRatingsRepository ?: return
        repo.clearDiscogsToken()
        _onlineRatingsFeedback.value = "Token de Discogs eliminado."
    }

    fun startLibraryOnlineRatingsRefresh(onlyMissingOrExpired: Boolean = true) {
        val repo = onlineRatingsRepository ?: return
        if (!settings.value.onlineRatingSettings.enabled) {
            _onlineRatingsFeedback.value = "Activa primero las valoraciones online en esta pantalla."
            return
        }
        val started = repo.startLibraryBatchRefresh(viewModelScope, onlyMissingOrExpired = onlyMissingOrExpired)
        if (!started) {
            _onlineRatingsFeedback.value = "Ya hay una actualización en progreso."
        }
    }

    fun cancelLibraryOnlineRatingsRefresh() {
        onlineRatingsRepository?.cancelLibraryRefresh()
    }

    fun clearOnlineRatingsCache() {
        val repo = onlineRatingsRepository ?: return
        viewModelScope.launch {
            repo.clearCache()
            _onlineRatingsFeedback.value = "Caché local de valoraciones online vaciada."
        }
    }

    fun clearOnlineRatingsFeedback() {
        _onlineRatingsFeedback.value = null
    }

    // ==========================================
    // Ajustes de Google Cast / Chromecast
    // ==========================================

    fun setCastEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateCastSettings { it.copy(enabled = enabled) }
        }
    }

    fun setCastTranscodeBeta(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateCastSettings { it.copy(transcodeIncompatibleBeta = enabled) }
        }
    }

    fun setCastTranscodeFormat(format: CastTranscodeFormat) {
        viewModelScope.launch {
            settingsRepository.updateCastSettings { it.copy(transcodeFormat = format) }
        }
    }

    fun setCastStreamingQuality(quality: CastStreamingQuality) {
        viewModelScope.launch {
            settingsRepository.updateCastSettings { it.copy(quality = quality) }
        }
    }

    fun setCastServerPort(port: Int) {
        val normalized = CastSettingsCodec.normalizePort(port)
        viewModelScope.launch {
            settingsRepository.updateCastSettings { it.copy(serverPort = normalized) }
            _backupStatus.value = if (normalized == 0) {
                "Puerto HTTP local de Cast establecido en aleatorio (recomendado)."
            } else {
                "Puerto HTTP local de Cast establecido en $normalized."
            }
        }
    }

    fun setCastRememberLastDevice(remember: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateCastSettings {
                if (!remember) it.copy(rememberLastDevice = false, lastDeviceId = "", lastDeviceName = "")
                else it.copy(rememberLastDevice = true)
            }
        }
    }

    fun clearCastLastDevice() {
        viewModelScope.launch {
            settingsRepository.updateCastSettings { it.copy(lastDeviceId = "", lastDeviceName = "") }
            _backupStatus.value = "Dispositivo Cast recordado borrado."
        }
    }

    fun disconnectCast() {
        castManager?.disconnect()
    }

    fun refreshCastDevices() {
        castManager?.refreshDevices()
    }

    // ==========================================
    // Licencia propietaria de MuZicBit
    // ==========================================

    fun setShowLicenseOnFirstLaunch(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setShowLicenseOnFirstLaunch(enabled)
        }
    }

    fun acceptAppLicense() {
        viewModelScope.launch {
            settingsRepository.acceptAppLicense()
        }
    }

    // ==========================================
    // Protección Auditiva
    // ==========================================

    fun clearHearingFeedback() {
        _hearingFeedback.value = null
    }

    fun unlockHearingPinForSession(pin: String, onResult: (HearingActionResult) -> Unit = {}) {
        val mgr = hearingProtectionManager ?: return
        val res = mgr.unlockPinForSession(pin)
        _hearingFeedback.value = res.message
        onResult(res)
    }

    fun lockHearingPinSession() {
        hearingProtectionManager?.lockPinSession()
        _hearingFeedback.value = "Protección auditiva bloqueada con PIN."
    }

    fun setHearingProtectionEnabled(enabled: Boolean) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setProtectionEnabled(enabled)
            if (!res.success || !enabled) _hearingFeedback.value = res.message
        }
    }

    fun setHearingDeviceCap(deviceType: AudioOutputDeviceType, percent: Int) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setDeviceCapPercent(deviceType, percent)
            if (!res.success) _hearingFeedback.value = res.message
        }
    }

    fun setHearingDigitalCeilingDb(ceilingDb: Float) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setDigitalCeilingDb(ceilingDb)
            if (!res.success) _hearingFeedback.value = res.message
        }
    }

    fun setHearingPeakLimiter(enabled: Boolean, thresholdDb: Float? = null) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setPeakLimiter(enabled, thresholdDb)
            if (!res.success) _hearingFeedback.value = res.message
        }
    }

    fun setHearingLoudnessNormalization(enabled: Boolean, targetLufs: Float? = null) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setLoudnessNormalization(enabled, targetLufs)
            if (!res.success) _hearingFeedback.value = res.message
        }
    }

    fun setHearingNightMode(enabled: Boolean) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setNightModeEnabled(enabled)
            _hearingFeedback.value = res.message
        }
    }

    fun setHearingSoftStartSeconds(seconds: Int) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setSoftStartSeconds(seconds)
            if (!res.success) _hearingFeedback.value = res.message
        }
    }

    fun setHearingSafeOnConnect(enabled: Boolean, percent: Int? = null) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setSafeOnConnect(enabled, percent)
            if (!res.success) _hearingFeedback.value = res.message
        }
    }

    fun setHearingExposureAlert(enabled: Boolean, minutes: Int? = null, volumeThresholdPercent: Int? = null) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setExposureAlertConfig(enabled, minutes, volumeThresholdPercent)
            if (!res.success) _hearingFeedback.value = res.message
        }
    }

    fun applyHearingPreset(
        preset: SafeVolumePreset,
        confirmedUnlimited: Boolean = false,
        pinAttempt: String? = null,
        onResult: (HearingActionResult) -> Unit = {}
    ) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.applyPreset(preset, confirmedUnlimited = confirmedUnlimited, pinAttempt = pinAttempt)
            _hearingFeedback.value = res.message
            onResult(res)
        }
    }

    fun setHearingPin(newPin: String, currentPin: String? = null, onResult: (HearingActionResult) -> Unit = {}) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.setPin(newPin, currentPin)
            _hearingFeedback.value = res.message
            onResult(res)
        }
    }

    fun removeHearingPin(currentPin: String, onResult: (HearingActionResult) -> Unit = {}) {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.removePin(currentPin)
            _hearingFeedback.value = res.message
            onResult(res)
        }
    }

    fun muteHearingAlertsToday() {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.muteExposureAlertsToday()
            _hearingFeedback.value = res.message
        }
    }

    fun clearHearingExposureStats() {
        val mgr = hearingProtectionManager ?: return
        viewModelScope.launch {
            val res = mgr.clearExposureStats()
            _hearingFeedback.value = res.message
        }
    }

    // ==========================================
    // Re-evaluación de canciones marcadas como no reproducibles
    // ==========================================

    fun resetNonPlayableSongs() {
        if (_isResettingPlayability.value) return
        viewModelScope.launch {
            _isResettingPlayability.value = true
            try {
                val report = libraryRepository.resetNonPlayableSongs()
                playbackController.refreshQueuePlayabilityFromLibrary()
                _libraryPlayabilityResetStatus.value = when {
                    report.evaluatedCount == 0 ->
                        "No hay canciones marcadas como no reproducibles en tu biblioteca."
                    report.restoredCount > 0 -> {
                        val extras = buildList {
                            if (report.stillUnsupportedCount > 0) add("${report.stillUnsupportedCount} con error definitivo")
                            if (report.inaccessibleCount > 0) add("${report.inaccessibleCount} inaccesible(s)")
                        }.joinToString(" • ")
                        val suffix = if (extras.isNotBlank()) " ($extras)" else ""
                        "Restablecidas ${report.restoredCount} de ${report.evaluatedCount} canciones$suffix."
                    }
                    else ->
                        "Re-evaluadas ${report.evaluatedCount} canciones: todas mantienen error definitivo de cabecera/DRM o son inaccesibles."
                }
            } catch (t: Throwable) {
                _libraryPlayabilityResetStatus.value =
                    "Error al restablecer canciones: ${t.message ?: "fallo inesperado"}"
            } finally {
                _isResettingPlayability.value = false
            }
        }
    }

    fun clearLibraryPlayabilityResetStatus() {
        _libraryPlayabilityResetStatus.value = null
    }

    // ==========================================
    // Avisos de nueva versión y actualizaciones
    // ==========================================

    private val _updateConfigFeedback = MutableStateFlow<String?>(null)
    val updateConfigFeedback: StateFlow<String?> = _updateConfigFeedback.asStateFlow()

    fun clearUpdateConfigFeedback() {
        _updateConfigFeedback.value = null
        appUpdateRepository?.clearFeedbackMessages()
    }

    fun evaluateUpdatesOnLaunch() {
        viewModelScope.launch {
            appUpdateRepository?.evaluateOnAppLaunch()
        }
    }

    fun answerUpdateConsent(allow: Boolean) {
        viewModelScope.launch {
            appUpdateRepository?.answerUpdateConsent(allow)
        }
    }

    fun checkForUpdatesNow() {
        viewModelScope.launch {
            appUpdateRepository?.checkForUpdates(isManual = true)
        }
    }

    fun setUpdateCheckEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appUpdateRepository?.setUpdateCheckEnabled(enabled)
        }
    }

    fun setUpdateIntervalHours(hours: Int) {
        viewModelScope.launch {
            appUpdateRepository?.setCheckIntervalHours(hours)
        }
    }

    fun setUpdateWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch {
            appUpdateRepository?.setWifiOnly(wifiOnly)
        }
    }

    fun setUpdateWeeklyNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appUpdateRepository?.setWeeklyNotificationsEnabled(enabled)
        }
    }

    fun notifyNotificationPermissionDeniedForUpdates() {
        _updateConfigFeedback.value =
            "Permiso de notificaciones denegado. La notificación semanal permanece desactivada."
    }

    fun setUpdateCustomUrl(url: String) {
        val repo = appUpdateRepository ?: return
        viewModelScope.launch {
            val res = repo.setCustomVersionUrl(url)
            _updateConfigFeedback.value = res.fold(
                onSuccess = { "URL de versión guardada: $it" },
                onFailure = { it.message ?: "URL inválida." }
            )
        }
    }

    fun snoozeUpdateUntilTomorrow() {
        viewModelScope.launch {
            appUpdateRepository?.snoozeUntilTomorrow()
        }
    }

    fun skipUpdateVersion(versionCode: Long) {
        viewModelScope.launch {
            appUpdateRepository?.skipVersion(versionCode)
        }
    }

    fun openUpdatePromptDialog() {
        appUpdateRepository?.openPromptDialogFromUserAction()
    }

    fun dismissUpdatePromptTemporarily() {
        appUpdateRepository?.dismissPromptDialogTemporarily()
    }

    fun startInAppApkDownload(manifest: AppUpdateManifest) {
        appUpdateRepository?.startInAppApkDownload(manifest)
    }

    fun cancelInAppApkDownload() {
        appUpdateRepository?.cancelInAppApkDownload()
    }

    fun refreshInstallPermissionAndProceed() {
        appUpdateRepository?.refreshInstallPermissionAndProceed()
    }

    fun launchSystemInstaller(apkPath: String) {
        appUpdateRepository?.launchSystemInstaller(File(apkPath))
    }

    fun buildUnknownSourcesSettingsIntent(): Intent? =
        appUpdateRepository?.buildUnknownSourcesSettingsIntent()

    // ==========================================
    // Asistente IA conversacional (BETA • BYOK)
    // ==========================================

    fun updateAiAssistantSettings(transform: (AiAssistantSettings) -> AiAssistantSettings) {
        viewModelScope.launch {
            settingsRepository.updateAiAssistantSettings(transform)
        }
    }

    fun updateAiPricing(pricing: AiPricingConfig) {
        updateAiAssistantSettings { current ->
            when (current.providerType) {
                com.example.model.AiProviderType.DEEPSEEK -> current.copy(deepSeekPricing = pricing)
                com.example.model.AiProviderType.GEMINI -> current.copy(geminiPricing = pricing)
                com.example.model.AiProviderType.CUSTOM -> current.copy(customPricing = pricing)
            }
        }
        _aiFeedback.value = "Tarifas estimadas actualizadas."
    }

    fun saveAiApiKey(rawKey: String): Boolean {
        val repo = aiAssistantRepository ?: return false
        val ok = repo.saveApiKey(rawKey)
        _aiFeedback.value = if (ok) {
            "Clave API guardada de forma cifrada en este dispositivo."
        } else {
            "Introduce una clave API válida."
        }
        return ok
    }

    fun clearAiApiKey() {
        aiAssistantRepository?.clearApiKey()
        _aiFeedback.value = "Clave API eliminada del almacén cifrado."
    }

    fun testAiConnection() {
        val repo = aiAssistantRepository ?: return
        viewModelScope.launch {
            val res = repo.testConnection()
            _aiFeedback.value = res.message
        }
    }

    fun onAiTestConnectionTimeout() {
        aiAssistantRepository?.cancelTestConnectionForTimeout()
        _aiFeedback.value = "La prueba de conexión tardó demasiado (30 s). Intenta de nuevo."
    }

    fun rebuildAiCatalogNow() {
        val repo = aiAssistantRepository ?: return
        viewModelScope.launch {
            val st = repo.rebuildCatalogNow()
            _aiFeedback.value = st.errorMessage
                ?: "Catálogo actualizado: ${st.counts.songs} canciones, ${st.counts.albums} álbumes, ${st.counts.artists} artistas."
        }
    }

    fun exportAiCatalogToUri(uri: Uri) {
        val repo = aiAssistantRepository ?: return
        viewModelScope.launch {
            repo.exportCatalogToUri(uri)
                .onSuccess { bytes ->
                    _aiFeedback.value = "Catálogo exportado sin rutas ni URIs ($bytes bytes)."
                }
                .onFailure { err ->
                    _aiFeedback.value = err.message ?: "No se pudo exportar el catálogo."
                }
        }
    }

    fun loadAiPromptPreview() {
        val repo = aiAssistantRepository ?: return
        viewModelScope.launch {
            _aiPromptPreview.value = repo.buildPromptInspectionPreview().formatInspectionPreview()
        }
    }

    fun dismissAiPromptPreview() {
        _aiPromptPreview.value = null
    }

    fun clearAiChatHistory() {
        aiAssistantRepository?.clearChatHistory()
        _aiFeedback.value = "Historial de chat eliminado."
    }

    fun clearAiFeedback() {
        _aiFeedback.value = null
    }

    fun exportAiChatAppearanceToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val appearance = settingsRepository.getCurrentSettings().aiAssistant.appearance
                val json = AiChatAppearanceCodec.encodePackage(appearance)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("No se pudo abrir el archivo de destino.")
                }
            }.onSuccess {
                _aiFeedback.value = "Tema del chat exportado en JSON."
            }.onFailure { err ->
                _aiFeedback.value = err.message ?: "No se pudo exportar la apariencia del chat."
            }
        }
    }

    fun importAiChatAppearanceFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val raw = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    }.orEmpty()
                }
                AiChatAppearanceCodec.decodePackage(raw)
                    ?: error("Archivo JSON de apariencia del chat inválido.")
            }.onSuccess { imported ->
                settingsRepository.updateAiAssistantSettings { cur ->
                    cur.copy(appearance = imported)
                }
                _aiFeedback.value = "Tema del chat importado correctamente."
            }.onFailure { err ->
                _aiFeedback.value = err.message ?: "No se pudo importar la apariencia del chat."
            }
        }
    }

    // ==========================================
    // Artistas múltiples y EP
    // ==========================================

    fun updateArtistSettings(transform: (com.example.model.ArtistSettings) -> com.example.model.ArtistSettings) {
        viewModelScope.launch {
            settingsRepository.updateArtistSettings(transform)
        }
    }

    fun resetArtistExceptions() {
        viewModelScope.launch {
            settingsRepository.updateArtistSettings {
                it.copy(exceptions = com.example.model.ArtistParser.DEFAULT_EXCEPTIONS)
            }
            _backupStatus.value = "Excepciones de artistas restablecidas."
        }
    }

    fun updateEpSettings(transform: (com.example.model.EpSettings) -> com.example.model.EpSettings) {
        viewModelScope.launch {
            settingsRepository.updateEpSettings(transform)
        }
    }

    fun reanalyzeMultiArtists() {
        viewModelScope.launch {
            val updated = libraryRepository.reanalyzeMultiArtistsAndEps(recomputeEpTags = true)
            _backupStatus.value = "Reanálisis completado: $updated pista(s) actualizada(s)."
        }
    }
}


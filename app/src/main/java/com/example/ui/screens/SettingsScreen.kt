package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.PredictiveBackHandler
import com.example.navigation.BackPriority
import com.example.navigation.RegisterBackConsumer
import com.example.ui.components.SectionBackButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.experience.CapabilityDescriptor
import com.example.experience.CapabilityIds
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.AppUpdateUiState
import com.example.model.LastFmCredentialStatus
import com.example.model.LastFmQueueSummary
import com.example.model.UserSettings
import com.example.ui.components.AudioDiagnosticsSheet
import com.example.ui.components.BatchLyricsImportReportDialog
import com.example.ui.components.BetaFeatureWarningDialog
import com.example.ui.components.DeviceProfilesPanel
import com.example.ui.components.DspEffectsPanel
import com.example.ui.components.HearingProtectionSubscreen
import com.example.ui.components.LocalCapabilities
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.RealTimeLogViewerPanel
import com.example.ui.components.SavedLyricsManagerSheet
import com.example.ui.components.rememberRestorableLazyListState
import com.example.ui.components.rememberRestorableScrollState
import com.example.ui.components.scrollToTopAndClearMemory
import com.example.ui.icons.AppVectorIcon
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.ZephyrModalBottomSheet
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Pantalla de Ajustes seccionada estilo Poweramp:
 * raíz con barra de búsqueda y 10 categorías organizadas con vistas previas en vivo
 * y navegación fluida hacia subpantallas con soporte de PredictiveBackHandler.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    onOpenLastFmActivity: (() -> Unit)? = null,
    onOpenLastFmDiscover: (() -> Unit)? = null,
    onOpenDjConsole: (() -> Unit)? = null,
    initialCategoryId: String? = null,
    initialCategoryTrigger: Int = 0,
    onInitialCategoryConsumed: () -> Unit = {},
    onRouteChanged: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val caps = LocalCapabilities.current
    val animLevel = LocalAnimationLevel.current

    val canFullCustom = caps.isEnabled(CapabilityIds.CUSTOMIZATION_FULL)
    val canCustomIconsAdvanced = canFullCustom && caps.isEnabled(CapabilityIds.CUSTOM_ICONS_ADVANCED)
    val canAdvancedFonts = caps.isEnabled(CapabilityIds.TYPOGRAPHY_ADVANCED)
    val canTechInfo = caps.isEnabled(CapabilityIds.AUDIO_TECHNICAL_INFO)
    val canDspPro = caps.isEnabled(CapabilityIds.AUDIO_DSP_PRO)
    val canBackup = caps.isEnabled(CapabilityIds.BACKUP_RESTORE)
    val canTerminal = caps.isEnabled(CapabilityIds.TERMINAL_SHELL) ||
        caps.isEnabled(CapabilityIds.ZX_SCRIPTING) ||
        caps.isEnabled(CapabilityIds.MACROS_CUSTOM_COMMANDS)
    val canLabLufs = caps.isEnabled(CapabilityIds.LAB_LUFS)
    val canLabConvolver = caps.isEnabled(CapabilityIds.LAB_CONVOLVER_IR)
    val canLabVis = caps.isEnabled(CapabilityIds.LAB_VISUALIZERS)
    val canLab = canLabLufs || canLabConvolver || canLabVis
    val canLogs = caps.isEnabled(CapabilityIds.LOGS_VIEWER)
    val canDevTools = caps.isEnabled(CapabilityIds.DEVELOPER_TOOLS)
    val canLastFm = caps.isEnabled(CapabilityIds.LASTFM_SERVICES)
    val canAiAssistant = caps.isEnabled(CapabilityIds.AI_ASSISTANT)

    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val activeIconPack by settingsViewModel.activeIconPack.collectAsStateWithLifecycle()
    val installedIconPacks by settingsViewModel.installedIconPacks.collectAsStateWithLifecycle()
    val lastFmCred by settingsViewModel.lastFmCredentialStatus.collectAsStateWithLifecycle()
    val lastFmQueue by settingsViewModel.lastFmQueueSummary.collectAsStateWithLifecycle()
    val switchResult by settingsViewModel.experienceSwitchResult.collectAsStateWithLifecycle()
    val playbackMeta by playerViewModel.playbackMetaState.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val backupStatus by settingsViewModel.backupStatus.collectAsStateWithLifecycle()
    val localBackups by settingsViewModel.localBackups.collectAsStateWithLifecycle()
    val configSnapshots by settingsViewModel.configSnapshots.collectAsStateWithLifecycle()
    val liveLogs by settingsViewModel.liveLogs.collectAsStateWithLifecycle()
    val persistedErrors by settingsViewModel.persistedErrorLogs.collectAsStateWithLifecycle()
    val scrobbleCount by settingsViewModel.scrobbleCount.collectAsStateWithLifecycle()
    val artworkCacheBytes by settingsViewModel.artworkCacheSizeBytes.collectAsStateWithLifecycle()
    val dspTelemetry by settingsViewModel.dspTelemetry.collectAsStateWithLifecycle()
    val dspBypassedActive by settingsViewModel.dspBypassedActive.collectAsStateWithLifecycle()
    val lufsTelemetry by settingsViewModel.lufsTelemetry.collectAsStateWithLifecycle()
    val offlineLufsReport by settingsViewModel.offlineLufsReport.collectAsStateWithLifecycle()
    val isAnalyzingLufs by settingsViewModel.isAnalyzingLufs.collectAsStateWithLifecycle()
    val activeDevice by settingsViewModel.activeDevice.collectAsStateWithLifecycle()
    val connectedDevices by settingsViewModel.connectedDevices.collectAsStateWithLifecycle()
    val savedLyrics by settingsViewModel.savedLyrics.collectAsStateWithLifecycle()
    val savedLyricsCount by settingsViewModel.savedLyricsCount.collectAsStateWithLifecycle()
    val bulkLyricsProgress by settingsViewModel.bulkLyricsProgress.collectAsStateWithLifecycle()
    val pendingLyricsJobsCount by settingsViewModel.pendingLyricsJobsCount.collectAsStateWithLifecycle()
    val hiddenSongsCount by settingsViewModel.hiddenSongsCount.collectAsStateWithLifecycle()
    val batchLyricsImportReport by settingsViewModel.batchLyricsImportReport.collectAsStateWithLifecycle()
    val isBatchImportingLyrics by settingsViewModel.isBatchImportingLyrics.collectAsStateWithLifecycle()
    val castUiState by settingsViewModel.castUiState.collectAsStateWithLifecycle()
    val hearingProtectionState by settingsViewModel.hearingProtectionState.collectAsStateWithLifecycle()
    val hearingFeedback by settingsViewModel.hearingFeedback.collectAsStateWithLifecycle()
    val isResettingPlayability by settingsViewModel.isResettingPlayability.collectAsStateWithLifecycle()
    val libraryPlayabilityResetStatus by settingsViewModel.libraryPlayabilityResetStatus.collectAsStateWithLifecycle()
    val appUpdateUiState by settingsViewModel.appUpdateUiState.collectAsStateWithLifecycle()
    val updateConfigFeedback by settingsViewModel.updateConfigFeedback.collectAsStateWithLifecycle()
    val canAutoLyrics = caps.isEnabled(CapabilityIds.ONLINE_LYRICS_AUTO)
    val canCast = caps.isEnabled(CapabilityIds.CAST_STREAMING)
    val canSafeVolumeAdvanced = caps.isEnabled(CapabilityIds.SAFE_VOLUME_ADVANCED)
    val canAdvancedUpdates = caps.mode.includes(com.example.experience.ExperienceMode.ADVANCED)

    val memoryStore = LocalUiMemoryStore.current
    val coroutineScope = rememberCoroutineScope()
    val memoryRevision by remember(memoryStore) {
        memoryStore?.revision ?: MutableStateFlow(0L)
    }.collectAsStateWithLifecycle()
    val initialSettingsMemory = remember(memoryStore, initialCategoryId) {
        if (initialCategoryId == null) memoryStore?.getSettingsMemory() else null
    }

    var activeCategoryId by rememberSaveable { mutableStateOf(initialSettingsMemory?.activeCategoryId) }
    var showHiddenSongsPage by rememberSaveable { mutableStateOf(initialSettingsMemory?.subPage == "hidden_songs") }
    var showLyricsProvidersPage by rememberSaveable { mutableStateOf(initialSettingsMemory?.subPage == "lyrics_providers") }
    var showHearingProtectionPage by rememberSaveable { mutableStateOf(initialSettingsMemory?.subPage == "hearing_protection") }
    var showThinkingOrbsGalleryPage by rememberSaveable { mutableStateOf(initialSettingsMemory?.subPage == "thinking_orbs_gallery") }
    var showAiChatAppearancePage by rememberSaveable { mutableStateOf(initialSettingsMemory?.subPage == "ai_chat_appearance") }
    var aboutSubPage by rememberSaveable {
        mutableStateOf(
            when (initialSettingsMemory?.subPage) {
                "proprietary_license" -> AboutSubPage.PROPRIETARY_LICENSE
                "third_party_licenses" -> AboutSubPage.THIRD_PARTY_LICENSES
                else -> AboutSubPage.NONE
            }
        )
    }
    var searchQuery by rememberSaveable { mutableStateOf(initialSettingsMemory?.searchQuery.orEmpty()) }
    var userInteractedSettings by rememberSaveable { mutableStateOf(initialCategoryId != null) }
    var appliedHydratedSettings by rememberSaveable {
        mutableStateOf(
            initialSettingsMemory?.activeCategoryId != null ||
                initialSettingsMemory?.subPage != null ||
                !initialSettingsMemory?.searchQuery.isNullOrEmpty()
        )
    }
    var backPreviewProgress by remember { mutableFloatStateOf(0f) }

    var showDiagnosticsSheet by remember { mutableStateOf(false) }
    var showDspSheet by remember { mutableStateOf(false) }
    var showDevicesSheet by remember { mutableStateOf(false) }
    var showLogsSheet by remember { mutableStateOf(false) }
    var showSavedLyricsManager by remember { mutableStateOf(false) }
    var pendingBetaAction by remember { mutableStateOf<Pair<CapabilityDescriptor, () -> Unit>?>(null) }

    val availableCategories = remember(
        caps.mode, canFullCustom, canTerminal, canLab, canDevTools, canLogs, canLastFm, canAiAssistant,
        canCast, castUiState.isPlayServicesAvailable
    ) {
        SettingsCategory.entries.filter { cat ->
            when (cat) {
                SettingsCategory.LYRICS -> canFullCustom
                SettingsCategory.CAST -> canCast && castUiState.isPlayServicesAvailable
                SettingsCategory.TERMINAL -> canTerminal
                SettingsCategory.BETA_LAB -> caps.mode.includes(com.example.experience.ExperienceMode.EXPERIMENTAL) ||
                    canLab || canDevTools || canLogs
                SettingsCategory.SERVICES -> canLastFm || canAiAssistant
                else -> true
            }
        }
    }

    LaunchedEffect(memoryRevision, initialCategoryId) {
        if (userInteractedSettings || appliedHydratedSettings || initialCategoryId != null) return@LaunchedEffect
        val mem = memoryStore?.getSettingsMemory() ?: return@LaunchedEffect
        if (mem.activeCategoryId != null || mem.subPage != null || mem.searchQuery.isNotEmpty()) {
            activeCategoryId = mem.activeCategoryId
            showHiddenSongsPage = mem.subPage == "hidden_songs"
            showLyricsProvidersPage = mem.subPage == "lyrics_providers"
            showHearingProtectionPage = mem.subPage == "hearing_protection"
            showThinkingOrbsGalleryPage = mem.subPage == "thinking_orbs_gallery"
            showAiChatAppearancePage = mem.subPage == "ai_chat_appearance"
            aboutSubPage = when (mem.subPage) {
                "proprietary_license" -> AboutSubPage.PROPRIETARY_LICENSE
                "third_party_licenses" -> AboutSubPage.THIRD_PARTY_LICENSES
                else -> AboutSubPage.NONE
            }
            if (mem.searchQuery.isNotEmpty()) {
                searchQuery = mem.searchQuery
            }
            appliedHydratedSettings = true
        }
    }

    LaunchedEffect(initialCategoryId, initialCategoryTrigger, availableCategories) {
        val target = initialCategoryId ?: return@LaunchedEffect
        if (availableCategories.any { it.id == target }) {
            userInteractedSettings = true
            activeCategoryId = target
            showHiddenSongsPage = false
            showLyricsProvidersPage = false
            showHearingProtectionPage = false
            showThinkingOrbsGalleryPage = false
            showAiChatAppearancePage = false
            aboutSubPage = AboutSubPage.NONE
        }
        onInitialCategoryConsumed()
    }

    LaunchedEffect(
        activeCategoryId,
        showHiddenSongsPage,
        showLyricsProvidersPage,
        showHearingProtectionPage,
        showThinkingOrbsGalleryPage,
        showAiChatAppearancePage,
        aboutSubPage
    ) {
        val subRoute = when {
            showHiddenSongsPage -> "hidden_songs"
            showLyricsProvidersPage -> "lyrics_providers"
            showHearingProtectionPage -> "hearing_protection"
            showThinkingOrbsGalleryPage -> "thinking_orbs_gallery"
            showAiChatAppearancePage -> "ai_chat_appearance"
            aboutSubPage != AboutSubPage.NONE -> aboutSubPage.name.lowercase()
            activeCategoryId != null -> activeCategoryId
            else -> null
        }
        onRouteChanged(if (subRoute != null) "settings/$subRoute" else "settings")
    }

    val activeCategory = remember(activeCategoryId, availableCategories) {
        activeCategoryId?.let { id -> availableCategories.find { it.id == id } }
    }

    LaunchedEffect(activeCategoryId, availableCategories) {
        if (activeCategoryId != null && activeCategory == null) {
            activeCategoryId = null
            showHiddenSongsPage = false
            showLyricsProvidersPage = false
            showHearingProtectionPage = false
            showThinkingOrbsGalleryPage = false
            showAiChatAppearancePage = false
            aboutSubPage = AboutSubPage.NONE
        } else {
            if (activeCategory != SettingsCategory.LIBRARY) {
                showHiddenSongsPage = false
            }
            if (activeCategory != SettingsCategory.LYRICS) {
                showLyricsProvidersPage = false
            }
            if (activeCategory != SettingsCategory.AUDIO_EQ) {
                showHearingProtectionPage = false
            }
            if (activeCategory != SettingsCategory.BETA_LAB) {
                showThinkingOrbsGalleryPage = false
            }
            if (activeCategory != SettingsCategory.SERVICES) {
                showAiChatAppearancePage = false
            }
            if (activeCategory != SettingsCategory.ABOUT) {
                aboutSubPage = AboutSubPage.NONE
            }
        }
    }

    val currentSubPageKey = when {
        showHiddenSongsPage -> "hidden_songs"
        showLyricsProvidersPage -> "lyrics_providers"
        showHearingProtectionPage -> "hearing_protection"
        showThinkingOrbsGalleryPage -> "thinking_orbs_gallery"
        showAiChatAppearancePage -> "ai_chat_appearance"
        aboutSubPage == AboutSubPage.PROPRIETARY_LICENSE -> "proprietary_license"
        aboutSubPage == AboutSubPage.THIRD_PARTY_LICENSES -> "third_party_licenses"
        else -> null
    }
    LaunchedEffect(activeCategoryId, currentSubPageKey, searchQuery, userInteractedSettings, appliedHydratedSettings) {
        if (!userInteractedSettings && !appliedHydratedSettings &&
            activeCategoryId == null && currentSubPageKey == null && searchQuery.isEmpty()
        ) {
            return@LaunchedEffect
        }
        memoryStore?.updateSettingsMemory {
            it.copy(
                activeCategoryId = activeCategoryId,
                subPage = currentSubPageKey,
                searchQuery = searchQuery
            )
        }
    }

    LaunchedEffect(batchLyricsImportReport) {
        if (batchLyricsImportReport != null) {
            playerViewModel.reloadCurrentLyrics()
        }
    }

    val settingsConsumesInternalBack = showHiddenSongsPage ||
        showLyricsProvidersPage ||
        showHearingProtectionPage ||
        showThinkingOrbsGalleryPage ||
        showAiChatAppearancePage ||
        aboutSubPage != AboutSubPage.NONE ||
        activeCategory != null

    RegisterBackConsumer(
        key = "settings_internal",
        priority = BackPriority.SCREEN_INTERNAL,
        enabled = settingsConsumesInternalBack
    ) {
        userInteractedSettings = true
        when {
            showHiddenSongsPage -> showHiddenSongsPage = false
            showLyricsProvidersPage -> showLyricsProvidersPage = false
            showHearingProtectionPage -> showHearingProtectionPage = false
            showThinkingOrbsGalleryPage -> showThinkingOrbsGalleryPage = false
            showAiChatAppearancePage -> showAiChatAppearancePage = false
            aboutSubPage != AboutSubPage.NONE -> aboutSubPage = AboutSubPage.NONE
            else -> activeCategoryId = null
        }
    }

    PredictiveBackHandler(
        enabled = settingsConsumesInternalBack
    ) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                backPreviewProgress = backEvent.progress
            }
            backPreviewProgress = 0f
            userInteractedSettings = true
            when {
                showHiddenSongsPage -> showHiddenSongsPage = false
                showLyricsProvidersPage -> showLyricsProvidersPage = false
                showHearingProtectionPage -> showHearingProtectionPage = false
                showThinkingOrbsGalleryPage -> showThinkingOrbsGalleryPage = false
                showAiChatAppearancePage -> showAiChatAppearancePage = false
                aboutSubPage != AboutSubPage.NONE -> aboutSubPage = AboutSubPage.NONE
                else -> activeCategoryId = null
            }
        } catch (e: CancellationException) {
            backPreviewProgress = 0f
            throw e
        }
    }

    val runWithBetaWarning: (String, () -> Unit) -> Unit = { capId, action ->
        if (caps.requiresWarning(capId)) {
            val desc = caps.descriptor(capId)
            if (desc != null) {
                pendingBetaAction = desc to {
                    settingsViewModel.acknowledgeBetaWarning(capId)
                    action()
                }
            } else {
                action()
            }
        } else {
            action()
        }
    }

    val restartApp: () -> Unit = {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            context.startActivity(launchIntent)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) settingsViewModel.exportBackupToUri(uri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) settingsViewModel.importBackupFromUri(uri)
    }

    val pickCustomBgPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) settingsViewModel.setCustomBackgroundImage(uri)
    }

    val pickConvolverIrLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) settingsViewModel.loadConvolverIrFromUri(uri)
    }

    val exportScrobbleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) settingsViewModel.exportScrobblerLogToUri(uri)
    }

    val importIconSvgFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) settingsViewModel.importIconPackFromSvgFolder(uri)
    }

    val importIconJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) settingsViewModel.importIconPackFromJson(uri)
    }

    val exportIconJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) settingsViewModel.exportActiveIconPackToUri(uri)
    }

    val importLocalFontsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) settingsViewModel.importLocalFonts(uris)
    }

    val exportTypographyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) settingsViewModel.exportTypographyPackageToUri(uri)
    }

    val importTypographyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) settingsViewModel.importTypographyPackageFromUri(uri)
    }

    val importBatchLyricsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) settingsViewModel.importBatchLyrics(uris)
    }

    AnimatedContent(
        targetState = SettingsNavState(
            category = activeCategory,
            hiddenSongs = showHiddenSongsPage && activeCategory == SettingsCategory.LIBRARY,
            lyricsProviders = showLyricsProvidersPage && activeCategory == SettingsCategory.LYRICS,
            hearingProtection = showHearingProtectionPage && activeCategory == SettingsCategory.AUDIO_EQ,
            thinkingOrbsGallery = showThinkingOrbsGalleryPage && activeCategory == SettingsCategory.BETA_LAB,
            aiChatAppearance = showAiChatAppearancePage && activeCategory == SettingsCategory.SERVICES,
            aboutPage = if (activeCategory == SettingsCategory.ABOUT) aboutSubPage else AboutSubPage.NONE
        ),
        transitionSpec = {
            when (animLevel) {
                AnimationLevel.OFF -> fadeIn(snap()) togetherWith fadeOut(snap())
                AnimationLevel.REDUCED -> fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                AnimationLevel.NORMAL -> {
                    val forward = (initialState.category == null && targetState.category != null) ||
                        (!initialState.hiddenSongs && targetState.hiddenSongs) ||
                        (!initialState.lyricsProviders && targetState.lyricsProviders) ||
                        (!initialState.hearingProtection && targetState.hearingProtection) ||
                        (!initialState.thinkingOrbsGallery && targetState.thinkingOrbsGallery) ||
                        (!initialState.aiChatAppearance && targetState.aiChatAppearance) ||
                        (initialState.aboutPage == AboutSubPage.NONE && targetState.aboutPage != AboutSubPage.NONE)
                    if (forward) {
                        (slideInHorizontally(tween(240)) { it / 3 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(200)) { -it / 5 } + fadeOut(tween(160)))
                    } else {
                        (slideInHorizontally(tween(220)) { -it / 4 } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(180)))
                    }
                }
            }
        },
        label = "settings_navigation",
        modifier = modifier.fillMaxSize()
    ) { navState ->
        val selectedCategory = navState.category
        val showingHiddenSongs = navState.hiddenSongs
        val showingLyricsProviders = navState.lyricsProviders
        val showingHearingProtection = navState.hearingProtection
        val showingThinkingOrbsGallery = navState.thinkingOrbsGallery
        val showingAiChatAppearance = navState.aiChatAppearance
        val activeAboutPage = navState.aboutPage
        if (selectedCategory == null) {
            val filteredCategories = remember(
                searchQuery,
                availableCategories,
                settings,
                caps.mode,
                scrobbleCount,
                lastFmCred,
                lastFmQueue,
                hiddenSongsCount,
                appUpdateUiState
            ) {
                val q = searchQuery.trim().lowercase()
                if (q.isEmpty()) {
                    availableCategories
                } else {
                    availableCategories.filter { cat ->
                        cat.title.lowercase().contains(q) ||
                            categorySubtitle(
                                category = cat,
                                settings = settings,
                                experienceLabel = caps.mode.shortLabel,
                                scrobbleCount = scrobbleCount,
                                lastFmCred = lastFmCred,
                                lastFmQueue = lastFmQueue,
                                hiddenSongsCount = hiddenSongsCount,
                                appUpdateUiState = appUpdateUiState
                            ).lowercase().contains(q) ||
                            cat.keywords.lowercase().contains(q)
                    }
                }
            }

            val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
            val glassBarPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
            val bottomOverlayPadding = LocalBottomOverlayPadding.current
            val rootListState = rememberRestorableLazyListState(
                screenKey = "settings/root",
                itemCount = filteredCategories.size,
                findIndexByKey = { key ->
                    filteredCategories.indexOfFirst { it.id == key }.takeIf { it >= 0 }
                }
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
            ) {
                MediumTopAppBar(
                    title = {
                        Text(
                            text = if (canFullCustom) "Ajustes y Personalización" else "Ajustes",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                coroutineScope.launch {
                                    scrollToTopAndClearMemory(
                                        rootListState,
                                        memoryStore,
                                        "settings/root",
                                        animLevel != AnimationLevel.OFF
                                    )
                                }
                            }
                        )
                    },
                    navigationIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionBackButton(testTag = "settings_back_button")
                            if (onOpenDrawer != null) {
                                IconButton(
                                    onClick = onOpenDrawer,
                                    modifier = Modifier.testTag("settings_open_drawer_button")
                                ) {
                                    AppVectorIcon(AppIcon.MENU, contentDescription = "Abrir menú")
                                }
                            }
                        }
                    },
                    actions = {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.padding(end = 12.dp)
                        ) {
                            Text(
                                text = caps.mode.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    },
                    windowInsets = WindowInsets(0),
                    colors = TopAppBarDefaults.mediumTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = if (glassBarPolicy.isGlassVisualEnabled) {
                            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = glassBarPolicy.tintAlpha)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ),
                    scrollBehavior = scrollBehavior
                )

                // Barra de búsqueda de ajustes
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        userInteractedSettings = true
                        searchQuery = it
                    },
                    placeholder = { Text("Buscar ajuste, tema, iconos, DSP, letras...") },
                    leadingIcon = { AppVectorIcon(AppIcon.SEARCH, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                userInteractedSettings = true
                                searchQuery = ""
                            }) {
                                AppVectorIcon(AppIcon.CLOSE, contentDescription = "Limpiar búsqueda")
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp)
                        .testTag("settings_search_input")
                )

                if (filteredCategories.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    ) {
                        Text(
                            text = "Sin resultados para \"$searchQuery\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        state = rootListState,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = bottomOverlayPadding + 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = filteredCategories,
                            key = { it.id },
                            contentType = { "settings_category_card" }
                        ) { category ->
                            SettingsCategoryCard(
                                category = category,
                                subtitle = categorySubtitle(
                                    category = category,
                                    settings = settings,
                                    experienceLabel = caps.mode.shortLabel,
                                    scrobbleCount = scrobbleCount,
                                    lastFmCred = lastFmCred,
                                    lastFmQueue = lastFmQueue,
                                    hiddenSongsCount = hiddenSongsCount,
                                    appUpdateUiState = appUpdateUiState
                                ),
                                badgeText = if (category == SettingsCategory.ABOUT && appUpdateUiState.hasDiscreteBadge) {
                                    "v${appUpdateUiState.availableManifest?.versionName.orEmpty()}".trimEnd('v')
                                        .let { if (it.isNotBlank()) "Nueva" else null }
                                } else null,
                                onClick = {
                                    userInteractedSettings = true
                                    activeCategoryId = category.id
                                }
                            )
                        }
                    }
                }
            }
        } else if (showingHiddenSongs && selectedCategory == SettingsCategory.LIBRARY) {
            HiddenSongsSubscreen(
                settingsViewModel = settingsViewModel,
                onBack = { showHiddenSongsPage = false },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            )
        } else if (showingLyricsProviders && selectedCategory == SettingsCategory.LYRICS) {
            LyricsProvidersSubscreen(
                settings = settings,
                settingsViewModel = settingsViewModel,
                onBack = { showLyricsProvidersPage = false },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            )
        } else if (showingHearingProtection && selectedCategory == SettingsCategory.AUDIO_EQ) {
            HearingProtectionSubscreen(
                hpState = hearingProtectionState,
                feedback = hearingFeedback,
                canAdvanced = canSafeVolumeAdvanced,
                settingsViewModel = settingsViewModel,
                onBack = { showHearingProtectionPage = false },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            )
        } else if (showingThinkingOrbsGallery && selectedCategory == SettingsCategory.BETA_LAB) {
            ThinkingOrbsLabScreen(
                onBack = { showThinkingOrbsGalleryPage = false },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            )
        } else if (showingAiChatAppearance && selectedCategory == SettingsCategory.SERVICES) {
            AiChatAppearanceScreen(
                settings = settings,
                currentSongUri = playbackMeta.currentSong?.uri,
                settingsViewModel = settingsViewModel,
                onBack = { showAiChatAppearancePage = false },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            )
        } else if (selectedCategory == SettingsCategory.ABOUT && activeAboutPage == AboutSubPage.PROPRIETARY_LICENSE) {
            MuZicBitLicenseSubscreen(
                onBack = { aboutSubPage = AboutSubPage.NONE },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            )
        } else if (selectedCategory == SettingsCategory.ABOUT && activeAboutPage == AboutSubPage.THIRD_PARTY_LICENSES) {
            ThirdPartyLicensesSubscreen(
                onBack = { aboutSubPage = AboutSubPage.NONE },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            )
        } else {
            val detailHazeState = rememberHazeState()
            val detailMemoryKey = "settings/category/${selectedCategory.id}"
            val detailScrollState = rememberRestorableScrollState(detailMemoryKey)
            val detailBarPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
            val isDetailScrolled = detailScrollState.value > 8
            val detailGlassActive = isDetailScrolled && detailBarPolicy.isGlassVisualEnabled
            val density = LocalDensity.current
            var detailTopBarHeightPx by remember { mutableIntStateOf(0) }
            val detailTopBarHeightDp = if (detailTopBarHeightPx > 0) with(density) { detailTopBarHeightPx.toDp() } else 64.dp
            val bottomOverlayPadding = LocalBottomOverlayPadding.current

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (backPreviewProgress > 0f && animLevel != AnimationLevel.OFF) {
                            translationX = backPreviewProgress * 72f
                            alpha = (1f - backPreviewProgress * 0.25f).coerceIn(0.65f, 1f)
                        }
                    }
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .hazeSource(state = detailHazeState, zIndex = 0f)
                        .verticalScroll(detailScrollState)
                        .padding(
                            top = detailTopBarHeightDp + 8.dp,
                            start = 16.dp,
                            end = 16.dp,
                            bottom = bottomOverlayPadding + 16.dp
                        )
                ) {
                    when (selectedCategory) {
                        SettingsCategory.EXPERIENCE -> ExperienceSettingsSubscreen(
                            capabilities = caps,
                            switchResult = switchResult,
                            settingsViewModel = settingsViewModel,
                            onRestartApp = restartApp
                        )

                        SettingsCategory.APPEARANCE -> AppearanceSettingsSubscreen(
                            settings = settings,
                            canFullCustom = canFullCustom,
                            canCustomIconsAdvanced = canCustomIconsAdvanced,
                            canAdvancedFonts = canAdvancedFonts,
                            activeIconPack = activeIconPack,
                            installedIconPacks = installedIconPacks,
                            currentSong = playbackMeta.currentSong,
                            settingsViewModel = settingsViewModel,
                            onImportSvgFolder = { importIconSvgFolderLauncher.launch(null) },
                            onImportIconJsonPack = {
                                importIconJsonLauncher.launch(arrayOf("application/json", "text/plain"))
                            },
                            onExportIconJsonPack = {
                                exportIconJsonLauncher.launch("muzicbit_icons.json")
                            },
                            onImportLocalFonts = {
                                importLocalFontsLauncher.launch(
                                    arrayOf("font/*", "application/x-font-ttf", "application/vnd.ms-opentype", "*/*")
                                )
                            },
                            onExportTypographyJson = {
                                exportTypographyLauncher.launch("muzicbit_typography.json")
                            },
                            onImportTypographyJson = {
                                importTypographyLauncher.launch(arrayOf("application/json", "text/plain"))
                            }
                        )

                        SettingsCategory.PLAYER_ANIM -> PlayerAndAnimationsSettingsSubscreen(
                            settings = settings,
                            canFullCustom = canFullCustom,
                            isPlaying = playbackMeta.isPlaying,
                            albumAccentColor = albumAccentColor,
                            playerViewModel = playerViewModel,
                            settingsViewModel = settingsViewModel,
                            onPickCustomBackgroundPhoto = {
                                pickCustomBgPhotoLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        )

                        SettingsCategory.LYRICS -> LyricsSettingsSubscreen(
                            settings = settings,
                            currentSong = playbackMeta.currentSong,
                            albumAccentColor = albumAccentColor,
                            settingsViewModel = settingsViewModel,
                            savedLyricsCount = savedLyricsCount,
                            bulkProgress = bulkLyricsProgress,
                            pendingJobsCount = pendingLyricsJobsCount,
                            activeOutputDeviceType = activeDevice?.deviceType ?: com.example.model.AudioOutputDeviceType.SPEAKER,
                            onOpenSavedLyricsManager = { showSavedLyricsManager = true },
                            onOpenLyricsProviders = { showLyricsProvidersPage = true },
                            onImportBatchLyrics = { importBatchLyricsLauncher.launch(arrayOf("*/*")) }
                        )

                        SettingsCategory.AUDIO_EQ -> AudioEqSettingsSubscreen(
                            settings = settings,
                            canTechInfo = canTechInfo,
                            canDspPro = canDspPro,
                            canFullCustom = canFullCustom,
                            activeDevice = activeDevice,
                            connectedDeviceCount = connectedDevices.size,
                            settingsViewModel = settingsViewModel,
                            onOpenDiagnostics = { showDiagnosticsSheet = true },
                            onOpenDsp = { showDspSheet = true },
                            onOpenDevices = { showDevicesSheet = true },
                            hearingProtectionSummary = if (settings.hearingProtection.enabled) {
                                "Activo (${settings.hearingProtection.activePreset.label}) • Tope actual ${hearingProtectionState.activeCapPercent}% (${hearingProtectionState.activeDeviceType.label})"
                            } else {
                                "Desactivada (preset Sin límite)"
                            },
                            hearingProtectionEnabled = settings.hearingProtection.enabled,
                            onOpenHearingProtection = { showHearingProtectionPage = true }
                        )

                        SettingsCategory.CAST -> CastSettingsSubscreen(
                            settings = settings,
                            castUiState = castUiState,
                            settingsViewModel = settingsViewModel
                        )

                        SettingsCategory.LIBRARY -> LibrarySettingsSubscreen(
                            settings = settings,
                            artworkCacheBytes = artworkCacheBytes,
                            settingsViewModel = settingsViewModel,
                            hiddenSongsCount = hiddenSongsCount,
                            onOpenHiddenSongs = { showHiddenSongsPage = true },
                            isResettingPlayability = isResettingPlayability,
                            playabilityResetStatus = libraryPlayabilityResetStatus
                        )

                        SettingsCategory.TERMINAL -> TerminalSettingsSubscreen(
                            settings = settings,
                            settingsViewModel = settingsViewModel
                        )

                        SettingsCategory.BETA_LAB -> BetaLabSettingsSubscreen(
                            settings = settings,
                            capabilities = caps,
                            currentSong = playbackMeta.currentSong,
                            lufsTelemetry = lufsTelemetry,
                            offlineLufsReport = offlineLufsReport,
                            isAnalyzingLufs = isAnalyzingLufs,
                            configSnapshots = configSnapshots,
                            persistedErrorCount = persistedErrors.size,
                            settingsViewModel = settingsViewModel,
                            runWithBetaWarning = runWithBetaWarning,
                            onPickConvolverIr = {
                                pickConvolverIrLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*", "*/*"))
                            },
                            onOpenLogsSheet = { showLogsSheet = true },
                            onOpenDjConsole = onOpenDjConsole,
                            onOpenThinkingOrbsGallery = { showThinkingOrbsGalleryPage = true }
                        )

                        SettingsCategory.SERVICES -> {
                            if (canAiAssistant) {
                                AiAssistantSettingsSubscreen(
                                    settings = settings,
                                    settingsViewModel = settingsViewModel,
                                    onOpenChatAppearance = { showAiChatAppearancePage = true }
                                )
                            }
                            if (canLastFm) {
                                LastFmSettingsSubscreen(
                                    settings = settings,
                                    settingsViewModel = settingsViewModel,
                                    onOpenActivity = onOpenLastFmActivity,
                                    onOpenDiscover = onOpenLastFmDiscover
                                )
                            }
                        }

                        SettingsCategory.BACKUP_DATA -> BackupAndDataSettingsSubscreen(
                            canBackup = canBackup,
                            backupStatus = backupStatus,
                            localBackups = localBackups,
                            scrobbleCount = scrobbleCount,
                            artworkCacheBytes = artworkCacheBytes,
                            settingsViewModel = settingsViewModel,
                            onExportJson = { exportBackupLauncher.launch("zephyr_backup.json") },
                            onImportJson = { importBackupLauncher.launch(arrayOf("application/json", "text/plain")) },
                            onExportScrobblerLog = { exportScrobbleLauncher.launch(".scrobbler.log") }
                        )

                        SettingsCategory.ABOUT -> AboutSettingsSubscreen(
                            settings = settings,
                            settingsViewModel = settingsViewModel,
                            appUpdateUiState = appUpdateUiState,
                            updateConfigFeedback = updateConfigFeedback,
                            canAdvancedUpdates = canAdvancedUpdates,
                            onOpenProprietaryLicense = { aboutSubPage = AboutSubPage.PROPRIETARY_LICENSE },
                            onOpenThirdPartyLicenses = { aboutSubPage = AboutSubPage.THIRD_PARTY_LICENSES }
                        )
                    }
                }

                TopAppBar(
                    title = {
                        Text(
                            text = selectedCategory.title,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                coroutineScope.launch {
                                    scrollToTopAndClearMemory(
                                        detailScrollState,
                                        memoryStore,
                                        detailMemoryKey,
                                        animLevel != AnimationLevel.OFF
                                    )
                                }
                            }
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                userInteractedSettings = true
                                activeCategoryId = null
                            },
                            modifier = Modifier.testTag("settings_back_button")
                        ) {
                            AppVectorIcon(
                                icon = AppIcon.ARROW_BACK,
                                contentDescription = "Volver a Ajustes"
                            )
                        }
                    },
                    windowInsets = WindowInsets(0),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (detailGlassActive) Color.Transparent else MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .onSizeChanged { detailTopBarHeightPx = it.height }
                        .zephyrGlassSurface(
                            hazeState = detailHazeState,
                            surfaceType = ZephyrGlassSurfaceType.BAR,
                            isActive = isDetailScrolled,
                            tintColor = MaterialTheme.colorScheme.surfaceContainer,
                            fallbackColor = MaterialTheme.colorScheme.surface,
                            progressive = HazeProgressive.verticalGradient(
                                startIntensity = 1f,
                                endIntensity = 0.72f
                            )
                        )
                )
            }
        }
    }

    if (showDiagnosticsSheet) {
        val report = remember(
            playbackMeta.currentSong?.id,
            playbackMeta.outputSampleRateHz,
            dspTelemetry,
            activeDevice
        ) {
            settingsViewModel.buildDiagnosticsReport()
        }
        AudioDiagnosticsSheet(
            report = report,
            telemetry = dspTelemetry,
            onRefresh = { settingsViewModel.refreshDevices() },
            onOpenDspSettings = { showDspSheet = true },
            onDismiss = { showDiagnosticsSheet = false }
        )
    }

    if (showDspSheet) {
        ZephyrModalBottomSheet(onDismissRequest = { showDspSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp)
            ) {
                DspEffectsPanel(
                    dsp = settings.audioDsp,
                    telemetry = dspTelemetry,
                    onUpdateDsp = { settingsViewModel.updateAudioDsp(it) },
                    dspBypassedActive = dspBypassedActive,
                    onReactivateDsp = { settingsViewModel.reactivateDspAfterError() }
                )
            }
        }
    }

    if (showDevicesSheet) {
        ZephyrModalBottomSheet(onDismissRequest = { showDevicesSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp)
            ) {
                DeviceProfilesPanel(
                    activeDevice = activeDevice,
                    connectedDevices = connectedDevices,
                    autoSwitchEnabled = settings.deviceProfilesAutoSwitch,
                    profiles = settings.deviceProfiles,
                    onToggleAutoSwitch = { settingsViewModel.setDeviceProfilesAutoSwitch(it) },
                    onRefreshDevices = { settingsViewModel.refreshDevices() },
                    onSaveProfile = { settingsViewModel.saveProfileForDevice(it) },
                    onApplyProfile = { settingsViewModel.applyProfileForDevice(it) },
                    onResetProfile = { settingsViewModel.resetProfileForDevice(it) }
                )
            }
        }
    }

    if (showLogsSheet) {
        ZephyrModalBottomSheet(onDismissRequest = { showLogsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Logs en tiempo real y Errores guardados",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                RealTimeLogViewerPanel(
                    liveLogs = liveLogs,
                    persistedErrors = persistedErrors,
                    onClearLive = { settingsViewModel.clearLiveLogs() },
                    onClearPersistedErrors = { settingsViewModel.clearPersistedErrors() },
                    onExportOffline = { settingsViewModel.exportLogsOffline() }
                )
            }
        }
    }

    if (showSavedLyricsManager) {
        SavedLyricsManagerSheet(
            savedLyrics = savedLyrics,
            bulkProgress = bulkLyricsProgress,
            onlineSearchEnabled = settings.onlineLyricsSearchEnabled,
            onToggleOnlineSearch = { settingsViewModel.setOnlineLyricsSearchEnabled(it) },
            onStartBulkDownload = { settingsViewModel.startBulkLyricsDownload() },
            onCancelBulkDownload = { settingsViewModel.cancelBulkLyricsDownload() },
            onUpdateLyrics = { entry, raw -> settingsViewModel.saveEditedSavedLyrics(entry, raw) },
            onExportBesideSong = { entry -> settingsViewModel.exportSavedLyricsBesideSong(entry) },
            onDeleteLyrics = { uri -> settingsViewModel.deleteSavedLyrics(uri) },
            onDismiss = { showSavedLyricsManager = false },
            onlineLyricsMode = settings.onlineLyricsMode,
            wifiOnly = settings.onlineLyricsWifiOnly,
            autoLyricsAllowed = canAutoLyrics,
            pendingJobsCount = pendingLyricsJobsCount,
            onChangeOnlineMode = { settingsViewModel.setOnlineLyricsMode(it) },
            onToggleWifiOnly = { settingsViewModel.setOnlineLyricsWifiOnly(it) },
            onStartBulkUpgrade = { settingsViewModel.startBulkLyricsUpgrade() },
            onRevertToOriginal = { entry -> settingsViewModel.revertSavedLyricsToOriginal(entry) },
            isBatchImportingLyrics = isBatchImportingLyrics,
            onImportBatchLyrics = { importBatchLyricsLauncher.launch(arrayOf("*/*")) },
            onOpenProviders = {
                showSavedLyricsManager = false
                activeCategoryId = SettingsCategory.LYRICS.id
                showLyricsProvidersPage = true
            }
        )
    }

    batchLyricsImportReport?.let { report ->
        BatchLyricsImportReportDialog(
            report = report,
            onDismiss = { settingsViewModel.dismissBatchLyricsReport() }
        )
    }

    pendingBetaAction?.let { (descriptor, onConfirmAction) ->
        BetaFeatureWarningDialog(
            descriptor = descriptor,
            onConfirm = {
                pendingBetaAction = null
                onConfirmAction()
            },
            onDismiss = { pendingBetaAction = null }
        )
    }
}

@Composable
private fun SettingsCategoryCard(
    category: SettingsCategory,
    subtitle: String,
    badgeText: String? = null,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_category_${category.id}")
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
            ) {
                AppVectorIcon(
                    icon = category.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    size = 22.dp
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!badgeText.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("settings_category_${category.id}_badge")
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AppVectorIcon(
                icon = AppIcon.CHEVRON_RIGHT,
                contentDescription = "Abrir ${category.title}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun categorySubtitle(
    category: SettingsCategory,
    settings: UserSettings,
    experienceLabel: String,
    scrobbleCount: Int,
    lastFmCred: LastFmCredentialStatus,
    lastFmQueue: LastFmQueueSummary,
    hiddenSongsCount: Int = 0,
    appUpdateUiState: AppUpdateUiState = AppUpdateUiState()
): String = when (category) {
    SettingsCategory.EXPERIENCE -> "Modo actual: $experienceLabel (Simple, Avanzado, Experimental)"
    SettingsCategory.APPEARANCE -> buildString {
        append(settings.themeMode.label)
        append(" • ")
        append(settings.typography.allStyle.fontName)
        append(" • Vidrio: ")
        append(settings.glassStyle.label)
        if (!settings.typography.useSameForAll) append(" • Zonas")
    }
    SettingsCategory.PLAYER_ANIM -> "${settings.playerStyle.label} • Efectos: ${settings.effectsLevel.label}"
    SettingsCategory.LYRICS -> "Preset ${settings.lyrics.presetName} • ${settings.lyrics.wordEffect.label}"
    SettingsCategory.AUDIO_EQ -> "Crossfade ${settings.crossfadeSeconds}s • ${if (settings.gaplessEnabled) "Gapless" else "Pausado"} • Protección ${if (settings.hearingProtection.enabled) "ON" else "OFF"}"
    SettingsCategory.CAST -> buildString {
        append(if (settings.castSettings.enabled) "Activo" else "Desactivado")
        if (settings.castSettings.transcodeIncompatibleBeta) append(" • Transcodificación BETA")
        append(" • ${settings.castSettings.quality.label.substringBefore(" ")}")
    }
    SettingsCategory.LIBRARY -> buildString {
        append(if (settings.autoScanOnLaunch) "Reescaneo automático activo" else "Escaneo manual")
        if (hiddenSongsCount > 0) append(" • $hiddenSongsCount ocultas")
        append(" • Caché LRU")
    }
    SettingsCategory.TERMINAL -> "Inicio: ${settings.startupScriptName} • ${settings.terminalAliases.size} alias"
    SettingsCategory.BETA_LAB -> "Zephyr Lab (LUFS, Convolver IR), plugins y logs"
    SettingsCategory.SERVICES -> buildString {
        append("Asistente IA: ")
        append(if (settings.aiAssistant.isNetworkOperational) "ON (${settings.aiAssistant.providerType.displayName})" else "OFF")
        append(" • Last.fm: ")
        when {
            !settings.lastFm.enabled -> append("OFF")
            lastFmCred.isConnected -> append("${lastFmCred.connectedUsername} (cola ${lastFmQueue.totalPending})")
            else -> append("Activo (red ${if (settings.lastFm.networkEnabled) "ON" else "OFF"})")
        }
    }
    SettingsCategory.BACKUP_DATA -> "JSON offline • $scrobbleCount scrobbles registrados"
    SettingsCategory.ABOUT -> {
        val avail = appUpdateUiState.availableManifest
        if (appUpdateUiState.hasDiscreteBadge && avail != null) {
            "v${BuildConfig.VERSION_NAME} • Nueva v${avail.versionName} disponible"
        } else {
            "v${BuildConfig.VERSION_NAME} • © 2026 Zephyr • Software propietario"
        }
    }
}

private data class SettingsNavState(
    val category: SettingsCategory?,
    val hiddenSongs: Boolean,
    val lyricsProviders: Boolean,
    val hearingProtection: Boolean,
    val thinkingOrbsGallery: Boolean,
    val aiChatAppearance: Boolean,
    val aboutPage: AboutSubPage
)

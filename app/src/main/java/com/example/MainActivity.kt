@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)

package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.audio.PlayabilityAttemptPrompt
import com.example.data.memory.UiMemoryStore
import com.example.data.scanner.PlaybackFailureNotice
import com.example.experience.CapabilityIds
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceMode
import com.example.experience.FeatureStability
import com.example.model.AnimationLevel
import com.example.model.AppIcon
import com.example.model.BackToExitMode
import com.example.model.EffectsLevel
import com.example.model.LibraryTab
import com.example.model.PerformanceMode
import com.example.model.PlaybackUiState
import com.example.model.SectionTransitionMode
import com.example.navigation.BackCoordinator
import com.example.navigation.BackPriority
import com.example.navigation.LocalBackCoordinator
import com.example.navigation.LocalSectionNavigation
import com.example.navigation.RegisterBackConsumer
import com.example.navigation.RootBackStack
import com.example.navigation.RootNavBridge
import com.example.navigation.SectionNavigationState
import com.example.performance.ZephyrPerformanceMonitor
import com.example.model.CapLimitPrompt
import com.example.shortcut.ZephyrShortcutManager
import com.example.terminal.TerminalEngine
import com.example.ui.components.AppUpdateAvailableDialog
import com.example.ui.components.CapLimitConfirmationDialog
import com.example.ui.components.CastCompatibilityDialog
import com.example.ui.components.CastDevicePickerSheet
import com.example.ui.components.CastRouteIconButton
import com.example.ui.components.ExposureAlertDialog
import com.example.ui.components.LocalUiMemoryStore
import com.example.ui.components.PersistentMiniPlayer
import com.example.ui.components.SongArtwork
import com.example.ui.components.StabilityBadge
import com.example.ui.components.UpdateConsentDialog
import com.example.ui.orbs.LocalOrbMotion
import com.example.ui.orbs.OrbMotion
import com.example.ui.theme.InsetsDebugOverlay
import com.example.ui.theme.InsetsDebugState
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalInsetsDebugState
import com.example.ui.theme.ProvideZephyrGlassHazeDefaults
import com.example.ui.theme.ZephyrGlassSurfaceType
import com.example.ui.theme.currentZephyrGlassPolicy
import com.example.ui.theme.zephyrGlassSurface
import com.example.vendor.haze.HazeProgressive
import com.example.vendor.haze.hazeSource
import com.example.vendor.haze.rememberHazeState
import com.example.worker.AppUpdateWorker
import com.example.ui.icons.AppVectorIcon
import com.example.ui.screens.DjConsoleScreen
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.ExperienceOnboardingScreen
import com.example.ui.screens.FileExplorerScreen
import com.example.ui.screens.FirstLaunchLicenseDialog
import com.example.ui.screens.LastFmActivityScreen
import com.example.ui.screens.LastFmDiscoverScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingLaunchMode
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.ZephyrTheme
import com.example.ui.viewmodel.AiAssistantViewModel
import com.example.ui.viewmodel.DjViewModel
import com.example.ui.viewmodel.EqualizerViewModel
import com.example.ui.viewmodel.FileExplorerViewModel
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.TerminalViewModel
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel

/**
 * Actividad principal de Zephyr / MuZicBit.
 * Implementa Edge-to-Edge, selector de experiencia inicial, menú lateral (Drawer),
 * transiciones compartidas estilo Poweramp, PredictiveBackHandler y navegación por capacidades.
 */
class MainActivity : ComponentActivity() {
    private val latestIntent = MutableStateFlow<Intent?>(null)
    private val performanceMonitor: ZephyrPerformanceMonitor by inject()
    private val uiMemoryStore: UiMemoryStore by inject()
    private val terminalEngine: TerminalEngine by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        performanceMonitor.attachToWindow(window)
        latestIntent.value = intent
        val hasSavedInstanceState = savedInstanceState != null
        setContent {
            ZephyrRootApp(
                latestIntent = latestIntent,
                performanceMonitor = performanceMonitor,
                uiMemoryStore = uiMemoryStore,
                terminalEngine = terminalEngine,
                hasSavedInstanceState = hasSavedInstanceState
            ) {
                latestIntent.value = null
            }
        }
    }

    override fun onResume() {
        super.onResume()
        performanceMonitor.setActiveTracking(true)
    }

    override fun onPause() {
        uiMemoryStore.persistNowAsync()
        performanceMonitor.setActiveTracking(false)
        super.onPause()
    }

    override fun onStop() {
        uiMemoryStore.persistNowAsync()
        super.onStop()
    }

    override fun onDestroy() {
        performanceMonitor.release()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        latestIntent.value = intent
    }
}

internal enum class RootDestination(
    val route: String,
    val label: String,
    val icon: AppIcon,
    val requiredCapabilityId: String? = null
) {
    LIBRARY("library", "Biblioteca", AppIcon.LIBRARY_MUSIC),
    EXPLORER("explorer", "Archivos", AppIcon.FOLDER_OPEN, CapabilityIds.FILE_EXPLORER),
    EQUALIZER("equalizer", "EQ", AppIcon.EQUALIZER),
    ASSISTANT("assistant", "Asistente", AppIcon.ASSISTANT, CapabilityIds.AI_ASSISTANT),
    DJ("dj", "DJ", AppIcon.DJ, CapabilityIds.LAB_DJ_MODE),
    TERMINAL("terminal", "Terminal", AppIcon.TERMINAL, CapabilityIds.TERMINAL_SHELL),
    SETTINGS("settings", "Ajustes", AppIcon.SETTINGS)
}

@Composable
private fun ZephyrRootApp(
    latestIntent: StateFlow<Intent?>,
    performanceMonitor: ZephyrPerformanceMonitor? = null,
    uiMemoryStore: UiMemoryStore,
    terminalEngine: TerminalEngine? = null,
    hasSavedInstanceState: Boolean = false,
    onIntentConsumed: () -> Unit
) {
    val settingsViewModel: SettingsViewModel = koinViewModel()
    val libraryViewModel: LibraryViewModel = koinViewModel()
    val fileExplorerViewModel: FileExplorerViewModel = koinViewModel()
    val playerViewModel: PlayerViewModel = koinViewModel()
    val equalizerViewModel: EqualizerViewModel = koinViewModel()
    val terminalViewModel: TerminalViewModel = koinViewModel()
    val djViewModel: DjViewModel = koinViewModel()
    val aiAssistantViewModel: AiAssistantViewModel = koinViewModel()

    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val settingsLoaded by settingsViewModel.settingsLoaded.collectAsStateWithLifecycle()
    val activeIconPack by settingsViewModel.activeIconPack.collectAsStateWithLifecycle()
    val capabilities by settingsViewModel.capabilities.collectAsStateWithLifecycle()
    val appUpdateUiState by settingsViewModel.appUpdateUiState.collectAsStateWithLifecycle()
    val experienceSwitchResult by settingsViewModel.experienceSwitchResult.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val albumPalette by playerViewModel.albumPalette.collectAsStateWithLifecycle()
    val playbackMeta by playerViewModel.playbackMetaState.collectAsStateWithLifecycle()
    val castUiState by playerViewModel.castUiState.collectAsStateWithLifecycle()
    val hpState by playerViewModel.hearingProtectionState.collectAsStateWithLifecycle()
    val pendingIntent by latestIntent.collectAsStateWithLifecycle()

    var currentDest by rememberSaveable { mutableStateOf(RootDestination.LIBRARY) }
    val rootBackStack = rememberSaveable(saver = RootBackStack.Saver) { RootBackStack() }
    val backCoordinator = remember { BackCoordinator() }
    var lastTransitionDir by remember { mutableIntStateOf(1) }
    var rootBackPreviewProgress by remember { mutableFloatStateOf(0f) }
    var lastExitBackPressMs by remember { mutableLongStateOf(0L) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var nowPlayingLaunchMode by rememberSaveable { mutableStateOf(NowPlayingLaunchMode.PLAYER) }
    var nowPlayingLaunchTrigger by rememberSaveable { mutableIntStateOf(0) }
    var libraryRequestedTab by rememberSaveable { mutableStateOf<LibraryTab?>(null) }
    var libraryTabTrigger by rememberSaveable { mutableIntStateOf(0) }
    var activeLibraryTab by rememberSaveable { mutableStateOf(LibraryTab.SONGS) }
    var activeLastFmPage by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsRequestedCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsRequestedCategoryTrigger by rememberSaveable { mutableIntStateOf(0) }
    var showCastSheetInRoot by rememberSaveable { mutableStateOf(false) }
    var showRootCapOverrideDialog by remember { mutableStateOf(false) }
    var rootCapOverrideError by remember { mutableStateOf<String?>(null) }
    var activePlaybackFailure by remember { mutableStateOf<PlaybackFailureNotice?>(null) }
    var activePlayabilityPrompt by remember { mutableStateOf<PlayabilityAttemptPrompt?>(null) }
    val rootContext = LocalContext.current

    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val navigateToRoot: (RootDestination, Boolean, Boolean) -> Unit = remember(rootBackStack) {
        { target: RootDestination, isBack: Boolean, clearHistory: Boolean ->
            activeLastFmPage = null
            showNowPlaying = false
            rootBackPreviewProgress = 0f
            if (clearHistory) {
                rootBackStack.clear()
                lastTransitionDir = -1
            } else if (!isBack && target != currentDest) {
                rootBackStack.push(previousRoute = currentDest.route, targetRoute = target.route)
                lastTransitionDir = 1
            } else if (isBack) {
                lastTransitionDir = -1
            }
            currentDest = target
        }
    }

    val density = LocalDensity.current
    val rootView = LocalView.current
    val isImeVisible = WindowInsets.isImeVisible
    LaunchedEffect(isImeVisible) {
        ViewCompat.requestApplyInsets(rootView)
    }
    var miniPlayerMeasuredHeightPx by remember { mutableIntStateOf(0) }
    val isEmbeddedNowPlayingTabActive = activeLibraryTab == LibraryTab.NOW_PLAYING
    val hideMiniPlayer = showNowPlaying ||
        isImeVisible ||
        (currentDest == RootDestination.LIBRARY && isEmbeddedNowPlayingTabActive)
    LaunchedEffect(isImeVisible, hideMiniPlayer) {
        if (isImeVisible || hideMiniPlayer) {
            miniPlayerMeasuredHeightPx = 0
        }
    }

    var memoryHydrated by remember { mutableStateOf(false) }
    var coldStartRestored by rememberSaveable { mutableStateOf(hasSavedInstanceState) }

    LaunchedEffect(settingsLoaded) {
        if (!settingsLoaded || memoryHydrated) return@LaunchedEffect
        uiMemoryStore.configure(
            mode = settings.uiMemoryMode,
            ttlHours = settings.uiMemoryTtlHours,
            startDestination = settings.appStartDestination
        )
        uiMemoryStore.hydrateFromDiskIfNeeded()
        memoryHydrated = true
    }

    LaunchedEffect(settingsLoaded, settings.uiMemoryMode, settings.uiMemoryTtlHours, settings.appStartDestination) {
        if (!settingsLoaded) return@LaunchedEffect
        uiMemoryStore.configure(
            mode = settings.uiMemoryMode,
            ttlHours = settings.uiMemoryTtlHours,
            startDestination = settings.appStartDestination
        )
    }

    val visibleDestinations = remember(capabilities) {
        val snap = capabilities ?: return@remember emptyList()
        RootDestination.entries.filter { dest ->
            dest.requiredCapabilityId == null || snap.isEnabled(dest.requiredCapabilityId)
        }
    }

    LaunchedEffect(memoryHydrated, coldStartRestored, capabilities?.hasSelectedExperience, visibleDestinations, pendingIntent) {
        if (!memoryHydrated || coldStartRestored) return@LaunchedEffect
        val caps = capabilities ?: return@LaunchedEffect
        if (!caps.hasSelectedExperience || visibleDestinations.isEmpty()) return@LaunchedEffect
        val action = pendingIntent?.action
        val isLauncherEntry = action == null || action == Intent.ACTION_MAIN
        if (isLauncherEntry && uiMemoryStore.shouldRestoreOnColdStart()) {
            val savedRoute = uiMemoryStore.getCurrentRoute()
            val targetDest = visibleDestinations.find { it.route == savedRoute }
            if (targetDest != null) {
                currentDest = targetDest
            }
        }
        coldStartRestored = true
    }

    LaunchedEffect(currentDest, memoryHydrated, coldStartRestored) {
        if (memoryHydrated && coldStartRestored) {
            uiMemoryStore.setCurrentRoute(currentDest.route)
            uiMemoryStore.persistNowAsync()
        }
    }

    LaunchedEffect(visibleDestinations) {
        if (visibleDestinations.isNotEmpty() && currentDest !in visibleDestinations) {
            navigateToRoot(RootDestination.SETTINGS, true, false)
        }
    }

    val performRootBack: () -> String = {
        val poppedRoute = rootBackStack.pop()
        val poppedDest = poppedRoute?.let { route ->
            RootDestination.entries.find { it.route == route && (visibleDestinations.isEmpty() || it in visibleDestinations) }
        }
        when {
            poppedDest != null -> {
                navigateToRoot(poppedDest, true, false)
                "Volviendo a ${poppedDest.label}."
            }
            currentDest != RootDestination.LIBRARY -> {
                navigateToRoot(RootDestination.LIBRARY, true, false)
                "Volviendo a Biblioteca."
            }
            else -> "Ya estás en Biblioteca sin historial previo."
        }
    }

    val latestPerformRootBack by rememberUpdatedState(performRootBack)
    val latestNavigateToRoot by rememberUpdatedState(navigateToRoot)
    val latestCurrentDest by rememberUpdatedState(currentDest)

    DisposableEffect(terminalEngine, rootBackStack) {
        terminalEngine?.setRootNavBridge(object : RootNavBridge {
            override fun goBack(): String = latestPerformRootBack()
            override fun goHome(): String {
                latestNavigateToRoot(RootDestination.LIBRARY, true, true)
                return "Navegando a Biblioteca (historial limpiado)."
            }
            override fun historyReport(): String {
                val items = rootBackStack.entries()
                return if (items.isEmpty()) {
                    "Actual: ${latestCurrentDest.label} (${latestCurrentDest.route}) | Historial vacío."
                } else {
                    val labels = items.joinToString(" → ") { route ->
                        RootDestination.entries.find { it.route == route }?.label ?: route
                    }
                    "Historial (${items.size}/${RootBackStack.MAX_ENTRIES}): $labels → [${latestCurrentDest.label}]"
                }
            }
            override fun clearHistory(): String {
                rootBackStack.clear()
                return "Historial de secciones limpiado."
            }
        })
        onDispose {
            terminalEngine?.setRootNavBridge(null)
        }
    }

    LaunchedEffect(pendingIntent, capabilities) {
        val caps = capabilities ?: return@LaunchedEffect
        if (!caps.hasSelectedExperience) return@LaunchedEffect
        val action = pendingIntent?.action ?: return@LaunchedEffect
        when (action) {
            ZephyrShortcutManager.ACTION_SHORTCUT_EQUALIZER -> {
                navigateToRoot(RootDestination.EQUALIZER, false, false)
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_TERMINAL -> {
                if (caps.isEnabled(CapabilityIds.TERMINAL_SHELL)) {
                    navigateToRoot(RootDestination.TERMINAL, false, false)
                } else {
                    snackbarHostState.showSnackbar("Activa el modo Experimental y en BETA en Ajustes para usar la Terminal.")
                }
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_SEARCH -> {
                navigateToRoot(RootDestination.LIBRARY, false, false)
                libraryViewModel.setSearchQuery("")
                snackbarHostState.showSnackbar("Escribe tu búsqueda en la biblioteca.")
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_SHUFFLE_ALL -> {
                libraryViewModel.shuffleAll()
                nowPlayingLaunchMode = NowPlayingLaunchMode.PLAYER
                nowPlayingLaunchTrigger++
                showNowPlaying = true
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_PLAY_PLAYLIST -> {
                val plId = pendingIntent?.getLongExtra(ZephyrShortcutManager.EXTRA_PLAYLIST_ID, -1L) ?: -1L
                if (plId > 0L) {
                    playerViewModel.playPlaylistById(plId)
                    nowPlayingLaunchMode = NowPlayingLaunchMode.PLAYER
                    nowPlayingLaunchTrigger++
                    showNowPlaying = true
                }
            }
            ZephyrShortcutManager.ACTION_OPEN_NOW_PLAYING -> {
                nowPlayingLaunchMode = NowPlayingLaunchMode.PLAYER
                nowPlayingLaunchTrigger++
                showNowPlaying = true
            }
            AppUpdateWorker.ACTION_SHOW_UPDATE_PROMPT -> {
                settingsViewModel.openUpdatePromptDialog()
            }
        }
        onIntentConsumed()
    }

    LaunchedEffect(capabilities?.hasSelectedExperience, settings.appUpdate.consentAnswered) {
        if (capabilities?.hasSelectedExperience == true) {
            settingsViewModel.evaluateUpdatesOnLaunch()
        }
    }

    LaunchedEffect(experienceSwitchResult) {
        experienceSwitchResult?.let { result ->
            snackbarHostState.showSnackbar(result.message)
        }
    }

    LaunchedEffect(Unit) {
        playerViewModel.playbackEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        playerViewModel.playbackFailureNotices.collect { notice ->
            activePlaybackFailure = notice
        }
    }
    LaunchedEffect(Unit) {
        playerViewModel.playabilityPromptRequests.collect { prompt ->
            activePlayabilityPrompt = prompt
        }
    }
    LaunchedEffect(Unit) {
        playerViewModel.dspAutoBypassNotices.collect { msg ->
            val result = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = "Reactivar DSP",
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                playerViewModel.reactivateDspAfterError()
            }
        }
    }
    LaunchedEffect(Unit) {
        playerViewModel.deviceEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        playerViewModel.castEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        playerViewModel.hearingProtectionEvents.collect { msg ->
            if (msg.startsWith("Límite de protección activo") && !showNowPlaying) {
                val res = snackbarHostState.showSnackbar(
                    message = msg,
                    actionLabel = "Permitir 10 min",
                    withDismissAction = true,
                    duration = SnackbarDuration.Long
                )
                if (res == SnackbarResult.ActionPerformed) {
                    rootCapOverrideError = null
                    showRootCapOverrideDialog = true
                }
            } else {
                snackbarHostState.showSnackbar(msg)
            }
        }
    }
    LaunchedEffect(Unit) {
        playerViewModel.editorFeedback.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        libraryViewModel.statusMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }
    LaunchedEffect(Unit) {
        libraryViewModel.hideUndoPrompts.collect { prompt ->
            val result = snackbarHostState.showSnackbar(
                message = prompt.message,
                actionLabel = "Deshacer",
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                libraryViewModel.undoHideSongs(prompt)
            }
        }
    }
    LaunchedEffect(Unit) {
        djViewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val terminalImportFontsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            settingsViewModel.importLocalFonts(uris)
        }
    }
    LaunchedEffect(settingsViewModel.fontSafImportRequests) {
        settingsViewModel.fontSafImportRequests?.collect {
            terminalImportFontsLauncher.launch(
                arrayOf("font/*", "application/x-font-ttf", "application/vnd.ms-opentype", "*/*")
            )
        }
    }

    val autoDowngradeLevel by remember(performanceMonitor) {
        (performanceMonitor?.snapshot ?: MutableStateFlow(com.example.performance.PerformanceTelemetrySnapshot()))
            .map { it.autoDowngradedEffectsLevel }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    LaunchedEffect(settings.zephyrLab.perfMonitorEnabled, settings.zephyrLab.performanceMode, performanceMonitor) {
        performanceMonitor?.setMonitoring(
            hudEnabled = settings.zephyrLab.perfMonitorEnabled,
            mode = settings.zephyrLab.performanceMode
        )
    }

    LaunchedEffect(currentDest, showNowPlaying, activeLastFmPage, activeLibraryTab, drawerState.isOpen, performanceMonitor) {
        val route = when {
            drawerState.isOpen -> "drawer"
            showNowPlaying -> "now_playing"
            activeLastFmPage != null -> "lastfm/$activeLastFmPage"
            currentDest == RootDestination.LIBRARY -> "library/${activeLibraryTab.key}"
            else -> currentDest.route
        }
        performanceMonitor?.setRouteState(route)
    }

    LaunchedEffect(performanceMonitor) {
        performanceMonitor?.events?.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    RequestAudioAndNotificationPermissions()

    ZephyrTheme(
        settings = settings,
        albumAccentColor = albumAccentColor,
        albumPalette = albumPalette,
        capabilities = capabilities,
        activeIconPack = activeIconPack,
        performanceAutoDowngradeLevel = autoDowngradeLevel
    ) {
        val prevDestForBar = remember(rootBackStack.size, rootBackStack.peek(), currentDest) {
            val peeked = rootBackStack.peek()
            RootDestination.entries.find { it.route == peeked } ?: RootDestination.LIBRARY
        }
        val sectionNavState = remember(currentDest, prevDestForBar) {
            SectionNavigationState(
                showBackButton = currentDest != RootDestination.LIBRARY,
                previousSectionLabel = prevDestForBar.label,
                onBack = { performRootBack() },
                onGoHome = { navigateToRoot(RootDestination.LIBRARY, true, true) }
            )
        }

        CompositionLocalProvider(
            LocalUiMemoryStore provides uiMemoryStore,
            LocalBackCoordinator provides backCoordinator,
            LocalSectionNavigation provides sectionNavState
        ) {
        val resolvedCaps = capabilities
        val animLevel = LocalAnimationLevel.current
        val effectsLevel = LocalEffectsLevel.current
        val orbMotion = LocalOrbMotion.current
        val hapticsEnabled = LocalHapticsEnabled.current
        val haptic = LocalHapticFeedback.current
        val saveableStateHolder = rememberSaveableStateHolder()

        RegisterBackConsumer(
            key = "root_drawer",
            priority = BackPriority.DRAWER,
            enabled = drawerState.isOpen && !showNowPlaying
        ) { scope.launch { drawerState.close() } }
        RegisterBackConsumer(
            key = "root_now_playing",
            priority = BackPriority.NOW_PLAYING,
            enabled = showNowPlaying
        ) { showNowPlaying = false }
        RegisterBackConsumer(
            key = "root_lastfm_overlay",
            priority = BackPriority.LASTFM_OVERLAY,
            enabled = activeLastFmPage != null && !showNowPlaying
        ) { activeLastFmPage = null }
        RegisterBackConsumer(
            key = "root_cast_sheet",
            priority = BackPriority.SHEET_DIALOG_MENU,
            enabled = showCastSheetInRoot && !showNowPlaying
        ) { showCastSheetInRoot = false }
        RegisterBackConsumer(
            key = "root_cast_compat_dialog",
            priority = BackPriority.SHEET_DIALOG_MENU,
            enabled = !showNowPlaying && castUiState.compatibilityPrompt != null
        ) { playerViewModel.dismissCastCompatibility() }

        when {
            resolvedCaps == null -> {
                Surface(modifier = Modifier.fillMaxSize()) {}
            }

            !resolvedCaps.hasSelectedExperience -> {
                ExperienceOnboardingScreen(
                    onConfirmExperience = { chosenMode ->
                        settingsViewModel.completeInitialExperience(chosenMode)
                    }
                )
            }

            else -> {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = !showNowPlaying && activeLastFmPage == null,
                    drawerContent = {
                        ZephyrNavigationDrawerSheet(
                            playbackMeta = playbackMeta,
                            currentDest = currentDest,
                            activeLibraryTab = activeLibraryTab,
                            activeLastFmPage = activeLastFmPage,
                            showNowPlaying = showNowPlaying,
                            capabilities = resolvedCaps,
                            showLastFmLinks = resolvedCaps.isEnabled(CapabilityIds.LASTFM_SERVICES) && settings.lastFm.enabled,
                            onSelectDestination = { dest ->
                                scope.launch { drawerState.close() }
                                navigateToRoot(dest, false, false)
                                if (dest == RootDestination.LIBRARY &&
                                    (activeLibraryTab == LibraryTab.PLAYLISTS || activeLibraryTab == LibraryTab.NOW_PLAYING)
                                ) {
                                    libraryRequestedTab = LibraryTab.SONGS
                                    libraryTabTrigger++
                                }
                            },
                            onOpenPlaylists = {
                                scope.launch { drawerState.close() }
                                navigateToRoot(RootDestination.LIBRARY, false, false)
                                libraryRequestedTab = LibraryTab.PLAYLISTS
                                libraryTabTrigger++
                            },
                            onOpenNowPlaying = { mode ->
                                scope.launch { drawerState.close() }
                                nowPlayingLaunchMode = mode
                                nowPlayingLaunchTrigger++
                                showNowPlaying = true
                            },
                            onOpenLastFmActivity = {
                                scope.launch { drawerState.close() }
                                showNowPlaying = false
                                activeLastFmPage = "activity"
                            },
                            onOpenLastFmDiscover = {
                                scope.launch { drawerState.close() }
                                showNowPlaying = false
                                activeLastFmPage = "discover"
                            }
                        )
                    }
                ) {
                    SharedTransitionLayout {
                        val openDrawerAction: () -> Unit = {
                            scope.launch { drawerState.open() }
                        }
                        val rootHazeState = rememberHazeState()
                        val navGlassPolicy = currentZephyrGlassPolicy(ZephyrGlassSurfaceType.BAR)
                        val layoutDirection = LocalLayoutDirection.current

                        val isExperimentalMode = capabilities?.mode?.includes(ExperienceMode.EXPERIMENTAL) == true
                        val showInsetsDebugOverlay = settings.zephyrLab.debugInsetsOverlayEnabled && isExperimentalMode
                        val insetsDebugState = remember(showInsetsDebugOverlay) {
                            if (showInsetsDebugOverlay) InsetsDebugState() else null
                        }

                        ProvideZephyrGlassHazeDefaults(hazeState = rootHazeState) {
                            CompositionLocalProvider(
                                com.example.ui.theme.LocalSuppressGlassBlur provides drawerState.isAnimationRunning,
                                LocalInsetsDebugState provides insetsDebugState
                            ) {
                            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                val isWideScreen = maxWidth >= 600.dp

                                Scaffold(
                                    contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
                                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                                    bottomBar = {
                                        if (!isWideScreen && !isImeVisible) {
                                            DisposableEffect(Unit) {
                                                onDispose { miniPlayerMeasuredHeightPx = 0 }
                                            }
                                            Column(modifier = Modifier.navigationBarsPadding()) {
                                                MiniPlayerTransitionHost(
                                                    visible = !hideMiniPlayer && playbackMeta.currentSong != null,
                                                    playbackMeta = playbackMeta,
                                                    positionMsFlow = playerViewModel.playbackPositionMs,
                                                    animLevel = animLevel,
                                                    sharedTransitionScope = this@SharedTransitionLayout,
                                                    onHeightChanged = { miniPlayerMeasuredHeightPx = it },
                                                    onOpenNowPlaying = {
                                                        nowPlayingLaunchMode = NowPlayingLaunchMode.PLAYER
                                                        nowPlayingLaunchTrigger++
                                                        showNowPlaying = true
                                                    },
                                                    onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                                    onNext = { playerViewModel.next() },
                                                    onPrevious = { playerViewModel.previous() },
                                                    castButton = {
                                                        CastRouteIconButton(
                                                            castState = castUiState,
                                                            onClick = { showCastSheetInRoot = true },
                                                            testTagName = "mini_player_cast_button"
                                                        )
                                                    }
                                                )
                                                AnimatedVisibility(
                                                    visible = settings.showBottomNavBar && !showNowPlaying,
                                                    enter = fadeIn(tween(180)),
                                                    exit = fadeOut(tween(150))
                                                ) {
                                                    val navGlassActive = navGlassPolicy.isGlassVisualEnabled
                                                    NavigationBar(
                                                        containerColor = if (navGlassActive) {
                                                            Color.Transparent
                                                        } else {
                                                            MaterialTheme.colorScheme.surfaceContainer
                                                        },
                                                        tonalElevation = if (navGlassActive) 0.dp else 4.dp,
                                                        modifier = Modifier.zephyrGlassSurface(
                                                            hazeState = rootHazeState,
                                                            surfaceType = ZephyrGlassSurfaceType.BAR,
                                                            tintColor = MaterialTheme.colorScheme.surfaceContainer,
                                                            fallbackColor = MaterialTheme.colorScheme.surfaceContainer,
                                                            borderWidth = 0.6.dp,
                                                            progressive = HazeProgressive.verticalGradient(
                                                                startIntensity = 0.85f,
                                                                endIntensity = 1f
                                                            )
                                                        )
                                                    ) {
                                                        visibleDestinations.forEach { dest ->
                                                            val selected = dest == currentDest
                                                            NavigationBarItem(
                                                                selected = selected,
                                                                onClick = {
                                                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    navigateToRoot(dest, false, false)
                                                                },
                                                                colors = NavigationBarItemDefaults.colors(
                                                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                    selectedTextColor = MaterialTheme.colorScheme.onSurface
                                                                ),
                                                                icon = {
                                                                    AppVectorIcon(
                                                                        icon = dest.icon,
                                                                        contentDescription = dest.label
                                                                    )
                                                                },
                                                                label = {
                                                                    Text(
                                                                        text = dest.label,
                                                                        maxLines = 1,
                                                                        softWrap = false,
                                                                        overflow = TextOverflow.Ellipsis
                                                                    )
                                                                },
                                                                modifier = Modifier.testTag("nav_${dest.route}")
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                ) { innerPadding ->
                                    val innerBottomPadding = innerPadding.calculateBottomPadding()
                                    val imeVisibleState = rememberUpdatedState(isImeVisible)
                                    val isWideScreenState = rememberUpdatedState(isWideScreen)
                                    val innerBottomState = rememberUpdatedState(innerBottomPadding)
                                    val wideMiniReserveState = rememberUpdatedState(
                                        if (!hideMiniPlayer && playbackMeta.currentSong != null) {
                                            val measuredDp = with(density) { miniPlayerMeasuredHeightPx.toDp() }
                                            if (measuredDp > 0.dp) measuredDp + 20.dp else 96.dp
                                        } else {
                                            0.dp
                                        }
                                    )
                                    val bottomOverlayPadding by remember {
                                        derivedStateOf {
                                            when {
                                                imeVisibleState.value -> 0.dp
                                                isWideScreenState.value -> wideMiniReserveState.value
                                                else -> innerBottomState.value
                                            }
                                        }
                                    }

                                    if (insetsDebugState != null) {
                                        val imeBottomPx = WindowInsets.ime.getBottom(density)
                                        val navBottomPx = WindowInsets.navigationBars.getBottom(density)
                                        insetsDebugState.isImeVisible = isImeVisible
                                        insetsDebugState.imeBottomDp = with(density) { imeBottomPx.toDp().value }
                                        insetsDebugState.navBarBottomDp = with(density) { navBottomPx.toDp().value }
                                        insetsDebugState.scaffoldInnerBottomDp = innerBottomPadding.value
                                        insetsDebugState.bottomOverlayPaddingDp = bottomOverlayPadding.value
                                        insetsDebugState.miniPlayerHeightDp = if (isImeVisible || hideMiniPlayer) {
                                            0f
                                        } else {
                                            with(density) { miniPlayerMeasuredHeightPx.toDp().value }
                                        }
                                    }

                                    CompositionLocalProvider(LocalBottomOverlayPadding provides bottomOverlayPadding) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(
                                                    start = innerPadding.calculateStartPadding(layoutDirection),
                                                    top = innerPadding.calculateTopPadding(),
                                                    end = innerPadding.calculateEndPadding(layoutDirection),
                                                    bottom = if (isWideScreen && !isImeVisible) innerBottomPadding else 0.dp
                                                )
                                        ) {
                                            if (isWideScreen && !showNowPlaying) {
                                                NavigationRail(modifier = Modifier.fillMaxHeight()) {
                                                    visibleDestinations.forEach { dest ->
                                                        val selected = dest == currentDest
                                                        NavigationRailItem(
                                                            selected = selected,
                                                            onClick = {
                                                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                navigateToRoot(dest, false, false)
                                                            },
                                                            icon = {
                                                                AppVectorIcon(
                                                                    icon = dest.icon,
                                                                    contentDescription = dest.label
                                                                )
                                                            },
                                                            label = { Text(dest.label) }
                                                        )
                                                    }
                                                }
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxSize()
                                            ) {
                                                val sectionMotionEnabled = animLevel != AnimationLevel.OFF &&
                                                    effectsLevel != EffectsLevel.MIN &&
                                                    effectsLevel != EffectsLevel.OFF &&
                                                    orbMotion != OrbMotion.OFF &&
                                                    settings.sectionTransitionMode != SectionTransitionMode.NONE
                                                val shiftPx = with(density) { 12.dp.roundToPx() }
                                                val backShiftPx = with(density) { 16.dp.toPx() }
                                                val previewTargetDest = if (currentDest != RootDestination.LIBRARY) {
                                                    prevDestForBar
                                                } else null

                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .hazeSource(state = rootHazeState, zIndex = 0f)
                                                ) {
                                                    if (sectionMotionEnabled && rootBackPreviewProgress > 0.01f && previewTargetDest != null) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(MaterialTheme.colorScheme.background)
                                                                .graphicsLayer {
                                                                    alpha = (0.35f + 0.65f * rootBackPreviewProgress).coerceIn(0f, 1f)
                                                                    scaleX = 0.96f + 0.04f * rootBackPreviewProgress
                                                                    scaleY = 0.96f + 0.04f * rootBackPreviewProgress
                                                                }
                                                        ) {
                                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                                AppVectorIcon(
                                                                    icon = previewTargetDest.icon,
                                                                    contentDescription = null,
                                                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                                                    size = 42.dp
                                                                )
                                                                Spacer(modifier = Modifier.height(6.dp))
                                                                Text(
                                                                    text = previewTargetDest.label,
                                                                    style = MaterialTheme.typography.titleMedium,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                            }
                                                        }
                                                    }

                                                    AnimatedContent(
                                                        targetState = currentDest,
                                                        transitionSpec = {
                                                            if (!sectionMotionEnabled) {
                                                                EnterTransition.None togetherWith ExitTransition.None
                                                            } else if (settings.sectionTransitionMode == SectionTransitionMode.SLIDE) {
                                                                val dir = lastTransitionDir
                                                                (slideInHorizontally(tween(210)) { full -> dir * (full / 4) } +
                                                                    fadeIn(tween(180))) togetherWith
                                                                    (slideOutHorizontally(tween(180)) { full -> -dir * (full / 5) } +
                                                                        fadeOut(tween(150)))
                                                            } else {
                                                                val dir = lastTransitionDir
                                                                (fadeIn(tween(200)) +
                                                                    slideInHorizontally(tween(200)) { dir * shiftPx }) togetherWith
                                                                    (fadeOut(tween(180)) +
                                                                        slideOutHorizontally(tween(180)) { -dir * shiftPx })
                                                            }
                                                        },
                                                        label = "root_section_transition",
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .graphicsLayer {
                                                                if (sectionMotionEnabled && rootBackPreviewProgress > 0f) {
                                                                    val p = rootBackPreviewProgress.coerceIn(0f, 1f)
                                                                    val scale = 1f - (0.06f * p)
                                                                    scaleX = scale
                                                                    scaleY = scale
                                                                    alpha = 1f - (0.15f * p)
                                                                    translationX = p * backShiftPx
                                                                }
                                                            }
                                                    ) { targetDest ->
                                                        CompositionLocalProvider(
                                                            com.example.ui.theme.LocalSuppressGlassBlur provides (
                                                                drawerState.isAnimationRunning ||
                                                                    transition.isRunning ||
                                                                    rootBackPreviewProgress > 0f
                                                                )
                                                        ) {
                                                            saveableStateHolder.SaveableStateProvider(targetDest.route) {
                                                                when (targetDest) {
                                                                    RootDestination.LIBRARY -> LibraryScreen(
                                                                        libraryViewModel = libraryViewModel,
                                                                        playerViewModel = playerViewModel,
                                                                        settingsViewModel = settingsViewModel,
                                                                        onOpenEqualizer = { navigateToRoot(RootDestination.EQUALIZER, false, false) },
                                                                        onOpenAssistant = { navigateToRoot(RootDestination.ASSISTANT, false, false) },
                                                                        onActiveTabChanged = { tab ->
                                                                            activeLibraryTab = tab
                                                                        },
                                                                        onOpenDrawer = openDrawerAction,
                                                                        requestedTab = libraryRequestedTab,
                                                                        requestedTabTrigger = libraryTabTrigger,
                                                                        onRequestedTabConsumed = { libraryRequestedTab = null },
                                                                        onRouteChanged = { subRoute ->
                                                                            if (!showNowPlaying && !drawerState.isOpen && activeLastFmPage == null && currentDest == RootDestination.LIBRARY) {
                                                                                performanceMonitor?.setRouteState(subRoute)
                                                                            }
                                                                        }
                                                                    )
                                                                    RootDestination.EXPLORER -> FileExplorerScreen(
                                                                        viewModel = fileExplorerViewModel,
                                                                        onOpenDrawer = openDrawerAction
                                                                    )
                                                                    RootDestination.EQUALIZER -> EqualizerScreen(
                                                                        equalizerViewModel = equalizerViewModel,
                                                                        onOpenDrawer = openDrawerAction
                                                                    )
                                                                    RootDestination.ASSISTANT -> com.example.ui.screens.AiAssistantScreen(
                                                                        viewModel = aiAssistantViewModel,
                                                                        onOpenDrawer = openDrawerAction,
                                                                        onOpenSettings = {
                                                                            settingsRequestedCategoryId = "services"
                                                                            settingsRequestedCategoryTrigger++
                                                                            navigateToRoot(RootDestination.SETTINGS, false, false)
                                                                        }
                                                                    )
                                                                    RootDestination.DJ -> DjConsoleScreen(
                                                                        djViewModel = djViewModel,
                                                                        settingsViewModel = settingsViewModel,
                                                                        onOpenDrawer = openDrawerAction
                                                                    )
                                                                    RootDestination.TERMINAL -> TerminalScreen(
                                                                        terminalViewModel = terminalViewModel,
                                                                        onAcknowledgeBetaWarning = {
                                                                            settingsViewModel.acknowledgeBetaWarning(CapabilityIds.TERMINAL_SHELL)
                                                                        },
                                                                        onOpenDrawer = openDrawerAction,
                                                                        modifier = Modifier.fillMaxSize()
                                                                    )
                                                                    RootDestination.SETTINGS -> SettingsScreen(
                                                                        settingsViewModel = settingsViewModel,
                                                                        playerViewModel = playerViewModel,
                                                                        onOpenDrawer = openDrawerAction,
                                                                        onOpenLastFmActivity = { activeLastFmPage = "activity" },
                                                                        onOpenLastFmDiscover = { activeLastFmPage = "discover" },
                                                                        onOpenDjConsole = { navigateToRoot(RootDestination.DJ, false, false) },
                                                                        initialCategoryId = settingsRequestedCategoryId,
                                                                        initialCategoryTrigger = settingsRequestedCategoryTrigger,
                                                                        onInitialCategoryConsumed = { settingsRequestedCategoryId = null },
                                                                        onRouteChanged = { subRoute ->
                                                                            if (!showNowPlaying && !drawerState.isOpen && activeLastFmPage == null && currentDest == RootDestination.SETTINGS) {
                                                                                performanceMonitor?.setRouteState(subRoute)
                                                                            }
                                                                        }
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }

                                                if (isWideScreen) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomCenter)
                                                            .padding(horizontal = 24.dp, vertical = 10.dp)
                                                    ) {
                                                        MiniPlayerTransitionHost(
                                                            visible = !hideMiniPlayer && playbackMeta.currentSong != null,
                                                            playbackMeta = playbackMeta,
                                                            positionMsFlow = playerViewModel.playbackPositionMs,
                                                            animLevel = animLevel,
                                                            sharedTransitionScope = this@SharedTransitionLayout,
                                                            onHeightChanged = { miniPlayerMeasuredHeightPx = it },
                                                            onOpenNowPlaying = {
                                                                nowPlayingLaunchMode = NowPlayingLaunchMode.PLAYER
                                                                nowPlayingLaunchTrigger++
                                                                showNowPlaying = true
                                                            },
                                                            onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                                            onNext = { playerViewModel.next() },
                                                            onPrevious = { playerViewModel.previous() },
                                                            castButton = {
                                                                CastRouteIconButton(
                                                                    castState = castUiState,
                                                                    onClick = { showCastSheetInRoot = true },
                                                                    testTagName = "mini_player_wide_cast_button"
                                                                )
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (insetsDebugState != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .statusBarsPadding()
                                            .padding(top = 6.dp, start = 8.dp)
                                    ) {
                                        InsetsDebugOverlay(
                                            state = insetsDebugState,
                                            modifier = Modifier.align(Alignment.TopStart)
                                        )
                                    }
                                }

                            AnimatedVisibility(
                                visible = activeLastFmPage != null && !showNowPlaying,
                                enter = fadeIn(tween(180)),
                                exit = fadeOut(tween(150))
                            ) {
                                Scaffold(
                                    contentWindowInsets = WindowInsets.safeDrawing,
                                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
                                ) { lfmPadding ->
                                    when (activeLastFmPage) {
                                        "activity" -> LastFmActivityScreen(
                                            settingsViewModel = settingsViewModel,
                                            onBack = { activeLastFmPage = null },
                                            modifier = Modifier.padding(lfmPadding)
                                        )
                                        "discover" -> LastFmDiscoverScreen(
                                            settingsViewModel = settingsViewModel,
                                            libraryViewModel = libraryViewModel,
                                            playerViewModel = playerViewModel,
                                            onBack = { activeLastFmPage = null },
                                            modifier = Modifier.padding(lfmPadding)
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = showNowPlaying,
                                enter = when (animLevel) {
                                    AnimationLevel.OFF -> fadeIn(snap())
                                    AnimationLevel.REDUCED -> fadeIn(tween(140))
                                    AnimationLevel.NORMAL -> slideInVertically(tween(180)) { it / 4 } + fadeIn(tween(160))
                                },
                                exit = when (animLevel) {
                                    AnimationLevel.OFF -> fadeOut(snap())
                                    AnimationLevel.REDUCED -> fadeOut(tween(120))
                                    AnimationLevel.NORMAL -> slideOutVertically(tween(160)) { it / 3 } + fadeOut(tween(140))
                                }
                            ) {
                                CompositionLocalProvider(
                                    com.example.ui.theme.LocalSuppressGlassBlur provides transition.isRunning
                                ) {
                                    Scaffold(
                                        contentWindowInsets = WindowInsets.safeDrawing,
                                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
                                    ) { npPadding ->
                                        NowPlayingScreen(
                                            playerViewModel = playerViewModel,
                                            settingsViewModel = settingsViewModel,
                                            onClose = { showNowPlaying = false },
                                            onOpenEqualizer = {
                                                navigateToRoot(RootDestination.EQUALIZER, false, false)
                                            },
                                            modifier = Modifier.padding(npPadding),
                                            launchMode = nowPlayingLaunchMode,
                                            launchTrigger = nowPlayingLaunchTrigger,
                                            sharedTransitionScope = this@SharedTransitionLayout,
                                            animatedVisibilityScope = this@AnimatedVisibility
                                        )
                                    }
                                }
                            }
                            }
                            }
                        }

                        if (showCastSheetInRoot && !showNowPlaying) {
                            CastDevicePickerSheet(
                                castState = castUiState,
                                onRefreshDevices = { playerViewModel.refreshCastDevices() },
                                onSelectDevice = { playerViewModel.connectToCastDevice(it) },
                                onDisconnect = { playerViewModel.disconnectCast() },
                                onVolumeChange = { playerViewModel.setCastVolume(it) },
                                onToggleMute = { playerViewModel.toggleCastMute() },
                                onRetryConnection = { playerViewModel.retryCastConnection() },
                                onDismiss = { showCastSheetInRoot = false }
                            )
                        }

                        if (!showNowPlaying) {
                            castUiState.compatibilityPrompt?.let { prompt ->
                                CastCompatibilityDialog(
                                    prompt = prompt,
                                    onTranscodeBeta = {
                                        playerViewModel.resolveCastCompatibility(transcodeWithBeta = true, skipIncompatible = false)
                                    },
                                    onSkipIncompatible = {
                                        playerViewModel.resolveCastCompatibility(transcodeWithBeta = false, skipIncompatible = true)
                                    },
                                    onCancel = { playerViewModel.dismissCastCompatibility() }
                                )
                            }
                        }

                        // Prioridad raíz: solo se activa cuando ningún consumidor superior (diálogos, drawer, NowPlaying, Last.fm, subpantallas internas) está activo.
                        val rootBackEnabled = !backCoordinator.hasActiveConsumerAbove(BackPriority.ROOT_STACK)
                        PredictiveBackHandler(enabled = rootBackEnabled) { progress ->
                            try {
                                progress.collect { backEvent ->
                                    if (currentDest != RootDestination.LIBRARY || !rootBackStack.isEmpty) {
                                        rootBackPreviewProgress = backEvent.progress
                                    }
                                }
                                rootBackPreviewProgress = 0f
                                if (!rootBackStack.isEmpty || currentDest != RootDestination.LIBRARY) {
                                    performRootBack()
                                } else {
                                    val nowMs = System.currentTimeMillis()
                                    if (settings.backToExitMode == BackToExitMode.SINGLE_TAP ||
                                        nowMs - lastExitBackPressMs < 2_000L
                                    ) {
                                        (rootContext as? Activity)?.finish()
                                    } else {
                                        lastExitBackPressMs = nowMs
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                message = "Presiona de nuevo para salir",
                                                duration = SnackbarDuration.Short
                                            )
                                        }
                                    }
                                }
                            } catch (e: CancellationException) {
                                rootBackPreviewProgress = 0f
                                throw e
                            }
                        }

                        // Registrado al final del contenido para que Atrás cierre primero el cajón incluso sobre subpantallas.
                        PredictiveBackHandler(enabled = drawerState.isOpen && !showNowPlaying) { progress ->
                            try {
                                progress.collect { }
                                drawerState.close()
                            } catch (e: CancellationException) {
                                throw e
                            }
                        }
                    }
                }
            }
        }

        val showingLicenseGate = settings.showLicenseOnFirstLaunch && !settings.hasAcceptedLicense
        if (showingLicenseGate) {
            FirstLaunchLicenseDialog(
                onAccept = { settingsViewModel.acceptAppLicense() }
            )
        } else if (capabilities?.hasSelectedExperience == true && appUpdateUiState.shouldShowConsentDialog) {
            UpdateConsentDialog(
                onAllow = { settingsViewModel.answerUpdateConsent(allow = true) },
                onDecline = { settingsViewModel.answerUpdateConsent(allow = false) }
            )
        } else if (capabilities?.hasSelectedExperience == true && appUpdateUiState.shouldShowPromptDialog) {
            appUpdateUiState.availableManifest?.let { updateManifest ->
                AppUpdateAvailableDialog(
                    manifest = updateManifest,
                    installedVersionCode = appUpdateUiState.installedVersionCode,
                    installedVersionName = appUpdateUiState.installedVersionName,
                    isMandatory = appUpdateUiState.isMandatory,
                    canAdvancedMode = capabilities?.mode?.includes(ExperienceMode.ADVANCED) == true,
                    downloadState = appUpdateUiState.downloadState,
                    onSnoozeTomorrow = { settingsViewModel.snoozeUpdateUntilTomorrow() },
                    onSkipVersion = { settingsViewModel.skipUpdateVersion(updateManifest.versionCode) },
                    onDismissTemporarily = { settingsViewModel.dismissUpdatePromptTemporarily() },
                    onStartInAppDownload = { settingsViewModel.startInAppApkDownload(updateManifest) },
                    onCancelInAppDownload = { settingsViewModel.cancelInAppApkDownload() },
                    onInstallApk = { apkPath -> settingsViewModel.launchSystemInstaller(apkPath) },
                    onOpenInstallPermissionSettings = {
                        settingsViewModel.buildUnknownSourcesSettingsIntent()?.let { intent ->
                            runCatching { rootContext.startActivity(intent) }
                        }
                    },
                    onRefreshInstallPermission = { settingsViewModel.refreshInstallPermissionAndProceed() }
                )
            }
        }

        if (showRootCapOverrideDialog && !showNowPlaying) {
            val prompt = hpState.pendingCapPrompt ?: CapLimitPrompt(
                deviceType = hpState.activeDeviceType,
                capPercent = hpState.activeCapPercent,
                attemptedPercent = (hpState.activeCapPercent + 10).coerceAtMost(100),
                timestampMs = System.currentTimeMillis()
            )
            CapLimitConfirmationDialog(
                prompt = prompt,
                isPinProtected = hpState.settings.isPinConfigured,
                errorMessage = rootCapOverrideError,
                onConfirmTenMinutes = { pinAttempt ->
                    playerViewModel.confirmTenMinuteOverride(pinAttempt = pinAttempt) { res ->
                        if (res.success) {
                            showRootCapOverrideDialog = false
                            rootCapOverrideError = null
                        } else {
                            rootCapOverrideError = res.message
                        }
                    }
                },
                onDismiss = {
                    showRootCapOverrideDialog = false
                    rootCapOverrideError = null
                    playerViewModel.dismissHearingCapPrompt()
                }
            )
        }

        hpState.pendingExposureAlert?.let { alert ->
            ExposureAlertDialog(
                alert = alert,
                onMuteToday = { playerViewModel.muteHearingAlertsToday() },
                onDismiss = { playerViewModel.dismissHearingExposureAlert() }
            )
        }

        activePlaybackFailure?.let { failure ->
            AlertDialog(
                onDismissRequest = { activePlaybackFailure = null },
                title = {
                    Text(
                        text = "Error de reproducción",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = failure.songTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = failure.summaryMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = "Códec: ${failure.codec}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "MIME: ${failure.mimeType}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "Perfil: ${failure.profile}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "Código Media3: ${failure.media3ErrorCode} (${failure.media3ErrorName})",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "Decodificador: ${failure.decoderPreference}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val clipboard = rootContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("MuZicBit Diagnóstico", failure.diagnosticText)
                            )
                            activePlaybackFailure = null
                            scope.launch {
                                snackbarHostState.showSnackbar("Diagnóstico copiado al portapapeles.")
                            }
                        },
                        modifier = Modifier.testTag("copy_playback_diagnostic_button")
                    ) {
                        Text("Copiar diagnóstico")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { activePlaybackFailure = null },
                        modifier = Modifier.testTag("dismiss_playback_diagnostic_button")
                    ) {
                        Text("Cerrar")
                    }
                }
            )
        }

        activePlayabilityPrompt?.let { prompt ->
            AlertDialog(
                onDismissRequest = { activePlayabilityPrompt = null },
                title = {
                    Text(
                        text = "Pista marcada como no reproducible",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = prompt.song.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = prompt.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Text(
                            text = "¿Quieres intentar reproducirla de todos modos? Si la reproducción inicia correctamente, la marca se quitará automáticamente.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            playerViewModel.confirmPlayMarkedSong(prompt)
                            activePlayabilityPrompt = null
                        },
                        modifier = Modifier.testTag("try_play_marked_anyway_button")
                    ) {
                        Text("Intentar de todos modos")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { activePlayabilityPrompt = null },
                        modifier = Modifier.testTag("cancel_play_marked_button")
                    ) {
                        Text("Cancelar")
                    }
                }
            )
        }

        if (settings.zephyrLab.perfMonitorEnabled && performanceMonitor != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 6.dp, end = 8.dp)
            ) {
                PerfHudOverlay(
                    performanceMonitor = performanceMonitor,
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
        }
        }
    }
}

@Composable
private fun PerfHudOverlay(
    performanceMonitor: ZephyrPerformanceMonitor,
    modifier: Modifier = Modifier
) {
    val snap by performanceMonitor.snapshot.collectAsStateWithLifecycle()
    val perfLabel = when (snap.mode) {
        PerformanceMode.AUTO -> "AUTO"
        PerformanceMode.MAX -> "MAX"
        PerformanceMode.BALANCED -> "BAL"
        PerformanceMode.LOW -> "LOW"
    }
    val statusColor = when {
        snap.fps >= 55 -> MaterialTheme.colorScheme.primary
        snap.fps >= 42 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.88f),
        shape = MaterialTheme.shapes.small,
        tonalElevation = 4.dp,
        modifier = modifier.testTag("perf_hud_overlay")
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = "${snap.fps} FPS",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = statusColor
            )
            Text(
                text = String.format(java.util.Locale.US, "%.1f ms", snap.avgFrameMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "J:${snap.jankFrames}",
                style = MaterialTheme.typography.labelSmall,
                color = if (snap.recentJankCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
            val capSuffix = snap.autoDowngradedEffectsLevel?.let { "->${it.key.uppercase()}" }.orEmpty()
            Text(
                text = "$perfLabel$capSuffix",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
private fun MiniPlayerTransitionHost(
    visible: Boolean,
    playbackMeta: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    animLevel: AnimationLevel,
    sharedTransitionScope: SharedTransitionScope,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onHeightChanged: ((Int) -> Unit)? = null,
    castButton: (@Composable () -> Unit)? = null
) {
    AnimatedVisibility(
        visible = visible,
        enter = when (animLevel) {
            AnimationLevel.OFF -> fadeIn(snap())
            AnimationLevel.REDUCED -> fadeIn(tween(140))
            AnimationLevel.NORMAL -> fadeIn(tween(220))
        },
        exit = when (animLevel) {
            AnimationLevel.OFF -> fadeOut(snap())
            AnimationLevel.REDUCED -> fadeOut(tween(120))
            AnimationLevel.NORMAL -> fadeOut(tween(200))
        }
    ) {
        if (onHeightChanged != null) {
            DisposableEffect(Unit) {
                onDispose { onHeightChanged(0) }
            }
        }
        val currentSong = playbackMeta.currentSong
        val artworkMod = if (currentSong != null && animLevel != AnimationLevel.OFF) {
            with(sharedTransitionScope) {
                Modifier.sharedElement(
                    state = rememberSharedContentState(key = "now_playing_artwork_${currentSong.uri}"),
                    animatedVisibilityScope = this@AnimatedVisibility,
                    boundsTransform = { _, _ ->
                        spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                    }
                )
            }
        } else Modifier

        PersistentMiniPlayer(
            playbackState = playbackMeta,
            onOpenNowPlaying = onOpenNowPlaying,
            onTogglePlayPause = onTogglePlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            positionMsFlow = positionMsFlow,
            artworkModifier = artworkMod,
            castButton = castButton,
            modifier = if (onHeightChanged != null) {
                Modifier.onSizeChanged { onHeightChanged(it.height) }
            } else {
                Modifier
            }
        )
    }
}

@Composable
internal fun ZephyrNavigationDrawerSheet(
    playbackMeta: PlaybackUiState,
    currentDest: RootDestination,
    activeLibraryTab: LibraryTab,
    activeLastFmPage: String?,
    showNowPlaying: Boolean,
    capabilities: CapabilitySnapshot,
    showLastFmLinks: Boolean,
    onSelectDestination: (RootDestination) -> Unit,
    onOpenPlaylists: () -> Unit,
    onOpenNowPlaying: (NowPlayingLaunchMode) -> Unit,
    onOpenLastFmActivity: () -> Unit,
    onOpenLastFmDiscover: () -> Unit
) {
    val currentSong = playbackMeta.currentSong
    val inRootContent = !showNowPlaying && activeLastFmPage == null
    val isLibrarySelected = inRootContent &&
        currentDest == RootDestination.LIBRARY &&
        activeLibraryTab != LibraryTab.PLAYLISTS &&
        activeLibraryTab != LibraryTab.NOW_PLAYING
    val isPlaylistsSelected = inRootContent &&
        currentDest == RootDestination.LIBRARY &&
        activeLibraryTab == LibraryTab.PLAYLISTS
    val isNowPlayingSelected = showNowPlaying ||
        (activeLastFmPage == null && currentDest == RootDestination.LIBRARY && activeLibraryTab == LibraryTab.NOW_PLAYING)

    ModalDrawerSheet(
        modifier = Modifier
            .width(300.dp)
            .testTag("navigation_drawer_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            // Cabecera del Drawer con pista actual o estado Hi-Res
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onOpenNowPlaying(NowPlayingLaunchMode.PLAYER) }
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                if (currentSong != null) {
                    SongArtwork(
                        audioUri = currentSong.uri,
                        contentDescription = "Portada en menú",
                        size = 54.dp,
                        seed = "${currentSong.album}|${currentSong.artist}|${currentSong.title}"
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            AppVectorIcon(
                                icon = AppIcon.MUSIC_NOTE,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentSong?.title ?: "MuZicBit",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = currentSong?.artist ?: "Motor 32-bit Float • Hi-Res",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Acceso rápido destacado a Biblioteca en la parte superior del menú
            Surface(
                color = if (isLibrarySelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                },
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clickable { onSelectDestination(RootDestination.LIBRARY) }
                    .testTag("drawer_library")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    AppVectorIcon(
                        icon = AppIcon.LIBRARY_MUSIC,
                        contentDescription = null,
                        tint = if (isLibrarySelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Biblioteca",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isLibrarySelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        )
                        Text(
                            text = "Acceso rápido principal",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLibrarySelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                            }
                        )
                    }
                    if (!isLibrarySelected) {
                        AppVectorIcon(
                            icon = AppIcon.ARROW_BACK,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                            size = 18.dp
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            NavigationDrawerItem(
                label = { Text("Reproduciendo ahora") },
                selected = isNowPlayingSelected,
                onClick = { onOpenNowPlaying(NowPlayingLaunchMode.PLAYER) },
                icon = { AppVectorIcon(AppIcon.PLAY_CIRCLE, contentDescription = null) },
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .testTag("drawer_now_playing")
            )
            NavigationDrawerItem(
                label = { Text("Cola (${playbackMeta.queue.size})") },
                selected = false,
                onClick = { onOpenNowPlaying(NowPlayingLaunchMode.QUEUE) },
                icon = { AppVectorIcon(AppIcon.QUEUE, contentDescription = null) },
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .testTag("drawer_queue")
            )
            NavigationDrawerItem(
                label = { Text("Playlists") },
                selected = isPlaylistsSelected,
                onClick = onOpenPlaylists,
                icon = { AppVectorIcon(AppIcon.PLAYLIST_PLAY, contentDescription = null) },
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .testTag("drawer_playlists")
            )
            NavigationDrawerItem(
                label = { Text("Ecualizador") },
                selected = inRootContent && currentDest == RootDestination.EQUALIZER,
                onClick = { onSelectDestination(RootDestination.EQUALIZER) },
                icon = { AppVectorIcon(AppIcon.EQUALIZER, contentDescription = null) },
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .testTag("drawer_equalizer")
            )
            NavigationDrawerItem(
                label = { Text("Letras") },
                selected = false,
                onClick = { onOpenNowPlaying(NowPlayingLaunchMode.LYRICS) },
                icon = { AppVectorIcon(AppIcon.LYRICS, contentDescription = null) },
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .testTag("drawer_lyrics")
            )

            if (capabilities.isEnabled(CapabilityIds.FILE_EXPLORER)) {
                NavigationDrawerItem(
                    label = { Text("Archivos") },
                    selected = inRootContent && currentDest == RootDestination.EXPLORER,
                    onClick = { onSelectDestination(RootDestination.EXPLORER) },
                    icon = { AppVectorIcon(AppIcon.FOLDER_OPEN, contentDescription = null) },
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .testTag("drawer_explorer")
                )
            }

            if (capabilities.isEnabled(CapabilityIds.AI_ASSISTANT)) {
                NavigationDrawerItem(
                    label = { Text("Asistente") },
                    selected = inRootContent && currentDest == RootDestination.ASSISTANT,
                    onClick = { onSelectDestination(RootDestination.ASSISTANT) },
                    icon = { AppVectorIcon(AppIcon.ASSISTANT, contentDescription = null) },
                    badge = { StabilityBadge(FeatureStability.BETA) },
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .testTag("drawer_assistant")
                )
            }

            if (capabilities.isEnabled(CapabilityIds.LAB_DJ_MODE)) {
                NavigationDrawerItem(
                    label = { Text("Consola DJ (BETA)") },
                    selected = inRootContent && currentDest == RootDestination.DJ,
                    onClick = { onSelectDestination(RootDestination.DJ) },
                    icon = { AppVectorIcon(AppIcon.DJ, contentDescription = null) },
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .testTag("drawer_dj")
                )
            }

            if (capabilities.isEnabled(CapabilityIds.TERMINAL_SHELL)) {
                NavigationDrawerItem(
                    label = { Text("Terminal") },
                    selected = inRootContent && currentDest == RootDestination.TERMINAL,
                    onClick = { onSelectDestination(RootDestination.TERMINAL) },
                    icon = { AppVectorIcon(AppIcon.TERMINAL, contentDescription = null) },
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .testTag("drawer_terminal")
                )
            }

            if (showLastFmLinks) {
                NavigationDrawerItem(
                    label = { Text("Tu actividad Last.fm") },
                    selected = !showNowPlaying && activeLastFmPage == "activity",
                    onClick = onOpenLastFmActivity,
                    icon = { AppVectorIcon(AppIcon.BAR_CHART, contentDescription = null) },
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .testTag("drawer_lastfm_activity")
                )
                NavigationDrawerItem(
                    label = { Text("Descubrir similares") },
                    selected = !showNowPlaying && activeLastFmPage == "discover",
                    onClick = onOpenLastFmDiscover,
                    icon = { AppVectorIcon(AppIcon.EXPLORE, contentDescription = null) },
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .testTag("drawer_lastfm_discover")
                )
            }

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

            NavigationDrawerItem(
                label = { Text("Ajustes") },
                selected = inRootContent && currentDest == RootDestination.SETTINGS,
                onClick = { onSelectDestination(RootDestination.SETTINGS) },
                icon = { AppVectorIcon(AppIcon.SETTINGS, contentDescription = null) },
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .testTag("drawer_settings")
            )
        }
    }
}

@Composable
private fun RequestAudioAndNotificationPermissions() {
    val context = LocalContext.current
    val requiredPermissions = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    LaunchedEffect(Unit) {
        val missing = requiredPermissions.filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            launcher.launch(missing.toTypedArray())
        }
    }
}

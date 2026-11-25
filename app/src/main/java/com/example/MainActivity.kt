package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.experience.CapabilityIds
import com.example.model.LibraryTab
import com.example.shortcut.ZephyrShortcutManager
import com.example.ui.components.PersistentMiniPlayer
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.ExperienceOnboardingScreen
import com.example.ui.screens.FileExplorerScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.ZephyrTheme
import com.example.ui.viewmodel.EqualizerViewModel
import com.example.ui.viewmodel.FileExplorerViewModel
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.TerminalViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.koin.androidx.compose.koinViewModel

/**
 * Actividad principal de Zephyr / MuZicBit.
 * Implementa Edge-to-Edge, selector de experiencia inicial, permisos offline,
 * atajos de app, diseño adaptativo y navegación gobernada por capacidades.
 */
class MainActivity : ComponentActivity() {
    private val latestIntent = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        latestIntent.value = intent
        setContent {
            ZephyrRootApp(latestIntent = latestIntent) {
                latestIntent.value = null
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        latestIntent.value = intent
    }
}

private enum class RootDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val requiredCapabilityId: String? = null
) {
    LIBRARY("library", "Biblioteca", Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic),
    EXPLORER("explorer", "Archivos", Icons.Filled.FolderOpen, Icons.Outlined.FolderOpen, CapabilityIds.FILE_EXPLORER),
    EQUALIZER("equalizer", "EQ", Icons.Filled.Equalizer, Icons.Outlined.Equalizer),
    TERMINAL("terminal", "Terminal", Icons.Filled.Terminal, Icons.Outlined.Terminal, CapabilityIds.TERMINAL_SHELL),
    SETTINGS("settings", "Ajustes", Icons.Filled.Settings, Icons.Outlined.Settings)
}

@Composable
private fun ZephyrRootApp(
    latestIntent: StateFlow<Intent?>,
    onIntentConsumed: () -> Unit
) {
    val settingsViewModel: SettingsViewModel = koinViewModel()
    val libraryViewModel: LibraryViewModel = koinViewModel()
    val fileExplorerViewModel: FileExplorerViewModel = koinViewModel()
    val playerViewModel: PlayerViewModel = koinViewModel()
    val equalizerViewModel: EqualizerViewModel = koinViewModel()
    val terminalViewModel: TerminalViewModel = koinViewModel()

    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val capabilities by settingsViewModel.capabilities.collectAsStateWithLifecycle()
    val experienceSwitchResult by settingsViewModel.experienceSwitchResult.collectAsStateWithLifecycle()
    val albumAccentColor by playerViewModel.albumAccentColor.collectAsStateWithLifecycle()
    val albumPalette by playerViewModel.albumPalette.collectAsStateWithLifecycle()
    val playbackState by playerViewModel.playbackState.collectAsStateWithLifecycle()
    val pendingIntent by latestIntent.collectAsStateWithLifecycle()

    var currentDest by rememberSaveable { mutableStateOf(RootDestination.LIBRARY) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var isEmbeddedNowPlayingTabActive by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val hideMiniPlayer = showNowPlaying ||
        (currentDest == RootDestination.LIBRARY && isEmbeddedNowPlayingTabActive)

    val visibleDestinations = remember(capabilities) {
        val snap = capabilities ?: return@remember emptyList()
        RootDestination.entries.filter { dest ->
            dest.requiredCapabilityId == null || snap.isEnabled(dest.requiredCapabilityId)
        }
    }

    LaunchedEffect(visibleDestinations) {
        if (visibleDestinations.isNotEmpty() && currentDest !in visibleDestinations) {
            currentDest = RootDestination.SETTINGS
        }
    }

    LaunchedEffect(pendingIntent, capabilities) {
        val caps = capabilities ?: return@LaunchedEffect
        if (!caps.hasSelectedExperience) return@LaunchedEffect
        val action = pendingIntent?.action ?: return@LaunchedEffect
        when (action) {
            ZephyrShortcutManager.ACTION_SHORTCUT_EQUALIZER -> {
                showNowPlaying = false
                currentDest = RootDestination.EQUALIZER
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_TERMINAL -> {
                if (caps.isEnabled(CapabilityIds.TERMINAL_SHELL)) {
                    showNowPlaying = false
                    currentDest = RootDestination.TERMINAL
                } else {
                    snackbarHostState.showSnackbar("Activa el modo Experimental y en BETA en Ajustes para usar la Terminal.")
                }
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_SEARCH -> {
                showNowPlaying = false
                currentDest = RootDestination.LIBRARY
                libraryViewModel.setSearchQuery("")
                snackbarHostState.showSnackbar("Escribe tu búsqueda en la biblioteca.")
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_SHUFFLE_ALL -> {
                libraryViewModel.shuffleAll()
                showNowPlaying = true
            }
            ZephyrShortcutManager.ACTION_SHORTCUT_PLAY_PLAYLIST -> {
                val plId = pendingIntent?.getLongExtra(ZephyrShortcutManager.EXTRA_PLAYLIST_ID, -1L) ?: -1L
                if (plId > 0L) {
                    playerViewModel.playPlaylistById(plId)
                    showNowPlaying = true
                }
            }
            ZephyrShortcutManager.ACTION_OPEN_NOW_PLAYING -> {
                showNowPlaying = true
            }
        }
        onIntentConsumed()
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
        playerViewModel.deviceEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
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

    RequestAudioAndNotificationPermissions()

    ZephyrTheme(
        settings = settings,
        albumAccentColor = albumAccentColor,
        albumPalette = albumPalette,
        capabilities = capabilities
    ) {
        val resolvedCaps = capabilities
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
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isWideScreen = maxWidth >= 600.dp

                    Scaffold(
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        bottomBar = {
                            if (!isWideScreen && !showNowPlaying) {
                                Column(modifier = Modifier.navigationBarsPadding()) {
                                    if (!hideMiniPlayer) {
                                        PersistentMiniPlayer(
                                            playbackState = playbackState,
                                            onOpenNowPlaying = { showNowPlaying = true },
                                            onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                            onNext = { playerViewModel.next() },
                                            onPrevious = { playerViewModel.previous() }
                                        )
                                    }
                                    NavigationBar {
                                        visibleDestinations.forEach { dest ->
                                            val selected = dest == currentDest
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { currentDest = dest },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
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
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (isWideScreen && !showNowPlaying) {
                                NavigationRail(modifier = Modifier.fillMaxHeight()) {
                                    visibleDestinations.forEach { dest ->
                                        val selected = dest == currentDest
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { currentDest = dest },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = dest.label
                                                )
                                            },
                                            label = { Text(dest.label) }
                                        )
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                when (currentDest) {
                                    RootDestination.LIBRARY -> LibraryScreen(
                                        libraryViewModel = libraryViewModel,
                                        playerViewModel = playerViewModel,
                                        settingsViewModel = settingsViewModel,
                                        onOpenEqualizer = { currentDest = RootDestination.EQUALIZER },
                                        onActiveTabChanged = { tab ->
                                            isEmbeddedNowPlayingTabActive = (tab == LibraryTab.NOW_PLAYING)
                                        }
                                    )
                                    RootDestination.EXPLORER -> FileExplorerScreen(
                                        viewModel = fileExplorerViewModel
                                    )
                                    RootDestination.EQUALIZER -> EqualizerScreen(
                                        equalizerViewModel = equalizerViewModel
                                    )
                                    RootDestination.TERMINAL -> TerminalScreen(
                                        terminalViewModel = terminalViewModel,
                                        onAcknowledgeBetaWarning = {
                                            settingsViewModel.acknowledgeBetaWarning(CapabilityIds.TERMINAL_SHELL)
                                        }
                                    )
                                    RootDestination.SETTINGS -> SettingsScreen(
                                        settingsViewModel = settingsViewModel,
                                        playerViewModel = playerViewModel
                                    )
                                }

                                if (isWideScreen && !hideMiniPlayer) {
                                    PersistentMiniPlayer(
                                        playbackState = playbackState,
                                        onOpenNowPlaying = { showNowPlaying = true },
                                        onTogglePlayPause = { playerViewModel.togglePlayPause() },
                                        onNext = { playerViewModel.next() },
                                        onPrevious = { playerViewModel.previous() },
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(horizontal = 24.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Pantalla "Reproduciendo ahora" con BackHandler
                    AnimatedVisibility(
                        visible = showNowPlaying,
                        enter = slideInVertically { it },
                        exit = slideOutVertically { it }
                    ) {
                        BackHandler(enabled = showNowPlaying) {
                            showNowPlaying = false
                        }
                        Scaffold(
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
                        ) { npPadding ->
                            NowPlayingScreen(
                                playerViewModel = playerViewModel,
                                settingsViewModel = settingsViewModel,
                                onClose = { showNowPlaying = false },
                                onOpenEqualizer = {
                                    showNowPlaying = false
                                    currentDest = RootDestination.EQUALIZER
                                },
                                modifier = Modifier.padding(npPadding)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestAudioAndNotificationPermissions() {
    val context = LocalContext.current
    val requiredPermissions = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.READ_MEDIA_AUDIO)
            add(Manifest.permission.POST_NOTIFICATIONS)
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

// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.audio.PlaybackController
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceMode
import com.example.experience.ExperienceState
import com.example.model.LibraryTab
import com.example.model.PlaybackUiState
import com.example.model.UserSettings
import com.example.terminal.TerminalEngine
import com.example.ui.screens.AppearanceSettingsSubscreen
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.FileExplorerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ProvideZephyrGlassHazeDefaults
import com.example.ui.theme.ZephyrTheme
import com.example.ui.viewmodel.EqualizerViewModel
import com.example.ui.viewmodel.FileExplorerViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.TerminalViewModel
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class NavigationDrawerAndBottomBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun startAppKoin(): org.koin.core.Koin {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return GlobalContext.getOrNull() ?: startKoin {
            allowOverride(true)
            androidContext(context)
            modules(
                appModule,
                module {
                    single {
                        PlaybackController(
                            context = androidContext(),
                            equalizerProcessor = get(),
                            settingsRepository = get(),
                            libraryRepository = get(),
                            dspCoordinator = get(),
                            audioDeviceMonitor = get(),
                            logManager = get(),
                            lastFmRepository = get(),
                            castManager = get(),
                            hearingProtectionManager = get(),
                            autoConnectToService = false
                        )
                    }
                }
            )
        }.koin
    }

    @Test
    fun `showBottomNavBar defaults to false persists in DataStore and roundtrips in backup`(): Unit = runBlocking {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()

        try {
            assertFalse(UserSettings().showBottomNavBar)
            val initial = settingsRepo.settingsFlow.first()
            assertFalse(initial.showBottomNavBar)

            settingsRepo.setShowBottomNavBar(true)
            assertTrue(settingsRepo.settingsFlow.first().showBottomNavBar)

            val json = backupManager.exportBackupJson()
            assertTrue(json.contains("\"showBottomNavBar\": true"))

            settingsRepo.setShowBottomNavBar(false)
            assertFalse(settingsRepo.settingsFlow.first().showBottomNavBar)

            val restored = backupManager.importBackupJson(json)
            assertTrue(restored.success)
            assertTrue(settingsRepo.settingsFlow.first().showBottomNavBar)
        } finally {
            settingsRepo.setShowBottomNavBar(false)
        }
    }

    @Test
    fun `terminal ui bottombar command toggles setting and supports autocomplete`(): Unit = runBlocking {
        val koin = startAppKoin()
        val engine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val capManager: CapabilityManager = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)
            settingsRepo.setShowBottomNavBar(false)

            val rootHints = engine.getAutocompleteSuggestions("ui bot")
            assertTrue(rootHints.any { it.contains("bottombar") })
            val argHints = engine.getAutocompleteSuggestions("ui bottombar ")
            assertTrue(argHints.any { it.endsWith("on") })
            assertTrue(argHints.any { it.endsWith("off") })

            val onRes = engine.executeCommand("ui bottombar on")
            assertFalse(onRes.isError)
            assertTrue(settingsRepo.settingsFlow.first().showBottomNavBar)

            val offRes = engine.executeCommand("ui bottombar off")
            assertFalse(offRes.isError)
            assertFalse(settingsRepo.settingsFlow.first().showBottomNavBar)

            val invalidRes = engine.executeCommand("ui bottombar maybe")
            assertTrue(invalidRes.isError)
        } finally {
            settingsRepo.setShowBottomNavBar(false)
            capManager.resetForTesting()
        }
    }

    @Test
    fun `navigation drawer renders all destinations and highlights only active route`() {
        val snapshot = CapabilitySnapshot(
            experienceState = ExperienceState(
                hasSelectedExperience = true,
                mode = ExperienceMode.EXPERIMENTAL
            ),
            enabledCapabilityIds = setOf(
                CapabilityIds.FILE_EXPLORER,
                CapabilityIds.TERMINAL_SHELL,
                CapabilityIds.LAB_DJ_MODE
            )
        )

        var currentDest by mutableStateOf(RootDestination.LIBRARY)
        var activeTab by mutableStateOf(LibraryTab.SONGS)
        var showNowPlaying by mutableStateOf(false)
        var activeLastFmPage by mutableStateOf<String?>(null)

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(), capabilities = snapshot) {
                ZephyrNavigationDrawerSheet(
                    playbackMeta = PlaybackUiState(),
                    currentDest = currentDest,
                    activeLibraryTab = activeTab,
                    activeLastFmPage = activeLastFmPage,
                    showNowPlaying = showNowPlaying,
                    capabilities = snapshot,
                    showLastFmLinks = true,
                    onSelectDestination = { dest ->
                        activeLastFmPage = null
                        showNowPlaying = false
                        currentDest = dest
                        if (dest == RootDestination.LIBRARY) activeTab = LibraryTab.SONGS
                    },
                    onOpenPlaylists = {
                        activeLastFmPage = null
                        showNowPlaying = false
                        currentDest = RootDestination.LIBRARY
                        activeTab = LibraryTab.PLAYLISTS
                    },
                    onOpenNowPlaying = {
                        showNowPlaying = true
                    },
                    onOpenLastFmActivity = {
                        showNowPlaying = false
                        activeLastFmPage = "activity"
                    },
                    onOpenLastFmDiscover = {
                        showNowPlaying = false
                        activeLastFmPage = "discover"
                    }
                )
            }
        }
        composeRule.waitForIdle()

        val allTags = listOf(
            "drawer_library",
            "drawer_now_playing",
            "drawer_queue",
            "drawer_playlists",
            "drawer_equalizer",
            "drawer_lyrics",
            "drawer_explorer",
            "drawer_dj",
            "drawer_terminal",
            "drawer_lastfm_activity",
            "drawer_lastfm_discover",
            "drawer_settings"
        )
        allTags.forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }

        composeRule.onNodeWithTag("drawer_library").assertIsSelected()
        composeRule.onNodeWithTag("drawer_equalizer").assertIsNotSelected()

        composeRule.onNodeWithTag("drawer_equalizer").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_equalizer").assertIsSelected()
        composeRule.onNodeWithTag("drawer_library").assertIsNotSelected()

        composeRule.onNodeWithTag("drawer_explorer").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_explorer").assertIsSelected()
        composeRule.onNodeWithTag("drawer_equalizer").assertIsNotSelected()

        composeRule.onNodeWithTag("drawer_terminal").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_terminal").assertIsSelected()

        composeRule.onNodeWithTag("drawer_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_settings").assertIsSelected()

        composeRule.onNodeWithTag("drawer_playlists").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_playlists").assertIsSelected()
        composeRule.onNodeWithTag("drawer_library").assertIsNotSelected()

        composeRule.onNodeWithTag("drawer_now_playing").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_now_playing").assertIsSelected()
        composeRule.onNodeWithTag("drawer_playlists").assertIsNotSelected()
    }

    @Test
    fun `appearance settings toggles bottom nav bar visibility option`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()
        runBlocking {
            settingsRepo.setShowBottomNavBar(false)
            settingsRepo.setThinkingOrbsMode(com.example.model.ThinkingOrbsMode.OFF)
        }
        val deadline = System.currentTimeMillis() + 5_000L
        while (
            System.currentTimeMillis() < deadline &&
            (settingsViewModel.settings.value.showBottomNavBar ||
                settingsViewModel.settings.value.thinkingOrbsMode != com.example.model.ThinkingOrbsMode.OFF)
        ) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }

        try {
            composeRule.setContent {
                val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                ZephyrTheme(settings = settings) {
                    val hazeState = rememberHazeState()
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            AppearanceSettingsSubscreen(
                                settings = settings,
                                canFullCustom = false,
                                canCustomIconsAdvanced = false,
                                canAdvancedFonts = false,
                                activeIconPack = null,
                                installedIconPacks = emptyList(),
                                currentSong = null,
                                settingsViewModel = settingsViewModel,
                                onImportSvgFolder = {},
                                onImportIconJsonPack = {},
                                onExportIconJsonPack = {},
                                onImportLocalFonts = {},
                                onExportTypographyJson = {},
                                onImportTypographyJson = {}
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("bottom_bar_hidden_chip").performScrollTo().assertIsDisplayed().assertIsSelected()
            composeRule.onNodeWithTag("bottom_bar_visible_chip").performScrollTo().assertIsDisplayed().assertIsNotSelected()

            composeRule.onNodeWithTag("bottom_bar_visible_chip").performClick()
            composeRule.waitForIdle()
            val afterEnable = runBlocking { settingsRepo.settingsFlow.first { it.showBottomNavBar } }
            assertTrue(afterEnable.showBottomNavBar)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("bottom_bar_visible_chip").assertIsSelected()

            composeRule.onNodeWithTag("bottom_bar_hidden_chip").performClick()
            composeRule.waitForIdle()
            val afterDisable = runBlocking { settingsRepo.settingsFlow.first { !it.showBottomNavBar } }
            assertFalse(afterDisable.showBottomNavBar)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("bottom_bar_hidden_chip").assertIsSelected()
        } finally {
            runBlocking {
                settingsRepo.setShowBottomNavBar(false)
                settingsRepo.setThinkingOrbsMode(com.example.model.ThinkingOrbsMode.NORMAL)
            }
        }
    }

    @Test
    fun `main screens display top-left drawer menu button and invoke onOpenDrawer`() {
        val koin = startAppKoin()
        val capManager: CapabilityManager = koin.get()
        runBlocking {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)
        }
        val snapshot = CapabilitySnapshot(
            experienceState = ExperienceState(
                hasSelectedExperience = true,
                mode = ExperienceMode.EXPERIMENTAL
            ),
            enabledCapabilityIds = setOf(
                CapabilityIds.FILE_EXPLORER,
                CapabilityIds.TERMINAL_SHELL
            )
        )
        val fileExplorerViewModel: FileExplorerViewModel = koin.get()
        val equalizerViewModel: EqualizerViewModel = koin.get()
        val terminalViewModel: TerminalViewModel = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()
        val playerViewModel: PlayerViewModel = koin.get()

        try {
            var activeScreen by mutableStateOf("explorer")
            var drawerClicks = 0

            composeRule.setContent {
                ZephyrTheme(settings = UserSettings(), capabilities = snapshot) {
                    val hazeState = rememberHazeState()
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                            when (activeScreen) {
                                "explorer" -> FileExplorerScreen(
                                    viewModel = fileExplorerViewModel,
                                    onOpenDrawer = { drawerClicks++ }
                                )
                                "equalizer" -> EqualizerScreen(
                                    equalizerViewModel = equalizerViewModel,
                                    onOpenDrawer = { drawerClicks++ }
                                )
                                "terminal" -> TerminalScreen(
                                    terminalViewModel = terminalViewModel,
                                    onAcknowledgeBetaWarning = {},
                                    onOpenDrawer = { drawerClicks++ }
                                )
                                "settings" -> SettingsScreen(
                                    settingsViewModel = settingsViewModel,
                                    playerViewModel = playerViewModel,
                                    onOpenDrawer = { drawerClicks++ }
                                )
                            }
                        }
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("explorer_open_drawer_button").assertIsDisplayed().performClick()
            assertEquals(1, drawerClicks)

            activeScreen = "equalizer"
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("equalizer_open_drawer_button").assertIsDisplayed().performClick()
            assertEquals(2, drawerClicks)

            activeScreen = "terminal"
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("terminal_open_drawer_button").assertIsDisplayed().performClick()
            assertEquals(3, drawerClicks)

            activeScreen = "settings"
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_open_drawer_button").assertIsDisplayed().performClick()
            assertEquals(4, drawerClicks)
        } finally {
            runBlocking { capManager.resetForTesting() }
        }
    }

    @Test
    fun `back button closes open drawer before child subscreen back handler`() {
        var childBackCount = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        var drawerOpenState = true

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val drawerState = rememberDrawerState(initialValue = DrawerValue.Open)
            drawerOpenState = drawerState.isOpen
            var closeRequested by remember { mutableStateOf(false) }

            ZephyrTheme(settings = UserSettings()) {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        Text("Drawer")
                    }
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Simula un BackHandler de una subpantalla (p.ej. SettingsScreen o FileExplorerScreen)
                        BackHandler(enabled = !closeRequested) {
                            childBackCount++
                        }
                        Text("Subpantalla")
                        // Registrado al final del contenido exactamente como en MainActivity
                        BackHandler(enabled = drawerState.isOpen) {
                            closeRequested = true
                            drawerOpenState = false
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertTrue(drawerOpenState)
        composeRule.runOnUiThread {
            dispatcher?.onBackPressed()
        }
        composeRule.waitForIdle()
        assertFalse(drawerOpenState)
        assertEquals(0, childBackCount)
    }
}

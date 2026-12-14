// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.audio.PlaybackController
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.experience.CapabilitySnapshot
import com.example.experience.ExperienceMode
import com.example.experience.ExperienceState
import com.example.model.LibraryToolbarAction
import com.example.model.SortField
import com.example.model.ThinkingOrbsMode
import com.example.model.UserSettings
import com.example.terminal.TerminalEngine
import com.example.ui.screens.AppearanceSettingsSubscreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ProvideZephyrGlassHazeDefaults
import com.example.ui.theme.ZephyrTheme
import com.example.ui.viewmodel.LibraryViewModel
import com.example.ui.viewmodel.PlayerViewModel
import com.example.ui.viewmodel.SettingsViewModel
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
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class LibraryToolbarAndImeTest {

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

    private fun snapshotForMode(
        mode: ExperienceMode,
        aiEnabled: Boolean = mode == ExperienceMode.EXPERIMENTAL
    ): CapabilitySnapshot {
        val enabledIds = mutableSetOf(
            CapabilityIds.FOLDER_MANAGEMENT,
            CapabilityIds.METADATA_EDITOR,
            CapabilityIds.CUSTOMIZATION_FULL,
            CapabilityIds.AUDIO_TECHNICAL_INFO,
            CapabilityIds.RATINGS_CORE,
            CapabilityIds.RATINGS_ADVANCED
        )
        if (aiEnabled) {
            enabledIds += CapabilityIds.AI_ASSISTANT
        }
        return CapabilitySnapshot(
            experienceState = ExperienceState(hasSelectedExperience = true, mode = mode),
            enabledCapabilityIds = enabledIds
        )
    }

    @Test
    fun `LibraryScreen default top bar shows MuZicBit overflow menu with 6 actions and inline sort expansion`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val libraryViewModel: LibraryViewModel = koin.get()
        val playerViewModel: PlayerViewModel = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()

        runBlocking {
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
            settingsRepo.resetPinnedLibraryToolbarActions()
        }

        val caps = snapshotForMode(ExperienceMode.EXPERIMENTAL, aiEnabled = true)
        var assistantClicks = 0

        try {
            composeRule.setContent {
                val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                ZephyrTheme(settings = settings, capabilities = caps) {
                    val hazeState = rememberHazeState()
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                            LibraryScreen(
                                libraryViewModel = libraryViewModel,
                                playerViewModel = playerViewModel,
                                settingsViewModel = settingsViewModel,
                                onOpenAssistant = { assistantClicks++ },
                                onOpenDrawer = {}
                            )
                        }
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithText("MuZicBit").assertIsDisplayed()
            composeRule.onNodeWithTag("open_drawer_button").assertIsDisplayed()
            composeRule.onNodeWithTag("library_assistant_button").assertIsDisplayed()
            composeRule.onNodeWithTag("library_overflow_menu_button").assertIsDisplayed()

            // Default state has 0 pinned actions on the bar itself
            composeRule.onAllNodesWithTag("toggle_search_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("toggle_view_mode_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("sort_menu_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("open_stats_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("open_tools_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("add_folder_button").assertCountEquals(0)

            // Assistant button navigates to Assistant
            composeRule.onNodeWithTag("library_assistant_button").performClick()
            assertEquals(1, assistantClicks)

            // Open overflow menu -> all 6 actions appear
            composeRule.onNodeWithTag("library_overflow_menu_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("toggle_search_button").assertIsDisplayed()
            composeRule.onNodeWithTag("toggle_view_mode_button").assertIsDisplayed()
            composeRule.onNodeWithTag("sort_menu_button").assertIsDisplayed()
            composeRule.onNodeWithTag("open_stats_button").assertIsDisplayed()
            composeRule.onNodeWithTag("open_tools_button").assertIsDisplayed()
            composeRule.onNodeWithTag("add_folder_button").assertIsDisplayed()

            // Sort expands inline inside the same menu without dismissing it
            composeRule.onNodeWithTag("sort_menu_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("sort_field_title").assertIsDisplayed()
            composeRule.onNodeWithTag("sort_field_artist").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            assertEquals(SortField.ARTIST, libraryViewModel.sortField.value)
            composeRule.onAllNodesWithTag("sort_field_artist").assertCountEquals(0)
        } finally {
            runBlocking {
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
                settingsRepo.resetPinnedLibraryToolbarActions()
            }
        }
    }

    @Test
    fun `LibraryScreen hides assistant orb shortcut in SIMPLE and ADVANCED modes`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val libraryViewModel: LibraryViewModel = koin.get()
        val playerViewModel: PlayerViewModel = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()

        runBlocking {
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
            settingsRepo.resetPinnedLibraryToolbarActions()
        }

        var currentMode by androidx.compose.runtime.mutableStateOf(ExperienceMode.SIMPLE)

        try {
            composeRule.setContent {
                val caps = snapshotForMode(
                    mode = currentMode,
                    aiEnabled = currentMode == ExperienceMode.EXPERIMENTAL
                )
                ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF), capabilities = caps) {
                    val hazeState = rememberHazeState()
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                            LibraryScreen(
                                libraryViewModel = libraryViewModel,
                                playerViewModel = playerViewModel,
                                settingsViewModel = settingsViewModel,
                                onOpenAssistant = {},
                                onOpenDrawer = {}
                            )
                        }
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onAllNodesWithTag("library_assistant_button").assertCountEquals(0)

            currentMode = ExperienceMode.ADVANCED
            composeRule.waitForIdle()
            composeRule.onAllNodesWithTag("library_assistant_button").assertCountEquals(0)

            currentMode = ExperienceMode.EXPERIMENTAL
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("library_assistant_button").assertIsDisplayed()
        } finally {
            runBlocking {
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
            }
        }
    }

    @Test
    fun `pinned library toolbar actions cap at 2 persist via terminal and settings and keep unique testTags`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val capManager: CapabilityManager = koin.get()
        val engine: TerminalEngine = koin.get()
        val libraryViewModel: LibraryViewModel = koin.get()
        val playerViewModel: PlayerViewModel = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()

        try {
            runBlocking {
                capManager.resetForTesting()
                capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)

                // Pinning 3 via terminal keeps only MAX_PINNED (2)
                val pinRes = engine.executeCommand("ui toolbar pin search stats tools")
                assertFalse("ui toolbar pin failed: ${pinRes.message}", pinRes.isError)
                val afterPin = settingsRepo.settingsFlow.first {
                    it.pinnedLibraryToolbarActions.size == LibraryToolbarAction.MAX_PINNED
                }
                assertEquals(
                    listOf(LibraryToolbarAction.SEARCH, LibraryToolbarAction.STATS),
                    afterPin.pinnedLibraryToolbarActions
                )
            }

            val caps = snapshotForMode(ExperienceMode.EXPERIMENTAL, aiEnabled = true)
            composeRule.setContent {
                val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                ZephyrTheme(settings = settings, capabilities = caps) {
                    val hazeState = rememberHazeState()
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                            LibraryScreen(
                                libraryViewModel = libraryViewModel,
                                playerViewModel = playerViewModel,
                                settingsViewModel = settingsViewModel,
                                onOpenAssistant = {},
                                onOpenDrawer = {}
                            )
                        }
                    }
                }
            }

            composeRule.waitForIdle()
            // Pinned items are directly on the bar, and still only 1 node per testTag when menu opens
            composeRule.onNodeWithTag("toggle_search_button").assertIsDisplayed()
            composeRule.onNodeWithTag("open_stats_button").assertIsDisplayed()
            composeRule.onNodeWithTag("library_overflow_menu_button").performClick()
            composeRule.waitForIdle()
            composeRule.onAllNodesWithTag("toggle_search_button").assertCountEquals(1)
            composeRule.onAllNodesWithTag("open_stats_button").assertCountEquals(1)
            composeRule.onNodeWithTag("open_tools_button").assertIsDisplayed()

            runBlocking {
                val resetRes = engine.executeCommand("ui toolbar reset")
                assertFalse(resetRes.isError)
                val afterReset = settingsRepo.settingsFlow.first {
                    it.pinnedLibraryToolbarActions.isEmpty()
                }
                assertTrue(afterReset.pinnedLibraryToolbarActions.isEmpty())
            }
        } finally {
            runBlocking {
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
                settingsRepo.resetPinnedLibraryToolbarActions()
                capManager.resetForTesting()
            }
        }
    }

    @Test
    fun `AppearanceSettingsSubscreen toggles pinned library toolbar chips accurately`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()

        try {
            runBlocking {
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
                settingsRepo.resetPinnedLibraryToolbarActions()
            }

            composeRule.setContent {
                val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                ZephyrTheme(settings = settings) {
                    val hazeState = rememberHazeState()
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            AppearanceSettingsSubscreen(
                                settings = settings,
                                canFullCustom = true,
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
            composeRule.onNodeWithTag("library_toolbar_pin_none").performScrollTo().assertIsSelected()
            composeRule.onNodeWithTag("library_toolbar_pin_search").performScrollTo().assertIsNotSelected().performClick()
            composeRule.waitForIdle()

            val pinned = runBlocking {
                settingsRepo.settingsFlow.first { LibraryToolbarAction.SEARCH in it.pinnedLibraryToolbarActions }
            }
            assertEquals(listOf(LibraryToolbarAction.SEARCH), pinned.pinnedLibraryToolbarActions)
            composeRule.onNodeWithTag("library_toolbar_pin_search").assertIsSelected()
            composeRule.onNodeWithTag("library_toolbar_pin_none").assertIsNotSelected()

            composeRule.onNodeWithTag("library_toolbar_pin_none").performScrollTo().performClick()
            composeRule.waitForIdle()
            val reset = runBlocking {
                settingsRepo.settingsFlow.first { it.pinnedLibraryToolbarActions.isEmpty() }
            }
            assertTrue(reset.pinnedLibraryToolbarActions.isEmpty())
        } finally {
            runBlocking {
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
                settingsRepo.resetPinnedLibraryToolbarActions()
            }
        }
    }
}

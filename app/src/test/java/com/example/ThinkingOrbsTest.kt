// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiAssistantRepository
import com.example.audio.PlaybackController
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.AnimationLevel
import com.example.model.EffectsLevel
import com.example.model.LicenseCatalog
import com.example.model.ThinkingOrbsMode
import com.example.model.UserSettings
import com.example.terminal.TerminalEngine
import com.example.ui.orbs.LocalOrbMotion
import com.example.ui.orbs.OrbMotion
import com.example.ui.orbs.OrbState
import com.example.ui.orbs.OrbStatus
import com.example.ui.orbs.ThinkingOrb
import com.example.ui.orbs.ThinkingOrbsEngine
import com.example.ui.screens.AiAssistantScreen
import com.example.ui.screens.AppearanceSettingsSubscreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.screens.ThinkingOrbsLabScreen
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ProvideZephyrGlassHazeDefaults
import com.example.ui.theme.ZephyrTheme
import com.example.ui.theme.resolveEffectiveOrbMotion
import com.example.ui.viewmodel.AiAssistantViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.TerminalViewModel
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class ThinkingOrbsTest {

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
    fun `thinkingOrbsMode defaults to NORMAL persists in DataStore and roundtrips in backup`(): Unit = runBlocking {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()

        try {
            assertEquals(ThinkingOrbsMode.NORMAL, UserSettings().thinkingOrbsMode)
            assertFalse(UserSettings().thinkingOrbsModeExplicitlySet)
            assertEquals(ThinkingOrbsMode.NORMAL, settingsRepo.settingsFlow.first().thinkingOrbsMode)

            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.REDUCED)
            val updated = settingsRepo.settingsFlow.first()
            assertEquals(ThinkingOrbsMode.REDUCED, updated.thinkingOrbsMode)
            assertTrue(updated.thinkingOrbsModeExplicitlySet)

            val json = backupManager.exportBackupJson()
            assertTrue(json.contains("\"thinkingOrbsMode\":\"reduced\"") || json.contains("\"thinkingOrbsMode\": \"reduced\""))

            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
            assertEquals(ThinkingOrbsMode.OFF, settingsRepo.settingsFlow.first().thinkingOrbsMode)

            val imported = backupManager.importBackupJson(json)
            assertTrue(imported.success)
            assertEquals(ThinkingOrbsMode.REDUCED, settingsRepo.settingsFlow.first().thinkingOrbsMode)
        } finally {
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
        }
    }

    @Test
    fun `resolveEffectiveOrbMotion handles EffectsLevel overrides and explicit user mode`() {
        assertEquals(
            OrbMotion.NORMAL,
            resolveEffectiveOrbMotion(
                effectsLevel = EffectsLevel.MAX,
                animationLevel = AnimationLevel.NORMAL,
                userMode = ThinkingOrbsMode.NORMAL,
                explicitlySet = false
            )
        )

        assertEquals(
            OrbMotion.REDUCED,
            resolveEffectiveOrbMotion(
                effectsLevel = EffectsLevel.BALANCED,
                animationLevel = AnimationLevel.NORMAL,
                userMode = ThinkingOrbsMode.NORMAL,
                explicitlySet = false
            )
        )

        assertEquals(
            OrbMotion.NORMAL,
            resolveEffectiveOrbMotion(
                effectsLevel = EffectsLevel.BALANCED,
                animationLevel = AnimationLevel.NORMAL,
                userMode = ThinkingOrbsMode.NORMAL,
                explicitlySet = true
            )
        )

        assertEquals(
            OrbMotion.OFF,
            resolveEffectiveOrbMotion(
                effectsLevel = EffectsLevel.MIN,
                animationLevel = AnimationLevel.REDUCED,
                userMode = ThinkingOrbsMode.NORMAL,
                explicitlySet = true
            )
        )

        assertEquals(
            OrbMotion.OFF,
            resolveEffectiveOrbMotion(
                effectsLevel = EffectsLevel.OFF,
                animationLevel = AnimationLevel.OFF,
                userMode = ThinkingOrbsMode.NORMAL,
                explicitlySet = true
            )
        )

        assertEquals(
            OrbMotion.OFF,
            resolveEffectiveOrbMotion(
                effectsLevel = EffectsLevel.MAX,
                animationLevel = AnimationLevel.NORMAL,
                userMode = ThinkingOrbsMode.OFF,
                explicitlySet = true
            )
        )
    }

    @Test
    fun `ThinkingOrbsEngine generates valid deterministic frames for all states and sizes`() {
        assertEquals(20, ThinkingOrbsEngine.presetFor(28f))
        assertEquals(64, ThinkingOrbsEngine.presetFor(64f))

        (OrbState.entries + OrbState.RESPONDING).forEach { state ->
            listOf(24.0, 64.0).forEach { sizeDp ->
                val resolved = ThinkingOrbsEngine.resolve(state, ThinkingOrbsEngine.presetFor(sizeDp.toFloat()))
                val frame = ThinkingOrbsEngine.frame(
                    mode = resolved.mode,
                    size = sizeDp,
                    t = ThinkingOrbsEngine.STATIC_TIME,
                    opts = resolved.opts
                )
                assertTrue("Expected dots for $state at $sizeDp", frame.dots.isNotEmpty())
                if (state == OrbState.CONNECTING && sizeDp >= 64.0) {
                    assertTrue("Expected lines for CONNECTING at 64dp", frame.lines.isNotEmpty())
                }
            }
        }
    }

    @Test
    fun `all 9 OrbStates and determinate progress render via new ThinkingOrb`() {
        var capturedMotion: OrbMotion? = null
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.NORMAL, effectsLevel = EffectsLevel.MAX)) {
                capturedMotion = LocalOrbMotion.current
                Column {
                    OrbState.entries.forEach { state ->
                        ThinkingOrb(
                            state = state,
                            size = 28.dp,
                            progress = if (state == OrbState.WORKING) 0.65f else null,
                            label = state.labelEs,
                            active = true,
                            modifier = Modifier.testTag("orb_item_${state.name.lowercase()}")
                        )
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(120L)
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals(OrbMotion.NORMAL, capturedMotion)
        OrbState.entries.forEach { state ->
            composeRule.onNodeWithTag("orb_item_${state.name.lowercase()}").assertIsDisplayed()
        }
    }

    @Test
    fun `OrbStatus invokes onTimeout after timeoutMs when indeterminate`() {
        var timedOut = false
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                OrbStatus(
                    state = OrbState.CONNECTING,
                    label = "Conectando…",
                    progress = null,
                    active = true,
                    timeoutMs = 200L,
                    onTimeout = { timedOut = true },
                    modifier = Modifier.testTag("orb_status_timeout")
                )
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Conectando…").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()

        assertTrue(timedOut)
        composeRule.onNodeWithText("Está tardando demasiado…").assertIsDisplayed()
    }

    @Test
    fun `terminal orb command updates mode all 10 preview states and clear`(): Unit = runBlocking {
        val koin = startAppKoin()
        val engine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val capManager: CapabilityManager = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)

            val topSuggestions = engine.getAutocompleteSuggestions("orb ")
            assertTrue(topSuggestions.containsAll(listOf("mode", "preview", "status")))

            val orbCmd = engine.registry.get("orb")!!
            assertTrue(
                orbCmd.autocomplete(listOf("preview", "")).containsAll(
                    listOf(
                        "working", "searching", "solving", "listening", "connecting",
                        "weaving", "composing", "breathing", "shaping", "responding", "clear"
                    )
                )
            )
            assertTrue(engine.getAutocompleteSuggestions("orb preview r").contains("responding"))
            assertTrue(engine.getAutocompleteSuggestions("orb preview cl").contains("clear"))

            engine.executeCommand("orb mode reduced")
            assertEquals(ThinkingOrbsMode.REDUCED, settingsRepo.settingsFlow.first().thinkingOrbsMode)

            engine.executeCommand("orb preview composing")
            assertEquals(OrbState.COMPOSING, engine.orbPreview.first()?.state)

            engine.executeCommand("orb preview responding")
            assertEquals(OrbState.RESPONDING, engine.orbPreview.first()?.state)
            assertEquals("responding", engine.orbPreview.first()?.stateKey)

            engine.executeCommand("clear")
            assertNull(engine.orbPreview.first())

            engine.executeCommand("orb preview breathing")
            assertEquals(OrbState.BREATHING, engine.orbPreview.first()?.state)

            engine.executeCommand("orb preview clear")
            assertNull(engine.orbPreview.first())

            engine.executeCommand("orb mode off")
            assertEquals(ThinkingOrbsMode.OFF, settingsRepo.settingsFlow.first().thinkingOrbsMode)
        } finally {
            engine.setOrbPreview(null)
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
        }
    }

    @Test
    fun `appearance settings subscreen lets user toggle ThinkingOrbsMode chips`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()
        runBlocking { settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF) }

        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                ZephyrTheme(settings = settings) {
                    val hazeState = rememberHazeState()
                    ProvideZephyrGlassHazeDefaults(hazeState = hazeState) {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        ) {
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

            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.mainClock.advanceTimeByFrame()
                settingsViewModel.settings.value.thinkingOrbsMode == ThinkingOrbsMode.OFF
            }
            composeRule.onNodeWithTag("thinking_orbs_mode_off").performScrollTo().assertIsDisplayed().assertIsSelected()
            composeRule.onNodeWithTag("thinking_orbs_mode_reduced").performScrollTo().assertIsDisplayed().performClick()
            composeRule.mainClock.advanceTimeByFrame()

            val updated = runBlocking(Dispatchers.IO) {
                withTimeout(10_000L) {
                    settingsRepo.settingsFlow.first { it.thinkingOrbsMode == ThinkingOrbsMode.REDUCED }
                }
            }
            assertEquals(ThinkingOrbsMode.REDUCED, updated.thinkingOrbsMode)

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.mainClock.advanceTimeByFrame()
                settingsViewModel.settings.value.thinkingOrbsMode == ThinkingOrbsMode.REDUCED
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("thinking_orbs_mode_reduced").assertIsSelected()
        } finally {
            runBlocking(Dispatchers.IO) {
                withTimeout(10_000L) {
                    settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
                }
            }
        }
    }

    @Test
    fun `terminal screen displays orb preview card and dismisses cleanly`() {
        val koin = startAppKoin()
        val capManager: CapabilityManager = koin.get()
        val engine: TerminalEngine = koin.get()
        val terminalViewModel: TerminalViewModel = koin.get()

        runBlocking {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)
            engine.executeCommand("orb preview listening")
        }

        try {
            composeRule.setContent {
                ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                    CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                        TerminalScreen(terminalViewModel = terminalViewModel)
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("terminal_orb_preview_card").assertIsDisplayed()
            composeRule.onNodeWithTag("terminal_orb_preview_close").performClick()
            composeRule.waitForIdle()
            assertNull(engine.orbPreview.value)
        } finally {
            engine.setOrbPreview(null)
        }
    }

    @Test
    fun `demuvys lab ThinkingOrbsLabScreen renders ThinkingOrbsGallery and LicenseCatalog includes MIT notice`() {
        val notice = LicenseCatalog.libraryNotices.find { it.id == "thinking_orbs" }
        assertEquals("Thinking Orbs (Jakub Antalik, MIT)", notice?.name)
        assertTrue(notice?.licenseText?.contains("Jakub Antalik") == true)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val assetLicense = context.assets.open("licenses/thinking-orbs-LICENSE.txt").bufferedReader().use { it.readText() }
        assertTrue(assetLicense.contains("Copyright (c) 2026 Jakub Antalik"))

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                ThinkingOrbsLabScreen(onBack = {})
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("lab_thinking_orbs_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Usar color de acento").assertIsDisplayed()
    }

    @Test
    fun `ai assistant screen shows idle Breathing OrbStatus and repository resets on query timeout`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val aiRepo: AiAssistantRepository = koin.get()
        val aiViewModel: AiAssistantViewModel = koin.get()
        val previousAiSettings = runBlocking { settingsRepo.getCurrentSettings().aiAssistant }

        runBlocking {
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
            aiRepo.saveApiKey("sk-test-valid-1234")
            settingsRepo.updateAiAssistantSettings {
                it.copy(
                    enabled = true,
                    networkEnabled = true,
                    consentAccepted = true,
                    orbEnabled = true
                )
            }
            aiRepo.clearChatHistory()
            aiRepo.cancelActiveRequest()
        }

        try {
            composeRule.setContent {
                ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                    CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                        AiAssistantScreen(viewModel = aiViewModel)
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("assistant_thinking_orb").assertIsDisplayed()
            composeRule.onNodeWithText("Listo para conversar").assertIsDisplayed()

            aiRepo.handleQueryTimeout()
            assertFalse(aiRepo.isBusy.value)
            assertNull(aiRepo.orbState.value)
        } finally {
            runBlocking {
                aiRepo.clearApiKey()
                settingsRepo.updateAiAssistantSettings { previousAiSettings }
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
            }
        }
    }
}

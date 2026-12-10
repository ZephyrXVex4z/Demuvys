// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.audio.PlaybackController
import com.example.data.backup.ZephyrBackupManager
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.AnimationLevel
import com.example.model.EffectsLevel
import com.example.model.ThinkingOrbsMode
import com.example.model.UserSettings
import com.example.terminal.TerminalEngine
import com.example.ui.components.LocalThinkingOrbClock
import com.example.ui.components.OrbState
import com.example.ui.components.ThinkingOrb
import com.example.ui.components.ThinkingOrbClockState
import com.example.ui.components.resolveOrbMotionPolicy
import com.example.ui.screens.AppearanceSettingsSubscreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ProvideZephyrGlassHazeDefaults
import com.example.ui.theme.ZephyrTheme
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.TerminalViewModel
import com.example.vendor.haze.rememberHazeState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        val context = ApplicationProvider.getApplicationContext<Context>()
        runCatching {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            Shadows.shadowOf(pm).setIsPowerSaveMode(false)
        }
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
            assertEquals(ThinkingOrbsMode.NORMAL, settingsRepo.settingsFlow.first().thinkingOrbsMode)

            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.REDUCED)
            assertEquals(ThinkingOrbsMode.REDUCED, settingsRepo.settingsFlow.first().thinkingOrbsMode)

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
    fun `resolveOrbMotionPolicy handles animator scale power save effects level and reduced mode`() {
        val normal = resolveOrbMotionPolicy(
            animatorDurationScale = 1f,
            isPowerSaveMode = false,
            effectsLevel = EffectsLevel.MAX,
            animationLevel = AnimationLevel.NORMAL,
            userMode = ThinkingOrbsMode.NORMAL
        )
        assertTrue(normal.shouldAnimate)
        assertFalse(normal.cap30Fps)
        assertEquals(1f, normal.speedFactor, 0.001f)

        val reduced = resolveOrbMotionPolicy(
            animatorDurationScale = 1f,
            isPowerSaveMode = false,
            effectsLevel = EffectsLevel.MAX,
            animationLevel = AnimationLevel.NORMAL,
            userMode = ThinkingOrbsMode.REDUCED
        )
        assertTrue(reduced.shouldAnimate)
        assertTrue(reduced.reducedMotion)
        assertTrue(reduced.cap30Fps)
        assertTrue(reduced.speedFactor < 1f)

        val zeroScale = resolveOrbMotionPolicy(
            animatorDurationScale = 0f,
            isPowerSaveMode = false,
            effectsLevel = EffectsLevel.MAX,
            animationLevel = AnimationLevel.NORMAL,
            userMode = ThinkingOrbsMode.NORMAL
        )
        assertFalse(zeroScale.shouldAnimate)

        val powerSave = resolveOrbMotionPolicy(
            animatorDurationScale = 1f,
            isPowerSaveMode = true,
            effectsLevel = EffectsLevel.MAX,
            animationLevel = AnimationLevel.NORMAL,
            userMode = ThinkingOrbsMode.NORMAL
        )
        assertFalse(powerSave.shouldAnimate)

        val minEffects = resolveOrbMotionPolicy(
            animatorDurationScale = 1f,
            isPowerSaveMode = false,
            effectsLevel = EffectsLevel.MIN,
            animationLevel = AnimationLevel.REDUCED,
            userMode = ThinkingOrbsMode.NORMAL
        )
        assertFalse(minEffects.shouldAnimate)

        val userOff = resolveOrbMotionPolicy(
            animatorDurationScale = 1f,
            isPowerSaveMode = false,
            effectsLevel = EffectsLevel.MAX,
            animationLevel = AnimationLevel.NORMAL,
            userMode = ThinkingOrbsMode.OFF
        )
        assertFalse(userOff.shouldAnimate)
    }

    @Test
    fun `all 9 OrbStates render with shared clock and determinate progress`() {
        var capturedClock: ThinkingOrbClockState? = null
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.NORMAL)) {
                capturedClock = LocalThinkingOrbClock.current
                Column {
                    OrbState.entries.forEach { state ->
                        ThinkingOrb(
                            state = state,
                            size = 24.dp,
                            progress = if (state == OrbState.WORKING) 0.65f else null,
                            label = state.displayName,
                            active = true,
                            modifier = Modifier.testTag("orb_item_${state.key}")
                        )
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(120L)

        assertNotNull(capturedClock)
        assertTrue(capturedClock!!.hasActiveSubscribers)
        assertTrue(capturedClock!!.phaseSeconds > 0f)

        OrbState.entries.forEach { state ->
            composeRule.onNodeWithTag("orb_item_${state.key}").assertIsDisplayed()
        }
        composeRule.onNodeWithText("Trabajando (65%)").assertIsDisplayed()
    }

    @Test
    fun `static fallback stops shared clock ticking in power save and animator scale zero`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        Shadows.shadowOf(pm).setIsPowerSaveMode(true)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        var capturedClock: ThinkingOrbClockState? = null
        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.NORMAL)) {
                capturedClock = LocalThinkingOrbClock.current
                ThinkingOrb(
                    state = OrbState.CONNECTING,
                    size = 28.dp,
                    label = "Conectando servicio",
                    active = true,
                    modifier = Modifier.testTag("static_connecting_orb")
                )
            }
        }

        composeRule.waitForIdle()
        assertNotNull(capturedClock)
        assertFalse(capturedClock!!.motionPolicy.shouldAnimate)
        assertFalse(capturedClock!!.hasActiveSubscribers)
        assertEquals(0f, capturedClock!!.phaseSeconds, 0.0001f)
        composeRule.onNodeWithTag("static_connecting_orb").assertIsDisplayed()
    }

    @Test
    fun `indeterminate orb transitions to timeout error and triggers retry callback`() {
        var retriedCount = 0
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                var attempt by remember { mutableIntStateOf(0) }
                ThinkingOrb(
                    state = OrbState.SEARCHING,
                    size = 28.dp,
                    progress = null,
                    label = "Buscando letras #$attempt",
                    active = true,
                    maxIndeterminateMs = 200L,
                    onRetry = {
                        retriedCount += 1
                        attempt += 1
                    },
                    modifier = Modifier.testTag("timeout_orb")
                )
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Buscando letras #0").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(260L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("thinking_orb_error_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("thinking_orb_retry_button").assertIsDisplayed().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()

        assertEquals(1, retriedCount)
        composeRule.onNodeWithText("Buscando letras #1").assertIsDisplayed()
    }

    @Test
    fun `terminal orb command updates mode preview StateFlow and autocomplete`(): Unit = runBlocking {
        val koin = startAppKoin()
        val engine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val capManager: CapabilityManager = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)

            val topSuggestions = engine.getAutocompleteSuggestions("orb ")
            assertTrue(topSuggestions.containsAll(listOf("mode", "preview", "status")))

            val stateSuggestions = engine.getAutocompleteSuggestions("orb preview ")
            assertTrue(stateSuggestions.contains("working"))
            assertTrue(engine.getAutocompleteSuggestions("orb preview b").contains("breathing"))
            assertTrue(engine.getAutocompleteSuggestions("orb preview cl").contains("clear"))

            engine.executeCommand("orb mode reduced")
            assertEquals(ThinkingOrbsMode.REDUCED, settingsRepo.settingsFlow.first().thinkingOrbsMode)

            engine.executeCommand("orb preview composing")
            assertEquals(OrbState.COMPOSING, engine.orbPreview.first()?.state)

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

            composeRule.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                settingsViewModel.settings.value.thinkingOrbsMode == ThinkingOrbsMode.OFF
            }
            composeRule.onNodeWithTag("thinking_orbs_mode_off").performScrollTo().assertIsDisplayed().assertIsSelected()
            composeRule.onNodeWithTag("thinking_orbs_mode_reduced").performScrollTo().assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            val updated = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                kotlinx.coroutines.withTimeout(10_000L) {
                    settingsRepo.settingsFlow.first { it.thinkingOrbsMode == ThinkingOrbsMode.REDUCED }
                }
            }
            assertEquals(ThinkingOrbsMode.REDUCED, updated.thinkingOrbsMode)

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                settingsViewModel.settings.value.thinkingOrbsMode == ThinkingOrbsMode.REDUCED
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("thinking_orbs_mode_reduced").assertIsSelected()
        } finally {
            runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                kotlinx.coroutines.withTimeout(10_000L) {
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
}

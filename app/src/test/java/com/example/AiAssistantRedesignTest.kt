// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiAssistantRepository
import com.example.ai.AiCatalogStore
import com.example.ai.AiChatMarkdown
import com.example.ai.AiPromptPayload
import com.example.ai.AiResponseParser
import com.example.audio.PlaybackController
import com.example.data.preferences.SettingsRepository
import com.example.data.remote.AiAssistantClient
import com.example.data.remote.AiClientResult
import com.example.data.remote.AiProviderCompletion
import com.example.data.repository.LibraryRepository
import com.example.data.security.AiCredentialStore
import com.example.di.appModule
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.model.AiAction
import com.example.model.AiAssistantSettings
import com.example.model.AiChatAppearance
import com.example.model.AiChatAppearanceCodec
import com.example.model.AiChatBackgroundType
import com.example.model.AiChatDensity
import com.example.model.AiChatMessage
import com.example.model.AiChatRole
import com.example.model.AiChatStyle
import com.example.model.AiChatThemePalette
import com.example.model.AiDisambiguationCandidate
import com.example.model.AiDisambiguationPrompt
import com.example.model.AiExecutionReceipt
import com.example.model.AiInLibraryRecommendation
import com.example.model.AiOrbTintMode
import com.example.model.AiPendingPlaylistConfirmation
import com.example.model.AiProcessDisplayMode
import com.example.model.AiProcessStep
import com.example.model.AiTypingSpeed
import com.example.model.BuiltInAiChatPresets
import com.example.model.ThinkingOrbsMode
import com.example.model.UserSettings
import com.example.terminal.TerminalEngine
import com.example.ui.orbs.OrbState
import com.example.ui.screens.AiAssistantScreen
import com.example.ui.screens.AiChatAppearanceScreen
import com.example.ui.screens.AiChatMessageItem
import com.example.ui.screens.AiEmptyChatHero
import com.example.ui.screens.AiTurnProgress
import com.example.ui.theme.AiChatColorUtils
import com.example.ui.theme.LocalAiChatColors
import com.example.ui.theme.LocalBottomOverlayPadding
import com.example.ui.theme.ZephyrTheme
import com.example.ui.viewmodel.AiAssistantViewModel
import com.example.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class AiAssistantRedesignTest {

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

    private fun startAppKoin(fakeClient: AiAssistantClient? = null): org.koin.core.Koin {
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
                    if (fakeClient != null) {
                        single<AiAssistantClient> { fakeClient }
                        single {
                            AiAssistantRepository(
                                context = androidContext(),
                                settingsRepository = get(),
                                credentialStore = get(),
                                catalogStore = get(),
                                libraryRepository = get(),
                                playbackController = get(),
                                client = fakeClient
                            )
                        }
                    }
                }
            )
        }.koin
    }

    @Test
    fun `AiChatMarkdown parses bold italic code bullet and numbered lists accurately`() {
        val input = """
            Hola **MuZicBit**, escucha *Nights* o _Blonde_.
            Usa `ai status` para ver el estado.
            - Primer tema
            * Segundo tema
            1. Pista uno
        """.trimIndent()

        val parsed = AiChatMarkdown.parse(
            raw = input,
            codeBackground = Color.DarkGray,
            codeForeground = Color.White,
            accentColor = Color.Cyan
        )

        val plain = parsed.text
        assertTrue(plain.contains("Hola MuZicBit, escucha Nights o Blonde."))
        assertTrue(plain.contains("Usa ai status para ver el estado."))
        assertTrue(plain.contains("• Primer tema"))
        assertTrue(plain.contains("• Segundo tema"))
        assertTrue(plain.contains("1. Pista uno"))
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("`"))
        assertTrue(parsed.spanStyles.isNotEmpty())
    }

    @Test
    fun `AiResponseParser extractStreamingMensaje handles complete partial escaped and invalid JSON`() {
        val complete = """{"mensaje":"Escucha **PUMAS** ahora.","acciones":[]}"""
        assertEquals("Escucha **PUMAS** ahora.", AiResponseParser.extractStreamingMensaje(complete))

        val partial = """{"acciones":[],"mensaje":"Te recomiendo *Random Access"""
        assertEquals("Te recomiendo *Random Access", AiResponseParser.extractStreamingMensaje(partial))

        val escaped = """{"mensaje":"L\u00EDnea 1\n\"Cita\" con \\ barra"""
        assertEquals("Línea 1\n\"Cita\" con \\ barra", AiResponseParser.extractStreamingMensaje(escaped))

        val trailingSlash = """{"mensaje":"Hola\"""
        assertEquals("Hola", AiResponseParser.extractStreamingMensaje(trailingSlash))

        assertNull(AiResponseParser.extractStreamingMensaje("texto plano sin json"))
        assertNull(AiResponseParser.extractStreamingMensaje("""{"acciones":[]}"""))
    }

    @Test
    fun `WCAG contrast presets and JSON codec round trip behave correctly`() {
        val bwRatio = AiChatColorUtils.contrastRatio(Color.Black, Color.White)
        assertTrue(bwRatio > 20f)
        assertTrue(AiChatColorUtils.meetsWcagAaText(Color.Black, Color.White))
        assertFalse(AiChatColorUtils.meetsWcagAaText(Color(0xFF777777), Color(0xFF888888)))

        assertEquals(
            listOf("Seguir tema", "Medianoche", "Papel", "Neón", "Mono", "Océano"),
            BuiltInAiChatPresets.all.map { it.name }
        )

        BuiltInAiChatPresets.all.drop(1).forEach { preset ->
            val appearance = BuiltInAiChatPresets.applyPreset(AiChatAppearance(), preset)
            val light = AiChatColorUtils.resolveAiChatColors(
                appearance = appearance,
                appColorScheme = androidx.compose.material3.lightColorScheme(),
                isDark = false
            )
            val dark = AiChatColorUtils.resolveAiChatColors(
                appearance = appearance,
                appColorScheme = androidx.compose.material3.darkColorScheme(),
                isDark = true
            )
            assertFalse("Preset ${preset.name} light failed WCAG", light.hasLowContrastWarning)
            assertFalse("Preset ${preset.name} dark failed WCAG", dark.hasLowContrastWarning)
        }

        val original = BuiltInAiChatPresets.applyPreset(
            AiChatAppearance(),
            BuiltInAiChatPresets.findByName("Océano")!!
        ).copy(
            cornerRadiusDp = 24,
            textScalePercent = 115,
            lineHeightMultiplier = 1.5f,
            density = AiChatDensity.SPACIOUS,
            bubbleMaxWidthFraction = 0.9f,
            orbTintMode = AiOrbTintMode.CHAT_ACCENT
        )
        val encoded = AiChatAppearanceCodec.encodePackage(original)
        val decoded = AiChatAppearanceCodec.decodePackage(encoded)
        assertNotNull(decoded)
        assertEquals(original.activePresetName, decoded!!.activePresetName)
        assertEquals(original.cornerRadiusDp, decoded.cornerRadiusDp)
        assertEquals(original.textScalePercent, decoded.textScalePercent)
        assertEquals(original.density, decoded.density)
        assertEquals(original.darkPalette.accentHex, decoded.darkPalette.accentHex)
    }

    @Test
    fun `AiAssistantRepository tracks process steps and cancels active query cleanly`() = runBlocking {
        val startedGate = CompletableDeferred<Unit>()
        val neverEndingClient = object : AiAssistantClient() {
            override suspend fun completeWithProvider(
                settings: AiAssistantSettings,
                apiKey: String,
                payload: AiPromptPayload,
                onAwaitingResponse: (() -> Unit)?,
                onStreamTextUpdate: ((String) -> Unit)?
            ): AiClientResult {
                onAwaitingResponse?.invoke()
                startedGate.complete(Unit)
                delay(60_000L)
                return AiClientResult.Success(AiProviderCompletion(rawText = "{}"))
            }
        }

        val koin = startAppKoin(fakeClient = neverEndingClient)
        val settingsRepo: SettingsRepository = koin.get()
        val aiRepo: AiAssistantRepository = koin.get()
        val previousAiSettings = settingsRepo.getCurrentSettings().aiAssistant

        try {
            aiRepo.saveApiKey("sk-test-cancel-9999")
            settingsRepo.updateAiAssistantSettings {
                it.copy(
                    enabled = true,
                    networkEnabled = true,
                    consentAccepted = true
                )
            }
            aiRepo.clearChatHistory()

            aiRepo.sendUserMessage("Pon música tranquila")
            withTimeout(10_000L) { startedGate.await() }

            assertTrue(aiRepo.isBusy.value)
            assertTrue(aiRepo.processSteps.value.isNotEmpty())

            aiRepo.cancelActiveRequest()

            withTimeout(10_000L) {
                while (aiRepo.messages.value.none { it.role == AiChatRole.ASSISTANT && it.wasCancelled }) {
                    delay(30L)
                }
            }

            assertFalse(aiRepo.isBusy.value)
            assertNull(aiRepo.orbState.value)
            assertTrue(aiRepo.processSteps.value.isEmpty())

            val cancelledMsg = aiRepo.messages.value.last { it.role == AiChatRole.ASSISTANT }
            assertTrue(cancelledMsg.wasCancelled)
            assertEquals("Respuesta detenida", cancelledMsg.text)
            assertTrue(cancelledMsg.processSteps.isNotEmpty())
        } finally {
            aiRepo.cancelActiveRequest()
            aiRepo.clearChatHistory()
            aiRepo.clearApiKey()
            settingsRepo.updateAiAssistantSettings { previousAiSettings }
        }
    }

    @Test
    fun `AiTerminalCommand handles new theme typing steps name and autocomplete commands`() = runBlocking {
        val koin = startAppKoin()
        val capManager: CapabilityManager = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val engine: TerminalEngine = koin.get()
        val previousAiSettings = settingsRepo.getCurrentSettings().aiAssistant

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(ExperienceMode.EXPERIMENTAL)
            capManager.setCapabilityEnabled(CapabilityIds.AI_ASSISTANT, true)

            val autoTop = engine.getAutocompleteSuggestions("ai th")
            assertTrue(autoTop.any { it.contains("theme") })
            val autoPreset = engine.getAutocompleteSuggestions("ai theme preset ")
            assertTrue(autoPreset.any { it.contains("neón") || it.contains("medianoche") })

            engine.executeCommand("ai theme preset neon")
            engine.executeCommand("ai theme style bubbles")
            engine.executeCommand("ai theme bg #102030")
            engine.executeCommand("ai typing fast")
            engine.executeCommand("ai steps current")
            engine.executeCommand("ai name Lyra")
            engine.executeCommand("ai status")

            val updated = settingsRepo.getCurrentSettings().aiAssistant
            assertEquals(AiChatStyle.BUBBLES, updated.chatStyle)
            assertEquals(AiTypingSpeed.FAST, updated.typingSpeed)
            assertEquals(AiProcessDisplayMode.CURRENT_ONLY, updated.processDisplayMode)
            assertEquals("Lyra", updated.assistantName)
            assertFalse(updated.appearance.followAppTheme)

            val outputJoined = engine.lines.value.joinToString("\n") { it.text }
            assertTrue(outputJoined.contains("Lyra"))

            engine.executeCommand("ai theme reset")
            val resetSettings = settingsRepo.getCurrentSettings().aiAssistant
            assertTrue(resetSettings.appearance.followAppTheme)
            assertEquals(AiChatStyle.MODERN, resetSettings.chatStyle)
        } finally {
            settingsRepo.updateAiAssistantSettings { previousAiSettings }
        }
    }

    @Test
    fun `AiEmptyChatHero shows BREATHING orb only when not playing and not busy`() {
        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                AiEmptyChatHero(
                    assistantName = "Asistente",
                    orbEnabled = true,
                    isPlaying = true,
                    isBusy = false,
                    onSuggestionClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("assistant_thinking_orb").assertCountEquals(0)
        composeRule.onNodeWithText("Listo para conversar").assertIsDisplayed()
    }

    @Test
    fun `AiTurnProgress and AiChatMessageItem preserve all interactive actions and collapsible steps`() {
        val steps = listOf(
            AiProcessStep(id = "1", label = "Buscando en biblioteca…", orbState = OrbState.SEARCHING, startedAtMs = 100L, endedAtMs = 450L),
            AiProcessStep(id = "2", label = "Pensando respuesta…", orbState = OrbState.COMPOSING, startedAtMs = 450L, endedAtMs = 1250L)
        )
        val msg = AiChatMessage(
            id = "m1",
            role = AiChatRole.ASSISTANT,
            text = "Listo, reproduciendo **PUMAS**.",
            processSteps = steps,
            processTotalDurationMs = 1150L,
            executionReceipt = AiExecutionReceipt(
                summary = "Reproduciendo PUMAS",
                actionType = AiAction.TYPE_PLAY_SONG,
                canUndo = true,
                canStop = true
            ),
            disambiguation = AiDisambiguationPrompt(
                promptText = "¿Cuál versión?",
                candidates = listOf(
                    AiDisambiguationCandidate("cand_1", "PUMAS", "Trueno", AiAction.PlaySong(1L, "PUMAS", "Trueno"))
                )
            ),
            pendingPlaylist = AiPendingPlaylistConfirmation(
                playlistName = "Noche",
                songIds = listOf(1L, 2L),
                previewLabels = listOf("PUMAS — Trueno")
            ),
            enBiblioteca = listOf(
                AiInLibraryRecommendation(id = "1", titulo = "PUMAS", artista = "Trueno")
            ),
            retryPromptText = "reproduce PUMAS"
        )

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                CompositionLocalProvider(LocalAiChatColors provides AiChatColorUtils.defaultDarkChatColors()) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        AiTurnProgress(
                            orbState = OrbState.COMPOSING,
                            orbLabel = "Pensando respuesta…",
                            processSteps = steps,
                            processDisplayMode = AiProcessDisplayMode.FULL_LIST,
                            streamingPreviewText = "Buscando tus temas",
                            catalogProgress = null,
                            orbEnabled = true,
                            isBusy = true,
                            onTimeout = {}
                        )
                        AiChatMessageItem(
                            msg = msg,
                            assistantName = "Asistente",
                            chatStyle = AiChatStyle.MODERN,
                            appearance = AiChatAppearance(),
                            processDisplayMode = AiProcessDisplayMode.FULL_LIST,
                            typingSpeed = AiTypingSpeed.INSTANT,
                            shouldAnimateTyping = false,
                            orbEnabled = true,
                            isLastAssistantMessage = true,
                            isLastUserMessage = false,
                            isBusy = false,
                            onTypingFinished = {},
                            onUndo = {},
                            onStopPlayback = {},
                            onSelectDisambiguation = {},
                            onConfirmPlaylist = {},
                            onDismissPlaylist = {},
                            onPlayRecommendation = {},
                            onRetry = {},
                            onRegenerate = {},
                            onEditUserMessage = {},
                            onCopyFeedback = {}
                        )
                    }
                }
            }
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("assistant_turn_progress").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_thinking_orb").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_current_process_label").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_streaming_preview_text").assertIsDisplayed()

        composeRule.onNodeWithTag("assistant_process_summary_toggle").performScrollTo().performClick()
        repeat(30) { composeRule.mainClock.advanceTimeBy(20L) }
        composeRule.onNodeWithTag("assistant_process_summary_steps", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("assistant_undo_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_stop_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_confirm_playlist_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_retry_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_regenerate_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `AiAssistantScreen renders compact top strip without orb and preserves action tags`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val aiRepo: AiAssistantRepository = koin.get()
        val aiViewModel: AiAssistantViewModel = koin.get()
        val previousAiSettings = runBlocking { settingsRepo.getCurrentSettings().aiAssistant }

        runBlocking {
            settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.OFF)
            aiRepo.saveApiKey("sk-test-ui-5678")
            settingsRepo.updateAiAssistantSettings {
                it.copy(enabled = true, networkEnabled = true, consentAccepted = true, orbEnabled = true)
            }
            aiRepo.clearChatHistory()
        }

        try {
            composeRule.setContent {
                ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                    CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                        AiAssistantScreen(
                            viewModel = aiViewModel,
                            onOpenDrawer = {},
                            onOpenSettings = {}
                        )
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("assistant_top_status_strip").assertIsDisplayed()
            composeRule.onNodeWithTag("assistant_open_drawer_button").assertIsDisplayed()
            composeRule.onNodeWithTag("assistant_inspect_prompt_action").assertIsDisplayed()
            composeRule.onNodeWithTag("assistant_clear_chat_button").assertIsDisplayed()
            composeRule.onNodeWithTag("assistant_settings_button").assertIsDisplayed()
            composeRule.onNodeWithTag("assistant_input_field").assertIsDisplayed()
            composeRule.onNodeWithTag("assistant_send_button").assertIsDisplayed()
            composeRule.onAllNodesWithTag("assistant_thinking_orb").assertCountEquals(1)
        } finally {
            runBlocking {
                aiRepo.clearApiKey()
                settingsRepo.updateAiAssistantSettings { previousAiSettings }
                settingsRepo.setThinkingOrbsMode(ThinkingOrbsMode.NORMAL)
            }
        }
    }

    @Test
    fun `AiChatAppearanceScreen shows WCAG contrast warning when low contrast palette is used`() {
        val koin = startAppKoin()
        val settingsViewModel: SettingsViewModel = koin.get()

        val lowContrastPalette = AiChatThemePalette(
            backgroundType = AiChatBackgroundType.SOLID,
            bgHex = "#444444",
            aiTextHex = "#555555",
            userBubbleHex = "#777777",
            userTextHex = "#888888",
            accentHex = "#38BDF8"
        )
        val settings = UserSettings(
            thinkingOrbsMode = ThinkingOrbsMode.OFF,
            aiAssistant = AiAssistantSettings(
                appearance = AiChatAppearance(
                    followAppTheme = false,
                    lightPalette = lowContrastPalette,
                    darkPalette = lowContrastPalette,
                    activePresetName = "Personalizado"
                )
            )
        )

        composeRule.setContent {
            ZephyrTheme(settings = settings) {
                CompositionLocalProvider(LocalBottomOverlayPadding provides 0.dp) {
                    AiChatAppearanceScreen(
                        settings = settings,
                        currentSongUri = null,
                        settingsViewModel = settingsViewModel,
                        onBack = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ai_chat_appearance_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("ai_chat_contrast_warning").assertIsDisplayed()
    }
}

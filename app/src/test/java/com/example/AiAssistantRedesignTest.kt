// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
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
import com.example.model.AiErrorKind
import com.example.model.AiExecutionReceipt
import com.example.model.AiExternalRecommendation
import com.example.model.AiInLibraryRecommendation
import com.example.model.AiOrbTintMode
import com.example.model.AiPendingPlaylistConfirmation
import com.example.model.AiProcessDisplayMode
import com.example.model.AiProcessStep
import com.example.model.AiProviderType
import com.example.model.AiTokenDisplayMode
import com.example.model.AiTypingSpeed
import com.example.model.BuiltInAiChatPresets
import com.example.model.ThinkingOrbsMode
import com.example.model.UserSettings
import com.example.terminal.TerminalEngine
import com.example.ui.orbs.OrbState
import com.example.ui.screens.AiAssistantScreen
import com.example.ui.screens.AiAssistantSettingsSubscreen
import com.example.ui.screens.AiChatAppearanceScreen
import com.example.ui.screens.AiChatInputPill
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
import kotlinx.coroutines.flow.first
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

    @Test
    fun `AiAssistantClient classifyHttpError maps HTTP errors to plain Spanish without technical leaks`() {
        val err401 = AiAssistantClient.classifyHttpError(401, """{"error":"invalid_api_key"}""", AiProviderType.DEEPSEEK)
        assertEquals(AiErrorKind.INVALID_KEY, err401.kind)
        assertEquals("Revisa tu clave de API", err401.userMessage)

        val err402 = AiAssistantClient.classifyHttpError(402, """{"error":"insufficient_balance"}""", AiProviderType.DEEPSEEK)
        assertEquals(AiErrorKind.NO_BALANCE, err402.kind)
        assertEquals("Tu proveedor no tiene saldo", err402.userMessage)

        val err429 = AiAssistantClient.classifyHttpError(429, """{"error":"rate_limit"}""", AiProviderType.GEMINI)
        assertEquals(AiErrorKind.RATE_LIMIT, err429.kind)
        assertEquals("Límite de uso alcanzado, intenta en unos 30 s", err429.userMessage)
    }

    @Test
    fun `AiChatColors errorCardBackground avoids pure black and satisfies WCAG AA contrast across light dark and AMOLED`() {
        val lightScheme = androidx.compose.material3.lightColorScheme()
        val darkScheme = androidx.compose.material3.darkColorScheme()

        val themeLight = AiChatColorUtils.resolveAiChatColors(AiChatAppearance(followAppTheme = true), lightScheme, isDark = false, isAmoled = false)
        val themeDark = AiChatColorUtils.resolveAiChatColors(AiChatAppearance(followAppTheme = true), darkScheme, isDark = true, isAmoled = false)
        val themeAmoled = AiChatColorUtils.resolveAiChatColors(AiChatAppearance(followAppTheme = true), darkScheme, isDark = true, isAmoled = true)

        listOf(themeLight, themeDark, themeAmoled).forEach { colors ->
            assertFalse(colors.errorCardBackground == Color.Black)
            assertTrue(
                "Error card contrast too low: ${AiChatColorUtils.contrastRatio(colors.onErrorCard, colors.errorCardBackground)}",
                AiChatColorUtils.contrastRatio(colors.onErrorCard, colors.errorCardBackground) >= 4.5f
            )
        }
        assertTrue(themeAmoled.errorCardBackground.luminance() > 0.01f)

        BuiltInAiChatPresets.all.drop(1).forEach { preset ->
            val appearance = BuiltInAiChatPresets.applyPreset(AiChatAppearance(), preset)
            val resolvedDark = AiChatColorUtils.resolveAiChatColors(appearance, darkScheme, isDark = true, isAmoled = true)
            assertFalse(resolvedDark.errorCardBackground == Color.Black)
            assertTrue(AiChatColorUtils.contrastRatio(resolvedDark.onErrorCard, resolvedDark.errorCardBackground) >= 4.5f)
        }
    }

    @Test
    fun `AiAssistantRepository maps errors cleanly deduplicates trailing error cards and supports dismiss`() = runBlocking {
        var callCount = 0
        val failingClient = object : AiAssistantClient() {
            override suspend fun completeWithProvider(
                settings: AiAssistantSettings,
                apiKey: String,
                payload: AiPromptPayload,
                onAwaitingResponse: (() -> Unit)?,
                onStreamTextUpdate: ((String) -> Unit)?
            ): AiClientResult {
                callCount++
                return AiClientResult.Failure(
                    userMessage = "Revisa tu clave de API",
                    httpCode = 401,
                    retryable = false,
                    diagnosticDetail = "HTTP 401: invalid_api_key trace #$callCount",
                    errorKind = AiErrorKind.INVALID_KEY,
                    errorTitle = "Clave de API inválida"
                )
            }
        }

        val koin = startAppKoin(fakeClient = failingClient)
        val settingsRepo: SettingsRepository = koin.get()
        val aiRepo: AiAssistantRepository = koin.get()
        val previousAiSettings = settingsRepo.getCurrentSettings().aiAssistant

        try {
            aiRepo.saveApiKey("sk-invalid-test-0000")
            settingsRepo.updateAiAssistantSettings {
                it.copy(enabled = true, networkEnabled = true, consentAccepted = true)
            }
            aiRepo.clearChatHistory()

            aiRepo.sendUserMessage("Pon música")
            withTimeout(10_000L) {
                while (aiRepo.isBusy.value || aiRepo.messages.value.none { it.isError }) {
                    delay(20L)
                }
            }

            val firstErr = aiRepo.messages.value.last { it.isError }
            assertEquals(AiErrorKind.INVALID_KEY, firstErr.errorKind)
            assertEquals("Revisa tu clave de API", firstErr.text)
            assertTrue(firstErr.technicalDetail?.contains("HTTP 401") == true)

            aiRepo.retryMessage(firstErr.id)
            withTimeout(10_000L) {
                while (aiRepo.isBusy.value || callCount < 2 || aiRepo.messages.value.none { it.isError }) {
                    delay(20L)
                }
            }

            val errCount = aiRepo.messages.value.count { it.isError }
            assertEquals("Retrying an error card should not stack duplicate error cards", 1, errCount)

            val latestErr = aiRepo.messages.value.last { it.isError }
            aiRepo.dismissErrorMessage(latestErr.id)
            assertEquals(0, aiRepo.messages.value.count { it.isError })
        } finally {
            aiRepo.cancelActiveRequest()
            aiRepo.clearChatHistory()
            aiRepo.clearApiKey()
            settingsRepo.updateAiAssistantSettings { previousAiSettings }
        }
    }

    @Test
    fun `AiChatMessageItem error card renders soft UX retry settings link and expandable details`() {
        var retryClicks = 0
        var settingsClicks = 0
        var dismissClicks = 0

        val errorMsg = AiChatMessage(
            id = "err_1",
            role = AiChatRole.ASSISTANT,
            text = "Revisa tu clave de API",
            isError = true,
            errorKind = AiErrorKind.INVALID_KEY,
            errorTitle = "Clave de API inválida",
            technicalDetail = "HTTP 401 unauthorized (key invalid)",
            retryPromptText = "pon algo de jazz"
        )

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                CompositionLocalProvider(LocalAiChatColors provides AiChatColorUtils.defaultDarkChatColors()) {
                    AiChatMessageItem(
                        msg = errorMsg,
                        assistantName = "Nora",
                        chatStyle = AiChatStyle.MODERN,
                        appearance = AiChatAppearance(),
                        processDisplayMode = AiProcessDisplayMode.FULL_LIST,
                        typingSpeed = AiTypingSpeed.INSTANT,
                        shouldAnimateTyping = false,
                        orbEnabled = true,
                        isLastAssistantMessage = true,
                        isLastUserMessage = false,
                        isBusy = false,
                        onOpenSettings = { settingsClicks++ },
                        onDismissError = { dismissClicks++ },
                        onTypingFinished = {},
                        onUndo = {},
                        onStopPlayback = {},
                        onSelectDisambiguation = {},
                        onConfirmPlaylist = {},
                        onDismissPlaylist = {},
                        onPlayRecommendation = {},
                        onRetry = { retryClicks++ },
                        onRegenerate = {},
                        onEditUserMessage = {},
                        onCopyFeedback = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_error_card").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_error_message").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_error_open_settings_button").assertIsDisplayed().performClick()
        assertEquals(1, settingsClicks)

        composeRule.onNodeWithTag("assistant_retry_button").assertIsDisplayed().performClick()
        assertEquals(1, retryClicks)

        composeRule.onAllNodesWithTag("assistant_error_details_text").assertCountEquals(0)
        composeRule.onNodeWithTag("assistant_error_details_toggle").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_error_details_text").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_error_copy_details_button").assertIsDisplayed()

        composeRule.onNodeWithTag("assistant_error_dismiss_button").assertIsDisplayed().performClick()
        assertEquals(1, dismissClicks)
    }

    @Test
    fun `AiChatMessageItem reduces density with max 6 library chips collapsed externals token mode and last-message actions`() {
        val eightLibraryRecs = (1..8).map { idx ->
            AiInLibraryRecommendation(id = "$idx", titulo = "Canción $idx", artista = "Artista $idx")
        }
        val msg = AiChatMessage(
            id = "m_density",
            role = AiChatRole.ASSISTANT,
            text = "Aquí tienes sugerencias.",
            enBiblioteca = eightLibraryRecs,
            externos = listOf(
                AiExternalRecommendation(artista = "Daft Punk", motivo = "Electrónica afín"),
                AiExternalRecommendation(artista = "Justice", motivo = "Energía similar")
            ),
            tokenSummary = "Tokens: 310 entrada • 85 salida"
        )

        var tokenMode by androidx.compose.runtime.mutableStateOf(AiTokenDisplayMode.ON_TAP)
        var isLast by androidx.compose.runtime.mutableStateOf(false)

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                CompositionLocalProvider(LocalAiChatColors provides AiChatColorUtils.defaultDarkChatColors()) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        AiChatMessageItem(
                            msg = msg,
                            assistantName = "Nora",
                            chatStyle = AiChatStyle.MODERN,
                            appearance = AiChatAppearance(),
                            processDisplayMode = AiProcessDisplayMode.FULL_LIST,
                            typingSpeed = AiTypingSpeed.INSTANT,
                            shouldAnimateTyping = false,
                            orbEnabled = false,
                            isLastAssistantMessage = isLast,
                            isLastUserMessage = false,
                            isBusy = false,
                            tokenDisplayMode = tokenMode,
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

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_in_library_recs_row", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onAllNodesWithText("Canción 7 — Artista 7", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Daft Punk — Electrónica afín", useUnmergedTree = true).assertCountEquals(0)

        composeRule.onNodeWithTag("assistant_externals_toggle", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Daft Punk — Electrónica afín", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

        // ON_TAP hides tokens until tapped; older assistant messages hide discrete action row
        composeRule.onAllNodesWithTag("assistant_token_summary_text", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithTag("assistant_message_actions_row", useUnmergedTree = true).assertCountEquals(0)

        tokenMode = AiTokenDisplayMode.ALWAYS
        isLast = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_token_summary_text", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_message_actions_row", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

        tokenMode = AiTokenDisplayMode.NEVER
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("assistant_token_summary_text", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `AiEmptyChatHero hides suggestions when showSuggestions is false and AiChatInputPill toggles send state`() {
        var inputValue by androidx.compose.runtime.mutableStateOf("")

        composeRule.setContent {
            ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                CompositionLocalProvider(LocalAiChatColors provides AiChatColorUtils.defaultDarkChatColors()) {
                    androidx.compose.foundation.layout.Column {
                        AiEmptyChatHero(
                            assistantName = "Nora",
                            orbEnabled = false,
                            isPlaying = false,
                            isBusy = false,
                            showSuggestions = false,
                            onSuggestionClick = {}
                        )
                        AiChatInputPill(
                            value = inputValue,
                            onValueChange = { inputValue = it },
                            isBusy = false,
                            onSend = {},
                            onCancel = {}
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Prueba una de estas ideas rápidas:").assertCountEquals(0)
        composeRule.onNodeWithText("Escribe un mensaje…").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant_send_button").assertIsNotEnabled()

        inputValue = "Pon música tranquila"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant_send_button").assertIsEnabled()
    }

    @Test
    fun `AiAssistantSettingsSubscreen persists tokenDisplayMode selection`() {
        val koin = startAppKoin()
        val settingsRepo: SettingsRepository = koin.get()
        val settingsViewModel: SettingsViewModel = koin.get()
        val previousAi = runBlocking { settingsRepo.getCurrentSettings().aiAssistant }

        try {
            runBlocking {
                settingsRepo.updateAiAssistantSettings { it.copy(tokenDisplayMode = AiTokenDisplayMode.ON_TAP) }
            }
            composeRule.setContent {
                ZephyrTheme(settings = UserSettings(thinkingOrbsMode = ThinkingOrbsMode.OFF)) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        AiAssistantSettingsSubscreen(
                            settings = settingsViewModel.settings.value,
                            settingsViewModel = settingsViewModel,
                            onOpenChatAppearance = {}
                        )
                    }
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ai_settings_tokens_always").performScrollTo().performClick()
            composeRule.waitForIdle()

            val updated = runBlocking {
                settingsRepo.settingsFlow.first { it.aiAssistant.tokenDisplayMode == AiTokenDisplayMode.ALWAYS }
            }
            assertEquals(AiTokenDisplayMode.ALWAYS, updated.aiAssistant.tokenDisplayMode)
        } finally {
            runBlocking { settingsRepo.updateAiAssistantSettings { previousAi } }
        }
    }
}

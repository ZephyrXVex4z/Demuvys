// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.LyricsResolutionResult
import com.example.model.AnimationLevel
import com.example.model.EffectsLevel
import com.example.model.FontStyle
import com.example.model.LrcDocument
import com.example.model.LrcLine
import com.example.model.LrcWordSpan
import com.example.model.LyricsQualityType
import com.example.model.LyricsSettings
import com.example.model.LyricsWordEffect
import com.example.model.PlaybackUiState
import com.example.model.Song
import com.example.ui.components.GlobalGlowHaloCache
import com.example.ui.components.MeasuredWordPiece
import com.example.ui.components.NowPlayingLyricsLayout
import com.example.ui.components.computeHaloClipBounds
import com.example.ui.theme.LocalAnimationLevel
import com.example.ui.theme.LocalEffectsLevel
import com.example.ui.theme.LocalHapticsEnabled
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class FluencyLyricsComposeRobolectricTest {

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

    @Test
    fun `compose 150 line word-by-word glow lyrics advances smoothly without parent recompositions`() {
        val lines = (0 until 155).map { idx ->
            val lineStart = idx * 2_000L
            LrcLine(
                timestampMs = lineStart,
                text = "Line $idx alpha beta gamma",
                words = listOf(
                    LrcWordSpan(lineStart, lineStart + 450L, "Line "),
                    LrcWordSpan(lineStart + 450L, lineStart + 900L, "$idx "),
                    LrcWordSpan(lineStart + 900L, lineStart + 1_350L, "alpha "),
                    LrcWordSpan(lineStart + 1_350L, lineStart + 1_750L, "beta")
                )
            )
        }
        val doc = LrcDocument(lines = lines, sourceLabel = "local")
        val song = Song(
            id = 42L,
            uri = "content://test/glow_perf.flac",
            fileName = "glow_perf.flac",
            folderPath = "/Music",
            folderUri = "tree://music",
            title = "Glow Benchmark",
            artist = "Zephyr",
            album = "Fluency",
            albumArtist = "Zephyr",
            year = 2026,
            genre = "Electronic",
            trackNumber = 1,
            discNumber = 1,
            durationMs = 320_000L,
            sizeBytes = 20_000_000L,
            format = "FLAC",
            bitDepth = 24,
            sampleRate = 96_000,
            bitrateKbps = 2400,
            channels = 2,
            lrcUri = null,
            isSingle = false,
            isFavorite = false,
            dateAdded = 1_000L,
            dateModified = 1_000L
        )
        val positionFlow = MutableStateFlow(0L)
        var layoutRecompositionCount = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(
                LocalEffectsLevel provides EffectsLevel.MAX,
                LocalAnimationLevel provides AnimationLevel.NORMAL,
                LocalHapticsEnabled provides false
            ) {
                MaterialTheme {
                    // Observa únicamente el contenedor padre para comprobar que avanzar positionFlow no lo recompone.
                    layoutRecompositionCount++
                    val playbackState = PlaybackUiState(
                        currentSong = song,
                        isPlaying = true,
                        durationMs = song.durationMs,
                        playbackSpeed = 1.0f
                    )
                    NowPlayingLyricsLayout(
                        song = song,
                        playbackState = playbackState,
                        positionMsFlow = positionFlow,
                        lyrics = doc,
                        lyricsResolution = LyricsResolutionResult(
                            document = doc,
                            qualityType = LyricsQualityType.WORD_BY_WORD,
                            sourceLabel = "local"
                        ),
                        albumAccentColor = null,
                        lyricsSettings = LyricsSettings(
                            wordByWordHighlight = true,
                            wordEffect = LyricsWordEffect.GLOW,
                            wordEffectIntensity = 0.85f,
                            smoothClockEnabled = true,
                            autoScroll = true
                        ),
                        appFontStyle = FontStyle.DEFAULT,
                        songOffsetMs = 0L,
                        outputLatencyMs = 150L,
                        showFpsMeter = false,
                        isLyricsFullscreen = false,
                        canCustomizeLyrics = true,
                        canEditMeta = false,
                        canTechInfo = true,
                        canSingles = true,
                        showMoreActionsMenu = false,
                        onToggleMoreActionsMenu = {},
                        onSetLyricsFullscreen = {},
                        onCloseLyrics = {},
                        onToggleFavorite = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onSeekTo = {},
                        onAdjustOffset = {},
                        onOpenOptions = {},
                        onOpenOnlineSearch = {},
                        onSaveLrcBesideSong = {},
                        onSelectVersion = {},
                        onOpenQueue = {},
                        onOpenEqualizer = {},
                        waveformSection = { Box(modifier = Modifier.fillMaxWidth().height(48.dp)) },
                        moreMenuItems = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.waitForIdle()
        val initialParentCompositions = layoutRecompositionCount

        composeRule.onNodeWithTag("synced_lyrics_lazy_column").assertIsDisplayed()
        composeRule.onNodeWithText("Line 0 alpha beta gamma").assertIsDisplayed()

        // Avanzar la posición en múltiples pasos simulando reproducción continua
        for (ms in 200L..12_400L step 300L) {
            positionFlow.value = ms
            composeRule.mainClock.advanceTimeBy(48L)
        }
        repeat(15) {
            composeRule.mainClock.advanceTimeBy(48L)
        }
        composeRule.waitForIdle()

        assertEquals(
            "El avance continuo de positionMsFlow no debe recomponer el contenedor raíz",
            initialParentCompositions,
            layoutRecompositionCount
        )
        // Con outputLatencyMs=150ms y position=12400ms => adjusted=12250ms -> línea 6 (12000ms)
        assertEquals(6, doc.activeLineIndex(positionFlow.value, extraOffsetMs = 150L))
        composeRule.onNodeWithText("Line 6 alpha beta gamma").assertIsDisplayed()
    }

    @Test
    fun `150-line glow at max intensity sustains 60fps overlay with zero parent recompositions and debug overlay copies report`() {
        GlobalGlowHaloCache.invalidate()
        val lines = (0 until 155).map { idx ->
            val lineStart = idx * 2_000L
            LrcLine(
                timestampMs = lineStart,
                text = "Verso $idx brillo fluido",
                words = listOf(
                    LrcWordSpan(lineStart, lineStart + 500L, "Verso "),
                    LrcWordSpan(lineStart + 500L, lineStart + 1_000L, "$idx "),
                    LrcWordSpan(lineStart + 1_000L, lineStart + 1_500L, "brillo "),
                    LrcWordSpan(lineStart + 1_500L, lineStart + 1_900L, "fluido")
                )
            )
        }
        val doc = LrcDocument(lines = lines, sourceLabel = "local")
        val song = Song(
            id = 99L,
            uri = "content://test/glow_max_60fps.flac",
            fileName = "glow_max_60fps.flac",
            folderPath = "/Music",
            folderUri = "tree://music",
            title = "Max Glow Benchmark",
            artist = "Zephyr",
            album = "Fluency",
            albumArtist = "Zephyr",
            year = 2026,
            genre = "Electronic",
            trackNumber = 1,
            discNumber = 1,
            durationMs = 320_000L,
            sizeBytes = 20_000_000L,
            format = "FLAC",
            bitDepth = 24,
            sampleRate = 96_000,
            bitrateKbps = 2400,
            channels = 2,
            lrcUri = null,
            isSingle = false,
            isFavorite = false,
            dateAdded = 1_000L,
            dateModified = 1_000L
        )
        val positionFlow = MutableStateFlow(1_150L)
        var layoutRecompositionCount = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(
                LocalEffectsLevel provides EffectsLevel.MAX,
                LocalAnimationLevel provides AnimationLevel.NORMAL,
                LocalHapticsEnabled provides false
            ) {
                MaterialTheme {
                    layoutRecompositionCount++
                    NowPlayingLyricsLayout(
                        song = song,
                        playbackState = PlaybackUiState(
                            currentSong = song,
                            isPlaying = true,
                            durationMs = song.durationMs,
                            playbackSpeed = 1.0f
                        ),
                        positionMsFlow = positionFlow,
                        lyrics = doc,
                        lyricsResolution = LyricsResolutionResult(
                            document = doc,
                            qualityType = LyricsQualityType.WORD_BY_WORD,
                            sourceLabel = "local"
                        ),
                        albumAccentColor = null,
                        lyricsSettings = LyricsSettings(
                            wordByWordHighlight = true,
                            wordEffect = LyricsWordEffect.GLOW,
                            wordEffectIntensity = 1.0f,
                            wordOffsetMs = 60,
                            smoothClockEnabled = true,
                            autoScroll = true
                        ),
                        appFontStyle = FontStyle.DEFAULT,
                        songOffsetMs = 0L,
                        outputLatencyMs = 0L,
                        showFpsMeter = true,
                        showDebugOverlay = true,
                        isLyricsFullscreen = false,
                        canCustomizeLyrics = true,
                        canEditMeta = false,
                        canTechInfo = true,
                        canSingles = true,
                        showMoreActionsMenu = false,
                        onToggleMoreActionsMenu = {},
                        onSetLyricsFullscreen = {},
                        onCloseLyrics = {},
                        onToggleFavorite = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onSeekTo = {},
                        onAdjustOffset = {},
                        onOpenOptions = {},
                        onOpenOnlineSearch = {},
                        onSaveLrcBesideSong = {},
                        onSelectVersion = {},
                        onOpenQueue = {},
                        onOpenEqualizer = {},
                        waveformSection = { Box(modifier = Modifier.fillMaxWidth().height(48.dp)) },
                        moreMenuItems = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Dejar tiempo para que preheat off-thread termine y el tracker de FPS mida varias ventanas de 350ms a 16ms/frame
        Thread.sleep(150L)
        composeRule.mainClock.advanceTimeBy(32L)
        composeRule.waitForIdle()
        val initialParentCompositions = layoutRecompositionCount

        // Simular > 1 segundo a 60 FPS (70 cuadros de 16ms)
        for (i in 1..70) {
            composeRule.mainClock.advanceTimeBy(16L)
            if (i % 12 == 0) {
                positionFlow.value = 1_150L + i * 16L
            }
        }
        composeRule.waitForIdle()

        assertEquals(
            "El overlay FPS aislado no debe recomponer el contenedor raíz",
            initialParentCompositions,
            layoutRecompositionCount
        )
        composeRule.onNodeWithTag("lyrics_fps_meter_badge").assertIsDisplayed()
        val badgeText = composeRule.onNodeWithTag("lyrics_fps_meter_badge", useUnmergedTree = true)
            .fetchSemanticsNode()
            .children
            .flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }
            .joinToString(" ") { it.text }
        val measuredFps = Regex("(\\d+)\\s+FPS").find(badgeText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        assertTrue("Expected FPS >= 55 on 150+ line GLOW, got '$badgeText'", measuredFps >= 55)
        composeRule.onNodeWithTag("lyrics_sync_debug_overlay").assertIsDisplayed()
        assertTrue(GlobalGlowHaloCache.cacheSizeBytes() <= GlobalGlowHaloCache.MAX_CACHE_BYTES)

        composeRule.onNodeWithTag("lyrics_copy_diagnostics_button").performClick()
        composeRule.mainClock.advanceTimeBy(32L)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Copiado").assertIsDisplayed()
        val cm = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipText = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(clipText.contains("MuZicBit Depurar Letras"))
        assertTrue(clipText.contains("adelanto palabras=+60 ms"))
        GlobalGlowHaloCache.invalidate()
    }

    @Test
    fun `computeHaloClipBounds constrains halo vertically to single visual line`() {
        var measuredLayout: androidx.compose.ui.text.TextLayoutResult? = null
        composeRule.setContent {
            val tm = rememberTextMeasurer()
            measuredLayout = tm.measure("Palabra", style = TextStyle(fontSize = 24.sp))
        }
        composeRule.waitForIdle()
        val layout = measuredLayout!!
        val piece = MeasuredWordPiece(
            wordIndex = 1,
            text = "Palabra",
            startMs = 1000L,
            endMs = 1600L,
            visualLineIndex = 1,
            leftPx = 80f,
            topPx = 60f,
            rightPx = 180f,
            bottomPx = 100f,
            layout = layout
        )
        val clip = computeHaloClipBounds(
            piece = piece,
            prevPiece = MeasuredWordPiece(
                wordIndex = 0, text = "Prev", startMs = 500L, endMs = 1000L,
                visualLineIndex = 1, leftPx = 10f, topPx = 60f, rightPx = 70f, bottomPx = 100f, layout = layout
            ),
            nextPiece = MeasuredWordPiece(
                wordIndex = 2, text = "Next", startMs = 1600L, endMs = 2100L,
                visualLineIndex = 1, leftPx = 190f, topPx = 60f, rightPx = 250f, bottomPx = 100f, layout = layout
            ),
            wordPosMs = 1200L,
            canvasWidth = 400f,
            canvasHeight = 160f,
            verticalMarginPx = 6f,
            extraLeftPadPx = 2f
        )
        // Nunca invade la línea visual superior (y < 54f) ni la inferior (y > 106f) ni la palabra siguiente (x > 189.5f)
        assertTrue(clip.top >= 54f)
        assertTrue(clip.bottom <= 106f)
        assertTrue(clip.right < 190f)
        assertNotNull(clip)
    }
}

package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.model.LrcDocument
import com.example.model.LrcParser
import com.example.model.LyricsAlignment
import com.example.model.LyricsScrollSpeed
import com.example.model.LyricsSettings
import com.example.ui.components.InstrumentalPauseDots
import com.example.ui.components.LyricsCanvasText
import com.example.ui.components.LyricsFpsMeterBadge
import com.example.ui.components.LyricsFpsSample
import com.example.ui.components.SmoothLyricsLineContainer
import com.example.ui.components.findInstrumentalGap
import com.example.ui.components.rememberLyricsFpsTracker
import com.example.ui.components.rememberSmoothLyricsPosition
import com.example.ui.components.rememberSmoothLyricsScrollController
import com.example.ui.components.resolveLyricsColors
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmoothLyricsEngineTest {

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

    private fun build160LineWordTimedLrc(): LrcDocument {
        val sb = StringBuilder()
        var currentMs = 6_000L // Pausa introductoria de 6 s
        for (i in 0 until 160) {
            val lineStart = currentMs
            val w1Start = lineStart
            val w2Start = lineStart + 600L
            val w3Start = lineStart + 1_300L
            val w3End = lineStart + 2_100L
            sb.append("[")
                .append(formatTimestamp(lineStart))
                .append("]<").append(formatTimestamp(w1Start)).append("-").append(formatTimestamp(w2Start)).append(">Verso ")
                .append("<").append(formatTimestamp(w2Start)).append("-").append(formatTimestamp(w3Start)).append(">número ")
                .append("<").append(formatTimestamp(w3Start)).append("-").append(formatTimestamp(w3End)).append(">")
                .append(i + 1)
                .append('\n')
            // Pausa instrumental de 8 segundos después de la línea 20
            currentMs = if (i == 20) lineStart + 10_500L else lineStart + 2_600L
        }
        return LrcParser.parse(sb.toString(), sourceLabel = "test-160")
    }

    private fun formatTimestamp(ms: Long): String {
        val totalSec = ms / 1000L
        val min = totalSec / 60L
        val sec = totalSec % 60L
        val centi = (ms % 1000L) / 10L
        return String.format("%02d:%02d.%02d", min, sec, centi)
    }

    @Test
    fun `160-line word lyrics render smoothly at 60fps without per-frame recomposition and auto-scroll accurately`() {
        val doc = build160LineWordTimedLrc()
        assertEquals(160, doc.lines.size)
        assertTrue(doc.hasEnhancedTiming)

        val posFlow = MutableStateFlow(1_500L)
        val settings = LyricsSettings(
            smoothClockEnabled = true,
            scrollSpeed = LyricsScrollSpeed.NORMAL,
            staggerEnabled = true
        )
        var panelRecompositions = 0
        var latestObservedActiveIndex = -1

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                val smoothPos = rememberSmoothLyricsPosition(
                    playerPositionFlow = posFlow,
                    isPlaying = true,
                    playbackSpeed = 1.0f,
                    isBuffering = false,
                    smoothEnabled = settings.smoothClockEnabled,
                    trackKey = "track-160"
                )
                val fps = rememberLyricsFpsTracker(enabled = true)
                val colors = resolveLyricsColors(settings, Color.Cyan, null)
                val activeIndex by remember(doc) {
                    derivedStateOf { doc.activeLineIndex(smoothPos.value, 0L) }
                }
                val activeGap by remember(doc) {
                    derivedStateOf { findInstrumentalGap(doc.lines, smoothPos.value) }
                }
                val listState = rememberLazyListState()
                val cascadeState = rememberSmoothLyricsScrollController(
                    listState = listState,
                    activeIndex = activeIndex,
                    autoScrollEnabled = true,
                    scrollSpeed = settings.scrollSpeed,
                    useMotion = true,
                    staggerEnabled = settings.staggerEnabled,
                    lineCount = doc.lines.size
                )

                SideEffect {
                    panelRecompositions++
                    latestObservedActiveIndex = activeIndex
                }

                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .height(420.dp)
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(doc.lines, key = { idx, l -> "${l.timestampMs}_$idx" }) { idx, line ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (idx == 0 && activeGap?.afterLineIndex == -1) {
                                    InstrumentalPauseDots(
                                        gapState = activeGap,
                                        alignment = LyricsAlignment.CENTER,
                                        activeColor = colors.activeWord,
                                        secondaryColor = colors.secondaryGradient,
                                        effectivePositionProvider = { smoothPos.value }
                                    )
                                }
                                SmoothLyricsLineContainer(
                                    lineIndex = idx,
                                    activeIndex = activeIndex,
                                    isHighlighted = idx == activeIndex,
                                    isPlainOnly = false,
                                    lyricsSettings = settings,
                                    useMotion = true,
                                    allowBlur = true,
                                    scaleOrigin = TransformOrigin.Center,
                                    cascadeState = cascadeState,
                                    modifier = if (idx == activeIndex) Modifier.testTag("active_lyric_line_$idx") else Modifier
                                ) { focusProvider ->
                                    LyricsCanvasText(
                                        line = line,
                                        nextLineTimestampMs = doc.lines.getOrNull(idx + 1)?.timestampMs,
                                        isHighlighted = idx == activeIndex,
                                        isPast = activeIndex >= 0 && idx < activeIndex,
                                        isPlainOnly = false,
                                        fontFamily = FontFamily.SansSerif,
                                        baseWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        lyricsSettings = settings,
                                        resolvedColors = colors,
                                        effectivePositionProvider = { smoothPos.value },
                                        focusProvider = focusProvider
                                    )
                                }
                            }
                        }
                    }

                    LyricsFpsMeterBadge(sample = if (fps.fps > 0) fps else LyricsFpsSample())
                }
            }
        }

        // En t=1500ms debe mostrarse la pausa instrumental introductoria y el medidor FPS
        composeRule.mainClock.advanceTimeBy(64L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lyrics_instrumental_dots").assertIsDisplayed()
        composeRule.onNodeWithTag("lyrics_fps_meter_badge").assertIsDisplayed()

        // Simular 60 frames (1 segundo a 60 FPS) durante la línea 0 (sin cambiar de línea aún)
        val recompositionsBeforeFrames = panelRecompositions
        posFlow.value = 6_200L
        composeRule.mainClock.advanceTimeBy(32L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("active_lyric_line_0").assertIsDisplayed()

        val recompositionsDuringSteadyLine = panelRecompositions
        for (frame in 1..60) {
            composeRule.mainClock.advanceTimeBy(16L)
            if (frame % 12 == 0) {
                posFlow.value = 6_200L + (frame * 16L)
            }
        }
        composeRule.waitForIdle()

        // El contenedor raíz NO debe recomponerse en cada uno de los 60 frames
        val deltaDuring60Fps = panelRecompositions - recompositionsDuringSteadyLine
        assertTrue(
            "Expected minimal panel recompositions across 60 frames, got $deltaDuring60Fps (total since seek=${panelRecompositions - recompositionsBeforeFrames})",
            deltaDuring60Fps <= 4
        )

        // Salto a línea 100 para verificar scroll fluido en 160 líneas
        posFlow.value = doc.lines[100].timestampMs + 300L
        repeat(40) { composeRule.mainClock.advanceTimeBy(16L) }
        composeRule.waitForIdle()
        assertEquals(100, latestObservedActiveIndex)
        composeRule.onNodeWithTag("active_lyric_line_100").assertIsDisplayed()
    }
}

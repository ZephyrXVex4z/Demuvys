package com.example

import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.model.EqBandGenerator
import com.example.model.EqMode
import com.example.model.EqState
import com.example.model.LrcParser
import com.example.terminal.CommandTokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun lrcParser_parsesTimestampsAndFindsActiveLine() {
        val raw = """
            [offset:500]
            [00:10.00]Primera línea
            [00:25.50][01:02.100]Estribillo
        """.trimIndent()
        val doc = LrcParser.parse(raw)
        assertEquals(3, doc.lines.size)
        assertEquals(500L, doc.offsetMs)
        assertEquals("Primera línea", doc.lines[0].text)
        assertEquals(10_000L, doc.lines[0].timestampMs)
        assertEquals(0, doc.activeLineIndex(12_000L))
        assertEquals(1, doc.activeLineIndex(30_000L))
        assertEquals(0, doc.activeLineIndex(27_000L, extraOffsetMs = 2_000L))
    }

    @Test
    fun lrcParser_parsesEnhancedWordTiming() {
        val raw = """
            [00:12.00]<00:12.00>Hola <00:12.50>mundo <00:13.20>musical
            [00:15.00]Siguiente línea
        """.trimIndent()
        val doc = LrcParser.parse(raw)
        assertTrue(doc.hasEnhancedTiming)
        assertEquals("Hola mundo musical", doc.lines[0].text)
        assertEquals(3, doc.lines[0].words.size)
        assertEquals("Hola ", doc.lines[0].words[0].text)
        assertEquals(12_000L, doc.lines[0].words[0].startMs)
        assertEquals(12_500L, doc.lines[0].words[0].endMs)
        assertEquals(15_000L, doc.lines[0].words[2].endMs)
    }

    @Test
    fun eqBandGenerator_supports10To31BandsAndResampling() {
        val ten = EqBandGenerator.createBands(10, listOf(6f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
        val thirtyOne = EqBandGenerator.resampleBands(ten, 31)
        assertEquals(10, ten.size)
        assertEquals(31, thirtyOne.size)
        assertTrue(thirtyOne.first().gainDb > 4f)
    }

    @Test
    fun commandTokenizer_preservesQuotedArguments() {
        val tokens = CommandTokenizer.tokenize("eq preset \"Bass Boost\"")
        assertEquals(listOf("eq", "preset", "Bass Boost"), tokens)
        val lyricsTokens = CommandTokenizer.tokenize("lyrics preset \"Karaoke\"")
        assertEquals(listOf("lyrics", "preset", "Karaoke"), lyricsTokens)
    }

    @Test
    fun equalizerCurve_reflectsBoostedGain() {
        val state = EqState(
            enabled = true,
            mode = EqMode.ADVANCED,
            bandCount = 10,
            bands = EqBandGenerator.createBands(10, listOf(6f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
        )
        val curve = ZephyrEqualizerAudioProcessor.computeFrequencyResponseDb(
            state = state,
            frequenciesHz = floatArrayOf(15f, 31.25f, 1000f)
        )
        assertTrue("Expected >4 dB at 15Hz, got ${curve[0]}", curve[0] > 4.0f)
        assertTrue("Expected ~3 dB at corner 31.25Hz, got ${curve[1]}", curve[1] > 2.5f)
        assertTrue("Expected ~0 dB at 1kHz, got ${curve[2]}", kotlin.math.abs(curve[2]) < 0.5f)
    }
}

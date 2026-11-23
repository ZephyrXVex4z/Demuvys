package com.example

import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.model.EqBandGenerator
import com.example.model.EqMode
import com.example.model.EqState
import com.example.model.LrcParser
import com.example.model.SmartField
import com.example.model.SmartOperator
import com.example.model.SmartPlaylist
import com.example.model.SmartPlaylistEvaluator
import com.example.model.SmartRule
import com.example.model.SmartSortBy
import com.example.model.Song
import com.example.terminal.CommandTokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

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

    @Test
    fun smartPlaylistEvaluator_filtersAndSortsAndParsesExpressions() {
        val songs = listOf(
            Song(
                id = 1L, uri = "content://1", fileName = "a.flac", folderPath = "/music", folderUri = "tree://1",
                title = "Time", artist = "Pink Floyd", album = "DSOTM", albumArtist = "Pink Floyd",
                year = 1973, genre = "Prog Rock", composer = "Waters", trackNumber = 4, discNumber = 1,
                durationMs = 420_000L, sizeBytes = 40_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                bitrateKbps = 2800, channels = 2, lrcUri = null, isSingle = false, isFavorite = true,
                dateAdded = 0L, dateModified = 0L, playCount = 12
            ),
            Song(
                id = 2L, uri = "content://2", fileName = "b.mp3", folderPath = "/music", folderUri = "tree://1",
                title = "Demo", artist = "Indie Band", album = "EP", albumArtist = "Indie Band",
                year = 2022, genre = "Indie", composer = "", trackNumber = 1, discNumber = 1,
                durationMs = 180_000L, sizeBytes = 4_000_000L, format = "MP3", bitDepth = 16, sampleRate = 44_100,
                bitrateKbps = 320, channels = 2, lrcUri = null, isSingle = false, isFavorite = false,
                dateAdded = 0L, dateModified = 0L, playCount = 0
            ),
            Song(
                id = 3L, uri = "content://3", fileName = "c.flac", folderPath = "/music", folderUri = "tree://1",
                title = "Echoes", artist = "Pink Floyd", album = "Meddle", albumArtist = "Pink Floyd",
                year = 1971, genre = "Prog Rock", composer = "Wright", trackNumber = 6, discNumber = 1,
                durationMs = 1_400_000L, sizeBytes = 120_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 192_000,
                bitrateKbps = 5200, channels = 2, lrcUri = null, isSingle = false, isFavorite = false,
                dateAdded = 0L, dateModified = 0L, playCount = 5
            )
        )

        val hiResPink = SmartPlaylist(
            name = "Pink Hi-Res",
            matchAll = true,
            rules = listOf(
                SmartRule(SmartField.ARTIST, SmartOperator.CONTAINS, "pink"),
                SmartRule(SmartField.SAMPLE_RATE, SmartOperator.GREATER_OR_EQUAL, "96000")
            ),
            sortBy = SmartSortBy.QUALITY_DESC,
            limitCount = 10
        )
        val matched = SmartPlaylistEvaluator.evaluate(hiResPink, songs)
        assertEquals(listOf(3L, 1L), matched.map { it.id })

        val expr = SmartPlaylistEvaluator.parseRuleExpression("samplerate>=96000")
        assertNotNull(expr)
        assertEquals(SmartField.SAMPLE_RATE, expr!!.field)
        assertEquals(SmartOperator.GREATER_OR_EQUAL, expr.operator)
        assertEquals("96000", expr.value)
    }

    @Test
    fun libraryToolsAnalyzer_computesDeterministicSha256() {
        val data = "Zephyr Offline Lossless Audio".toByteArray(Charsets.UTF_8)
        val h1 = LibraryToolsAnalyzer.computeSha256(ByteArrayInputStream(data))
        val h2 = LibraryToolsAnalyzer.computeSha256(ByteArrayInputStream(data))
        assertEquals(64, h1.length)
        assertEquals(h1, h2)
    }
}

package com.example

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.example.audio.AudioDeviceMonitor
import com.example.audio.ChannelProcessingAudioProcessor
import com.example.audio.CrossfeedAudioProcessor
import com.example.audio.DitherAudioProcessor
import com.example.audio.DynamicRangeCompressorAudioProcessor
import com.example.audio.NormalizationAudioProcessor
import com.example.audio.ReplayGainAudioProcessor
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.audio.ZephyrLabAudioProcessor
import com.example.data.scanner.AudioHeaderParser
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.CrossfeedPreset
import com.example.model.CustomizationAndLabCodec
import com.example.model.DetectedAudioDeviceInfo
import com.example.model.EqBandGenerator
import com.example.model.EqMode
import com.example.model.EqState
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.LrcParser
import com.example.model.PersonalizationSettings
import com.example.model.PlayerBackgroundMode
import com.example.model.ReplayGainMetadata
import com.example.model.ReplayGainMode
import com.example.model.SmartField
import com.example.model.SmartOperator
import com.example.model.SmartPlaylist
import com.example.model.SmartPlaylistEvaluator
import com.example.model.SmartRule
import com.example.model.SmartSortBy
import com.example.model.Song
import com.example.model.SongSwipeAction
import com.example.model.WaveformConfig
import com.example.model.WaveformStyle
import com.example.model.ZephyrLabSettings
import com.example.terminal.CommandResult
import com.example.terminal.CommandTokenizer
import com.example.terminal.ZxScriptInterpreter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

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
        assertTrue("Expected ~0 dB at 1kHz, got ${curve[2]}", abs(curve[2]) < 0.5f)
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

    @Test
    fun replayGainAudioProcessor_appliesModePreampAndClipProtection() {
        val proc = ReplayGainAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        proc.flush()

        proc.updateTrackMetadata(
            ReplayGainMetadata(
                trackGainDb = -6.0f,
                trackPeak = 0.9f,
                albumGainDb = 6.0f,
                albumPeak = 0.9f
            )
        )
        proc.updateSettings(
            AudioDspSettings(
                replayGainEnabled = true,
                replayGainMode = ReplayGainMode.TRACK,
                replayGainPreampDb = 0f,
                replayGainPreventClipping = true
            )
        )
        val outTrack = processStereoFloats(proc, floatArrayOf(0.8f, -0.4f))
        // -6 dB ≈ 0.501187 lineal
        assertEquals(0.4009f, outTrack[0], 0.01f)
        assertEquals(-0.2005f, outTrack[1], 0.01f)

        // Modo ALBUM (+6 dB => ~1.995x), con peak 0.9 y anti-clipping <= 0.99 / 0.9 = 1.1x
        proc.updateSettings(
            AudioDspSettings(
                replayGainEnabled = true,
                replayGainMode = ReplayGainMode.ALBUM,
                replayGainPreampDb = 0f,
                replayGainPreventClipping = true
            )
        )
        val gainClamped = proc.computeEffectiveLinearGain()
        assertTrue("Expected clip-protected gain ~1.1, got $gainClamped", gainClamped <= 1.11f)
    }

    @Test
    fun normalizationAudioProcessor_attenuatesHotSignalTowardTarget() {
        val proc = NormalizationAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        proc.flush()
        proc.updateSettings(AudioDspSettings(normalizationEnabled = true, normalizationTargetDb = -18f))

        // Señal fuerte cerca de 0.9f durante 24000 muestras (~0.5 s)
        val hotSamples = FloatArray(48_000) { 0.85f }
        val out = processStereoFloats(proc, hotSamples)
        assertTrue("Expected gain attenuation < 0 dB, got ${proc.currentAppliedGainDb}", proc.currentAppliedGainDb < -1.0f)
        assertTrue(out.last() < 0.85f)
    }

    @Test
    fun channelProcessingAudioProcessor_handlesMonoSwapAndPhaseInvert() {
        val proc = ChannelProcessingAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        proc.flush()

        // Mono + invertir fase izquierda y derecha
        proc.updateSettings(AudioDspSettings(monoEnabled = true, invertPhaseLeft = true, invertPhaseRight = false))
        val monoOut = processStereoFloats(proc, floatArrayOf(0.8f, 0.2f))
        assertEquals(-0.5f, monoOut[0], 0.001f)
        assertEquals(0.5f, monoOut[1], 0.001f)

        // Intercambio L/R con fase derecha invertida
        proc.updateSettings(AudioDspSettings(monoEnabled = false, swapChannels = true, invertPhaseRight = true))
        val swapOut = processStereoFloats(proc, floatArrayOf(0.7f, -0.3f))
        assertEquals(-0.3f, swapOut[0], 0.001f)
        assertEquals(-0.7f, swapOut[1], 0.001f)
    }

    @Test
    fun crossfeedCompressorAndDither_processWithoutNaNOrOverflow() {
        // 1. Crossfeed con señal solo en canal izquierdo debe filtrarse parcialmente al derecho
        val crossfeed = CrossfeedAudioProcessor()
        crossfeed.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        crossfeed.flush()
        crossfeed.updateSettings(
            AudioDspSettings(crossfeedEnabled = true, crossfeedPreset = CrossfeedPreset.MEIER, crossfeedLevelPercent = 70)
        )
        val inputOnlyLeft = FloatArray(2048) { idx -> if (idx % 2 == 0) 0.8f else 0.0f }
        val cfOut = processStereoFloats(crossfeed, inputOnlyLeft)
        assertTrue("Expected cross-bleed in right channel", cfOut.drop(100).filterIndexed { i, _ -> i % 2 == 1 }.any { abs(it) > 0.01f })
        assertTrue(cfOut.all { !it.isNaN() && abs(it) <= 1.0f })

        // 2. Compresor reduce picos por encima del umbral
        val comp = DynamicRangeCompressorAudioProcessor()
        comp.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        comp.flush()
        comp.updateSettings(
            AudioDspSettings(
                compressorEnabled = true,
                compressorThresholdDb = -20f,
                compressorRatio = 6.0f,
                compressorAttackMs = 2f,
                compressorReleaseMs = 100f,
                compressorMakeupGainDb = 0f
            )
        )
        val loud = FloatArray(4096) { 0.9f }
        val compOut = processStereoFloats(comp, loud)
        assertTrue("Expected positive gain reduction dB, got ${comp.currentGainReductionDb}", comp.currentGainReductionDb > 2.0f)
        assertTrue(compOut.last() < 0.9f)

        // 3. Dither 16-bit produce valores acotados y sin NaN
        val dither = DitherAudioProcessor()
        dither.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        dither.flush()
        dither.updateSettings(AudioDspSettings(ditherEnabled = true, ditherTargetBits = 16, ditherNoiseShaping = true))
        val dithOut = processStereoFloats(dither, floatArrayOf(0.0f, 0.25f, -0.25f, 0.5f))
        assertEquals(4, dithOut.size)
        assertTrue(dithOut.all { !it.isNaN() && abs(it) <= 1.0f })
    }

    @Test
    fun audioHeaderParser_parsesReplayGainFromVorbisAndId3Bytes() {
        val vorbisBytes = (
            "fLaC....REPLAYGAIN_TRACK_GAIN=-5.42 dB\n" +
                "REPLAYGAIN_TRACK_PEAK=0.981200\n" +
                "REPLAYGAIN_ALBUM_GAIN=-6.10 dB\n" +
                "REPLAYGAIN_ALBUM_PEAK=0.995000"
            ).toByteArray(Charsets.ISO_8859_1)
        val rgFlac = AudioHeaderParser.parseReplayGainFromBytes(vorbisBytes, "flac")
        assertEquals(-5.42f, rgFlac.trackGainDb ?: 0f, 0.01f)
        assertEquals(0.9812f, rgFlac.trackPeak ?: 0f, 0.001f)
        assertEquals(-6.10f, rgFlac.albumGainDb ?: 0f, 0.01f)
        assertEquals(0.995f, rgFlac.albumPeak ?: 0f, 0.001f)

        val mp3Bytes = ("ID3...TXXX...REPLAYGAIN_TRACK_GAIN\u0000-3.25 dB").toByteArray(Charsets.ISO_8859_1)
        val rgMp3 = AudioHeaderParser.parseReplayGainFromBytes(mp3Bytes, "mp3")
        assertEquals(-3.25f, rgMp3.trackGainDb ?: 0f, 0.01f)
    }

    @Test
    fun evaluateResampling_detectsMismatchAndCleanUsbDacPass() {
        val usbDac = DetectedAudioDeviceInfo(
            id = 7,
            productName = "FiiO KA13",
            deviceType = AudioOutputDeviceType.USB_DAC,
            androidTypeCode = 22,
            androidTypeLabel = "USB DAC",
            sampleRatesHz = listOf(44100, 48000, 96000, 192000),
            encodingsLabels = listOf("PCM 24-bit", "PCM Float 32-bit"),
            channelCounts = listOf(2),
            isActive = true
        )
        val hiResSong = Song(
            id = 10L, uri = "u10", fileName = "hires.flac", folderPath = "/f", folderUri = "t",
            title = "Aria", artist = "Bach", album = "Goldberg", albumArtist = "Bach",
            year = 2020, genre = "Classical", composer = "Bach", trackNumber = 1, discNumber = 1,
            durationMs = 300_000, sizeBytes = 90_000_000, format = "FLAC", bitDepth = 24,
            sampleRate = 96_000, bitrateKbps = 3200, channels = 2, lrcUri = null,
            isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L
        )

        val (cleanResample, cleanMsg) = AudioDeviceMonitor.evaluateResampling(
            song = hiResSong,
            sourceSr = 96_000,
            decoderSr = 96_000,
            pipelineSr = 96_000,
            device = usbDac,
            dsp = AudioDspSettings()
        )
        assertFalse(cleanResample)
        assertTrue(cleanMsg.contains("Sin remuestreo"))

        val (sinkResample, sinkMsg) = AudioDeviceMonitor.evaluateResampling(
            song = hiResSong,
            sourceSr = 96_000,
            decoderSr = 96_000,
            pipelineSr = 48_000,
            device = usbDac,
            dsp = AudioDspSettings()
        )
        assertTrue(sinkResample)
        assertTrue(sinkMsg.contains("AudioSink remuestrea"))
    }

    @Test
    fun zephyrLabAudioProcessor_loadsWavIrAppliesFftConvolutionAndMeasuresLufs() {
        val labProc = ZephyrLabAudioProcessor()
        labProc.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        labProc.flush()

        // Construir WAV 16-bit estéreo válido con impulso en muestra 0 (1.0f) y silencio después
        val wavFrames = 256
        val dataSize = wavFrames * 4
        val wavBytes = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(2) // Stereo
            putInt(48_000)
            putInt(48_000 * 4)
            putShort(4)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
            // Impulso con pico en frame 0 y eco en frame 10
            for (i in 0 until wavFrames) {
                val v: Short = when (i) {
                    0 -> 20_000
                    10 -> 10_000
                    else -> 0
                }
                putShort(v)
                putShort(v)
            }
        }.array()

        val loadRes = labProc.loadImpulseResponseBytes(wavBytes, "TestRoom.wav")
        assertTrue(loadRes.isSuccess)

        labProc.updateSettings(
            ZephyrLabSettings(
                lufsAnalysisEnabled = true,
                convolverEnabled = true,
                convolverIrName = "TestRoom.wav",
                convolverMixPercent = 100,
                convolverPreampDb = 0f,
                experimentalVisualizerStyle = ExperimentalVisualizerStyle.VU_LUFS
            )
        )

        // Procesar >1 segundo a 48 kHz para que el medidor LUFS Momentáneo + Integrado calcule valores reales
        val chunkFrames = 2048
        val chunk = FloatArray(chunkFrames * 2) { idx ->
            if (idx % 2 == 0) 0.35f * kotlin.math.sin(2.0 * Math.PI * 1000.0 * (idx / 2) / 48_000.0).toFloat()
            else 0.35f * kotlin.math.sin(2.0 * Math.PI * 1000.0 * (idx / 2) / 48_000.0).toFloat()
        }
        repeat(24) {
            val out = processStereoFloats(labProc, chunk)
            assertEquals(chunk.size, out.size)
            assertTrue(out.all { !it.isNaN() && abs(it) <= 1.0f })
        }

        val telemetry = labProc.lufsTelemetry.value
        assertTrue("Expected active convolver", telemetry.convolverActive)
        assertTrue("Expected non-silent momentary LUFS, got ${telemetry.momentaryLufs}", telemetry.momentaryLufs > -40f)
        assertTrue("Expected non-silent true peak dBTP, got ${telemetry.truePeakDbTp}", telemetry.truePeakDbTp > -30f)
    }

    @Test
    fun zxInterpreter_sandboxBlocksShellInjectionAndSystemPaths() {
        val interpreter = ZxScriptInterpreter { _, _ -> CommandResult("ok") }
        assertNotNull(interpreter.validateSandboxLine("echo hi && rm -rf /"))
        assertNotNull(interpreter.validateSandboxLine("help; ls"))
        assertNotNull(interpreter.validateSandboxLine("echo `whoami`"))
        assertNotNull(interpreter.validateSandboxLine("/system/bin/sh"))
        assertNotNull(interpreter.validateSandboxLine("su -c id"))
        assertEquals(null, interpreter.validateSandboxLine("lab lufs on"))
        assertEquals(null, interpreter.validateSandboxLine("echo \"Hola \$SONG_TITLE\""))
    }

    @Test
    fun capabilityModels_enforceHierarchyWarningsAndLibraryTabFiltering() {
        assertTrue(com.example.experience.ExperienceMode.SIMPLE.includes(com.example.experience.ExperienceMode.SIMPLE))
        assertFalse(com.example.experience.ExperienceMode.SIMPLE.includes(com.example.experience.ExperienceMode.ADVANCED))
        assertTrue(com.example.experience.ExperienceMode.ADVANCED.includes(com.example.experience.ExperienceMode.SIMPLE))
        assertFalse(com.example.experience.ExperienceMode.ADVANCED.includes(com.example.experience.ExperienceMode.EXPERIMENTAL))
        assertTrue(com.example.experience.ExperienceMode.EXPERIMENTAL.includes(com.example.experience.ExperienceMode.ADVANCED))

        assertEquals(
            com.example.experience.ExperienceMode.EXPERIMENTAL,
            com.example.experience.ExperienceMode.fromKey("EXPERIMENTAL")
        )
        assertEquals(
            com.example.experience.ExperienceMode.SIMPLE,
            com.example.experience.ExperienceMode.fromKey("unknown_key")
        )

        assertFalse(com.example.experience.FeatureStability.STABLE.requiresWarningBeforeEnable)
        assertTrue(com.example.experience.FeatureStability.BETA.requiresWarningBeforeEnable)
        assertTrue(com.example.experience.FeatureStability.EXPERIMENTAL.requiresWarningBeforeEnable)
        assertTrue(com.example.experience.FeatureStability.UNSTABLE.requiresWarningBeforeEnable)
        assertFalse(com.example.experience.FeatureStability.COMING_SOON.requiresWarningBeforeEnable)

        val lufsDesc = com.example.experience.CapabilityDescriptor(
            id = com.example.experience.CapabilityIds.LAB_LUFS,
            title = "LUFS",
            description = "Desc",
            minimumMode = com.example.experience.ExperienceMode.EXPERIMENTAL,
            stability = com.example.experience.FeatureStability.EXPERIMENTAL
        )
        val unackedSnap = com.example.experience.CapabilitySnapshot(
            experienceState = com.example.experience.ExperienceState(
                hasSelectedExperience = true,
                mode = com.example.experience.ExperienceMode.EXPERIMENTAL
            ),
            descriptors = mapOf(lufsDesc.id to lufsDesc),
            enabledCapabilityIds = setOf(lufsDesc.id)
        )
        assertTrue(unackedSnap.isEnabled(lufsDesc.id))
        assertTrue(unackedSnap.requiresWarning(lufsDesc.id))

        val ackedSnap = unackedSnap.copy(
            experienceState = unackedSnap.experienceState.copy(acknowledgedWarnings = setOf(lufsDesc.id))
        )
        assertFalse(ackedSnap.requiresWarning(lufsDesc.id))

        val simpleTabs = com.example.experience.CapabilityManager.allowedLibraryTabs(
            snapshot = com.example.experience.CapabilitySnapshot(),
            userConfiguredTabs = listOf(
                com.example.model.LibraryTab.SONGS,
                com.example.model.LibraryTab.SINGLES,
                com.example.model.LibraryTab.ALBUMS
            )
        )
        assertEquals(listOf(com.example.model.LibraryTab.SONGS, com.example.model.LibraryTab.ALBUMS), simpleTabs)

        val onlySinglesFallback = com.example.experience.CapabilityManager.allowedLibraryTabs(
            snapshot = com.example.experience.CapabilitySnapshot(),
            userConfiguredTabs = listOf(com.example.model.LibraryTab.SINGLES)
        )
        assertEquals(listOf(com.example.model.LibraryTab.SONGS), onlySinglesFallback)

        val advancedTabs = com.example.experience.CapabilityManager.allowedLibraryTabs(
            snapshot = com.example.experience.CapabilitySnapshot(
                enabledCapabilityIds = setOf(com.example.experience.CapabilityIds.SINGLES_AND_SMART_PLAYLISTS)
            ),
            userConfiguredTabs = listOf(
                com.example.model.LibraryTab.SONGS,
                com.example.model.LibraryTab.SINGLES
            )
        )
        assertEquals(listOf(com.example.model.LibraryTab.SONGS, com.example.model.LibraryTab.SINGLES), advancedTabs)
    }

    @Test
    fun zxInterpreter_analyzeScriptDetectsSandboxAndSensitiveOps() {
        val registry = com.example.terminal.CommandRegistry()
        com.example.terminal.BuiltInCommands.registerAll(registry)
        val interpreter = ZxScriptInterpreter { _, _ -> CommandResult("ok") }

        val cleanScript = """
            # Configuración de noche
            set TEMA amoled
            fn aplicar(t)
              theme set ${'$'}t
            endfn
            aplicar ${'$'}TEMA
        """.trimIndent()
        val cleanReport = interpreter.analyzeScript(cleanScript, registry)
        assertTrue(cleanReport.isValid)
        assertTrue(cleanReport.sandboxErrors.isEmpty())
        assertTrue(cleanReport.unknownCommands.isEmpty())
        assertTrue(cleanReport.sensitiveOperations.isEmpty())

        val sensitiveScript = """
            theme set amoled
            library prune
            script delete viejo.zx
            plugin disable lab_lufs
            restore latest
        """.trimIndent()
        val sensitiveReport = interpreter.analyzeScript(sensitiveScript, registry)
        assertTrue(sensitiveReport.isValid)
        assertEquals(4, sensitiveReport.sensitiveOperations.size)

        val unsafeScript = """
            echo hola && rm -rf /
            comando_inexistente 123
        """.trimIndent()
        val unsafeReport = interpreter.analyzeScript(unsafeScript, registry)
        assertFalse(unsafeReport.isValid)
        assertTrue(unsafeReport.sandboxErrors.isNotEmpty())
        assertTrue(unsafeReport.unknownCommands.isNotEmpty())
    }

    @Test
    fun equalizerProcessor_cascadesBandsBasicAndBassBoostRegardlessOfEqMode() {
        // Parte 1: Aunque EqMode sea BASIC, deben aplicarse en cascada bandas paramétricas + básicos + bass boost
        val bands = EqBandGenerator.createBands(10, listOf(0f, 0f, 0f, 0f, 0f, 9f, 0f, 0f, 0f, 0f))
        val basicModeWithPreset = EqState(
            enabled = true,
            mode = EqMode.BASIC,
            bandCount = 10,
            bands = bands,
            basicBassDb = -8f,
            basicMidDb = 0f,
            basicTrebleDb = 0f,
            bassBoostPercent = 0,
            preampDb = 0f,
            limiterEnabled = false
        )
        val curve = ZephyrEqualizerAudioProcessor.computeFrequencyResponseDb(
            state = basicModeWithPreset,
            frequenciesHz = floatArrayOf(60f, 1000f),
            sampleRate = 96_000
        )
        assertTrue("Expected basicBassDb attenuation at 60Hz, got ${curve[0]}", curve[0] < -5.0f)
        assertTrue("Expected parametric 1kHz band boost in BASIC mode, got ${curve[1]}", curve[1] > 7.0f)

        val proc = ZephyrEqualizerAudioProcessor()
        proc.updateEqState(basicModeWithPreset)
        val outFormat = proc.configure(AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_24BIT))
        assertEquals(96_000, outFormat.sampleRate)
        assertEquals(C.ENCODING_PCM_FLOAT, outFormat.encoding)
        proc.flush()

        // Señal de 1 kHz a -18 dBFS (amplitud 0.125) en 24-bit / 96 kHz
        val tone1k = FloatArray(4096 * 2) { idx ->
            val n = idx / 2
            (0.125 * kotlin.math.sin(2.0 * Math.PI * 1000.0 * n / 96_000.0)).toFloat()
        }
        val out = processStereo24Bit(proc, tone1k)
        val peakTail = out.drop(out.size / 2).maxOf { abs(it) }
        // +9 dB ≈ 2.818x -> 0.125 * 2.818 ≈ 0.352
        assertTrue("Expected 1kHz parametric boost (>0.28) even in BASIC mode, got $peakTail", peakTail > 0.28f)
    }

    @Test
    fun equalizerProcessor_acceptsUpdateBeforeConfigureAndReportsLiveDiagnostics() {
        val proc = ZephyrEqualizerAudioProcessor()
        val preState = EqState(
            enabled = true,
            mode = EqMode.BASIC,
            bands = EqBandGenerator.createBands(10, listOf(4f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 3f)),
            basicBassDb = 2f,
            bassBoostPercent = 25
        )
        // Llamar ANTES de onConfigure
        proc.updateEqState(preState)
        assertFalse(proc.liveDiagnostics.value.processorActive)

        proc.configure(AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_24BIT))
        proc.flush()

        val diag = proc.liveDiagnostics.value
        assertTrue(diag.processorActive)
        assertTrue(diag.eqEnabled)
        assertEquals(96_000, diag.sampleRateHz)
        assertEquals("PCM 24-bit", diag.inputEncodingLabel)
        // 2 bandas paramétricas + basicBass + bassBoost = 4 filtros activos
        assertEquals(4, diag.userFilterCount)
        assertEquals(4, diag.activeFilterCount)
    }

    @Test
    fun equalizerProcessor_smoothsGainChangesWithoutClicks() {
        val proc = ZephyrEqualizerAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_FLOAT))
        proc.flush()

        val flat = EqState(enabled = true, mode = EqMode.ADVANCED, preampDb = 0f, limiterEnabled = false)
        proc.updateEqState(flat)

        val freq = 1000.0
        val amp = 0.2
        val chunk1 = FloatArray(1024 * 2) { idx ->
            val n = idx / 2
            (amp * kotlin.math.sin(2.0 * Math.PI * freq * n / 96_000.0)).toFloat()
        }
        val out1 = processStereoFloats(proc, chunk1)

        // Salto brusco de +12 dB en 1 kHz mid-stream
        val boostedBands = EqBandGenerator.createBands(10, listOf(0f, 0f, 0f, 0f, 0f, 12f, 0f, 0f, 0f, 0f))
        proc.updateEqState(flat.copy(bands = boostedBands))

        val chunk2 = FloatArray(2048 * 2) { idx ->
            val n = 1024 + (idx / 2)
            (amp * kotlin.math.sin(2.0 * Math.PI * freq * n / 96_000.0)).toFloat()
        }
        val out2 = processStereoFloats(proc, chunk2)

        val boundaryDiff = abs(out2[0] - out1[out1.size - 2])
        assertTrue("Expected smooth transition across gain change without click, diff=$boundaryDiff", boundaryDiff < 0.08f)
        val tailPeak = out2.drop(out2.size - 512).maxOf { abs(it) }
        assertTrue("Expected smoothed transition to reach boosted gain, tailPeak=$tailPeak", tailPeak > 0.6f)
    }

    @Test
    fun adaptiveEq_analyzesFiveBandsClamps6DbCompensatesAndFreezesAt24Bit96kHz() {
        assertEquals(com.example.model.AdaptiveGenreProfile.ROCK, com.example.model.AdaptiveGenreProfile.fromMetadataGenre("Progressive Rock"))
        assertEquals(com.example.model.AdaptiveGenreProfile.ELECTRONIC, com.example.model.AdaptiveGenreProfile.fromMetadataGenre("Melodic Techno"))
        assertEquals(com.example.model.AdaptiveGenreProfile.HIP_HOP, com.example.model.AdaptiveGenreProfile.fromMetadataGenre("Boom Bap Rap"))
        assertEquals(com.example.model.AdaptiveGenreProfile.NEUTRAL, com.example.model.AdaptiveGenreProfile.fromMetadataGenre("Experimental Avant"))

        val proc = ZephyrEqualizerAudioProcessor()
        proc.configure(AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_24BIT))
        proc.flush()
        proc.setAdaptiveCapabilityEnabled(true)
        proc.setTrackGenre("Rock")

        val adaptiveState = EqState(
            enabled = true,
            mode = EqMode.ADVANCED,
            limiterEnabled = true,
            adaptive = com.example.model.AdaptiveEqSettings(
                enabled = true,
                intensityPercent = 100,
                speed = com.example.model.AdaptiveEqSpeed.FAST,
                mode = com.example.model.AdaptiveEqMode.BOTH,
                frozen = false
            )
        )
        proc.updateEqState(adaptiveState)

        // Simular ~2.2 s a 96 kHz con señal cargada en 80 Hz y 1 kHz para activar integración larga sin bombeo
        val framesPerChunk = 4096
        val chunk = FloatArray(framesPerChunk * 2)
        var sampleCounter = 0
        repeat(52) {
            for (f in 0 until framesPerChunk) {
                val t = sampleCounter.toDouble() / 96_000.0
                val s = (0.45 * kotlin.math.sin(2.0 * Math.PI * 80.0 * t) +
                    0.25 * kotlin.math.sin(2.0 * Math.PI * 1000.0 * t)).toFloat()
                chunk[f * 2] = s
                chunk[f * 2 + 1] = s
                sampleCounter++
            }
            val out = processStereo24Bit(proc, chunk)
            assertEquals(chunk.size, out.size)
            assertTrue(out.all { !it.isNaN() && abs(it) <= 1.0f })
        }

        val diag = proc.liveDiagnostics.value
        assertTrue(diag.adaptiveEnabled)
        assertEquals("Rock", diag.adaptiveProfileName)
        assertEquals(5, diag.adaptiveBandOffsetsDb.size)
        assertTrue(
            "Expected adaptive band offsets within ±6 dB, got ${diag.adaptiveBandOffsetsDb}",
            diag.adaptiveBandOffsetsDb.all { it in -6.0f..6.0f }
        )
        assertTrue(
            "Expected non-zero adaptive correction after >2s integration, got ${diag.adaptiveBandOffsetsDb}",
            diag.adaptiveBandOffsetsDb.any { abs(it) > 0.2f }
        )

        val response = ZephyrEqualizerAudioProcessor.computeAdaptiveResponseDb(
            bandOffsetsDb = diag.adaptiveBandOffsetsDb,
            compensationDb = diag.adaptiveCompensationDb,
            frequenciesHz = floatArrayOf(80f, 1000f, 12000f),
            sampleRate = 96_000
        )
        assertEquals(3, response.size)
        assertTrue(response.all { !it.isNaN() && it in -18f..18f })

        // Congelar y verificar que las bandas congeladas permanecen estables aunque cambie el género
        val frozenSnapshot = proc.getCurrentAdaptiveOffsetsList()
        proc.updateEqState(
            adaptiveState.copy(
                adaptive = adaptiveState.adaptive.copy(
                    frozen = true,
                    frozenOffsetsDb = frozenSnapshot
                )
            )
        )
        proc.setTrackGenre("Vocal")
        repeat(6) {
            processStereo24Bit(proc, chunk)
        }
        val afterFreeze = proc.getCurrentAdaptiveOffsetsList()
        for (i in 0 until 5) {
            assertEquals(frozenSnapshot[i], afterFreeze[i], 0.15f)
        }
    }

    @Test
    fun animationLevel_parsesKeysAndAliases() {
        assertEquals(com.example.model.AnimationLevel.NORMAL, com.example.model.AnimationLevel.fromKey("normal"))
        assertEquals(com.example.model.AnimationLevel.NORMAL, com.example.model.AnimationLevel.fromKey("ON"))
        assertEquals(com.example.model.AnimationLevel.REDUCED, com.example.model.AnimationLevel.fromKey("reduced"))
        assertEquals(com.example.model.AnimationLevel.REDUCED, com.example.model.AnimationLevel.fromKey("Reducida"))
        assertEquals(com.example.model.AnimationLevel.OFF, com.example.model.AnimationLevel.fromKey("off"))
        assertEquals(com.example.model.AnimationLevel.OFF, com.example.model.AnimationLevel.fromKey("desactivada"))
        assertEquals(null, com.example.model.AnimationLevel.fromKey("invalid_level"))
    }

    @Test
    fun lrcParser_supportsMetrolistAppleWordFormatsBilingualAndPlainFallback() {
        // 1. Metrolist / Apple rango explícito y XML + pares de corchetes
        val raw = """
            [00:10.00]<00:10.00-00:10.50>Hola <00:10.50-00:11.20>mundo
            [00:10.02]Hello world
            <00:15.00>Brilla </00:15.60><00:15.60>fuerte</00:16.40>
            [00:20.00]Canta [00:20.50] [00:20.55]libre[00:21.30]
        """.trimIndent()
        val doc = LrcParser.parse(raw, sourceLabel = "metrolist")
        assertTrue(doc.hasEnhancedTiming)
        assertTrue(doc.hasBilingualLines)
        assertEquals(3, doc.lines.size)

        val line0 = doc.lines[0]
        assertEquals("Hola mundo", line0.text)
        assertEquals("Hello world", line0.secondaryText)
        assertEquals(2, line0.words.size)
        assertEquals(0.5f, line0.words[0].progressAt(10_250L), 0.01f)
        assertEquals(1.0f, line0.words[0].progressAt(10_600L), 0.01f)
        assertEquals(0.0f, line0.words[1].progressAt(10_400L), 0.01f)

        val line1 = doc.lines[1]
        assertEquals("Brilla fuerte", line1.text)
        assertEquals(15_000L, line1.words[0].startMs)
        assertEquals(15_600L, line1.words[0].endMs)
        assertEquals(16_400L, line1.words[1].endMs)

        val line2 = doc.lines[2]
        assertEquals("Canta libre", line2.text)
        assertEquals(2, line2.words.size)

        // 2. Degradación limpia a texto plano cuando no hay marcas de tiempo
        val plain = LrcParser.parseOrPlain("Primera estrofa\nSegunda estrofa", sourceLabel = "lrclib")
        assertTrue(plain.isPlainOnly)
        assertEquals(2, plain.lines.size)
        assertEquals(-1, plain.activeLineIndex(5_000L))
    }

    @Test
    fun effectsLevelAndExtendedLyricsEnums_parseAliasesAndSync() {
        assertEquals(com.example.model.EffectsLevel.MAX, com.example.model.EffectsLevel.fromKey("máximo"))
        assertEquals(com.example.model.EffectsLevel.BALANCED, com.example.model.EffectsLevel.fromKey("equilibrado"))
        assertEquals(com.example.model.EffectsLevel.MIN, com.example.model.EffectsLevel.fromKey("mínimo"))
        assertEquals(com.example.model.EffectsLevel.OFF, com.example.model.EffectsLevel.fromKey("off"))
        assertEquals(com.example.model.AnimationLevel.NORMAL, com.example.model.EffectsLevel.BALANCED.toAnimationLevel())
        assertEquals(com.example.model.AnimationLevel.REDUCED, com.example.model.EffectsLevel.MIN.toAnimationLevel())
        assertEquals(com.example.model.AnimationLevel.OFF, com.example.model.EffectsLevel.OFF.toAnimationLevel())

        assertEquals(com.example.model.LyricsWordEffect.WAVE, com.example.model.LyricsWordEffect.fromKey("onda"))
        assertEquals(com.example.model.LyricsWordEffect.SUBTLE_VIBRATION, com.example.model.LyricsWordEffect.fromKey("vibración"))
        assertEquals(com.example.model.LyricsLineTransition.APPLE_MUSIC, com.example.model.LyricsLineTransition.fromKey("apple"))
    }

    @Test
    fun smoothLyricsClock_extrapolates60FpsMonotonicallyRespectsSpeedPauseAndSeekSnap() {
        val timeSource = kotlin.time.TestTimeSource()
        val clock = com.example.ui.components.SmoothLyricsClock(timeSource)
        clock.reset(10_000L)

        // Simular 12 cuadros a 60 FPS (16.67 ms por cuadro) entre actualizaciones de 200 ms del reproductor
        val samples = mutableListOf<Long>()
        clock.onPlayerSample(10_000L, isPlaying = true, playbackSpeed = 1.0f, isBuffering = false)
        repeat(12) {
            timeSource += kotlin.time.Duration.parse("16.666667ms")
            samples += clock.stepFrame(
                isPlaying = true,
                playbackSpeed = 1.0f,
                isBuffering = false,
                smoothEnabled = true
            )
        }

        // Debe haber progresado suave y monotónicamente (~200 ms en 12 frames) sin saltos hacia atrás
        for (i in 1 until samples.size) {
            assertTrue("Clock must not move backward: ${samples[i - 1]} -> ${samples[i]}", samples[i] >= samples[i - 1])
        }
        assertTrue("Expected extrapolated pos ~10200ms, got ${samples.last()}", samples.last() in 10_190L..10_210L)

        // Deriva leve del ticker (ej. reporta 10_175 cuando el reloj ya va en ~10_200): NO retrocede
        val afterSmallDrift = clock.onPlayerSample(10_175L, isPlaying = true, playbackSpeed = 1.0f, isBuffering = false)
        assertTrue("Must not jump backwards on <=500ms drift", afterSmallDrift >= samples.last())

        // Velocidad 1.5x debe avanzar ~150 ms en 100 ms reales
        clock.reset(20_000L)
        clock.onPlayerSample(20_000L, isPlaying = true, playbackSpeed = 1.5f, isBuffering = false)
        timeSource += kotlin.time.Duration.parse("100ms")
        val fastPos = clock.stepFrame(isPlaying = true, playbackSpeed = 1.5f, isBuffering = false, smoothEnabled = true)
        assertTrue("Expected ~20150ms at 1.5x, got $fastPos", fastPos in 20_140L..20_160L)

        // Pausa y buffering congelan el reloj
        timeSource += kotlin.time.Duration.parse("100ms")
        val pausedPos = clock.stepFrame(isPlaying = false, playbackSpeed = 1.5f, isBuffering = false, smoothEnabled = true)
        assertEquals(fastPos, pausedPos)
        val bufferingPos = clock.stepFrame(isPlaying = true, playbackSpeed = 1.5f, isBuffering = true, smoothEnabled = true)
        assertEquals(fastPos, bufferingPos)

        // Seek > 500 ms hace snap exacto
        val snappedForward = clock.onPlayerSample(45_000L, isPlaying = true, playbackSpeed = 1.0f, isBuffering = false)
        assertEquals(45_000L, snappedForward)
        val snappedBackward = clock.onPlayerSample(5_000L, isPlaying = true, playbackSpeed = 1.0f, isBuffering = false)
        assertEquals(5_000L, snappedBackward)
    }

    @Test
    fun findInstrumentalGap_detectsLongPausesWithFadeEnvelope() {
        val lines = listOf(
            com.example.model.LrcLine(
                timestampMs = 8_000L,
                text = "Inicio vocal",
                words = listOf(com.example.model.LrcWordSpan(8_000L, 10_000L, "Inicio vocal"))
            ),
            com.example.model.LrcLine(
                timestampMs = 19_000L,
                text = "Despues del puente",
                words = listOf(com.example.model.LrcWordSpan(19_000L, 21_000L, "Despues del puente"))
            ),
            com.example.model.LrcLine(
                timestampMs = 23_000L,
                text = "Cierre rapido"
            )
        )

        // Pausa introductoria (>= 5 s antes de 8_000 ms)
        val introGap = com.example.ui.components.findInstrumentalGap(lines, positionMs = 3_500L)
        assertNotNull(introGap)
        assertEquals(-1, introGap!!.afterLineIndex)
        assertTrue(introGap.opacityAt(3_500L) > 0.9f)
        assertTrue(introGap.opacityAt(7_900L) < 0.4f)

        // Pausa instrumental entre 10_000 ms y 19_000 ms (9 s)
        val midGap = com.example.ui.components.findInstrumentalGap(lines, positionMs = 14_000L)
        assertNotNull(midGap)
        assertEquals(0, midGap!!.afterLineIndex)
        assertTrue(midGap.progressAt(14_000L) in 0.3f..0.7f)

        // Pausa corta entre 21_000 ms y 23_000 ms (2 s < 5 s) no muestra puntos
        val shortGap = com.example.ui.components.findInstrumentalGap(lines, positionMs = 21_800L)
        assertEquals(null, shortGap)
    }

    @Test
    fun lastFmSigner_computesStandardMd5SignatureAndExcludesFormatAndCallback() {
        val params = mapOf(
            "method" to "auth.getSession",
            "api_key" to "testKey123",
            "token" to "tokABC",
            "format" to "json",
            "callback" to "ignoredCb"
        )
        val sig = com.example.data.remote.LastFmSigner.computeSignature(params, "mySecret")
        // Orden alfabético excluyendo format/callback: api_keytestKey123methodauth.getSessiontokentokABCmySecret
        val expectedInput = "api_keytestKey123methodauth.getSessiontokentokABCmySecret"
        val digest = java.security.MessageDigest.getInstance("MD5")
            .digest(expectedInput.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        assertEquals(32, sig.length)
        assertEquals(digest, sig)
    }

    @Test
    fun lastFmTitleCleaner_stripsFeaturingClausesOnlyWhenEnabled() {
        assertEquals(
            "Midnight City",
            com.example.model.LastFmTitleCleaner.clean("Midnight City (feat. M83 Singers)", enabled = true)
        )
        assertEquals(
            "Starboy",
            com.example.model.LastFmTitleCleaner.clean("Starboy [Feat. Daft Punk]", enabled = true)
        )
        assertEquals(
            "Daft Punk",
            com.example.model.LastFmTitleCleaner.clean("Daft Punk ft. Pharrell Williams", enabled = true)
        )
        assertEquals(
            "Midnight City (feat. M83 Singers)",
            com.example.model.LastFmTitleCleaner.clean("Midnight City (feat. M83 Singers)", enabled = false)
        )
    }

    @Test
    fun lastFmSettingsCodec_roundTripsConfigurationWithoutCredentials() {
        val original = com.example.model.LastFmSettings(
            enabled = true,
            networkEnabled = true,
            paused = true,
            apiBaseUrl = "https://libre.fm/2.0/",
            authBaseUrl = "https://libre.fm/api/auth/",
            sourceFilter = com.example.model.LastFmScrobbleSource.BOTH,
            minTrackDurationSec = 45,
            cleanFeaturing = false,
            excludedFolders = listOf("/storage/podcasts", "/storage/ringtones"),
            excludedArtists = listOf("Podcast Host", "White Noise"),
            autoSyncOnReconnect = false,
            syncLikesEnabled = false
        )
        val encodedJson = com.example.model.LastFmSettingsCodec.encode(original)
        val decoded = com.example.model.LastFmSettingsCodec.decode(encodedJson)
        assertEquals(original, decoded)
        val encodedText = encodedJson.toString()
        assertFalse(encodedText.contains("apiSecret"))
        assertFalse(encodedText.contains("sessionKey"))
    }

    @Test
    fun lastFmApiClient_scrobbleBatchFormatsIndexedParamsAndMapsErrors() = kotlinx.coroutines.runBlocking {
        val capturedRequests = mutableListOf<com.example.data.remote.LastFmHttpRequest>()
        val client = com.example.data.remote.LastFmApiClient { req ->
            capturedRequests += req
            when {
                req.formBody?.contains("method=track.scrobble") == true ->
                    com.example.data.remote.LastFmHttpResponse(
                        statusCode = 200,
                        body = """{"scrobbles":{"@attr":{"accepted":2,"ignored":0}}}"""
                    )
                req.formBody?.contains("method=track.love") == true ->
                    com.example.data.remote.LastFmHttpResponse(
                        statusCode = 200,
                        body = """{"error":9,"message":"Invalid session key"}"""
                    )
                else ->
                    com.example.data.remote.LastFmHttpResponse(
                        statusCode = 200,
                        body = """{"error":29,"message":"Rate limit exceeded"}"""
                    )
            }
        }

        val batchResp = client.scrobbleBatch(
            apiBaseUrl = com.example.model.DEFAULT_LASTFM_API_URL,
            apiKey = "k",
            apiSecret = "s",
            sessionKey = "sk1",
            items = listOf(
                com.example.data.remote.LastFmScrobbleBatchItem(1L, "Artist A", "Track 1", 1700000001L, album = "Album A"),
                com.example.data.remote.LastFmScrobbleBatchItem(2L, "Artist B", "Track 2", 1700000300L, durationSeconds = 210)
            )
        )
        assertEquals(2, batchResp.acceptedCount)
        assertEquals(0, batchResp.ignoredCount)
        val body = capturedRequests.first().formBody.orEmpty()
        assertTrue(body.contains("artist%5B0%5D=Artist+A"))
        assertTrue(body.contains("track%5B1%5D=Track+2"))
        assertTrue(body.contains("api_sig="))

        val reloginEx = runCatching {
            client.setTrackLoved(com.example.model.DEFAULT_LASTFM_API_URL, "k", "s", "sk1", "Artist A", "Track 1", true)
        }.exceptionOrNull() as? com.example.data.remote.LastFmApiException
        assertNotNull(reloginEx)
        assertEquals(9, reloginEx!!.errorCode)
        assertTrue(reloginEx.requiresRelogin)

        val rateLimitEx = runCatching {
            client.updateNowPlaying(com.example.model.DEFAULT_LASTFM_API_URL, "k", "s", "sk1", "Artist A", "Track 1")
        }.exceptionOrNull() as? com.example.data.remote.LastFmApiException
        assertNotNull(rateLimitEx)
        assertEquals(29, rateLimitEx!!.errorCode)
        assertTrue(rateLimitEx.isRetryable)
    }

    @Test
    fun appIcon_allBuiltInPathsParseWithoutErrorAndResolveAliases() {
        assertTrue(com.example.model.AppIcon.entries.size >= 60)
        val parser = androidx.compose.ui.graphics.vector.PathParser()
        for (icon in com.example.model.AppIcon.entries) {
            val outlineNodes = parser.parsePathString(icon.outlinePath).toNodes()
            assertTrue("outlinePath empty for ${icon.key}", outlineNodes.isNotEmpty())
            val filledNodes = parser.parsePathString(icon.filledPath).toNodes()
            assertTrue("filledPath empty for ${icon.key}", filledNodes.isNotEmpty())
            if (icon.accentPath.isNotBlank()) {
                val accentNodes = parser.parsePathString(icon.accentPath).toNodes()
                assertTrue("accentPath empty for ${icon.key}", accentNodes.isNotEmpty())
            }
        }
        assertEquals(com.example.model.AppIcon.ARROW_BACK, com.example.model.AppIcon.fromKey("ic_back"))
        assertEquals(com.example.model.AppIcon.EQUALIZER, com.example.model.AppIcon.fromKey("eq"))
        assertEquals(com.example.model.AppIcon.FAVORITE, com.example.model.AppIcon.fromKey("heart"))
        assertEquals(com.example.model.AppIcon.PLAY, com.example.model.AppIcon.fromKey("icon_play"))
    }

    @Test
    fun iconCustomizationSettings_presetsComputeEffectiveValuesAndNormalizeHex() {
        val minimal = com.example.model.IconCustomizationSettings(style = com.example.model.AppIconStyle.MINIMAL)
        assertEquals(com.example.model.AppIconFillMode.OUTLINE, minimal.effectiveFillMode())
        assertEquals(0f, minimal.effectiveFillAlpha(), 0.001f)

        val modern = com.example.model.IconCustomizationSettings(style = com.example.model.AppIconStyle.MODERN)
        assertEquals(com.example.model.AppIconFillMode.DUOTONE, modern.effectiveFillMode())
        assertEquals(0.24f, modern.effectiveFillAlpha(), 0.001f)

        val bold = com.example.model.IconCustomizationSettings(style = com.example.model.AppIconStyle.BOLD)
        assertEquals(com.example.model.AppIconFillMode.FILLED, bold.effectiveFillMode())
        assertEquals(1f, bold.effectiveFillAlpha(), 0.001f)

        val sharp = com.example.model.IconCustomizationSettings(style = com.example.model.AppIconStyle.SHARP)
        assertEquals(0, sharp.effectiveRoundnessPercent())

        val custom = com.example.model.IconCustomizationSettings(
            style = com.example.model.AppIconStyle.CUSTOM,
            strokeWidthDp = 5.0f,
            cornerRoundnessPercent = 120,
            fillMode = com.example.model.AppIconFillMode.DUOTONE,
            fillOpacityPercent = 42,
            colorMode = com.example.model.AppIconColorMode.CUSTOM,
            customColorHex = "#aa44ff",
            activePackName = "StudioPack"
        )
        assertEquals(3.2f, custom.effectiveStrokeWidthDp(), 0.001f)
        assertEquals(100, custom.effectiveRoundnessPercent())
        assertEquals(0.42f, custom.effectiveFillAlpha(), 0.001f)
        assertEquals("#AA44FF", com.example.model.IconSettingsCodec.normalizeHexColor("#aa44ff"))
        assertEquals("#00E5FF", com.example.model.IconSettingsCodec.normalizeHexColor("invalid"))
    }

    @Test
    fun svgSanitizer_acceptsValidGeometryAndRejectsMaliciousPayloads() {
        val validSvg = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 48 48">
                <circle cx="24" cy="24" r="10"/>
                <rect x="4" y="4" width="12" height="8"/>
                <line x1="2" y1="2" x2="40" y2="40"/>
                <path d="M6,6 L42,6"/>
            </svg>
        """.trimIndent()
        val parsed = com.example.data.icons.SvgSanitizer.sanitizeSvgDocument(validSvg)
        assertNotNull(parsed)
        assertEquals(48f, parsed!!.viewportWidth, 0.01f)
        assertEquals(48f, parsed.viewportHeight, 0.01f)

        assertEquals(null, com.example.data.icons.SvgSanitizer.sanitizeSvgDocument("<svg><script>alert(1)</script><path d=\"M0,0 L10,10\"/></svg>"))
        assertEquals(null, com.example.data.icons.SvgSanitizer.sanitizeSvgDocument("<svg onload=\"evil()\"><path d=\"M0,0 L10,10\"/></svg>"))
        assertEquals(null, com.example.data.icons.SvgSanitizer.sanitizeSvgDocument("<svg><foreignObject/><path d=\"M0,0 L10,10\"/></svg>"))
        assertEquals(null, com.example.data.icons.SvgSanitizer.sanitizePathOnly("javascript:alert(1)"))
        assertEquals(null, com.example.data.icons.SvgSanitizer.sanitizePathOnly("M0,0 L10,10 !invalid"))
    }

    @Test
    fun appIconsEngine_buildsAndCachesVectorsAndAppliesCustomPackOverrides() {
        com.example.ui.icons.AppIcons.clearCache()
        val settings = com.example.model.IconCustomizationSettings(style = com.example.model.AppIconStyle.MODERN)
        val v1 = com.example.ui.icons.AppIcons.vectorFor(com.example.model.AppIcon.PLAY, settings = settings)
        val v2 = com.example.ui.icons.AppIcons.vectorFor(com.example.model.AppIcon.PLAY, settings = settings)
        assertTrue(v1 === v2)
        assertEquals(1, com.example.ui.icons.AppIcons.cacheSize())

        val pack = com.example.data.icons.IconPackData(
            name = "TestPack",
            revision = 99L,
            glyphs = mapOf(
                com.example.model.AppIcon.PLAY.key to com.example.data.icons.IconPackGlyph("M4,4 L20,12 L4,20 Z", 24f, 24f)
            )
        )
        val customVector = com.example.ui.icons.AppIcons.vectorFor(
            icon = com.example.model.AppIcon.PLAY,
            settings = settings,
            activePack = pack
        )
        assertFalse(customVector === v1)
        assertEquals(2, com.example.ui.icons.AppIcons.cacheSize())
    }

    @Test
    fun djTrackAnalyzer_detects128BpmBeatGridKeyAndBarCounter() {
        val sr = 44_100
        val seconds = 12
        val totalFrames = sr * seconds
        val pcm = FloatArray(totalFrames * 2)
        val beatSamples = (60.0 / 128.0 * sr).toInt()
        for (i in 0 until totalFrames) {
            val posInBeat = i % beatSamples
            val kick = if (posInBeat < 2200) {
                val env = kotlin.math.exp(-posInBeat / 650.0).toFloat()
                kotlin.math.sin(2.0 * Math.PI * 60.0 * posInBeat / sr).toFloat() * env * 0.9f
            } else 0f
            val pad = kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sr).toFloat() * 0.12f
            val sample = (kick + pad).coerceIn(-1f, 1f)
            pcm[i * 2] = sample
            pcm[i * 2 + 1] = sample
        }

        val analysis = com.example.dj.audio.DjTrackAnalyzer.analyzeInterleavedPcm(
            songUri = "content://dj/kick128",
            interleavedStereo = pcm,
            sampleRateHz = sr
        )
        assertTrue("Expected BPM near 128 but got ${analysis.bpm}", kotlin.math.abs(analysis.bpm - 128f) <= 2.5f)
        assertTrue(analysis.beatGridMs.size >= 20)
        assertTrue(analysis.waveformPeaks.size == 360)
        assertFalse(analysis.musicalKey == "—")

        val (bar1, beat1) = com.example.dj.audio.DjTrackAnalyzer.computeBarAndBeat(0L, 120f, 0L)
        assertEquals(1, bar1)
        assertEquals(1, beat1)
        val (bar2, beat2) = com.example.dj.audio.DjTrackAnalyzer.computeBarAndBeat(2500L, 120f, 0L)
        assertEquals(2, bar2)
        assertEquals(2, beat2)
        assertTrue(com.example.dj.audio.DjTrackAnalyzer.camelotDistance("8A Am", "9A Em") <= 1)
    }

    @Test
    fun djDspUnitsAndResampler_preserveAudioWithoutClippingOrNan() {
        val sr = 44_100
        val srcFrames = 4_410
        val src = FloatArray(srcFrames * 2) { idx ->
            val f = idx / 2
            kotlin.math.sin(2.0 * Math.PI * 440.0 * f / sr).toFloat() * 0.6f
        }
        val resampled = com.example.dj.audio.DjStereoResampler.resampleInterleaved(src, 44_100, 48_000)
        assertEquals(4_800 * 2, resampled.size)
        assertTrue(resampled.all { it.isFinite() })

        val (eqA, eqB) = com.example.dj.audio.CrossfaderMath.computeGains(0.5f, com.example.dj.model.CrossfaderCurve.EQUAL_POWER)
        assertEquals(0.7071f, eqA, 0.01f)
        assertEquals(0.7071f, eqB, 0.01f)

        val eqUnit = com.example.dj.audio.DeckEqAndFilterUnit(48_000)
        eqUnit.updateParams(0f, 0f, 0f, killLow = true, killMid = false, killHigh = false, filterSweep = 0f)
        val subBass = FloatArray(4096) { idx ->
            val f = idx / 2
            kotlin.math.sin(2.0 * Math.PI * 70.0 * f / 48_000.0).toFloat()
        }
        eqUnit.processBlock(subBass, 2048, gainLinear = 1f)
        val tailRms = kotlin.math.sqrt(subBass.drop(2048).map { it * it }.average())
        assertTrue("Expected Kill Low to attenuate 70Hz heavily, rms=$tailRms", tailRms < 0.12)

        val limiter = com.example.dj.audio.MasterLimiterUnit(48_000)
        val hotBlock = FloatArray(512) { 1.8f }
        val reading = limiter.processBlock(hotBlock, 256, masterGainDb = 3f)
        assertTrue(reading.limitingApplied)
        assertTrue(hotBlock.all { kotlin.math.abs(it) <= 0.967f && it.isFinite() })

        val reader = com.example.dj.audio.DjPitchAndTempoDeckReader(48_000)
        val source = com.example.dj.audio.InMemoryStereoPcmSource(48_000, FloatArray(48_000 * 2) { 0.25f })
        val out = FloatArray(2048 * 2)
        val nextPos = reader.renderFrames(
            source = source,
            destInterleaved = out,
            outFrames = 2048,
            tempoRatio = 1.08f,
            keyLock = true,
            pitchSemitones = 0f,
            loopEnabled = false,
            loopStartFrame = 0L,
            loopEndFrame = 0L
        )
        assertTrue(nextPos > 0.0)
        assertTrue(out.all { it.isFinite() })
    }

    @Test
    fun autoDjPlannerAndOfflineTransitionBlock_orderHarmonicallyAndBlendSmoothly() {
        val songs = listOf(
            Song(id = 1L, uri = "content://1", fileName = "1.flac", folderPath = "/m", folderUri = "u", title = "One", artist = "A", album = "Al", albumArtist = "A", year = 2024, genre = "Elec", trackNumber = 1, discNumber = 1, durationMs = 200_000L, sizeBytes = 1000L, format = "FLAC", bitDepth = 24, sampleRate = 48000, bitrateKbps = 1500, channels = 2, lrcUri = null, isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L),
            Song(id = 2L, uri = "content://2", fileName = "2.flac", folderPath = "/m", folderUri = "u", title = "Two", artist = "A", album = "Al", albumArtist = "A", year = 2024, genre = "Elec", trackNumber = 2, discNumber = 1, durationMs = 210_000L, sizeBytes = 1000L, format = "FLAC", bitDepth = 24, sampleRate = 48000, bitrateKbps = 1500, channels = 2, lrcUri = null, isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L),
            Song(id = 3L, uri = "content://3", fileName = "3.flac", folderPath = "/m", folderUri = "u", title = "Three", artist = "A", album = "Al", albumArtist = "A", year = 2024, genre = "Elec", trackNumber = 3, discNumber = 1, durationMs = 190_000L, sizeBytes = 1000L, format = "FLAC", bitDepth = 24, sampleRate = 48000, bitrateKbps = 1500, channels = 2, lrcUri = null, isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L)
        )
        val analyses = mapOf(
            "content://1" to com.example.dj.model.DjTrackAnalysis("content://1", 128f, 0L, emptyList(), "8A Am", 0.8f, FloatArray(8), 48000, 200_000L),
            "content://2" to com.example.dj.model.DjTrackAnalysis("content://2", 116f, 0L, emptyList(), "5A Cm", 0.3f, FloatArray(8), 48000, 210_000L),
            "content://3" to com.example.dj.model.DjTrackAnalysis("content://3", 126f, 0L, emptyList(), "9A Em", 0.6f, FloatArray(8), 48000, 190_000L)
        )
        val bpmOrdered = com.example.dj.mix.AutoDjPlanner.sortSongsForAutoDj(songs, analyses, com.example.dj.model.AutoDjSortMode.BPM_ASC)
        assertEquals(listOf("content://2", "content://3", "content://1"), bpmOrdered.map { it.uri })

        val harmonicOrdered = com.example.dj.mix.AutoDjPlanner.sortSongsForAutoDj(songs, analyses, com.example.dj.model.AutoDjSortMode.HARMONIC_BPM)
        assertEquals("content://2", harmonicOrdered.first().uri)

        val outBuf = FloatArray(1024 * 2) { 1f }
        val inBuf = FloatArray(1024 * 2) { 0f }
        val blended = com.example.dj.mix.MixOfflineRenderer.applyTransitionMixBlock(
            outgoing = outBuf,
            incoming = inBuf,
            frames = 1024,
            sampleRateHz = 48_000,
            type = com.example.dj.model.MixTransitionType.CROSSFADE,
            curve = com.example.dj.model.MixTransitionCurve.EQUAL_POWER,
            effectParam = 0.5f
        )
        assertEquals(1f, blended[0], 0.01f)
        assertEquals(0.707f, blended[1024], 0.03f)
        assertEquals(0f, blended.last(), 0.01f)
    }

    @Test
    fun lrcParser_parsesTtmlWordSpansTranslationAndRejectsXxe() {
        val validTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:10.00" end="00:13.00">
                    <span begin="00:10.00" end="00:10.50">Shine</span>
                    <span begin="00:10.50" end="00:11.20">bright</span>
                    <span ttm:role="x-translation">Brilla fuerte</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        assertTrue(LrcParser.looksLikeTtml(validTtml))
        val doc = LrcParser.parse(validTtml, sourceLabel = "ttml")
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, doc.qualityType())
        assertTrue(doc.hasEnhancedTiming)
        assertTrue(doc.hasBilingualLines)
        assertEquals(1, doc.lines.size)
        assertEquals(2, doc.lines[0].words.size)
        assertEquals("Shine", doc.lines[0].words[0].text.trim())
        assertEquals(10_000L, doc.lines[0].words[0].startMs)
        assertEquals(10_500L, doc.lines[0].words[0].endMs)
        assertEquals("Brilla fuerte", doc.lines[0].secondaryText)

        val exportedLrc = LrcParser.toEnhancedLrc(doc)
        assertTrue(exportedLrc.contains("[00:10.00]<00:10.00>"))
        assertTrue(exportedLrc.contains("<00:10.50>"))
        assertTrue(exportedLrc.contains("Brilla fuerte"))

        val xxeTtml = """
            <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <tt><body><div><p begin="00:01.00" end="00:02.00">&xxe;</p></div></body></tt>
        """.trimIndent()
        val xxeDoc = LrcParser.parseTtml(xxeTtml)
        assertTrue(xxeDoc.isEmpty)
    }

    @Test
    fun lrcParser_detectsQualityTypesAndConvertsToEnhancedLrc() {
        assertEquals(
            com.example.model.LyricsQualityType.WORD_BY_WORD,
            LrcParser.detectQualityType("[00:01.00]<00:01.00>Una <00:01.40>palabra")
        )
        assertEquals(
            com.example.model.LyricsQualityType.LINE_BY_LINE,
            LrcParser.detectQualityType("[00:01.00]Solo linea")
        )
        assertEquals(
            com.example.model.LyricsQualityType.PLAIN_TEXT,
            LrcParser.detectQualityType("Linea sin tiempo\nOtra linea")
        )
        assertEquals(com.example.model.LyricsQualityType.NONE, LrcParser.detectQualityType("   "))
    }

    @Test
    fun lyricsCandidateRanker_prioritizesWordByWordAndDurationTolerance() {
        val query = com.example.lyrics.LyricsSearchQuery(
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            durationMs = 200_000L
        )
        val lineCandidate = com.example.lyrics.LyricsProviderResult(
            providerId = "lrclib",
            providerName = "LRCLIB",
            remoteId = 1L,
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            durationSec = 200.0,
            instrumental = false,
            syncedLyrics = "[00:10.00]Waiting in a car",
            plainLyrics = "Waiting in a car"
        )
        val wordCloseCandidate = com.example.lyrics.LyricsProviderResult(
            providerId = "lrclib",
            providerName = "LRCLIB",
            remoteId = 2L,
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            durationSec = 202.0,
            instrumental = false,
            syncedLyrics = "[00:10.00]<00:10.00>Waiting <00:10.50>in <00:10.80>a <00:11.00>car",
            plainLyrics = ""
        )
        val plainCandidate = com.example.lyrics.LyricsProviderResult(
            providerId = "lrclib",
            providerName = "LRCLIB",
            remoteId = 3L,
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            durationSec = 200.0,
            instrumental = false,
            syncedLyrics = "",
            plainLyrics = "Waiting in a car"
        )
        val wordFarDurationCandidate = com.example.lyrics.LyricsProviderResult(
            providerId = "lrclib",
            providerName = "LRCLIB",
            remoteId = 4L,
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            durationSec = 240.0,
            instrumental = false,
            syncedLyrics = "[00:10.00]<00:10.00>Waiting <00:10.50>car",
            plainLyrics = ""
        )

        val ranked = com.example.lyrics.LyricsCandidateRanker.rankAll(
            listOf(plainCandidate, lineCandidate, wordFarDurationCandidate, wordCloseCandidate),
            query
        )
        assertEquals(listOf(2L, 4L, 1L, 3L), ranked.map { it.remoteId })
    }

    private fun processStereoFloats(processor: AudioProcessor, samples: FloatArray): FloatArray {
        val input = ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { input.putFloat(it) }
        input.flip()
        processor.queueInput(input)
        val outBuf = processor.output.order(ByteOrder.LITTLE_ENDIAN)
        val result = FloatArray(outBuf.remaining() / 4)
        for (i in result.indices) {
            result[i] = outBuf.float
        }
        return result
    }

    private fun processStereo24Bit(processor: AudioProcessor, samples: FloatArray): FloatArray {
        val input = ByteBuffer.allocateDirect(samples.size * 3).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            val q = (s.coerceIn(-1f, 0.999999f) * 8388607f).toInt()
            input.put((q and 0xFF).toByte())
            input.put(((q ushr 8) and 0xFF).toByte())
            input.put(((q ushr 16) and 0xFF).toByte())
        }
        input.flip()
        processor.queueInput(input)
        val outBuf = processor.output.order(ByteOrder.LITTLE_ENDIAN)
        val result = FloatArray(outBuf.remaining() / 4)
        for (i in result.indices) {
            result[i] = outBuf.float
        }
        return result
    }
}

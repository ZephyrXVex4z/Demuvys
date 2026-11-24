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
}

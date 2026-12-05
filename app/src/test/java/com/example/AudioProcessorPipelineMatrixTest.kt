// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.content.Context
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioDeviceMonitor
import com.example.audio.ChannelProcessingAudioProcessor
import com.example.audio.CrossfeedAudioProcessor
import com.example.audio.DitherAudioProcessor
import com.example.audio.DynamicRangeCompressorAudioProcessor
import com.example.audio.FloatSafeSonicAudioProcessor
import com.example.audio.FloatToPcm16AudioProcessor
import com.example.audio.HearingProtectionManager
import com.example.audio.NormalizationAudioProcessor
import com.example.audio.PlaybackController
import com.example.audio.ReplayGainAudioProcessor
import com.example.audio.ZephyrAudioProcessorChain
import com.example.audio.ZephyrDspCoordinator
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.audio.ZephyrLabAudioProcessor
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.experience.CapabilityManager
import com.example.logging.ZephyrLogManager
import com.example.model.AudioDspSettings
import com.example.model.EqBandConfig
import com.example.model.EqState
import com.example.model.OutputEncodingPreference
import com.example.model.ReplayGainMetadata
import com.example.model.ZephyrLabSettings
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioProcessorPipelineMatrixTest {

    private val createdDbs = mutableListOf<ZephyrDatabase>()

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        createdDbs.forEach { runCatching { it.close() } }
        createdDbs.clear()
        runCatching { stopKoin() }
    }

    private fun supportedEncodings(): List<Int> = listOf(
        C.ENCODING_PCM_16BIT,
        C.ENCODING_PCM_24BIT,
        C.ENCODING_PCM_32BIT,
        C.ENCODING_PCM_FLOAT
    )

    private fun supportedChannels(): List<Int> = listOf(1, 2, 6, 8)

    private fun supportedSampleRates(): List<Int> = listOf(22050, 44100, 48000, 96000, 192000)

    private fun generateSineInputBuffer(
        encoding: Int,
        channelCount: Int,
        sampleRate: Int,
        frameCount: Int = 256,
        amplitude: Float = 0.65f
    ): ByteBuffer {
        val bps = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> error("Unsupported test encoding: $encoding")
        }
        val buf = ByteBuffer.allocateDirect(frameCount * channelCount * bps).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frameCount) {
            val base = sin(2.0 * PI * 440.0 * f / sampleRate) * amplitude
            for (ch in 0 until channelCount) {
                val s = (base * (1.0 - ch * 0.05)).coerceIn(-0.98, 0.98)
                when (encoding) {
                    C.ENCODING_PCM_16BIT -> buf.putShort((s * 32767.0).roundToInt().toShort())
                    C.ENCODING_PCM_24BIT -> {
                        val v = (s * 8388607.0).roundToInt()
                        buf.put((v and 0xFF).toByte())
                        buf.put(((v shr 8) and 0xFF).toByte())
                        buf.put(((v shr 16) and 0xFF).toByte())
                    }
                    C.ENCODING_PCM_32BIT -> buf.putInt((s * 2147483647.0).roundToInt())
                    C.ENCODING_PCM_FLOAT -> buf.putFloat(s.toFloat())
                }
            }
        }
        buf.flip()
        return buf
    }

    private fun assertValidFloatOutput(
        buffer: ByteBuffer,
        label: String,
        requireNonZero: Boolean = true
    ) {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val count = dup.remaining() / 4
        assertTrue("$label expected non-empty float output", count > 0)
        var maxAbs = 0f
        for (i in 0 until count) {
            val f = dup.float
            assertFalse("$label produced NaN at sample $i", f.isNaN())
            assertFalse("$label produced Infinite at sample $i", f.isInfinite())
            assertTrue("$label exceeded [-1.0, 1.0]: $f at sample $i", abs(f) <= 1.0001f)
            if (abs(f) > maxAbs) maxAbs = abs(f)
        }
        if (requireNonZero) {
            assertTrue("$label produced all-zero audio", maxAbs > 1e-5f)
        }
    }

    private fun configuredDspSettings(): AudioDspSettings = AudioDspSettings(
        replayGainEnabled = true,
        replayGainPreampDb = 2.0f,
        replayGainPreventClipping = true,
        normalizationEnabled = true,
        normalizationTargetDb = -14.0f,
        monoEnabled = false,
        swapChannels = false,
        invertPhaseLeft = false,
        invertPhaseRight = false,
        crossfeedEnabled = true,
        crossfeedLevelPercent = 40,
        compressorEnabled = true,
        compressorThresholdDb = -16f,
        compressorRatio = 3.0f,
        ditherEnabled = true,
        ditherTargetBits = 24,
        ditherNoiseShaping = true,
        outputEncodingPreference = OutputEncodingPreference.FLOAT_32
    )

    private fun configuredEqState(): EqState = EqState(
        enabled = true,
        preampDb = 1.5f,
        limiterEnabled = true,
        basicBassDb = 2.5f,
        basicMidDb = 0.0f,
        basicTrebleDb = 1.5f,
        bandCount = 3,
        bands = listOf(
            EqBandConfig(index = 0, frequencyHz = 60f, gainDb = 3.0f, qFactor = 1.2f),
            EqBandConfig(index = 1, frequencyHz = 1000f, gainDb = -1.5f, qFactor = 1.4f),
            EqBandConfig(index = 2, frequencyHz = 8000f, gainDb = 2.0f, qFactor = 1.2f)
        )
    )

    private fun configuredLabSettings(): ZephyrLabSettings = ZephyrLabSettings(
        lufsAnalysisEnabled = true,
        convolverEnabled = true,
        convolverIrUri = "builtin://warm_studio",
        convolverMixPercent = 25
    )

    private fun buildAllCustomProcessors(): List<Pair<String, AudioProcessor>> {
        val dsp = configuredDspSettings()
        val rg = ReplayGainAudioProcessor().apply {
            updateSettings(dsp)
            updateTrackMetadata(ReplayGainMetadata(trackGainDb = -3.0f, trackPeak = 0.85f))
        }
        val norm = NormalizationAudioProcessor().apply { updateSettings(dsp) }
        val eq = ZephyrEqualizerAudioProcessor().apply { updateEqState(configuredEqState()) }
        val ch = ChannelProcessingAudioProcessor().apply { updateSettings(dsp) }
        val cf = CrossfeedAudioProcessor().apply { updateSettings(dsp) }
        val comp = DynamicRangeCompressorAudioProcessor().apply { updateSettings(dsp) }
        val lab = ZephyrLabAudioProcessor().apply {
            updateSettings(configuredLabSettings())
            loadSyntheticPresetIr("warm_studio")
        }
        val dither = DitherAudioProcessor().apply { updateSettings(dsp) }
        val sonic = FloatSafeSonicAudioProcessor().apply {
            setPlaybackSpeedAndPitch(1.25f, 1.0f)
        }
        val to16 = FloatToPcm16AudioProcessor()
        return listOf(
            "ReplayGainAudioProcessor" to rg,
            "NormalizationAudioProcessor" to norm,
            "ZephyrEqualizerAudioProcessor" to eq,
            "ChannelProcessingAudioProcessor" to ch,
            "CrossfeedAudioProcessor" to cf,
            "DynamicRangeCompressorAudioProcessor" to comp,
            "ZephyrLabAudioProcessor" to lab,
            "DitherAudioProcessor" to dither,
            "FloatSafeSonicAudioProcessor" to sonic,
            "FloatToPcm16AudioProcessor" to to16
        )
    }

    @Test
    fun allProcessors_acceptEveryPcmMatrixCombination_withoutThrowingOrNan() {
        val processors = buildAllCustomProcessors()
        val rates = supportedSampleRates() + listOf(8000, 384000)

        for ((name, proc) in processors) {
            for (enc in supportedEncodings()) {
                for (ch in supportedChannels()) {
                    for (rate in rates) {
                        val inFmt = AudioProcessor.AudioFormat(rate, ch, enc)
                        val outFmt = proc.configure(inFmt)
                        if (name == "FloatToPcm16AudioProcessor" && enc == C.ENCODING_PCM_16BIT) {
                            assertEquals(AudioProcessor.AudioFormat.NOT_SET, outFmt)
                            continue
                        }
                        assertTrue(
                            "$name must be active for $inFmt",
                            outFmt != AudioProcessor.AudioFormat.NOT_SET
                        )
                        val expectedOutEnc = if (name == "FloatToPcm16AudioProcessor") {
                            C.ENCODING_PCM_16BIT
                        } else {
                            C.ENCODING_PCM_FLOAT
                        }
                        assertEquals("$name output encoding for $inFmt", expectedOutEnc, outFmt.encoding)
                        assertEquals("$name output sampleRate for $inFmt", rate, outFmt.sampleRate)
                        assertEquals("$name output channelCount for $inFmt", ch, outFmt.channelCount)

                        proc.flush()
                        val input = generateSineInputBuffer(enc, ch, rate, frameCount = 256)
                        proc.queueInput(input)
                        if (name == "FloatSafeSonicAudioProcessor") {
                            proc.queueInput(generateSineInputBuffer(enc, ch, rate, frameCount = 512))
                            proc.queueEndOfStream()
                        }
                        val out = proc.output
                        if (expectedOutEnc == C.ENCODING_PCM_FLOAT) {
                            assertValidFloatOutput(out, "$name[$inFmt]")
                        } else {
                            assertTrue("$name PCM16 output must not be empty", out.remaining() > 0)
                        }
                        proc.reset()
                    }
                }
            }
        }
    }

    @Test
    fun fullOrderedChain_withMedia3AudioProcessingPipeline_processesAllMatrixCombinationsToFloat32() {
        val dsp = configuredDspSettings()
        val rg = ReplayGainAudioProcessor().apply {
            updateSettings(dsp)
            updateTrackMetadata(ReplayGainMetadata(trackGainDb = -1.5f, trackPeak = 0.9f))
        }
        val norm = NormalizationAudioProcessor().apply { updateSettings(dsp) }
        val eq = ZephyrEqualizerAudioProcessor().apply { updateEqState(configuredEqState()) }
        val chProc = ChannelProcessingAudioProcessor().apply { updateSettings(dsp) }
        val cf = CrossfeedAudioProcessor().apply { updateSettings(dsp) }
        val comp = DynamicRangeCompressorAudioProcessor().apply { updateSettings(dsp) }
        val lab = ZephyrLabAudioProcessor().apply {
            updateSettings(configuredLabSettings())
            loadSyntheticPresetIr("warm_studio")
        }
        val dither = DitherAudioProcessor().apply { updateSettings(dsp) }
        val speedPitch = FloatSafeSonicAudioProcessor()

        val chain = ZephyrAudioProcessorChain(
            processors = arrayOf(rg, norm, eq, chProc, cf, comp, lab, dither),
            speedPitchProcessor = speedPitch,
            targetPcm16Output = false
        )

        // Speed 1.0x: FloatSafeSonic bypasses cleanly and final output stays ENCODING_PCM_FLOAT
        chain.applyPlaybackParameters(PlaybackParameters(1.0f, 1.0f))

        for (enc in supportedEncodings()) {
            for (ch in supportedChannels()) {
                for (rate in supportedSampleRates()) {
                    val pipeline = AudioProcessingPipeline(ImmutableList.copyOf(chain.audioProcessors))
                    val inFmt = AudioProcessor.AudioFormat(rate, ch, enc)
                    val outFmt = pipeline.configure(inFmt)
                    assertEquals("Chain output must stay float32 for $inFmt", C.ENCODING_PCM_FLOAT, outFmt.encoding)
                    assertEquals(ch, outFmt.channelCount)
                    assertEquals(rate, outFmt.sampleRate)

                    pipeline.flush()
                    val input = generateSineInputBuffer(enc, ch, rate, frameCount = 512)
                    pipeline.queueInput(input)
                    pipeline.queueEndOfStream()

                    val out = pipeline.output
                    assertValidFloatOutput(out, "Chain[$inFmt]")
                    pipeline.reset()
                }
            }
        }

        // Speed != 1.0x also stays Float32 and never triggers Sonic 16-bit UnhandledAudioFormatException
        chain.applyPlaybackParameters(PlaybackParameters(1.25f, 1.0f))
        val speedPipeline = AudioProcessingPipeline(ImmutableList.copyOf(chain.audioProcessors))
        val speedOutFmt = speedPipeline.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(C.ENCODING_PCM_FLOAT, speedOutFmt.encoding)
        speedPipeline.flush()
        speedPipeline.queueInput(generateSineInputBuffer(C.ENCODING_PCM_16BIT, 2, 44100, frameCount = 1024))
        speedPipeline.queueEndOfStream()
        assertValidFloatOutput(speedPipeline.output, "ChainSpeed1.25x[44100/2ch/PCM16]")
        speedPipeline.reset()
    }

    @Test
    fun zephyrLabProcessor_preservesAll8ChannelsIn71Surround() {
        val lab = ZephyrLabAudioProcessor().apply {
            updateSettings(ZephyrLabSettings(lufsAnalysisEnabled = true, convolverEnabled = false))
        }
        val inFmt = AudioProcessor.AudioFormat(48000, 8, C.ENCODING_PCM_FLOAT)
        val outFmt = lab.configure(inFmt)
        assertEquals(8, outFmt.channelCount)
        assertEquals(C.ENCODING_PCM_FLOAT, outFmt.encoding)
        lab.flush()

        val frames = 128
        val input = ByteBuffer.allocateDirect(frames * 8 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            for (ch in 0 until 8) {
                input.putFloat(0.2f * ((ch + 1) / 8.0f))
            }
        }
        input.flip()
        lab.queueInput(input)

        val out = lab.output.order(ByteOrder.LITTLE_ENDIAN)
        var ch6Max = 0f
        var ch7Max = 0f
        for (f in 0 until frames) {
            for (ch in 0 until 8) {
                val v = abs(out.float)
                if (ch == 6 && v > ch6Max) ch6Max = v
                if (ch == 7 && v > ch7Max) ch7Max = v
            }
        }
        assertTrue("Channel 6 (7.1 BL/SL) must not be muted", ch6Max > 0.05f)
        assertTrue("Channel 7 (7.1 BR/SR) must not be muted", ch7Max > 0.05f)
    }

    @Test
    fun allProcessors_returnNotSetInsteadOfThrowing_onUnsupportedFormats() {
        val invalidFormats = listOf(
            AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_8BIT),
            AudioProcessor.AudioFormat(44100, 2, C.ENCODING_MP3),
            AudioProcessor.AudioFormat(4000, 2, C.ENCODING_PCM_16BIT),
            AudioProcessor.AudioFormat(400000, 2, C.ENCODING_PCM_FLOAT),
            AudioProcessor.AudioFormat(44100, 0, C.ENCODING_PCM_FLOAT),
            AudioProcessor.AudioFormat(44100, 10, C.ENCODING_PCM_FLOAT)
        )
        for ((name, proc) in buildAllCustomProcessors()) {
            for (bad in invalidFormats) {
                val result = proc.configure(bad)
                assertEquals(
                    "$name must return AudioFormat.NOT_SET for $bad without throwing",
                    AudioProcessor.AudioFormat.NOT_SET,
                    result
                )
            }
        }
    }

    @Test
    fun diagnosticAttributionAndSafeModeTerminalCommand_workEndToEnd() = runBlocking {
        // 1. Processor attribution
        val rootCause = AudioProcessor.UnhandledAudioFormatException(
            AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_FLOAT)
        ).apply {
            stackTrace = arrayOf(
                StackTraceElement(
                    "androidx.media3.common.audio.SilenceSkippingAudioProcessor",
                    "onConfigure",
                    "SilenceSkippingAudioProcessor.java",
                    120
                )
            )
        }
        val configEx = AudioSink.ConfigurationException(
            rootCause,
            androidx.media3.common.Format.Builder()
                .setSampleRate(44100)
                .setChannelCount(2)
                .setPcmEncoding(C.ENCODING_PCM_FLOAT)
                .build()
        )
        assertEquals(
            "SilenceSkippingAudioProcessor (Media3)",
            ZephyrDspCoordinator.identifyFailingProcessor(configEx)
        )

        val pbEx = PlaybackException(
            "AudioTrack init failed",
            configEx,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
        )
        assertEquals(
            "SilenceSkippingAudioProcessor (Media3)",
            ZephyrDspCoordinator.identifyFailingProcessor(pbEx)
        )

        // 2. SettingsRepository + PlaybackController.isAudioSinkOrFormatError + Terminal `audio safe`
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        createdDbs += db

        val logMgr = ZephyrLogManager(context)
        val settingsRepo = SettingsRepository(context)
        settingsRepo.updateAudioDsp { AudioDspSettings() }
        val eqProc = ZephyrEqualizerAudioProcessor()
        val capMgr = CapabilityManager(context, null)
        val dspCoord = ZephyrDspCoordinator(settingsRepo, context, capMgr)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProc, capMgr)
        val devMonitor = AudioDeviceMonitor(context, settingsRepo, eqRepo, dspCoord)
        val hpMgr = HearingProtectionManager(context, settingsRepo, eqRepo, devMonitor, dspCoord, eqProc, logMgr)
        val scanner = LibraryScanner(context, db.songDao(), db.folderDao(), db.hiddenSongDao())
        val libRepo = LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = AudioTagEditor(context),
            scrobbleDao = db.scrobbleDao(),
            savedLyricsDao = db.savedLyricsDao(),
            settingsRepository = settingsRepo,
            hiddenSongDao = db.hiddenSongDao(),
            eqPresetDao = db.eqPresetDao(),
            pendingLyricsDao = db.pendingLyricsDao(),
            songRatingDao = db.songRatingDao()
        )
        val backupMgr = ZephyrBackupManager(
            context = context,
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            eqPresetDao = db.eqPresetDao(),
            playlistDao = db.playlistDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            songDao = db.songDao(),
            logManager = logMgr,
            songRatingDao = db.songRatingDao()
        )
        val pbCtrl = PlaybackController(
            context = context,
            equalizerProcessor = eqProc,
            settingsRepository = settingsRepo,
            libraryRepository = libRepo,
            dspCoordinator = dspCoord,
            audioDeviceMonitor = devMonitor,
            logManager = logMgr,
            hearingProtectionManager = hpMgr
        )
        assertTrue(pbCtrl.isAudioSinkOrFormatError(pbEx))

        val registry = CommandRegistry().also { BuiltInCommands.registerAll(it) }
        val engine = TerminalEngine(
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            libraryRepository = libRepo,
            playbackController = pbCtrl,
            scriptRepository = ScriptRepository(context),
            registry = registry,
            libraryToolsAnalyzer = LibraryToolsAnalyzer(context, db.songDao()),
            backupManager = backupMgr,
            dspCoordinator = dspCoord,
            audioDeviceMonitor = devMonitor,
            capabilityManager = capMgr,
            logManager = logMgr,
            hearingProtectionManager = hpMgr
        )

        val resOn = engine.executeCommand("audio safe on")
        assertFalse(resOn.isError)
        delay(80)
        assertTrue(settingsRepo.settingsFlow.first().audioDsp.audioSafeModeEnabled)

        val resStatusOn = engine.executeCommand("audio safe status")
        assertFalse(resStatusOn.isError)
        assertTrue(resStatusOn.message.contains("ACTIVO", ignoreCase = true))

        val resOff = engine.executeCommand("audio safe off")
        assertFalse(resOff.isError)
        delay(80)
        assertFalse(settingsRepo.settingsFlow.first().audioDsp.audioSafeModeEnabled)

        hpMgr.release()
    }
}

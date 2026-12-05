// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.content.Context
import android.media.AudioManager
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioDeviceMonitor
import com.example.audio.HearingProtectionManager
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.logging.ZephyrLogManager
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.ExposureStatsState
import com.example.model.HearingProtectionCodec
import com.example.model.HearingProtectionSettings
import com.example.model.NightModeCompressorSnapshot
import com.example.model.PinHashHelper
import com.example.model.SafeVolumePreset
import com.example.model.VolumeBand
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HearingProtectionTest {

    private class TestHarness(
        val context: Context,
        val db: ZephyrDatabase,
        val settingsRepo: SettingsRepository,
        val eqProc: ZephyrEqualizerAudioProcessor,
        val eqRepo: EqRepository,
        val dspCoord: ZephyrDspCoordinator,
        val devMonitor: AudioDeviceMonitor,
        val capMgr: CapabilityManager,
        val backupMgr: ZephyrBackupManager,
        val hpManager: HearingProtectionManager,
        val logMgr: ZephyrLogManager,
        val libRepo: LibraryRepository,
        val audioManager: AudioManager
    ) {
        fun buildTerminalEngine(): TerminalEngine {
            val pbCtrl = PlaybackController(
                context = context,
                equalizerProcessor = eqProc,
                settingsRepository = settingsRepo,
                libraryRepository = libRepo,
                dspCoordinator = dspCoord,
                audioDeviceMonitor = devMonitor,
                logManager = logMgr,
                hearingProtectionManager = hpManager
            )
            val registry = CommandRegistry().also { BuiltInCommands.registerAll(it) }
            return TerminalEngine(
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
                hearingProtectionManager = hpManager
            )
        }

        fun close() {
            hpManager.onPlaybackStateChanged(isPlaying = false, isCasting = false)
            hpManager.release()
            db.close()
        }
    }

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    private suspend fun flushMainLoop() {
        delay(35L)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        delay(15L)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun buildHarness(): TestHarness = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val logMgr = ZephyrLogManager(context)
        val settingsRepo = SettingsRepository(context)
        settingsRepo.updateHearingProtectionSettings { HearingProtectionSettings() }
        settingsRepo.saveExposureStats(ExposureStatsState())
        settingsRepo.updateAudioDsp { AudioDspSettings() }

        val capMgr = CapabilityManager(context, null)
        val eqProc = ZephyrEqualizerAudioProcessor()
        val dspCoord = ZephyrDspCoordinator(settingsRepo, context, capMgr)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProc, capMgr)
        eqRepo.setEnabled(false)
        eqRepo.setPreampDb(0f)

        val devMonitor = AudioDeviceMonitor(context, settingsRepo, eqRepo, dspCoord)
        val hpManager = HearingProtectionManager(
            context = context,
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            audioDeviceMonitor = devMonitor,
            dspCoordinator = dspCoord,
            equalizerProcessor = eqProc,
            logManager = logMgr
        )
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
        flushMainLoop()
        TestHarness(
            context = context,
            db = db,
            settingsRepo = settingsRepo,
            eqProc = eqProc,
            eqRepo = eqRepo,
            dspCoord = dspCoord,
            devMonitor = devMonitor,
            capMgr = capMgr,
            backupMgr = backupMgr,
            hpManager = hpManager,
            logMgr = logMgr,
            libRepo = libRepo,
            audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        )
    }

    @Test
    fun `codec roundtrip strips pin hash from backup and verifies salted sha256 pin`() = runBlocking {
        val h = buildHarness()
        try {
            assertTrue(PinHashHelper.isValidPinFormat("2468"))
            assertFalse(PinHashHelper.isValidPinFormat("12"))
            assertFalse(PinHashHelper.isValidPinFormat("12ab"))

            val salt = PinHashHelper.generateSaltHex()
            val hash = PinHashHelper.hashPin("2468", salt)
            assertTrue(PinHashHelper.verifyPin("2468", salt, hash))
            assertFalse(PinHashHelper.verifyPin("9999", salt, hash))

            val original = HearingProtectionSettings(
                enabled = true,
                activePreset = SafeVolumePreset.CUSTOM,
                speakerCapPercent = 82,
                wiredCapPercent = 68,
                bluetoothCapPercent = 74,
                usbCapPercent = 65,
                digitalCeilingDb = -2.5f,
                peakLimiterEnabled = true,
                peakLimiterThresholdDb = -1.5f,
                loudnessNormalizationEnabled = true,
                loudnessTargetLufs = -16f,
                nightModeEnabled = true,
                nightModePriorCompressor = NightModeCompressorSnapshot(
                    hadPreviousSnapshot = true,
                    previousEnabled = true,
                    previousThresholdDb = -20f,
                    previousRatio = 4.0f
                ),
                softStartSeconds = 3,
                safeOnConnectEnabled = true,
                safeOnConnectPercent = 50,
                exposureAlertEnabled = true,
                exposureAlertMinutes = 45,
                exposureVolumeThresholdPercent = 75,
                pinEnabled = true,
                pinSalt = salt,
                pinHash = hash
            )

            val rawLocal = HearingProtectionCodec.encodeSettings(original, stripPinForBackup = false).toString()
            val decodedLocal = HearingProtectionCodec.decodeSettings(rawLocal)
            assertEquals(original, decodedLocal)

            // Backup export & restore must strip PIN secrets
            h.settingsRepo.updateHearingProtectionSettings { original }
            flushMainLoop()
            val backupJson = h.backupMgr.exportBackupJson()
            assertFalse("El backup JSON no debe incluir pinHash", backupJson.contains(hash))

            h.settingsRepo.updateHearingProtectionSettings { HearingProtectionSettings() }
            val report = h.backupMgr.importBackupJson(backupJson)
            assertTrue(report.success)
            val restored = h.settingsRepo.getCurrentSettings().hearingProtection
            assertEquals(68, restored.wiredCapPercent)
            assertEquals(-2.5f, restored.digitalCeilingDb, 0.01f)
            assertFalse(restored.pinEnabled)
            assertEquals("", restored.pinSalt)
            assertEquals("", restored.pinHash)
        } finally {
            h.close()
        }
    }

    @Test
    fun `volume cap enforces only during local playback and clamps stream music cleanly`() = runBlocking {
        val h = buildHarness()
        try {
            val maxIdx = h.audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val capPct = 60
            val expectedMaxIdx = HearingProtectionCodec.maxAllowedVolumeIndex(capPct, maxIdx)

            h.hpManager.setDeviceCapPercent(AudioOutputDeviceType.SPEAKER, capPct)
            flushMainLoop()

            // Raised volume while PAUSED -> should NOT clamp
            h.hpManager.onPlaybackStateChanged(isPlaying = false, isCasting = false)
            h.audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxIdx, 0)
            assertEquals(maxIdx, h.audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
            assertFalse(h.hpManager.uiState.value.isEnforcementActiveNow)

            // Raised volume while CASTING -> should NOT clamp
            h.hpManager.onPlaybackStateChanged(isPlaying = true, isCasting = true)
            flushMainLoop()
            assertEquals(maxIdx, h.audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
            assertFalse(h.hpManager.uiState.value.isEnforcementActiveNow)

            // Switch to LOCAL playback -> MUST clamp immediately to expectedMaxIdx
            h.hpManager.onPlaybackStateChanged(isPlaying = true, isCasting = false)
            flushMainLoop()
            assertTrue(h.hpManager.uiState.value.isEnforcementActiveNow)
            assertEquals(expectedMaxIdx, h.audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))

            // Dragging player bar above cap clamps and emits CapLimitPrompt
            h.hpManager.setStreamVolumePercentFromPlayer(95)
            assertEquals(expectedMaxIdx, h.audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
            val prompt = h.hpManager.uiState.value.pendingCapPrompt
            assertNotNull(prompt)
            assertEquals(capPct, prompt?.capPercent)
            assertEquals(95, prompt?.attemptedPercent)
        } finally {
            h.close()
        }
    }

    @Test
    fun `ten minute override requires explicit confirmation and verifies pin when locked`() = runBlocking {
        val h = buildHarness()
        try {
            val pinRes = h.hpManager.setPin("1357")
            assertTrue(pinRes.success)
            h.hpManager.lockPinSession()
            flushMainLoop()

            // Rejected without explicit confirmation
            val unconfirmed = h.hpManager.grantTenMinuteOverride(confirmed = false, pinAttempt = "1357")
            assertFalse(unconfirmed.success)
            assertFalse(h.hpManager.uiState.value.isOverrideActive)

            // Rejected with wrong PIN
            val wrongPin = h.hpManager.grantTenMinuteOverride(confirmed = true, pinAttempt = "0000")
            assertFalse(wrongPin.success)
            assertTrue(wrongPin.requiresPin)
            assertFalse(h.hpManager.uiState.value.isOverrideActive)

            // Accepted with confirmation + valid PIN
            val ok = h.hpManager.grantTenMinuteOverride(confirmed = true, pinAttempt = "1357")
            assertTrue(ok.success)
            assertTrue(h.hpManager.uiState.value.isOverrideActive)
            assertFalse(h.hpManager.uiState.value.isLimitArmed)

            // Allowing player bar above cap during active override
            val maxIdx = h.audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            h.hpManager.setStreamVolumePercentFromPlayer(100)
            assertEquals(maxIdx, h.audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))

            // Canceling override re-arms protection
            h.hpManager.cancelTenMinuteOverride()
            assertFalse(h.hpManager.uiState.value.isOverrideActive)
        } finally {
            h.close()
        }
    }

    @Test
    fun `night mode snapshots and restores prior compressor configuration`() = runBlocking {
        val h = buildHarness()
        try {
            h.settingsRepo.updateAudioDsp {
                it.copy(
                    compressorEnabled = true,
                    compressorThresholdDb = -16.5f,
                    compressorRatio = 3.8f,
                    compressorAttackMs = 8f,
                    compressorReleaseMs = 140f,
                    compressorMakeupGainDb = 4.5f
                )
            }
            flushMainLoop()

            val onRes = h.hpManager.setNightModeEnabled(true)
            assertTrue(onRes.success)
            flushMainLoop()
            val nightDsp = h.dspCoord.dspSettings.value
            assertTrue(nightDsp.compressorEnabled)
            assertEquals(-24f, nightDsp.compressorThresholdDb, 0.01f)
            assertEquals(2.5f, nightDsp.compressorRatio, 0.01f)

            val offRes = h.hpManager.setNightModeEnabled(false)
            assertTrue(offRes.success)
            flushMainLoop()
            val restoredDsp = h.dspCoord.dspSettings.value
            assertTrue(restoredDsp.compressorEnabled)
            assertEquals(-16.5f, restoredDsp.compressorThresholdDb, 0.01f)
            assertEquals(3.8f, restoredDsp.compressorRatio, 0.01f)
            assertEquals(4.5f, restoredDsp.compressorMakeupGainDb, 0.01f)
        } finally {
            h.close()
        }
    }

    @Test
    fun `digital ceiling computes attenuation factor when eq preamp and bands exceed ceiling`() = runBlocking {
        val h = buildHarness()
        try {
            h.hpManager.setDigitalCeilingDb(-2.0f)
            h.eqRepo.setEnabled(true)
            h.eqRepo.setPreampDb(6.0f)
            flushMainLoop()

            val gain = h.hpManager.digitalGainFactor.value
            assertTrue("Expected attenuation factor < 0.8f but got $gain", gain < 0.8f)
            assertTrue(h.hpManager.uiState.value.digitalAttenuationDb < -1.0f)

            h.eqRepo.setPreampDb(-4.0f)
            flushMainLoop()
            assertEquals(1.0f, h.hpManager.digitalGainFactor.value, 0.01f)
        } finally {
            h.close()
        }
    }

    @Test
    fun `exposure tracking aggregates by device and band triggers alert and mutes today`() = runBlocking {
        val h = buildHarness()
        try {
            h.hpManager.setExposureAlertConfig(
                enabled = true,
                minutes = 30,
                volumeThresholdPercent = 70
            )
            flushMainLoop()

            // 10 min LOW (<50%) on SPEAKER, then 31 min HIGH (>70%) on BLUETOOTH
            h.hpManager.recordExposureStep(
                deltaMs = 10 * 60_000L,
                dateKeyOverride = "2026-12-04",
                deviceOverride = AudioOutputDeviceType.SPEAKER,
                volumePercentOverride = 40
            )
            assertNull(h.hpManager.uiState.value.pendingExposureAlert)

            h.hpManager.recordExposureStep(
                deltaMs = 31 * 60_000L,
                dateKeyOverride = "2026-12-04",
                deviceOverride = AudioOutputDeviceType.BLUETOOTH,
                volumePercentOverride = 80
            )
            val stats = h.hpManager.uiState.value.exposureStats
            val day = stats.recordForDate("2026-12-04")
            assertEquals(41 * 60_000L, day.totalMillis)
            assertEquals(31 * 60_000L, day.highVolumeMillis)
            assertEquals(10 * 60_000L, day.byBandMillis[VolumeBand.LOW])
            assertEquals(31 * 60_000L, day.byBandMillis[VolumeBand.HIGH])
            assertEquals(10 * 60_000L, day.byDeviceMillis[AudioOutputDeviceType.SPEAKER])
            assertEquals(31 * 60_000L, day.byDeviceMillis[AudioOutputDeviceType.BLUETOOTH])

            val alert = h.hpManager.uiState.value.pendingExposureAlert
            assertNotNull(alert)
            assertEquals(31, alert?.highVolumeMinutesToday)

            h.hpManager.muteExposureAlertsToday()
            assertNull(h.hpManager.uiState.value.pendingExposureAlert)
            assertEquals(h.hpManager.currentDateKey(), h.hpManager.uiState.value.settings.mutedAlertsDateKey)
        } finally {
            h.close()
        }
    }

    @Test
    fun `safevolume terminal command supports status cap preset confirmation stats and pin lock`() = runBlocking {
        val h = buildHarness()
        try {
            h.capMgr.switchExperience(ExperienceMode.SIMPLE, hasCustomStartupScript = false)
            flushMainLoop()
            assertTrue(h.capMgr.getCurrentSnapshot().isEnabled(CapabilityIds.SAFE_VOLUME_CORE))

            val engine = h.buildTerminalEngine()

            val statusRes = engine.executeCommand("safevolume status")
            assertFalse(statusRes.isError)
            assertTrue(statusRes.message.contains("Protección auditiva", ignoreCase = true))

            // Preset sin_limite requires explicit confirm argument
            val noConfirm = engine.executeCommand("safevolume preset sin_limite")
            assertTrue(noConfirm.isError)
            assertTrue(noConfirm.message.contains("confirm", ignoreCase = true))

            val withConfirm = engine.executeCommand("safevolume preset sin_limite confirm")
            assertFalse(withConfirm.isError)
            assertFalse(h.hpManager.uiState.value.settings.enabled)

            val capRes = engine.executeCommand("safevolume cap wired 72")
            assertFalse(capRes.isError)
            assertEquals(72, h.hpManager.uiState.value.settings.wiredCapPercent)

            val statsRes = engine.executeCommand("safevolume stats")
            assertFalse(statsRes.isError)
            assertTrue(statsRes.message.contains("No es un dispositivo médico"))

            // PIN blocks mutation until unlocked
            h.hpManager.setPin("4321")
            h.hpManager.lockPinSession()
            val blocked = engine.executeCommand("safevolume cap speaker 70")
            assertTrue(blocked.isError)
            assertTrue(blocked.message.contains("PIN", ignoreCase = true))

            val unlock = engine.executeCommand("safevolume unlock 4321")
            assertFalse(unlock.isError)
            val allowed = engine.executeCommand("safevolume cap speaker 70")
            assertFalse(allowed.isError)
        } finally {
            h.close()
        }
    }
}

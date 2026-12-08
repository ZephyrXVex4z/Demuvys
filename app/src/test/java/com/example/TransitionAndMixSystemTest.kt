// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioDeviceMonitor
import com.example.audio.HearingProtectionManager
import com.example.audio.PlaybackController
import com.example.audio.TransitionRampController
import com.example.audio.ZephyrDspCoordinator
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.SongEntity
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.dj.mix.AutoDjPlanner
import com.example.dj.mix.MixOfflineRenderer
import com.example.dj.mix.MixedPlaylistPlaybackController
import com.example.dj.model.DjTrackAnalysis
import com.example.dj.model.MixTransitionCurve
import com.example.dj.model.MixTransitionType
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.logging.ZephyrLogManager
import com.example.model.AutoMixIntensity
import com.example.model.EqState
import com.example.model.ManualTransitionMode
import com.example.model.MixTransitionEffect
import com.example.model.NaturalTransitionMode
import com.example.model.PlaylistSummary
import com.example.model.PlaylistTransitionPair
import com.example.model.Song
import com.example.model.TransitionSettings
import com.example.model.TransitionSettingsCodec
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(UnstableApi::class)
class TransitionAndMixSystemTest {

    private val openedDbs = mutableListOf<ZephyrDatabase>()

    @Before
    fun setUp() {
        runCatching { stopKoin() }
    }

    @After
    fun tearDown() {
        openedDbs.forEach { runCatching { it.close() } }
        openedDbs.clear()
        runCatching { stopKoin() }
    }

    // =========================================================================
    // 1. TransitionRampController & ZephyrEqualizerAudioProcessor (PCM matrix)
    // =========================================================================

    @Test
    fun `transitionRampController evaluates curves smoothly chains rapid skips and processes PCM float without NaN`() {
        val controller = TransitionRampController()
        controller.setImmediateGain(1.0f)
        assertEquals(1.0f, controller.activeGain, 0.001f)

        // Rampa fade-out de 100 ms a 48 kHz (= 4800 frames)
        controller.scheduleRamp(targetGain = 0.0f, durationMs = 100, curve = MixTransitionCurve.EQUAL_POWER)
        var lastGain = 1.0
        for (i in 0 until 2400) { // mitad del fade-out (50 ms)
            val g = controller.nextFrameGain(48_000)
            assertTrue("Gain out of bounds: $g", g in 0.0..1.0)
            assertTrue("Fade-out should monotonically decrease: prev=$lastGain cur=$g", g <= lastGain + 1e-6)
            lastGain = g
        }
        controller.publishSnapshotAfterBlock()
        val midSnapshot = controller.activeGain
        assertTrue("Expected mid-fade snapshot near 0.707, got $midSnapshot", midSnapshot in 0.55f..0.85f)

        // Salto rápido encadenado: iniciar fade-in desde el punto exacto actual sin salto brusco a 0 ni 1
        controller.scheduleRamp(targetGain = 1.0f, durationMs = 100, curve = MixTransitionCurve.S_CURVE)
        val firstAfterSkip = controller.nextFrameGain(48_000)
        assertTrue(
            "Chained fade-in must resume near current snapshot ($midSnapshot), got $firstAfterSkip",
            abs(firstAfterSkip - midSnapshot.toDouble()) < 0.05
        )
        for (i in 1 until 4800) {
            controller.nextFrameGain(48_000)
        }
        assertEquals(1.0, controller.nextFrameGain(48_000), 0.001)

        // Soft-start de protección auditiva: arranca <= 0.05 y sube hasta 1.0
        controller.scheduleSoftStart(durationMs = 50)
        val softInitial = controller.nextFrameGain(48_000)
        assertTrue("Soft-start initial gain must start subdued (<= 0.06), got $softInitial", softInitial <= 0.06)
        for (i in 1 until 2400) {
            controller.nextFrameGain(48_000)
        }
        assertEquals(1.0, controller.nextFrameGain(48_000), 0.001)

        // Procesador EQ completo con rampa activa en PCM 16 / 24 / 32 / Float
        val eq = ZephyrEqualizerAudioProcessor().apply {
            updateEqState(EqState(enabled = true, preampDb = 0f))
        }
        val encodings = listOf(
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_FLOAT
        )
        for (enc in encodings) {
            val outFmt = eq.configure(AudioProcessor.AudioFormat(44_100, 2, enc))
            assertEquals(C.ENCODING_PCM_FLOAT, outFmt.encoding)
            eq.flush()
            eq.rampFadeGain(targetGain = 0.25f, durationMs = 20, curve = MixTransitionCurve.LINEAR, fromImmediateGain = 1.0f)

            val input = generateSineBuffer(encoding = enc, channelCount = 2, sampleRate = 44_100, frames = 512)
            eq.queueInput(input)
            val output = eq.getOutput().duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val samples = output.remaining() / 4
            assertTrue("Expected decoded float frames for enc=$enc", samples > 0)
            var maxAbs = 0f
            for (s in 0 until samples) {
                val v = output.float
                assertFalse("NaN in EQ ramp output", v.isNaN())
                assertFalse("Inf in EQ ramp output", v.isInfinite())
                assertTrue("Clipped beyond [-1, 1]: $v", abs(v) <= 1.0001f)
                if (abs(v) > maxAbs) maxAbs = abs(v)
            }
            assertTrue("Expected audible non-zero output for enc=$enc", maxAbs > 1e-4f)
        }
    }

    // =========================================================================
    // 2. CapabilityManager gating across SIMPLE / ADVANCED / EXPERIMENTAL
    // =========================================================================

    @Test
    fun `capabilityManager gates manual transitions mixed playlists and BETA transition plugins cleanly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val capMgr = CapabilityManager(context, null)
        capMgr.resetForTesting()

        // SIMPLE: solo transición manual básica activa
        capMgr.completeInitialSelection(ExperienceMode.SIMPLE)
        val simpleSnap = capMgr.getCurrentSnapshot()
        assertTrue(simpleSnap.isEnabled(CapabilityIds.TRANSITION_MANUAL_BASIC))
        assertFalse(simpleSnap.isEnabled(CapabilityIds.MIXED_PLAYLISTS_CUSTOM))
        assertFalse(simpleSnap.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE))
        assertFalse(simpleSnap.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS))

        // ADVANCED: habilita Playlists mixeadas, pero mantiene BETA bloqueados por defecto
        capMgr.switchExperience(ExperienceMode.ADVANCED)
        val advSnap = capMgr.getCurrentSnapshot()
        assertTrue(advSnap.isEnabled(CapabilityIds.TRANSITION_MANUAL_BASIC))
        assertTrue(advSnap.isEnabled(CapabilityIds.MIXED_PLAYLISTS_CUSTOM))
        assertFalse(advSnap.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE))
        assertFalse(advSnap.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS))

        // EXPERIMENTAL: los plugins BETA están disponibles y se habilitan por opt-in individual
        capMgr.switchExperience(ExperienceMode.EXPERIMENTAL)
        val expBefore = capMgr.getCurrentSnapshot()
        assertFalse(expBefore.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE))
        assertFalse(expBefore.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS))

        assertTrue(capMgr.setCapabilityEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE, true).isSuccess)
        assertTrue(capMgr.setCapabilityEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS, true).isSuccess)
        val expAfter = capMgr.getCurrentSnapshot()
        assertTrue(expAfter.isEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE))
        assertTrue(expAfter.isEnabled(CapabilityIds.AUTO_MIX_PLAYLISTS))

        capMgr.resetForTesting()
    }

    // =========================================================================
    // 3. Room MIGRATION_16_17, PlaylistTransitionDao & ZephyrBackupManager
    // =========================================================================

    @Test
    fun `migration 16 to 17 adds mixed playlist columns playlist_transitions table and backup round-trip succeeds`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_16_17.db"
        val dbFile = context.getDatabasePath(dbName)
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        createV16Schema(sqlite)
        sqlite.execSQL(
            """
            INSERT INTO songs (
                id, uri, fileName, folderPath, folderUri, title, artist, album, albumArtist,
                year, genre, composer, trackNumber, discNumber, durationMs, sizeBytes, format,
                bitDepth, sampleRate, bitrateKbps, channels, lrcUri, isSingle, isFavorite,
                dateAdded, dateModified, playCount, lastPlayedAt, totalPlayedMs, fileHash,
                containerFormat, codecName, isPlayable, unsupportedReason, lastPlaybackError, lastPlaybackErrorAt
            ) VALUES
            (101, 'file:///tmp/track1.flac', 'track1.flac', '/Music', 'tree://m', 'Dawn', 'Artist 1', 'LP', 'Artist 1',
             2025, 'Electronic', '', 1, 1, 210000, 5000000, 'FLAC', 24, 48000, 1500, 2, NULL, 0, 1,
             1000, 2000, 2, 3000, 100000, 'h1', 'FLAC', 'FLAC', 1, NULL, NULL, 0),
            (102, 'file:///tmp/track2.flac', 'track2.flac', '/Music', 'tree://m', 'Dusk', 'Artist 2', 'LP', 'Artist 2',
             2025, 'Electronic', '', 2, 1, 220000, 5200000, 'FLAC', 24, 48000, 1500, 2, NULL, 0, 0,
             1001, 2001, 1, 3100, 90000, 'h2', 'FLAC', 'FLAC', 1, NULL, NULL, 0)
            """.trimIndent()
        )
        sqlite.execSQL(
            "INSERT INTO playlists (id, name, description, coverImagePath, createdAt) VALUES (5, 'Club Set', 'Night mix', '', 123456)"
        )
        sqlite.execSQL("INSERT INTO playlist_songs (playlistId, songId, position) VALUES (5, 101, 0), (5, 102, 1)")
        sqlite.version = 16
        sqlite.close()

        val db = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbName)
            .addMigrations(ZephyrDatabase.MIGRATION_16_17)
            .allowMainThreadQueries()
            .build()
        openedDbs += db

        val migratedPlaylist = db.playlistDao().getPlaylistById(5)
        assertNotNull(migratedPlaylist)
        assertEquals("Club Set", migratedPlaylist!!.name)
        assertFalse(migratedPlaylist.isMixed)
        assertFalse(migratedPlaylist.autoMixEnabled)
        assertEquals("harmonic", migratedPlaylist.autoMixSortModeKey)

        // Actualizar flags y guardar transición en playlist_transitions
        db.playlistDao().setPlaylistMixed(5, true)
        db.playlistDao().setPlaylistAutoMix(5, true, "energy_asc")
        val pair = PlaylistTransitionPair(
            playlistId = 5,
            pairIndex = 0,
            fromSongId = 101,
            toSongId = 102,
            transitionType = MixTransitionType.FILTER,
            transitionCurve = MixTransitionCurve.S_CURVE,
            effectType = MixTransitionEffect.ECHO,
            effectParam = 0.65f,
            useBeats = false,
            durationMs = 7500L,
            beats = 16f,
            cueOutMs = 195_000L,
            cueInMs = 3_000L,
            matchBpm = false
        )
        val settingsRepo = SettingsRepository(context)
        val eqProc = ZephyrEqualizerAudioProcessor()
        val capMgr = CapabilityManager(context, null)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProc, capMgr)
        val scanner = LibraryScanner(context, db.songDao(), db.folderDao(), db.hiddenSongDao(), settingsRepo)
        val libRepo = LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = AudioTagEditor(context),
            settingsRepository = settingsRepo,
            hiddenSongDao = db.hiddenSongDao(),
            eqPresetDao = db.eqPresetDao(),
            playlistTransitionDao = db.playlistTransitionDao()
        )
        libRepo.savePlaylistTransitions(5, listOf(pair))
        val loadedPairs = libRepo.getPlaylistTransitionsSnapshot(5)
        assertEquals(1, loadedPairs.size)
        assertEquals(MixTransitionType.FILTER, loadedPairs[0].transitionType)
        assertEquals(MixTransitionCurve.S_CURVE, loadedPairs[0].transitionCurve)
        assertEquals(MixTransitionEffect.ECHO, loadedPairs[0].effectType)
        assertEquals(7500L, loadedPairs[0].durationMs)

        // Verificar round-trip de TransitionSettings + Playlists mixeadas en ZephyrBackupManager
        val expectedTransitionSettings = TransitionSettings(
            manualMode = ManualTransitionMode.CUSTOM,
            manualFadeOutMs = 420,
            manualFadeInMs = 680,
            manualCurve = MixTransitionCurve.S_CURVE,
            visualCoverTransitionEnabled = false,
            naturalMode = NaturalTransitionMode.SIMPLE_FADE,
            realCrossfadeEnabled = false,
            realCrossfadeSeconds = 8,
            realCrossfadeOnManualSkip = true,
            realCrossfadeSkipIntroSilence = false,
            autoMixDefaultIntensity = AutoMixIntensity.PRONOUNCED,
            autoMixMaxSeconds = 12
        )
        settingsRepo.updateTransitionSettings { expectedTransitionSettings }

        val backupMgr = ZephyrBackupManager(
            context = context,
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            eqPresetDao = db.eqPresetDao(),
            playlistDao = db.playlistDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            songDao = db.songDao(),
            playlistTransitionDao = db.playlistTransitionDao()
        )
        val backupJson = backupMgr.exportBackupJson()

        // Resetear ajustes & transiciones antes de restaurar
        settingsRepo.updateTransitionSettings { TransitionSettings() }
        db.playlistDao().setPlaylistMixed(5, false)
        db.playlistTransitionDao().deleteByPlaylistId(5)

        val restoreReport = backupMgr.importBackupJson(backupJson)
        assertTrue(restoreReport.success)

        val restoredSettings = settingsRepo.getCurrentSettings().transition
        assertEquals(expectedTransitionSettings, restoredSettings)
        val decodedCodec = TransitionSettingsCodec.decode(TransitionSettingsCodec.encode(restoredSettings))
        assertEquals(expectedTransitionSettings, decodedCodec)

        val restoredPlaylist = db.playlistDao().getPlaylistById(5)!!
        assertTrue(restoredPlaylist.isMixed)
        val restoredPairs = libRepo.getPlaylistTransitionsSnapshot(5)
        assertEquals(1, restoredPairs.size)
        assertEquals(MixTransitionType.FILTER, restoredPairs[0].transitionType)
        assertEquals(MixTransitionEffect.ECHO, restoredPairs[0].effectType)
        assertEquals(7500L, restoredPairs[0].durationMs)

        dbFile.delete()
    }

    // =========================================================================
    // 4. MixOfflineRenderer & AutoDjPlanner (confidence fallback + BPM cap)
    // =========================================================================

    @Test
    fun `mixOfflineRenderer mixes all transition modes cleanly and autoDjPlanner falls back when rhythm is unclear`() {
        val frames = 1024
        val sr = 48_000
        val outArr = FloatArray(frames * 2)
        val inArr = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val a = (sin(2.0 * PI * 220.0 * i / sr) * 0.6).toFloat()
            val b = (sin(2.0 * PI * 330.0 * i / sr) * 0.6).toFloat()
            outArr[i * 2] = a
            outArr[i * 2 + 1] = a * 0.9f
            inArr[i * 2] = b
            inArr[i * 2 + 1] = b * 0.9f
        }

        val combos = listOf(
            MixTransitionType.SIMPLE_FADE to MixTransitionEffect.NONE,
            MixTransitionType.CROSSFADE to MixTransitionEffect.NONE,
            MixTransitionType.FILTER to MixTransitionEffect.FILTER,
            MixTransitionType.ECHO to MixTransitionEffect.ECHO,
            MixTransitionType.CUT to MixTransitionEffect.NONE,
            MixTransitionType.CROSSFADE to MixTransitionEffect.REVERB
        )
        for ((type, effect) in combos) {
            val mixed = MixOfflineRenderer.applyTransitionMixBlock(
                outgoing = outArr,
                incoming = inArr,
                frames = frames,
                sampleRateHz = sr,
                type = type,
                curve = MixTransitionCurve.EQUAL_POWER,
                effectParam = 0.6f,
                effectType = effect
            )
            assertEquals(frames * 2, mixed.size)
            var maxAbs = 0f
            for (v in mixed) {
                assertFalse("NaN for $type/$effect", v.isNaN())
                assertFalse("Inf for $type/$effect", v.isInfinite())
                assertTrue("Sample exceeded [-1, 1] for $type/$effect: $v", abs(v) <= 1.0001f)
                if (abs(v) > maxAbs) maxAbs = abs(v)
            }
            assertTrue("Expected audible output for $type/$effect", maxAbs > 0.05f)
        }

        // Verificar buildMixProjectFromPlaylist conserva effectType y matchBpm
        val songs = listOf(dummySong(1, "Track One", 180_000L), dummySong(2, "Track Two", 190_000L))
        val pair = PlaylistTransitionPair(
            playlistId = 1,
            pairIndex = 0,
            fromSongId = 1,
            toSongId = 2,
            transitionType = MixTransitionType.CROSSFADE,
            transitionCurve = MixTransitionCurve.EQUAL_POWER,
            effectType = MixTransitionEffect.REVERB,
            matchBpm = false,
            durationMs = 5000L,
            useBeats = false
        )
        val project = MixOfflineRenderer.buildMixProjectFromPlaylist(
            playlist = PlaylistSummary(
                id = 1,
                name = "Ambient",
                songCount = 2,
                createdAt = 1000L,
                isMixed = true
            ),
            songs = songs,
            transitions = listOf(pair)
        )
        assertEquals(2, project.tracks.size)
        assertEquals(MixTransitionEffect.REVERB.key, project.tracks[0].transitionEffectKey)
        assertFalse(project.tracks[0].matchBpm)

        // AutoDjPlanner: confianza baja / ritmo difuso (<4 beats o picos casi nulos) -> SIMPLE_FADE sin matchBpm
        val unclearAnalysis = DjTrackAnalysis(
            songUri = songs[0].uri,
            bpm = 120f,
            firstBeatMs = 0L,
            beatGridMs = listOf(0L, 500L),
            musicalKey = "8A Am",
            energyScore = 0.2f,
            waveformPeaks = FloatArray(64) { 0.01f },
            analyzedSampleRate = 48_000,
            durationMs = 180_000L
        )
        val clearAnalysisA = DjTrackAnalysis(
            songUri = songs[0].uri,
            bpm = 124f,
            firstBeatMs = 200L,
            beatGridMs = List(16) { it * 484L },
            musicalKey = "8A Am",
            energyScore = 0.72f,
            waveformPeaks = FloatArray(64) { 0.48f },
            analyzedSampleRate = 48_000,
            durationMs = 180_000L
        )
        val clearAnalysisB = clearAnalysisA.copy(
            songUri = songs[1].uri,
            bpm = 128f, // ratio ~0.968 -> dentro de 0.92..1.08
            musicalKey = "9A Em"
        )

        val fallbackPair = AutoDjPlanner.planPairDecision(
            playlistId = 1,
            pairIndex = 0,
            fromSong = songs[0],
            toSong = songs[1],
            fromAn = unclearAnalysis,
            toAn = clearAnalysisB,
            intensity = AutoMixIntensity.NORMAL,
            maxTransitionSec = 10
        )
        assertEquals(MixTransitionType.SIMPLE_FADE, fallbackPair.transitionType)
        assertFalse(fallbackPair.matchBpm)

        val matchedPair = AutoDjPlanner.planPairDecision(
            playlistId = 1,
            pairIndex = 0,
            fromSong = songs[0],
            toSong = songs[1],
            fromAn = clearAnalysisA,
            toAn = clearAnalysisB,
            intensity = AutoMixIntensity.PRONOUNCED,
            maxTransitionSec = 8
        )
        assertTrue(matchedPair.matchBpm)
        assertTrue(matchedPair.durationMs <= 8_000L)
    }

    // =========================================================================
    // 5. Terminal commands (`transition ...` y `mix ...`) con CapabilityManager
    // =========================================================================

    @Test
    fun `terminal transition and mix commands enforce capability gating and persist changes`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        openedDbs += db

        val logMgr = ZephyrLogManager(context)
        val settingsRepo = SettingsRepository(context)
        val capMgr = CapabilityManager(context, null)
        capMgr.resetForTesting()
        capMgr.completeInitialSelection(ExperienceMode.ADVANCED)

        val eqProc = ZephyrEqualizerAudioProcessor()
        val dspCoord = ZephyrDspCoordinator(settingsRepo, context, capMgr)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProc, capMgr)
        val scanner = LibraryScanner(context, db.songDao(), db.folderDao(), db.hiddenSongDao(), settingsRepo)
        val libRepo = LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = AudioTagEditor(context),
            settingsRepository = settingsRepo,
            hiddenSongDao = db.hiddenSongDao(),
            eqPresetDao = db.eqPresetDao(),
            playlistTransitionDao = db.playlistTransitionDao()
        )
        val devMonitor = AudioDeviceMonitor(context, settingsRepo, eqRepo, dspCoord)
        val hpMgr = HearingProtectionManager(context, settingsRepo, eqRepo, devMonitor, dspCoord, eqProc, logMgr)
        val playbackCtrl = PlaybackController(
            context = context,
            equalizerProcessor = eqProc,
            settingsRepository = settingsRepo,
            libraryRepository = libRepo,
            dspCoordinator = dspCoord,
            audioDeviceMonitor = devMonitor,
            logManager = logMgr,
            hearingProtectionManager = hpMgr,
            autoConnectToService = false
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
            songRatingDao = db.songRatingDao(),
            playlistTransitionDao = db.playlistTransitionDao()
        )
        val planner = AutoDjPlanner(context, db.djDao())
        val mixedCtrl = MixedPlaylistPlaybackController(context, db.djDao(), hpMgr, playbackCtrl, logMgr)

        val s1Id = db.songDao().upsertSong(SongEntity.fromDomain(dummySong(0, "Alpha Beat", 180_000L, uri = "file:///tmp/alpha.wav")))
        val s2Id = db.songDao().upsertSong(SongEntity.fromDomain(dummySong(0, "Beta Pulse", 185_000L, uri = "file:///tmp/beta.wav")))
        val plId = libRepo.createPlaylist("Deep House")
        libRepo.addSongToPlaylist(plId, s1Id)
        libRepo.addSongToPlaylist(plId, s2Id)

        val registry = CommandRegistry().also { BuiltInCommands.registerAll(it) }
        val engine = TerminalEngine(
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            libraryRepository = libRepo,
            playbackController = playbackCtrl,
            scriptRepository = ScriptRepository(context),
            registry = registry,
            libraryToolsAnalyzer = LibraryToolsAnalyzer(context, db.songDao()),
            backupManager = backupMgr,
            dspCoordinator = dspCoord,
            audioDeviceMonitor = devMonitor,
            capabilityManager = capMgr,
            logManager = logMgr,
            appContext = context,
            autoDjPlanner = planner,
            djDao = db.djDao(),
            hearingProtectionManager = hpMgr,
            mixedPlaylistPlaybackController = mixedCtrl
        )

        // 1) Comandos estables de transición manual
        val rManual = engine.executeCommand("transition manual out 400 in 600")
        assertFalse(rManual.message, rManual.isError)
        val rCurve = engine.executeCommand("transition curve s")
        assertFalse(rCurve.message, rCurve.isError)
        val rCover = engine.executeCommand("transition cover off")
        assertFalse(rCover.message, rCover.isError)

        val curTrans = settingsRepo.getCurrentSettings().transition
        assertEquals(ManualTransitionMode.CUSTOM, curTrans.manualMode)
        assertEquals(400, curTrans.manualFadeOutMs)
        assertEquals(600, curTrans.manualFadeInMs)
        assertEquals(MixTransitionCurve.S_CURVE, curTrans.manualCurve)
        assertFalse(curTrans.visualCoverTransitionEnabled)

        // 2) BETA rechazado cuando no está en Experimental/opt-in
        val rRealDenied = engine.executeCommand("transition natural real 7")
        assertTrue(rRealDenied.isError)
        val rAutoDenied = engine.executeCommand("mix auto \"Deep House\" normal")
        assertTrue(rAutoDenied.isError)

        // 3) Comandos de playlist mixeada (Avanzado)
        val rMixOn = engine.executeCommand("mix on \"Deep House\"")
        assertFalse(rMixOn.message, rMixOn.isError)
        assertTrue(db.playlistDao().getPlaylistById(plId)!!.isMixed)

        val rMixEdit = engine.executeCommand("mix edit \"Deep House\" 1 type=filter curve=equalpower effect=echo sec=7 matchbpm=off")
        assertFalse(rMixEdit.message, rMixEdit.isError)
        val pairs = libRepo.getPlaylistTransitionsSnapshot(plId)
        assertEquals(1, pairs.size)
        assertEquals(MixTransitionType.FILTER, pairs[0].transitionType)
        assertEquals(MixTransitionCurve.EQUAL_POWER, pairs[0].transitionCurve)
        assertEquals(MixTransitionEffect.ECHO, pairs[0].effectType)
        assertEquals(7000L, pairs[0].durationMs)
        assertFalse(pairs[0].matchBpm)

        // 4) Activar Experimental + plugin crossfade real -> `transition natural real` funciona
        capMgr.switchExperience(ExperienceMode.EXPERIMENTAL)
        assertTrue(capMgr.setCapabilityEnabled(CapabilityIds.TRANSITION_REAL_CROSSFADE, true).isSuccess)
        val rRealOk = engine.executeCommand("transition natural real 9")
        assertFalse(rRealOk.message, rRealOk.isError)
        val afterReal = settingsRepo.getCurrentSettings().transition
        assertEquals(NaturalTransitionMode.REAL_CROSSFADE, afterReal.naturalMode)
        assertTrue(afterReal.realCrossfadeEnabled)
        assertEquals(9, afterReal.realCrossfadeSeconds)

        val rStatus = engine.executeCommand("transition status")
        assertFalse(rStatus.isError)
        assertTrue(rStatus.message.contains("Crossfade real (BETA)"))

        mixedCtrl.stop(detachSession = true)
        hpMgr.release()
        capMgr.resetForTesting()
    }

    private fun dummySong(
        id: Long,
        title: String,
        durationMs: Long,
        uri: String = "file:///tmp/song_$id.wav"
    ): Song = Song(
        id = id,
        uri = uri,
        fileName = "${title.lowercase().replace(' ', '_')}.wav",
        folderPath = "/Music",
        folderUri = "tree://m",
        title = title,
        artist = "MuZicBit Artist",
        album = "Test Album",
        albumArtist = "MuZicBit Artist",
        year = 2026,
        genre = "Electronic",
        composer = "",
        trackNumber = 1,
        discNumber = 1,
        durationMs = durationMs,
        sizeBytes = 2_048_000L,
        format = "WAV",
        bitDepth = 16,
        sampleRate = 48_000,
        bitrateKbps = 1536,
        channels = 2,
        lrcUri = null,
        isSingle = false,
        isFavorite = false,
        dateAdded = 1_000L,
        dateModified = 1_000L
    )

    private fun generateSineBuffer(
        encoding: Int,
        channelCount: Int,
        sampleRate: Int,
        frames: Int
    ): ByteBuffer {
        val bps = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> error("Unsupported $encoding")
        }
        val buf = ByteBuffer.allocateDirect(frames * channelCount * bps).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            val s = sin(2.0 * PI * 440.0 * f / sampleRate) * 0.55
            for (ch in 0 until channelCount) {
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

    private fun createV16Schema(sqlite: SQLiteDatabase) {
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `songs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, `fileName` TEXT NOT NULL,
                `folderPath` TEXT NOT NULL, `folderUri` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `year` INTEGER NOT NULL, `genre` TEXT NOT NULL,
                `composer` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `format` TEXT NOT NULL,
                `bitDepth` INTEGER NOT NULL, `sampleRate` INTEGER NOT NULL, `bitrateKbps` INTEGER NOT NULL,
                `channels` INTEGER NOT NULL, `lrcUri` TEXT, `isSingle` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL,
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL, `playCount` INTEGER NOT NULL,
                `lastPlayedAt` INTEGER NOT NULL, `totalPlayedMs` INTEGER NOT NULL, `fileHash` TEXT NOT NULL,
                `containerFormat` TEXT NOT NULL, `codecName` TEXT NOT NULL, `isPlayable` INTEGER NOT NULL,
                `unsupportedReason` TEXT, `lastPlaybackError` TEXT, `lastPlaybackErrorAt` INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_songs_uri` ON `songs` (`uri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album` ON `songs` (`album`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_artist` ON `songs` (`artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_albumArtist` ON `songs` (`albumArtist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_genre` ON `songs` (`genre`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isSingle` ON `songs` (`isSingle`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isFavorite` ON `songs` (`isFavorite`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_folderUri` ON `songs` (`folderUri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_title` ON `songs` (`title`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_year` ON `songs` (`year`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_durationMs` ON `songs` (`durationMs`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_dateAdded` ON `songs` (`dateAdded`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_sampleRate` ON `songs` (`sampleRate`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_format` ON `songs` (`format`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `coverImagePath` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `playlist_songs` (`playlistId` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `songId`), FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_songs_songId` ON `playlist_songs` (`songId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `eq_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isBuiltIn` INTEGER NOT NULL, `modeKey` TEXT NOT NULL, `bandCount` INTEGER NOT NULL, `bandsJson` TEXT NOT NULL, `basicBassDb` REAL NOT NULL, `basicMidDb` REAL NOT NULL, `basicTrebleDb` REAL NOT NULL, `bassBoostPercent` INTEGER NOT NULL, `virtualizerPercent` INTEGER NOT NULL, `preampDb` REAL NOT NULL, `limiterEnabled` INTEGER NOT NULL, `balanceLr` REAL NOT NULL)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_eq_presets_name` ON `eq_presets` (`name`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `eq_assignments` (`targetKey` TEXT NOT NULL PRIMARY KEY, `presetName` TEXT NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `scrobbles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `title` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `playedAtEpochSec` INTEGER NOT NULL, `rating` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL, `syncedAtEpochSec` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_syncStatus` ON `scrobbles` (`syncStatus`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `qualityRank` INTEGER NOT NULL, `activeVersion` TEXT NOT NULL, `previousRawLrc` TEXT NOT NULL, `previousSource` TEXT NOT NULL, `previousQualityRank` INTEGER NOT NULL, `onlineRawLrc` TEXT NOT NULL, `onlineSource` TEXT NOT NULL, `onlineQualityRank` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pending_lastfm_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `actionType` TEXT NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `createdAtEpochSec` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lastfm_actions_createdAtEpochSec` ON `pending_lastfm_actions` (`createdAtEpochSec`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `lastfm_metadata_cache` (`cacheKey` TEXT NOT NULL PRIMARY KEY, `kind` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_kind` ON `lastfm_metadata_cache` (`kind`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_updatedAtMs` ON `lastfm_metadata_cache` (`updatedAtMs`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `dj_track_analysis` (`songUri` TEXT NOT NULL PRIMARY KEY, `bpm` REAL NOT NULL, `firstBeatMs` INTEGER NOT NULL, `beatGridJson` TEXT NOT NULL, `musicalKey` TEXT NOT NULL, `energyScore` REAL NOT NULL, `waveformPeaksJson` TEXT NOT NULL, `hotCuesJson` TEXT NOT NULL, `analyzedSampleRate` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_bpm` ON `dj_track_analysis` (`bpm`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_updatedAtMs` ON `dj_track_analysis` (`updatedAtMs`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `mix_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `tracksJson` TEXT NOT NULL, `targetSampleRateHz` INTEGER NOT NULL, `exportFormatKey` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_mix_projects_updatedAtMs` ON `mix_projects` (`updatedAtMs`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pending_lyrics_jobs` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `reason` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `lastAttemptAtMs` INTEGER NOT NULL, `nextRetryAtMs` INTEGER NOT NULL, `lastError` TEXT NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lyrics_jobs_nextRetryAtMs` ON `pending_lyrics_jobs` (`nextRetryAtMs`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `hidden_songs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `originalSongId` INTEGER NOT NULL, `uri` TEXT NOT NULL,
                `fileName` TEXT NOT NULL, `folderPath` TEXT NOT NULL, `folderUri` TEXT NOT NULL, `title` TEXT NOT NULL,
                `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `year` INTEGER NOT NULL,
                `genre` TEXT NOT NULL, `composer` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `format` TEXT NOT NULL, `bitDepth` INTEGER NOT NULL,
                `sampleRate` INTEGER NOT NULL, `bitrateKbps` INTEGER NOT NULL, `channels` INTEGER NOT NULL, `lrcUri` TEXT,
                `isSingle` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL, `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL,
                `playCount` INTEGER NOT NULL, `lastPlayedAt` INTEGER NOT NULL, `totalPlayedMs` INTEGER NOT NULL, `fileHash` TEXT NOT NULL,
                `containerFormat` TEXT NOT NULL, `codecName` TEXT NOT NULL, `isPlayable` INTEGER NOT NULL, `unsupportedReason` TEXT,
                `playlistRefsJson` TEXT NOT NULL, `historyRefsJson` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL,
                `lastPlaybackError` TEXT, `lastPlaybackErrorAt` INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_hidden_songs_uri` ON `hidden_songs` (`uri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_songs_hiddenAt` ON `hidden_songs` (`hiddenAt`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `font_families` (
                `id` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `familyName` TEXT NOT NULL, `originKey` TEXT NOT NULL,
                `category` TEXT NOT NULL, `subsetsCsv` TEXT NOT NULL, `weightsCsv` TEXT NOT NULL, `supportsItalic` INTEGER NOT NULL,
                `isVariable` INTEGER NOT NULL, `axesJson` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL,
                `sizeBytes` INTEGER NOT NULL, `sourceUrl` TEXT NOT NULL, `licenseName` TEXT NOT NULL, `licenseUrl` TEXT NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_font_families_originKey` ON `font_families` (`originKey`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_font_families_isFavorite` ON `font_families` (`isFavorite`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_font_families_createdAt` ON `font_families` (`createdAt`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `font_variants` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `familyId` TEXT NOT NULL, `weight` INTEGER NOT NULL, `isItalic` INTEGER NOT NULL, `subset` TEXT NOT NULL, `filePath` TEXT, `assetResName` TEXT, `sizeBytes` INTEGER NOT NULL, FOREIGN KEY(`familyId`) REFERENCES `font_families`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_font_variants_familyId` ON `font_variants` (`familyId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_font_variants_familyId_weight_isItalic_subset` ON `font_variants` (`familyId`, `weight`, `isItalic`, `subset`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `song_ratings` (`stableKey` TEXT NOT NULL PRIMARY KEY, `fallbackUri` TEXT NOT NULL, `rating` REAL NOT NULL, `ratedAtMs` INTEGER NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_song_ratings_fallbackUri` ON `song_ratings` (`fallbackUri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_song_ratings_rating` ON `song_ratings` (`rating`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_song_ratings_ratedAtMs` ON `song_ratings` (`ratedAtMs`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `online_ratings_cache` (
                `cacheKey` TEXT NOT NULL, `targetType` TEXT NOT NULL, `stableKey` TEXT NOT NULL,
                `displayTitle` TEXT NOT NULL, `displayArtist` TEXT NOT NULL, `displayAlbum` TEXT NOT NULL,
                `mbId` TEXT NOT NULL, `mbMatchedLabel` TEXT NOT NULL, `mbRating` REAL, `mbVoteCount` INTEGER NOT NULL,
                `mbTagsJson` TEXT NOT NULL, `mbGenresJson` TEXT NOT NULL, `mbAmbiguous` INTEGER NOT NULL,
                `lastFmListeners` INTEGER, `lastFmPlayCount` INTEGER, `lastFmTagsJson` TEXT NOT NULL,
                `lastFmUrl` TEXT NOT NULL, `discogsReleaseId` TEXT NOT NULL, `discogsMatchedLabel` TEXT NOT NULL,
                `discogsRating` REAL, `discogsVoteCount` INTEGER NOT NULL, `discogsAmbiguous` INTEGER NOT NULL,
                `candidatesJson` TEXT NOT NULL, `manualOverrideMbId` TEXT NOT NULL,
                `manualOverrideDiscogsId` TEXT NOT NULL, `fetchedAtMs` INTEGER NOT NULL, `lastError` TEXT NOT NULL,
                PRIMARY KEY(`cacheKey`)
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_targetType` ON `online_ratings_cache` (`targetType`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_stableKey` ON `online_ratings_cache` (`stableKey`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_fetchedAtMs` ON `online_ratings_cache` (`fetchedAtMs`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_mbRating` ON `online_ratings_cache` (`mbRating`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_discogsRating` ON `online_ratings_cache` (`discogsRating`)")
    }
}

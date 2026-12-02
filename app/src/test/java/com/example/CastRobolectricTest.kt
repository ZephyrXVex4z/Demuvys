package com.example

import android.content.Context
import android.net.Uri
import androidx.media3.common.Player
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioDeviceMonitor
import com.example.audio.PlaybackController
import com.example.audio.PlaybackService
import com.example.audio.ZephyrDspCoordinator
import com.example.cast.CastAudioTranscoder
import com.example.cast.CastCompatibilityAnalyzer
import com.example.cast.CastLocalMediaServer
import com.example.cast.CastPrepareOutcome
import com.example.cast.CastServedTrack
import com.example.cast.ZephyrCastManager
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.di.appModule
import com.example.experience.CapabilityIds
import com.example.experience.CapabilityManager
import com.example.experience.ExperienceMode
import com.example.logging.ZephyrLogManager
import com.example.model.CastSettings
import com.example.model.CastStreamingQuality
import com.example.model.CastTranscodeFormat
import com.example.model.Song
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CastRobolectricTest {

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun testSong(
        id: Long,
        uri: String,
        fileName: String,
        title: String = "Canción $id",
        artist: String = "Artista $id",
        album: String = "Álbum $id",
        format: String = "FLAC",
        codecName: String = "FLAC",
        containerFormat: String = "FLAC",
        sampleRate: Int = 44100,
        bitDepth: Int = 16
    ): Song = Song(
        id = id,
        uri = uri,
        fileName = fileName,
        folderPath = "/music",
        folderUri = "tree://music",
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        year = 2024,
        genre = "Electronic",
        trackNumber = id.toInt(),
        discNumber = 1,
        durationMs = 210_000L,
        sizeBytes = 4_096_000L,
        format = format,
        codecName = codecName,
        containerFormat = containerFormat,
        bitDepth = bitDepth,
        sampleRate = sampleRate,
        bitrateKbps = 950,
        channels = 2,
        lrcUri = null,
        isSingle = false,
        isFavorite = false,
        dateAdded = 0L,
        dateModified = 0L
    )

    @Test
    fun `embedded http server enforces token queue allowlist peer ip range and stops on disconnect`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = CastLocalMediaServer(context, null)
        assertFalse(server.isRunning)

        val audioFile = File(context.cacheDir, "cast_test_track.flac")
        val payload = ByteArray(1024) { idx -> (idx % 251).toByte() }
        audioFile.writeBytes(payload)

        val queuedSong = testSong(
            id = 101L,
            uri = Uri.fromFile(audioFile).toString(),
            fileName = audioFile.name,
            format = "FLAC",
            codecName = "FLAC"
        )
        val nonQueuedSong = testSong(
            id = 999L,
            uri = Uri.fromFile(audioFile).toString(),
            fileName = "secret.flac",
            format = "FLAC"
        )

        val start = server.startSession(
            requestedPort = 0,
            tracks = listOf(CastServedTrack(queuedSong, "audio/flac")),
            peerIp = "127.0.0.1",
            bindLoopbackForTests = true
        )
        assertTrue(start.success)
        assertTrue(server.isRunning)
        assertTrue(start.port > 0)
        assertTrue(start.sessionToken.length >= 16)

        // 1. Solicitud válida de pista en la cola con MIME correcto
        val mediaUrl = server.buildMediaUrl(queuedSong.id)!!
        val connOk = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3000
            readTimeout = 3000
        }
        assertEquals(200, connOk.responseCode)
        assertTrue(connOk.contentType.orEmpty().startsWith("audio/flac"))
        val downloaded = connOk.inputStream.use { it.readBytes() }
        assertArrayEquals(payload, downloaded)
        connOk.disconnect()

        // 2. HTTP Range (206 Partial Content)
        val connRange = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
            setRequestProperty("Range", "bytes=10-29")
        }
        assertEquals(206, connRange.responseCode)
        assertEquals("bytes 10-29/${payload.size}", connRange.getHeaderField("Content-Range"))
        val slice = connRange.inputStream.use { it.readBytes() }
        assertArrayEquals(payload.copyOfRange(10, 30), slice)
        connRange.disconnect()

        // 3. Portada por URL con token
        val artUrl = server.buildArtworkUrl(queuedSong.id)!!
        val connArt = URL(artUrl).openConnection() as HttpURLConnection
        assertEquals(200, connArt.responseCode)
        assertEquals("image/png", connArt.contentType)
        assertTrue(connArt.inputStream.use { it.readBytes() }.isNotEmpty())
        connArt.disconnect()

        // 4. Token inválido bloqueado (403)
        val badTokenUrl = "http://127.0.0.1:${start.port}/track/token_invalido/${queuedSong.id}"
        val connBadToken = URL(badTokenUrl).openConnection() as HttpURLConnection
        assertEquals(403, connBadToken.responseCode)
        connBadToken.disconnect()

        // 5. Canción fuera de la cola rechazada (404)
        val outsiderUrl = "http://127.0.0.1:${start.port}/track/${start.sessionToken}/${nonQueuedSong.id}"
        val connOutsider = URL(outsiderUrl).openConnection() as HttpURLConnection
        assertEquals(404, connOutsider.responseCode)
        connOutsider.disconnect()

        // 6. Bloqueo por IP de origen distinta al dispositivo Cast conectado (403)
        server.allowLoopbackPeers = false
        server.setPinnedCastPeerIp("192.168.50.88")
        val connWrongIp = URL(mediaUrl).openConnection() as HttpURLConnection
        assertEquals(403, connWrongIp.responseCode)
        connWrongIp.disconnect()
        server.allowLoopbackPeers = true

        // 7. Se detiene completamente al desconectar Cast
        server.stopSession()
        assertFalse(server.isRunning)
        val afterStopOk = runCatching {
            val c = URL(mediaUrl).openConnection() as HttpURLConnection
            c.connectTimeout = 500
            c.responseCode
        }.isSuccess
        assertFalse(afterStopOk)
        audioFile.delete()
    }

    @Test
    fun `online url passthrough preserves remote uri without local http server`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settingsRepo = SettingsRepository(context)
        val capMgr = CapabilityManager(context, null)
        val server = CastLocalMediaServer(context, null)
        val transcoder = CastAudioTranscoder(context)
        val manager = ZephyrCastManager(
            context = context,
            settingsRepository = settingsRepo,
            capabilityManager = capMgr,
            localServer = server,
            transcoder = transcoder,
            playServicesAvailabilityCheck = { true }
        )

        val remoteUrl = "https://cdn.example.org/streams/track_320.mp3"
        val remoteSong = testSong(
            id = 55L,
            uri = remoteUrl,
            fileName = "track_320.mp3",
            title = "Stream En Vivo",
            artist = "Banda Norte",
            album = "Gira 2025",
            format = "MP3",
            codecName = "MP3"
        )

        val outcome = manager.prepareQueueForCast(listOf(remoteSong), startIndex = 0, startPositionMs = 12_500L)
        assertTrue(outcome is CastPrepareOutcome.Ready)
        val prepared = (outcome as CastPrepareOutcome.Ready).prepared
        assertEquals(1, prepared.mediaItems.size)
        assertEquals(remoteUrl, prepared.mediaItems[0].localConfiguration?.uri.toString())
        assertEquals("Stream En Vivo", prepared.mediaItems[0].mediaMetadata.title.toString())
        assertEquals("Banda Norte", prepared.mediaItems[0].mediaMetadata.artist.toString())
        assertEquals("Gira 2025", prepared.mediaItems[0].mediaMetadata.albumTitle.toString())
        assertFalse("Las pistas online no deben pasar por el servidor local", server.isRunning)
    }

    @Test
    fun `compatibility check validates codecs and handles skip choice cleanly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settingsRepo = SettingsRepository(context)
        val capMgr = CapabilityManager(context, null)
        val server = CastLocalMediaServer(context, null)
        val transcoder = CastAudioTranscoder(context)
        val manager = ZephyrCastManager(
            context = context,
            settingsRepository = settingsRepo,
            capabilityManager = capMgr,
            localServer = server,
            transcoder = transcoder,
            playServicesAvailabilityCheck = { true }
        )

        val tmpDir = File(context.cacheDir, "cast_compat").apply { mkdirs() }
        val mp3File = File(tmpDir, "ok.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val alacFile = File(tmpDir, "no.alac").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val dsfFile = File(tmpDir, "no.dsf").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val flacOkFile = File(tmpDir, "ok.flac").apply { writeBytes(byteArrayOf(10, 11, 12)) }
        val hiResFlacFile = File(tmpDir, "hi.flac").apply { writeBytes(byteArrayOf(13, 14, 15)) }

        val sMp3 = testSong(1L, Uri.fromFile(mp3File).toString(), "ok.mp3", format = "MP3", codecName = "MP3")
        val sAlac = testSong(2L, Uri.fromFile(alacFile).toString(), "no.alac", format = "ALAC", codecName = "ALAC")
        val sDsf = testSong(3L, Uri.fromFile(dsfFile).toString(), "no.dsf", format = "DSF", codecName = "DSD")
        val sFlac = testSong(4L, Uri.fromFile(flacOkFile).toString(), "ok.flac", format = "FLAC", sampleRate = 96000, bitDepth = 24)
        val sHiRes = testSong(5L, Uri.fromFile(hiResFlacFile).toString(), "hi.flac", format = "FLAC", sampleRate = 192000, bitDepth = 24)

        assertTrue(CastCompatibilityAnalyzer.assess(sMp3).isCompatible)
        assertTrue(CastCompatibilityAnalyzer.assess(sFlac).isCompatible)
        assertFalse(CastCompatibilityAnalyzer.assess(sAlac).isCompatible)
        assertFalse(CastCompatibilityAnalyzer.assess(sDsf).isCompatible)
        assertFalse(CastCompatibilityAnalyzer.assess(sHiRes).isCompatible)

        val mixedQueue = listOf(sMp3, sAlac, sDsf, sFlac)
        val needsPrompt = manager.prepareQueueForCast(
            queue = mixedQueue,
            startIndex = 3,
            startPositionMs = 5_000L,
            forceTranscode = false,
            forceSkipIncompatible = false,
            bindLoopbackForTests = true
        )
        assertTrue(needsPrompt is CastPrepareOutcome.NeedsCompatibilityDecision)
        val prompt = (needsPrompt as CastPrepareOutcome.NeedsCompatibilityDecision).prompt
        assertEquals(2, prompt.incompatibleEntries.size)

        val skippedOutcome = manager.prepareQueueForCast(
            queue = mixedQueue,
            startIndex = 3,
            startPositionMs = 5_000L,
            forceTranscode = false,
            forceSkipIncompatible = true,
            bindLoopbackForTests = true
        )
        assertTrue(skippedOutcome is CastPrepareOutcome.Ready)
        val ready = (skippedOutcome as CastPrepareOutcome.Ready).prepared
        assertEquals(2, ready.mediaItems.size)
        assertEquals(2, ready.skippedCount)
        assertEquals(setOf(1, 2), ready.skippedOriginalIndices)
        assertEquals(1, ready.startIndex)
        assertEquals(5_000L, ready.startPositionMs)

        server.stopSession()
        tmpDir.deleteRecursively()
    }

    @Test
    fun `20 song queue transfers intact and PlaybackService survives background lifecycle`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        // 1. Verificar cola de 20 canciones completa con servidor local
        val settingsRepo = SettingsRepository(context)
        val capMgr = CapabilityManager(context, null)
        val server = CastLocalMediaServer(context, null)
        val transcoder = CastAudioTranscoder(context)
        val manager = ZephyrCastManager(
            context = context,
            settingsRepository = settingsRepo,
            capabilityManager = capMgr,
            localServer = server,
            transcoder = transcoder,
            playServicesAvailabilityCheck = { false }
        )

        val queueDir = File(context.cacheDir, "cast_20_queue").apply { mkdirs() }
        val queue20 = (1..20).map { i ->
            val file = File(queueDir, "track_$i.mp3").apply { writeBytes(ByteArray(256) { (i + it).toByte() }) }
            testSong(
                id = 1000L + i,
                uri = Uri.fromFile(file).toString(),
                fileName = file.name,
                title = "Pista $i",
                artist = "Artista $i",
                album = "Disco Veinte",
                format = "MP3",
                codecName = "MP3"
            )
        }

        val outcome = manager.prepareQueueForCast(
            queue = queue20,
            startIndex = 11,
            startPositionMs = 84_320L,
            bindLoopbackForTests = true
        )
        assertTrue(outcome is CastPrepareOutcome.Ready)
        val prepared = (outcome as CastPrepareOutcome.Ready).prepared
        assertEquals(20, prepared.mediaItems.size)
        assertEquals(11, prepared.startIndex)
        assertEquals(84_320L, prepared.startPositionMs)
        assertEquals("Pista 12", prepared.mediaItems[11].mediaMetadata.title.toString())
        assertTrue(server.isRunning)

        // Verificar que la última canción (20) también responde 200 OK
        val item20Uri = prepared.mediaItems[19].localConfiguration?.uri.toString()
        val conn20 = URL(item20Uri).openConnection() as HttpURLConnection
        assertEquals(200, conn20.responseCode)
        conn20.disconnect()
        server.stopSession()

        // 2. Verificar supervivencia del ciclo de vida en segundo plano de PlaybackService
        if (org.koin.core.context.GlobalContext.getOrNull() == null) {
            startKoin {
                androidContext(context)
                modules(appModule)
            }
        }
        val serviceCtrl = Robolectric.buildService(PlaybackService::class.java)
        val service = serviceCtrl.create().get()
        assertNotNull(service)
        service.onStartCommand(android.content.Intent(context, PlaybackService::class.java), 0, 1)
        serviceCtrl.destroy()

        queueDir.deleteRecursively()
        db.close()
    }

    @Test
    fun `missing play services hides cast cleanly without crashing`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settingsRepo = SettingsRepository(context)
        val capMgr = CapabilityManager(context, null)
        val manager = ZephyrCastManager(
            context = context,
            settingsRepository = settingsRepo,
            capabilityManager = capMgr,
            localServer = CastLocalMediaServer(context, null),
            transcoder = CastAudioTranscoder(context),
            playServicesAvailabilityCheck = { false }
        )

        assertFalse(manager.uiState.value.isPlayServicesAvailable)
        assertFalse(manager.uiState.value.isCastVisible)
        assertTrue(manager.refreshDevices().isEmpty())
        assertNull(manager.getCurrentCastContext())
        assertTrue(manager.statusSummary().contains("Play Services no disponible", ignoreCase = true))
    }

    @Test
    fun `cast settings persist in datastore and roundtrip through json backup`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val logMgr = ZephyrLogManager(context)
        val settingsRepo = SettingsRepository(context)
        val capMgr = CapabilityManager(context, null)
        val eqProc = com.example.audio.ZephyrEqualizerAudioProcessor()
        val dspCoord = ZephyrDspCoordinator(settingsRepo, context, capMgr)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProc, capMgr)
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

        val expected = CastSettings(
            enabled = false,
            transcodeIncompatibleBeta = true,
            transcodeFormat = CastTranscodeFormat.FLAC,
            quality = CastStreamingQuality.MEDIUM,
            serverPort = 8765,
            rememberLastDevice = false,
            lastDeviceId = "cast-room-1",
            lastDeviceName = "Bocina Sala"
        )
        settingsRepo.updateCastSettings { expected }
        assertEquals(expected, settingsRepo.getCurrentSettings().castSettings)

        val backupJson = backupMgr.exportBackupJson()
        settingsRepo.updateCastSettings { CastSettings() }
        assertTrue(settingsRepo.getCurrentSettings().castSettings.enabled)

        val report = backupMgr.importBackupJson(backupJson)
        assertTrue(report.success)
        assertEquals(expected, settingsRepo.getCurrentSettings().castSettings)
        assertTrue(capMgr.getCurrentSnapshot().descriptor(CapabilityIds.CAST_STREAMING) != null)

        db.close()
    }

    @Test
    fun `terminal cast command obeys advanced mode gating and status disconnect`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val logMgr = ZephyrLogManager(context)
        val settingsRepo = SettingsRepository(context)
        val capMgr = CapabilityManager(context, null)
        val eqProc = com.example.audio.ZephyrEqualizerAudioProcessor()
        val dspCoord = ZephyrDspCoordinator(settingsRepo, context, capMgr)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProc, capMgr)
        val scriptRepo = ScriptRepository(context)
        val scanner = LibraryScanner(context, db.songDao(), db.folderDao(), db.hiddenSongDao())
        val tagEditor = AudioTagEditor(context)
        val libRepo = LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = tagEditor,
            scrobbleDao = db.scrobbleDao(),
            savedLyricsDao = db.savedLyricsDao(),
            settingsRepository = settingsRepo,
            hiddenSongDao = db.hiddenSongDao(),
            eqPresetDao = db.eqPresetDao(),
            pendingLyricsDao = db.pendingLyricsDao(),
            songRatingDao = db.songRatingDao()
        )
        val devMonitor = AudioDeviceMonitor(context, settingsRepo, eqRepo, dspCoord)
        val castMgr = ZephyrCastManager(
            context = context,
            settingsRepository = settingsRepo,
            capabilityManager = capMgr,
            localServer = CastLocalMediaServer(context, logMgr),
            transcoder = CastAudioTranscoder(context),
            logManager = logMgr,
            playServicesAvailabilityCheck = { true }
        )
        val pbCtrl = PlaybackController(context, eqProc, settingsRepo, libRepo, dspCoord, devMonitor, logMgr, null, castMgr)
        val backupMgr = ZephyrBackupManager(
            context, settingsRepo, eqRepo, db.eqPresetDao(), db.playlistDao(), db.smartPlaylistDao(), db.songDao(), logMgr, db.songRatingDao()
        )
        val registry = CommandRegistry().also { BuiltInCommands.registerAll(it) }
        val engine = TerminalEngine(
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            libraryRepository = libRepo,
            playbackController = pbCtrl,
            scriptRepository = scriptRepo,
            registry = registry,
            libraryToolsAnalyzer = LibraryToolsAnalyzer(context, db.songDao()),
            backupManager = backupMgr,
            dspCoordinator = dspCoord,
            audioDeviceMonitor = devMonitor,
            capabilityManager = capMgr,
            logManager = logMgr,
            castManager = castMgr
        )

        // En modo Simple debe bloquearse con mensaje claro
        capMgr.switchExperience(ExperienceMode.SIMPLE, hasCustomStartupScript = false)
        val simpleRes = engine.executeCommand("cast status")
        assertTrue(simpleRes.isError)
        assertTrue(simpleRes.message.contains("Avanzado", ignoreCase = true))

        // En modo Avanzado funciona status y disconnect
        capMgr.switchExperience(ExperienceMode.ADVANCED, hasCustomStartupScript = false)
        val advStatus = engine.executeCommand("cast status")
        assertFalse(advStatus.isError)
        assertTrue(advStatus.message.contains("Desconectado", ignoreCase = true))

        val missingArg = engine.executeCommand("cast connect")
        assertTrue(missingArg.isError)

        val advDisconnect = engine.executeCommand("cast disconnect")
        assertFalse(advDisconnect.isError)

        db.close()
    }
}

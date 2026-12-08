package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioDeviceMonitor
import com.example.audio.HearingProtectionManager
import com.example.audio.PlayabilityAttemptPrompt
import com.example.audio.PlaybackController
import com.example.audio.ZephyrDspCoordinator
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.FolderEntity
import com.example.data.db.PlaybackHistoryEntity
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistSongCrossRef
import com.example.data.db.SongEntity
import com.example.data.db.SongRatingEntity
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.ScriptRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.repository.LibraryRepository
import com.example.data.scanner.AudioHeaderParser
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.LibraryScanner
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.experience.CapabilityManager
import com.example.logging.ZephyrLogManager
import com.example.model.AudioDspSettings
import com.example.model.RatingKeyHelper
import com.example.model.Song
import com.example.terminal.BuiltInCommands
import com.example.terminal.CommandRegistry
import com.example.terminal.TerminalEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(UnstableApi::class)
class PlayabilityRecoveryMigrationTest {

    @Before
    fun setUp() {
        runCatching { stopKoin() }
    }

    @After
    fun tearDown() {
        runCatching { stopKoin() }
    }

    // =========================================================================
    // 1. Migración v15 -> v16: restablece fallos de reproducción y conserva DRM/cabecera
    // =========================================================================

    @Test
    fun `migration 15 to 16 resets prior runtime playback marks and preserves favorites ratings playlists and history`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_15_16.db"
        val dbFile = context.getDatabasePath(dbName)
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val validWavFile = File(context.filesDir, "migrated_valid.wav").apply {
            writeBytes(buildValidPcmWavBytes(durationMs = 1500))
        }
        val validUri = Uri.fromFile(validWavFile).toString()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        createV15Schema(sqlite)

        sqlite.execSQL(
            """
            INSERT INTO songs (
                id, uri, fileName, folderPath, folderUri, title, artist, album, albumArtist,
                year, genre, composer, trackNumber, discNumber, durationMs, sizeBytes, format,
                bitDepth, sampleRate, bitrateKbps, channels, lrcUri, isSingle, isFavorite,
                dateAdded, dateModified, playCount, lastPlayedAt, totalPlayedMs, fileHash,
                containerFormat, codecName, isPlayable, unsupportedReason
            ) VALUES
            (1, ?, 'migrated_valid.wav', '/Music', 'tree://m', 'Song A Runtime Error', 'Artist A', 'Album A', 'Artist A',
             2025, 'Electronic', '', 1, 1, 1500, ?, 'WAV', 16, 44100, 1411, 2, NULL, 1, 1,
             10000, 20000, 5, 99999, 120000, 'hashA', 'WAV', 'PCM 16-bit', 0,
             'Error de salida AudioTrack/DSP (SilenceSkippingAudioProcessor (Media3)): UnhandledAudioFormatException'),
            (2, 'file:///tmp/generic.flac', 'generic.flac', '/Music', 'tree://m', 'Song B Generic', 'Artist B', 'Album B', 'Artist B',
             2025, 'Rock', '', 2, 1, 180000, 5000000, 'FLAC', 24, 96000, 2800, 2, NULL, 0, 0,
             10001, 20001, 1, 50000, 30000, 'hashB', 'FLAC', 'FLAC', 0, 'Códec o contenedor no soportado'),
            (3, 'file:///tmp/protected.m4p', 'protected.m4p', '/Music', 'tree://m', 'Song C DRM', 'Artist C', 'Album C', 'Artist C',
             2024, 'Pop', '', 3, 1, 200000, 4000000, 'M4P', 16, 44100, 256, 2, NULL, 0, 0,
             10002, 20002, 0, 0, 0, 'hashC', 'MP4', 'DRM', 0, 'Archivo protegido con DRM (.m4p). MuZicBit no reproduce archivos cifrados.'),
            (4, 'file:///tmp/corrupt.m4a', 'corrupt.m4a', '/Music', 'tree://m', 'Song D Corrupt M4A', 'Artist D', 'Album D', 'Artist D',
             2024, 'Jazz', '', 4, 1, 0, 128, 'M4A', 16, 44100, 256, 2, NULL, 0, 0,
             10003, 20003, 0, 0, 0, 'hashD', 'M4A', 'M4A', 0, 'Archivo M4A dañado: átomo ''moov'' ausente o incompleto.')
            """.trimIndent(),
            arrayOf<Any>(validUri, validWavFile.length())
        )
        sqlite.execSQL(
            """
            INSERT INTO hidden_songs (
                id, originalSongId, uri, fileName, folderPath, folderUri, title, artist, album, albumArtist,
                year, genre, composer, trackNumber, discNumber, durationMs, sizeBytes, format,
                bitDepth, sampleRate, bitrateKbps, channels, lrcUri, isSingle, isFavorite,
                dateAdded, dateModified, playCount, lastPlayedAt, totalPlayedMs, fileHash,
                containerFormat, codecName, isPlayable, unsupportedReason, playlistRefsJson, historyRefsJson, hiddenAt
            ) VALUES (
                10, 99, 'file:///tmp/hidden_dsp.flac', 'hidden_dsp.flac', '/Music', 'tree://m', 'Hidden DSP', 'Artist H', 'Album H', 'Artist H',
                2025, 'Jazz', '', 1, 1, 100000, 2000000, 'FLAC', 24, 48000, 1500, 2, NULL, 0, 1,
                1000, 2000, 3, 3000, 40000, '', 'FLAC', 'FLAC', 0, 'Fallo en Media3 AudioTrack sink', '[]', '[]', 50000
            )
            """.trimIndent()
        )
        sqlite.execSQL("INSERT INTO playlists (id, name, createdAt, description, coverImagePath) VALUES (7, 'Favoritas v15', 12345, '', '')")
        sqlite.execSQL("INSERT INTO playlist_songs (playlistId, songId, position) VALUES (7, 1, 0)")
        sqlite.execSQL("INSERT INTO playback_history (id, songId, playedAt, listenedMs) VALUES (55, 1, 88888, 60000)")
        val stableKeyA = RatingKeyHelper.computeStableKey("Song A Runtime Error", "Artist A", "Album A", 1500L)
        sqlite.execSQL(
            "INSERT INTO song_ratings (stableKey, fallbackUri, rating, ratedAtMs, title, artist, album, durationMs) VALUES (?, ?, 4.5, 77777, 'Song A Runtime Error', 'Artist A', 'Album A', 1500)",
            arrayOf<Any>(stableKeyA, validUri)
        )
        sqlite.version = 15
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbName)
            .addMigrations(ZephyrDatabase.MIGRATION_15_16, ZephyrDatabase.MIGRATION_16_17)
            .allowMainThreadQueries()
            .build()

        val songA = roomDb.songDao().getSongById(1L)!!
        val songB = roomDb.songDao().getSongById(2L)!!
        val songC = roomDb.songDao().getSongById(3L)!!
        val songD = roomDb.songDao().getSongById(4L)!!

        assertTrue(songA.isPlayable)
        assertNull(songA.unsupportedReason)
        assertNull(songA.lastPlaybackError)
        assertEquals(0L, songA.lastPlaybackErrorAt)
        assertTrue(songA.isFavorite)
        assertTrue(songA.isSingle)
        assertEquals(5, songA.playCount)
        assertEquals(120000L, songA.totalPlayedMs)

        assertTrue(songB.isPlayable)
        assertNull(songB.unsupportedReason)

        assertFalse(songC.isPlayable)
        assertTrue(songC.unsupportedReason!!.contains("DRM", ignoreCase = true))

        assertFalse(songD.isPlayable)
        assertTrue(songD.unsupportedReason!!.contains("dañado", ignoreCase = true))

        val hidden = roomDb.hiddenSongDao().getById(10L)!!
        assertTrue(hidden.isPlayable)
        assertNull(hidden.unsupportedReason)
        assertNull(hidden.lastPlaybackError)

        assertEquals(1, roomDb.playlistDao().getPlaylistRefsForSong(1L).size)
        assertEquals(1, roomDb.playbackHistoryDao().getHistoryForSong(1L).size)
        assertEquals(4.5f, roomDb.songRatingDao().getByStableKey(stableKeyA)!!.rating, 0.01f)

        // Verifica que la canción ya migrada se pueda cargar en PlaybackController sin bloqueo alguno
        val harness = buildPlaybackHarness(context, roomDb)
        harness.playbackController.playQueue(listOf(songA.toDomain()), startIndex = 0)
        delay(80)
        shadowOf(Looper.getMainLooper()).idle()

        val uiState = harness.playbackController.uiState.value
        assertEquals(1, uiState.queue.size)
        assertEquals(songA.id, uiState.currentSong?.id)
        assertTrue(harness.fakePlayer.playCalledCount > 0)

        harness.release()
        roomDb.close()
        dbFile.delete()
        validWavFile.delete()
    }

    // =========================================================================
    // 2. Errores en ejecución nunca ponen isPlayable=false; éxito limpia marcas
    // =========================================================================

    @Test
    fun `runtime player errors record lastPlaybackError without blocking song and playback success clears marks`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val wav1 = File(context.filesDir, "runtime_a.wav").apply {
            writeBytes(buildValidPcmWavBytes(1200))
        }
        val wav2 = File(context.filesDir, "runtime_b.wav").apply {
            writeBytes(buildValidPcmWavBytes(1200))
        }

        val id1 = db.songDao().upsertSong(
            SongEntity(
                uri = Uri.fromFile(wav1).toString(),
                fileName = wav1.name,
                folderPath = "/Music",
                folderUri = "tree://m",
                title = "Runtime Song 1",
                artist = "Artist 1",
                album = "Album 1",
                albumArtist = "Artist 1",
                year = 2025,
                genre = "Pop",
                trackNumber = 1,
                discNumber = 1,
                durationMs = 1200L,
                sizeBytes = wav1.length(),
                format = "WAV",
                bitDepth = 16,
                sampleRate = 44100,
                bitrateKbps = 1411,
                channels = 2,
                isPlayable = true
            )
        )
        val id2 = db.songDao().upsertSong(
            SongEntity(
                uri = Uri.fromFile(wav2).toString(),
                fileName = wav2.name,
                folderPath = "/Music",
                folderUri = "tree://m",
                title = "Runtime Song 2",
                artist = "Artist 2",
                album = "Album 2",
                albumArtist = "Artist 2",
                year = 2025,
                genre = "Pop",
                trackNumber = 2,
                discNumber = 1,
                durationMs = 1200L,
                sizeBytes = wav2.length(),
                format = "WAV",
                bitDepth = 16,
                sampleRate = 44100,
                bitrateKbps = 1411,
                channels = 2,
                isPlayable = true
            )
        )

        val harness = buildPlaybackHarness(context, db)
        // Modo seguro activo para que onPlayerError llegue directamente al registro de error sin bypass retry
        harness.settingsRepo.setAudioSafeModeEnabled(true)
        delay(60)

        val song1 = db.songDao().getSongById(id1)!!.toDomain()
        val song2 = db.songDao().getSongById(id2)!!.toDomain()
        harness.playbackController.playQueue(listOf(song1, song2), startIndex = 0)
        delay(80)
        shadowOf(Looper.getMainLooper()).idle()

        val sinkError = PlaybackException(
            "AudioSink init failed",
            IllegalStateException("UnhandledAudioFormatException: Unhandled input format AudioFormat[sampleRate=44100, channelCount=2, encoding=4]"),
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
        )
        harness.fakePlayer.dispatchError(sinkError)
        delay(120)
        shadowOf(Looper.getMainLooper()).idle()

        val afterErr = db.songDao().getSongById(id1)!!
        assertTrue("El error en ejecución no debe marcar isPlayable=false", afterErr.isPlayable)
        assertNull(afterErr.unsupportedReason)
        assertNotNull(afterErr.lastPlaybackError)
        assertTrue(afterErr.lastPlaybackErrorAt > 0L)
        // La pista afectada no debe desaparecer de la cola
        assertEquals(2, harness.playbackController.uiState.value.queue.size)
        assertNotNull(harness.playbackController.uiState.value.queue[0].lastPlaybackError)

        // Si la canción tuviera marca previa o error previo y logra iniciar reproducción, se limpia automáticamente
        db.songDao().updatePlayability(id2, isPlayable = false, unsupportedReason = "Marca heredada")
        val markedSong2 = db.songDao().getSongById(id2)!!.toDomain()
        harness.playbackController.playQueue(listOf(markedSong2), startIndex = 0, forceAttemptMarked = true)
        delay(80)
        shadowOf(Looper.getMainLooper()).idle()

        harness.fakePlayer.dispatchIsPlaying(true)
        delay(100)
        shadowOf(Looper.getMainLooper()).idle()

        val cleanedSong2 = db.songDao().getSongById(id2)!!
        assertTrue(cleanedSong2.isPlayable)
        assertNull(cleanedSong2.unsupportedReason)
        assertNull(cleanedSong2.lastPlaybackError)
        assertEquals(0L, cleanedSong2.lastPlaybackErrorAt)

        harness.release()
        db.close()
        wav1.delete()
        wav2.delete()
    }

    // =========================================================================
    // 3. Reescaneo actualiza pistas existentes sin perder favoritos/ratings/playlists/historial
    // =========================================================================

    @Test
    fun `rescan reevaluates existing song and preserves user data without cascade deletion`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsRepo = SettingsRepository(context)
        settingsRepo.setLastRescanAppVersion(BuildConfig.VERSION_CODE - 1)

        val authority = "com.example.test.playability.docs"
        val realWav = File(context.filesDir, "rescan_recover.wav").apply {
            writeBytes(buildValidPcmWavBytes(1400))
        }
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, "root_dir")
        val fileDocId = "root_dir/rescan_recover.wav"
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, fileDocId)

        val provider = FakeTreeDocumentsProvider(
            docId = fileDocId,
            fileName = realWav.name,
            file = realWav,
            lastModifiedMs = 999_000L
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)

        db.folderDao().upsertFolder(
            FolderEntity(
                treeUri = treeUri.toString(),
                displayName = "Test Music",
                songCount = 1,
                lastScannedAt = 1000L
            )
        )
        val songId = db.songDao().upsertSong(
            SongEntity(
                uri = docUri.toString(),
                fileName = realWav.name,
                folderPath = "Test Music",
                folderUri = treeUri.toString(),
                title = "Rescan Track",
                artist = "Rescan Artist",
                album = "Rescan Album",
                albumArtist = "Rescan Artist",
                year = 2025,
                genre = "Electronic",
                trackNumber = 3,
                discNumber = 1,
                durationMs = 1400L,
                sizeBytes = 10L,
                format = "WAV",
                bitDepth = 16,
                sampleRate = 44100,
                bitrateKbps = 1411,
                channels = 2,
                isSingle = true,
                isFavorite = true,
                dateAdded = 123456L,
                dateModified = 1000L,
                playCount = 14,
                lastPlayedAt = 777777L,
                totalPlayedMs = 90000L,
                isPlayable = false,
                unsupportedReason = "Fallo antiguo en DSP",
                lastPlaybackError = "Error previo",
                lastPlaybackErrorAt = 55555L
            )
        )
        val playlistId = db.playlistDao().createPlaylist(PlaylistEntity(name = "Mi Mix"))
        db.playlistDao().addSongToPlaylist(PlaylistSongCrossRef(playlistId = playlistId, songId = songId, position = 0))
        db.playbackHistoryDao().insertHistory(PlaybackHistoryEntity(songId = songId, playedAt = 50000L, listenedMs = 12000L))
        val ratingKey = RatingKeyHelper.computeStableKey("Rescan Track", "Rescan Artist", "Rescan Album", 1400L)
        db.songRatingDao().upsert(
            SongRatingEntity(
                stableKey = ratingKey,
                fallbackUri = docUri.toString(),
                rating = 5.0f,
                ratedAtMs = 88888L,
                title = "Rescan Track",
                artist = "Rescan Artist",
                album = "Rescan Album",
                durationMs = 1400L
            )
        )

        val scanner = LibraryScanner(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            hiddenSongDao = db.hiddenSongDao(),
            settingsRepository = settingsRepo
        )
        scanner.scanAllFolders()

        val updated = db.songDao().getSongById(songId)!!
        assertEquals(songId, updated.id)
        assertTrue(updated.isPlayable)
        assertNull(updated.unsupportedReason)
        assertNull(updated.lastPlaybackError)
        assertEquals(0L, updated.lastPlaybackErrorAt)
        assertEquals(realWav.length(), updated.sizeBytes)
        assertEquals(999_000L, updated.dateModified)

        // Datos del usuario intactos
        assertTrue(updated.isFavorite)
        assertTrue(updated.isSingle)
        assertEquals(14, updated.playCount)
        assertEquals(90000L, updated.totalPlayedMs)
        assertEquals(123456L, updated.dateAdded)
        assertEquals(1, db.playlistDao().getPlaylistRefsForSong(songId).size)
        assertEquals(1, db.playbackHistoryDao().getHistoryForSong(songId).size)
        assertEquals(5.0f, db.songRatingDao().getByStableKey(ratingKey)!!.rating, 0.01f)
        assertEquals(BuildConfig.VERSION_CODE, settingsRepo.getLastRescanAppVersion())

        db.close()
        realWav.delete()
    }

    // =========================================================================
    // 4. Restablecer por ajustes / comando 'library resetplayable'
    // =========================================================================

    @Test
    fun `terminal library resetplayable restores valid songs and keeps definitive header failures marked`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val validFile = File(context.filesDir, "reset_ok.wav").apply {
            writeBytes(buildValidPcmWavBytes(1000))
        }
        val midiFile = File(context.filesDir, "not_supported.mid").apply {
            writeBytes(byteArrayOf(0x4D, 0x54, 0x68, 0x64, 0x00, 0x00, 0x00, 0x06, 0x00, 0x01, 0x00, 0x01, 0x01, 0xE0.toByte()))
        }

        val okId = db.songDao().upsertSong(
            SongEntity(
                uri = Uri.fromFile(validFile).toString(),
                fileName = validFile.name,
                folderPath = "/Music",
                folderUri = "tree://m",
                title = "Reset OK",
                artist = "Artist",
                album = "Album",
                albumArtist = "Artist",
                year = 2025,
                genre = "Pop",
                trackNumber = 1,
                discNumber = 1,
                durationMs = 1000L,
                sizeBytes = validFile.length(),
                format = "WAV",
                bitDepth = 16,
                sampleRate = 44100,
                bitrateKbps = 1411,
                channels = 2,
                isFavorite = true,
                isPlayable = false,
                unsupportedReason = "Error temporal de AudioTrack"
            )
        )
        val midiId = db.songDao().upsertSong(
            SongEntity(
                uri = Uri.fromFile(midiFile).toString(),
                fileName = midiFile.name,
                folderPath = "/Music",
                folderUri = "tree://m",
                title = "Midi Unsupported",
                artist = "Artist",
                album = "Album",
                albumArtist = "Artist",
                year = 2025,
                genre = "Synth",
                trackNumber = 2,
                discNumber = 1,
                durationMs = 1000L,
                sizeBytes = midiFile.length(),
                format = "MIDI",
                bitDepth = 0,
                sampleRate = 0,
                bitrateKbps = 0,
                channels = 2,
                isPlayable = false,
                unsupportedReason = "Marca antigua"
            )
        )

        val harness = buildPlaybackHarness(context, db)
        val registry = CommandRegistry().also { BuiltInCommands.registerAll(it) }
        val engine = TerminalEngine(
            settingsRepository = harness.settingsRepo,
            eqRepository = harness.eqRepo,
            libraryRepository = harness.libRepo,
            playbackController = harness.playbackController,
            scriptRepository = ScriptRepository(context),
            registry = registry,
            libraryToolsAnalyzer = LibraryToolsAnalyzer(context, db.songDao()),
            backupManager = harness.backupMgr,
            dspCoordinator = harness.dspCoord,
            audioDeviceMonitor = harness.devMonitor,
            capabilityManager = harness.capMgr,
            logManager = harness.logMgr,
            hearingProtectionManager = harness.hpMgr
        )

        val cmdResult = engine.executeCommand("library resetplayable")
        assertFalse(cmdResult.isError)
        assertTrue(cmdResult.message.contains("Evaluadas: 2"))
        assertTrue(cmdResult.message.contains("Restablecidas como reproducibles: 1"))

        val afterOk = db.songDao().getSongById(okId)!!
        val afterMidi = db.songDao().getSongById(midiId)!!
        assertTrue(afterOk.isPlayable)
        assertTrue(afterOk.isFavorite)
        assertNull(afterOk.unsupportedReason)

        assertFalse(afterMidi.isPlayable)
        assertTrue(AudioHeaderParser.isDefinitiveUnsupportedReason(afterMidi.unsupportedReason))

        harness.release()
        db.close()
        validFile.delete()
        midiFile.delete()
    }

    // =========================================================================
    // 5. Cola, diálogo "Intentar de todos modos" y salto automático solo definitivo
    // =========================================================================

    @Test
    fun `playQueue preserves marked tracks emits prompt for manual tap and auto-skips only definitive errors`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val f1 = File(context.filesDir, "q_ok.wav").apply { writeBytes(buildValidPcmWavBytes(1000)) }
        val f2 = File(context.filesDir, "q_marked_runtime.wav").apply { writeBytes(buildValidPcmWavBytes(1000)) }
        val f3 = File(context.filesDir, "q_drm.m4p").apply { writeBytes(ByteArray(64)) }

        val songOk = Song(
            id = 101L,
            uri = Uri.fromFile(f1).toString(),
            fileName = f1.name,
            folderPath = "/Music",
            folderUri = "tree://m",
            title = "Track OK",
            artist = "A",
            album = "Al",
            albumArtist = "A",
            year = 2025,
            genre = "Pop",
            trackNumber = 1,
            discNumber = 1,
            durationMs = 1000L,
            sizeBytes = f1.length(),
            format = "WAV",
            bitDepth = 16,
            sampleRate = 44100,
            bitrateKbps = 1411,
            channels = 2,
            lrcUri = null,
            isSingle = false,
            isFavorite = false,
            dateAdded = 1000L,
            dateModified = 1000L,
            isPlayable = true
        )
        val songRuntimeMarked = songOk.copy(
            id = 102L,
            uri = Uri.fromFile(f2).toString(),
            fileName = f2.name,
            title = "Track Runtime Marked",
            isPlayable = false,
            unsupportedReason = "Error de salida AudioTrack anterior"
        )
        val songDrmDefinitive = songOk.copy(
            id = 103L,
            uri = Uri.fromFile(f3).toString(),
            fileName = f3.name,
            title = "Track DRM Definitive",
            format = "M4P",
            isPlayable = false,
            unsupportedReason = "Archivo protegido con DRM (.m4p). MuZicBit no reproduce archivos cifrados."
        )

        val harness = buildPlaybackHarness(context, db)
        assertFalse(harness.playbackController.isDefinitiveUnplayable(songRuntimeMarked))
        assertTrue(harness.playbackController.isDefinitiveUnplayable(songDrmDefinitive))

        // Tocar manualmente una pista marcada emite PlayabilityAttemptPrompt ("Intentar de todos modos")
        val promptDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            harness.playbackController.playabilityPromptRequests.first()
        }
        val fullQueue = listOf(songOk, songRuntimeMarked, songDrmDefinitive)
        harness.playbackController.playQueue(fullQueue, startIndex = 1)
        val prompt: PlayabilityAttemptPrompt = promptDeferred.await()
        assertEquals(songRuntimeMarked.id, prompt.song.id)
        assertEquals(1, prompt.targetIndex)

        // Confirmar "Intentar de todos modos" conserva TODA la cola (sin filtrar !isPlayable)
        harness.playbackController.confirmPlayMarkedSong(prompt)
        delay(80)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(3, harness.playbackController.uiState.value.queue.size)
        assertEquals(1, harness.playbackController.uiState.value.currentIndex)

        // Transición automática hacia pista marcada no definitiva NO la omite
        harness.fakePlayer.setIndexAndTransition(1, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        assertEquals(1, harness.fakePlayer.currentMediaItemIndex)

        // Transición automática hacia pista DRM definitiva SÍ la omite o pausa
        harness.fakePlayer.repeatModeValue = Player.REPEAT_MODE_ALL
        harness.fakePlayer.setIndexAndTransition(2, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        assertEquals(0, harness.fakePlayer.currentMediaItemIndex)

        harness.release()
        db.close()
        f1.delete()
        f2.delete()
        f3.delete()
    }

    // =========================================================================
    // Helpers de test
    // =========================================================================

    private data class PlaybackTestHarness(
        val settingsRepo: SettingsRepository,
        val eqRepo: EqRepository,
        val libRepo: LibraryRepository,
        val dspCoord: ZephyrDspCoordinator,
        val devMonitor: AudioDeviceMonitor,
        val hpMgr: HearingProtectionManager,
        val backupMgr: ZephyrBackupManager,
        val capMgr: CapabilityManager,
        val logMgr: ZephyrLogManager,
        val playbackController: PlaybackController,
        val fakePlayer: FakePlayerHandle
    ) {
        fun release() {
            hpMgr.release()
        }
    }

    private fun buildPlaybackHarness(context: Context, db: ZephyrDatabase): PlaybackTestHarness {
        val logMgr = ZephyrLogManager(context)
        val settingsRepo = SettingsRepository(context)
        val eqProc = ZephyrEqualizerAudioProcessor()
        val capMgr = CapabilityManager(context, null)
        val dspCoord = ZephyrDspCoordinator(settingsRepo, context, capMgr)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProc, capMgr)
        val devMonitor = AudioDeviceMonitor(context, settingsRepo, eqRepo, dspCoord)
        val hpMgr = HearingProtectionManager(context, settingsRepo, eqRepo, devMonitor, dspCoord, eqProc, logMgr)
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
            hearingProtectionManager = hpMgr,
            autoConnectToService = false
        )
        val fakePlayer = createFakePlayerHandle()
        pbCtrl.setPlayerForTesting(fakePlayer.player)
        return PlaybackTestHarness(
            settingsRepo = settingsRepo,
            eqRepo = eqRepo,
            libRepo = libRepo,
            dspCoord = dspCoord,
            devMonitor = devMonitor,
            hpMgr = hpMgr,
            backupMgr = backupMgr,
            capMgr = capMgr,
            logMgr = logMgr,
            playbackController = pbCtrl,
            fakePlayer = fakePlayer
        )
    }

    private class FakePlayerHandle(val player: Player) {
        val listeners = mutableListOf<Player.Listener>()
        val items = mutableListOf<MediaItem>()
        var currentMediaItemIndex = 0
        var currentPosition = 0L
        var duration = C.TIME_UNSET
        var isPlaying = false
        var playWhenReady = false
        var shuffleModeEnabled = false
        var repeatModeValue = Player.REPEAT_MODE_OFF
        var playbackState = Player.STATE_IDLE
        var playCalledCount = 0

        fun dispatchError(error: PlaybackException) {
            listeners.toList().forEach { it.onPlayerError(error) }
        }

        fun dispatchIsPlaying(playing: Boolean) {
            isPlaying = playing
            listeners.toList().forEach { it.onIsPlayingChanged(playing) }
        }

        fun setIndexAndTransition(newIndex: Int, reason: Int) {
            currentMediaItemIndex = newIndex
            listeners.toList().forEach {
                it.onMediaItemTransition(items.getOrNull(newIndex), reason)
            }
        }
    }

    private fun createFakePlayerHandle(): FakePlayerHandle {
        lateinit var handle: FakePlayerHandle
        val proxy = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, method, args ->
            when (method.name) {
                "addListener" -> {
                    (args?.getOrNull(0) as? Player.Listener)?.let { handle.listeners += it }
                    Unit
                }
                "removeListener" -> {
                    (args?.getOrNull(0) as? Player.Listener)?.let { handle.listeners -= it }
                    Unit
                }
                "setMediaItems" -> {
                    @Suppress("UNCHECKED_CAST")
                    val list = args?.getOrNull(0) as? List<MediaItem> ?: emptyList()
                    handle.items.clear()
                    handle.items.addAll(list)
                    if ((args?.size ?: 0) >= 2 && args?.getOrNull(1) is Int) {
                        handle.currentMediaItemIndex = args[1] as Int
                    } else {
                        handle.currentMediaItemIndex = 0
                    }
                    if ((args?.size ?: 0) >= 3 && args?.getOrNull(2) is Long) {
                        handle.currentPosition = args[2] as Long
                    }
                    Unit
                }
                "addMediaItem" -> {
                    if (args?.size == 2 && args[0] is Int && args[1] is MediaItem) {
                        handle.items.add(args[0] as Int, args[1] as MediaItem)
                    } else if (args?.size == 1 && args[0] is MediaItem) {
                        handle.items.add(args[0] as MediaItem)
                    }
                    Unit
                }
                "removeMediaItem" -> {
                    val idx = args?.getOrNull(0) as? Int ?: -1
                    if (idx in handle.items.indices) handle.items.removeAt(idx)
                    Unit
                }
                "clearMediaItems" -> {
                    handle.items.clear()
                    Unit
                }
                "prepare" -> {
                    handle.playbackState = Player.STATE_READY
                    Unit
                }
                "play" -> {
                    handle.playCalledCount++
                    handle.playWhenReady = true
                    Unit
                }
                "pause" -> {
                    handle.playWhenReady = false
                    handle.isPlaying = false
                    Unit
                }
                "setPlayWhenReady" -> {
                    handle.playWhenReady = (args?.getOrNull(0) as? Boolean) ?: false
                    Unit
                }
                "getPlayWhenReady" -> handle.playWhenReady
                "isPlaying" -> handle.isPlaying
                "getCurrentMediaItemIndex" -> handle.currentMediaItemIndex
                "getCurrentPosition" -> handle.currentPosition
                "getDuration" -> handle.duration
                "getMediaItemCount" -> handle.items.size
                "getShuffleModeEnabled" -> handle.shuffleModeEnabled
                "setShuffleModeEnabled" -> {
                    handle.shuffleModeEnabled = (args?.getOrNull(0) as? Boolean) ?: false
                    Unit
                }
                "getRepeatMode" -> handle.repeatModeValue
                "setRepeatMode" -> {
                    handle.repeatModeValue = (args?.getOrNull(0) as? Int) ?: Player.REPEAT_MODE_OFF
                    Unit
                }
                "getPlaybackState" -> handle.playbackState
                "getPlaybackParameters" -> PlaybackParameters.DEFAULT
                "seekToDefaultPosition" -> {
                    if (args != null && args.isNotEmpty() && args[0] is Int) {
                        handle.currentMediaItemIndex = args[0] as Int
                    }
                    handle.currentPosition = 0L
                    Unit
                }
                "seekTo" -> {
                    if (args != null && args.size >= 2 && args[0] is Int && args[1] is Long) {
                        handle.currentMediaItemIndex = args[0] as Int
                        handle.currentPosition = args[1] as Long
                    } else if (args != null && args.size == 1 && args[0] is Long) {
                        handle.currentPosition = args[0] as Long
                    }
                    Unit
                }
                "hasNextMediaItem" -> handle.currentMediaItemIndex < handle.items.lastIndex
                "hasPreviousMediaItem" -> handle.currentMediaItemIndex > 0
                "getCurrentTimeline" -> Timeline.EMPTY
                "getAvailableCommands" -> Player.Commands.EMPTY
                "getAudioSessionId" -> C.AUDIO_SESSION_ID_UNSET
                "toString" -> "FakePlayer"
                "hashCode" -> System.identityHashCode(this)
                "equals" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    java.lang.Double.TYPE -> 0.0
                    else -> null
                }
            }
        } as Player
        handle = FakePlayerHandle(proxy)
        return handle
    }

    private class FakeTreeDocumentsProvider(
        private val docId: String,
        private val fileName: String,
        private val file: File,
        private val lastModifiedMs: Long
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            val cursor = MatrixCursor(cols)
            if (uri.pathSegments.lastOrNull() == "children") {
                cursor.addRow(arrayOf<Any>(docId, fileName, "audio/wav", file.length(), lastModifiedMs))
            }
            return cursor
        }

        override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return AssetFileDescriptor(pfd, 0L, file.length())
        }

        override fun getType(uri: Uri): String = "audio/wav"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    private fun buildValidPcmWavBytes(durationMs: Int): ByteArray {
        val sampleRate = 44_100
        val channels = 2
        val bitsPerSample = 16
        val numFrames = (sampleRate * durationMs) / 1000
        val dataBytes = numFrames * channels * (bitsPerSample / 8)
        val out = ByteArrayOutputStream(44 + dataBytes)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + dataBytes)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * (bitsPerSample / 8))
        header.putShort((channels * (bitsPerSample / 8)).toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray())
        header.putInt(dataBytes)
        out.write(header.array())
        out.write(ByteArray(dataBytes))
        return out.toByteArray()
    }

    private fun createV15Schema(sqlite: SQLiteDatabase) {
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
                `unsupportedReason` TEXT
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
                `playlistRefsJson` TEXT NOT NULL, `historyRefsJson` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL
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

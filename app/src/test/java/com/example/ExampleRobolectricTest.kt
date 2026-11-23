package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.ZephyrEqualizerAudioProcessor
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.PlaylistEntity
import com.example.data.db.PlaylistSongCrossRef
import com.example.data.db.SongEntity
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.CoverArtUpdate
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.model.AppThemeMode
import com.example.model.DefaultLyricsPresets
import com.example.model.LyricsAlignment
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsPreset
import com.example.model.LyricsPresetCodec
import com.example.model.LyricsSettings
import com.example.model.Song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Zephyr", appName)
    }

    @Test
    fun `lyricsPresetCodec round-trips presets and per-song offsets`() {
        val custom = listOf(
            LyricsPreset(
                name = "Concierto",
                isBuiltIn = false,
                settings = LyricsSettings(
                    presetName = "Concierto",
                    fontSizeSp = 28f,
                    alignment = LyricsAlignment.RIGHT,
                    inactiveBlurDp = 5f,
                    backgroundMode = LyricsBackgroundMode.AMOLED_BLACK,
                    autoScroll = false
                )
            )
        )
        val decodedPresets = LyricsPresetCodec.decodePresets(LyricsPresetCodec.encodePresets(custom))
        assertEquals(1, decodedPresets.size)
        assertEquals("Concierto", decodedPresets[0].name)
        assertEquals(28f, decodedPresets[0].settings.fontSizeSp, 0.01f)
        assertEquals(LyricsAlignment.RIGHT, decodedPresets[0].settings.alignment)
        assertEquals(5f, decodedPresets[0].settings.inactiveBlurDp, 0.01f)
        assertEquals(LyricsBackgroundMode.AMOLED_BLACK, decodedPresets[0].settings.backgroundMode)
        assertFalse(decodedPresets[0].settings.autoScroll)

        val offsets = mapOf("content://song/1" to 300L, "content://song/2" to -250L)
        val decodedOffsets = LyricsPresetCodec.decodeOffsets(LyricsPresetCodec.encodeOffsets(offsets))
        assertEquals(offsets, decodedOffsets)
        assertTrue(DefaultLyricsPresets.builtInPresets.any { it.name == "Karaoke" })
    }

    @Test
    fun `room migration 2 to 3 preserves songs and creates history and smart playlists`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_v2_v3.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        // Crear esquema exacto v2 con SQLiteDatabase nativo
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `songs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uri` TEXT NOT NULL, `fileName` TEXT NOT NULL, `folderPath` TEXT NOT NULL, `folderUri` TEXT NOT NULL,
                `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL,
                `year` INTEGER NOT NULL, `genre` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `format` TEXT NOT NULL,
                `bitDepth` INTEGER NOT NULL, `sampleRate` INTEGER NOT NULL, `bitrateKbps` INTEGER NOT NULL,
                `channels` INTEGER NOT NULL, `lrcUri` TEXT, `isSingle` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL,
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_songs_uri` ON `songs` (`uri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_album` ON `songs` (`album`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_artist` ON `songs` (`artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isSingle` ON `songs` (`isSingle`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isFavorite` ON `songs` (`isFavorite`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_folderUri` ON `songs` (`folderUri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_title` ON `songs` (`title`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_songs` (`playlistId` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `songId`), FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_songs_songId` ON `playlist_songs` (`songId`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `eq_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isBuiltIn` INTEGER NOT NULL, `modeKey` TEXT NOT NULL, `bandCount` INTEGER NOT NULL, `bandsJson` TEXT NOT NULL, `basicBassDb` REAL NOT NULL, `basicMidDb` REAL NOT NULL, `basicTrebleDb` REAL NOT NULL, `bassBoostPercent` INTEGER NOT NULL, `virtualizerPercent` INTEGER NOT NULL, `preampDb` REAL NOT NULL, `limiterEnabled` INTEGER NOT NULL, `balanceLr` REAL NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_eq_presets_name` ON `eq_presets` (`name`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `eq_assignments` (`targetKey` TEXT NOT NULL PRIMARY KEY, `presetName` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            """
            INSERT INTO songs (uri, fileName, folderPath, folderUri, title, artist, album, albumArtist, year, genre, trackNumber, discNumber, durationMs, sizeBytes, format, bitDepth, sampleRate, bitrateKbps, channels, lrcUri, isSingle, isFavorite, dateAdded, dateModified)
            VALUES ('content://song/v2', 'track.flac', '/music', 'tree://m', 'Migrated Track', 'Artist X', 'Album Y', 'Artist X', 2020, 'Jazz', 1, 1, 200000, 15000000, 'FLAC', 24, 96000, 2800, 2, NULL, 0, 1, 1000, 1000)
            """.trimIndent()
        )
        sqlite.version = 2
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(ZephyrDatabase.MIGRATION_1_2, ZephyrDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        val migrated = roomDb.songDao().getAllSongsSnapshot()
        assertEquals(1, migrated.size)
        assertEquals("Migrated Track", migrated[0].title)
        assertEquals(0, migrated[0].playCount)
        assertEquals("", migrated[0].composer)

        ZephyrDatabase.ensureDefaultSmartPlaylistsSeeded(roomDb.smartPlaylistDao())
        assertTrue(roomDb.smartPlaylistDao().getAllSmartPlaylistsSnapshot().size >= 6)

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `audioTagEditor updates FLAC MP3 and M4A binary tags cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val editor = AudioTagEditor(context)
        val edit = AudioMetadataEdit(
            title = "Nuevo Título",
            artist = "Nuevo Artista",
            album = "Nuevo Álbum",
            albumArtist = "Nuevo Artista",
            genre = "Rock",
            composer = "Compositor Z",
            trackNumber = 3,
            discNumber = 1,
            year = 2024,
            coverArt = CoverArtUpdate.Replace(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()), "image/jpeg")
        )

        // 1. FLAC sintético: fLaC + STREAMINFO (34 bytes, último bloque) + bytes de audio
        val flacIn = File(context.cacheDir, "test_in.flac")
        val flacOut = File(context.cacheDir, "test_out.flac")
        flacIn.writeBytes(
            byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()) +
                byteArrayOf(0x80.toByte(), 0x00, 0x00, 34) +
                ByteArray(34) +
                byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x11, 0x22)
        )
        assertTrue(editor.editFlacFile(flacIn, flacOut, edit))
        val flacBytes = flacOut.readBytes()
        assertTrue(String(flacBytes, Charsets.UTF_8).contains("TITLE=Nuevo Título"))
        assertTrue(String(flacBytes, Charsets.UTF_8).contains("COMPOSER=Compositor Z"))
        assertEquals(0x22.toByte(), flacBytes.last())

        // 2. MP3 sintético: ID3v2.3 vacío (10B) + frame audio MPEG
        val mp3In = File(context.cacheDir, "test_in.mp3")
        val mp3Out = File(context.cacheDir, "test_out.mp3")
        mp3In.writeBytes(
            byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 0) +
                byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x44)
        )
        assertTrue(editor.editMp3File(mp3In, mp3Out, edit))
        val mp3Bytes = mp3Out.readBytes()
        assertEquals('I'.code.toByte(), mp3Bytes[0])
        assertTrue(String(mp3Bytes, Charsets.ISO_8859_1).contains("TIT2"))
        assertTrue(String(mp3Bytes, Charsets.ISO_8859_1).contains("TCOM"))
        assertEquals(0x44.toByte(), mp3Bytes.last())

        // 3. M4A sintético: ftyp + moov(stco apuntando a mdat) + mdat
        val m4aIn = File(context.cacheDir, "test_in.m4a")
        val m4aOut = File(context.cacheDir, "test_out.m4a")
        val ftyp = mp4Box("ftyp", byteArrayOf('M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(), 0, 0, 0, 0))
        val stcoPayload = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version+flags
            putInt(1) // entry_count = 1
            putInt(0) // placeholder
        }.array()
        val stcoBox = mp4Box("stco", stcoPayload)
        val stblBox = mp4Box("stbl", stcoBox)
        val minfBox = mp4Box("minf", stblBox)
        val mdiaBox = mp4Box("mdia", minfBox)
        val trakBox = mp4Box("trak", mdiaBox)
        val moovBox = mp4Box("moov", trakBox)
        val initialMdatOffset = ftyp.size + moovBox.size + 8
        // Parchear stco entry al offset real inicial de mdat
        val moovPatched = moovBox.copyOf()
        val stcoIdx = moovPatched.indexOfSubarray("stco".toByteArray()) + 12
        ByteBuffer.wrap(moovPatched).order(ByteOrder.BIG_ENDIAN).putInt(stcoIdx, initialMdatOffset)
        val mdat = mp4Box("mdat", byteArrayOf(1, 2, 3, 4))
        m4aIn.writeBytes(ftyp + moovPatched + mdat)

        assertTrue(editor.editMp4File(m4aIn, m4aOut, edit))
        val outBytes = m4aOut.readBytes()
        assertTrue(String(outBytes, Charsets.UTF_8).contains("Nuevo Título"))
        val newMdatOffset = outBytes.indexOfSubarray("mdat".toByteArray()) + 4
        val newStcoPos = outBytes.indexOfSubarray("stco".toByteArray()) + 12
        val shiftedOffset = ByteBuffer.wrap(outBytes).order(ByteOrder.BIG_ENDIAN).getInt(newStcoPos)
        assertEquals(newMdatOffset, shiftedOffset)

        listOf(flacIn, flacOut, mp3In, mp3Out, m4aIn, m4aOut).forEach { it.delete() }
    }

    @Test
    fun `libraryToolsAnalyzer detects incomplete albums missing tags and quality`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val analyzer = LibraryToolsAnalyzer(context, db.songDao())
        val songs = listOf(
            Song(
                id = 1L, uri = "u1", fileName = "01.flac", folderPath = "/a", folderUri = "t",
                title = "One", artist = "Band", album = "Masterpiece", albumArtist = "Band",
                year = 2020, genre = "Rock", composer = "John", trackNumber = 1, discNumber = 1,
                durationMs = 180_000, sizeBytes = 30_000_000, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                bitrateKbps = 2500, channels = 2, lrcUri = null, isSingle = false, isFavorite = false,
                dateAdded = 0L, dateModified = 0L
            ),
            Song(
                id = 2L, uri = "u2", fileName = "03.flac", folderPath = "/a", folderUri = "t",
                title = "03", artist = "Artista desconocido", album = "Masterpiece", albumArtist = "Band",
                year = 0, genre = "", composer = "", trackNumber = 3, discNumber = 1,
                durationMs = 190_000, sizeBytes = 32_000_000, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                bitrateKbps = 2600, channels = 2, lrcUri = null, isSingle = false, isFavorite = false,
                dateAdded = 0L, dateModified = 0L
            )
        )

        val incomplete = analyzer.findIncompleteAlbums(songs)
        assertEquals(1, incomplete.size)
        assertEquals(listOf(2), incomplete[0].missingTrackNumbers)

        val missing = analyzer.findMissingMetadata(songs)
        assertEquals(1, missing.size)
        assertTrue(missing[0].missingFields.containsAll(listOf("Artista", "Género", "Año")))

        val quality = analyzer.analyzeQualityDistribution(songs)
        assertEquals(2, quality.totalSongs)
        assertEquals("FLAC", quality.formats.first().format)
        db.close()
    }

    @Test
    fun `backupManager exports and restores settings and playlists in JSON`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val eqProcessor = ZephyrEqualizerAudioProcessor()
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProcessor)

        val s1 = SongEntity(
            uri = "content://track/1", fileName = "track1.flac", folderPath = "/m", folderUri = "tree://1",
            title = "Starlight", artist = "Muse", album = "BHAR", albumArtist = "Muse",
            year = 2006, genre = "Rock", composer = "Bellamy", trackNumber = 2, discNumber = 1,
            durationMs = 240_000, sizeBytes = 25_000_000, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
            bitrateKbps = 2800, channels = 2, isFavorite = true, isSingle = false
        )
        db.songDao().insertSongsIgnore(listOf(s1))
        val actualId = db.songDao().getAllSongsSnapshot().first().id
        val plId = db.playlistDao().createPlaylist(PlaylistEntity(name = "Viaje"))
        db.playlistDao().addSongToPlaylist(PlaylistSongCrossRef(plId, actualId, 0))
        settingsRepo.setThemeMode(AppThemeMode.AMOLED)

        val manager = ZephyrBackupManager(
            context = context,
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            eqPresetDao = db.eqPresetDao(),
            playlistDao = db.playlistDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            songDao = db.songDao()
        )
        val json = manager.exportBackupJson()
        assertTrue(json.contains("Starlight"))
        assertTrue(json.contains("Viaje"))

        // Modificar estado actual y restaurar desde el JSON exportado
        settingsRepo.setThemeMode(AppThemeMode.LIGHT)
        db.playlistDao().deletePlaylist(plId)

        val report = manager.importBackupJson(json)
        assertTrue(report.success)
        assertEquals(1, report.playlistsRestored)
        assertEquals(1, report.songsMatched)
        assertEquals(AppThemeMode.AMOLED, settingsRepo.getCurrentSettings().themeMode)

        db.close()
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        val total = 8 + payload.size
        out.write((total ushr 24) and 0xFF)
        out.write((total ushr 16) and 0xFF)
        out.write((total ushr 8) and 0xFF)
        out.write(total and 0xFF)
        out.write(type.toByteArray(Charsets.ISO_8859_1), 0, 4)
        out.write(payload)
        return out.toByteArray()
    }

    private fun ByteArray.indexOfSubarray(needle: ByteArray): Int {
        outer@ for (i in 0..(size - needle.size)) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}

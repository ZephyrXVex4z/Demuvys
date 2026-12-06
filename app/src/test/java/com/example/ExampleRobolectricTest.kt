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
import com.example.data.explorer.FileExplorerRepository
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.EqRepository
import com.example.data.scanner.AudioMetadataEdit
import com.example.data.scanner.AudioTagEditor
import com.example.data.scanner.CoverArtUpdate
import com.example.data.scanner.LibraryToolsAnalyzer
import com.example.di.appModule
import com.example.model.AppThemeMode
import com.example.model.AudioDspSettings
import com.example.model.AudioOutputDeviceType
import com.example.model.CrossfeedPreset
import com.example.model.DefaultLyricsPresets
import com.example.model.DeviceAudioProfile
import com.example.model.DeviceAudioProfileCodec
import com.example.model.ExperimentalVisualizerStyle
import com.example.model.LyricsAlignment
import com.example.model.LyricsBackgroundMode
import com.example.model.LyricsPreset
import com.example.model.LyricsPresetCodec
import com.example.model.LyricsSettings
import com.example.model.NotificationCustomizationSettings
import com.example.model.OutputEncodingPreference
import com.example.model.PlayerBackgroundMode
import com.example.model.ReplayGainMode
import com.example.model.Song
import com.example.model.SongSwipeAction
import com.example.model.WaveformStyle
import com.example.terminal.TerminalEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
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
        assertEquals("MuZicBit", appName)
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
            .addMigrations(
                ZephyrDatabase.MIGRATION_1_2,
                ZephyrDatabase.MIGRATION_2_3,
                ZephyrDatabase.MIGRATION_3_4,
                ZephyrDatabase.MIGRATION_4_5,
                ZephyrDatabase.MIGRATION_5_6,
                ZephyrDatabase.MIGRATION_6_7,
                ZephyrDatabase.MIGRATION_7_8,
                ZephyrDatabase.MIGRATION_8_9,
                ZephyrDatabase.MIGRATION_9_10,
                ZephyrDatabase.MIGRATION_10_11,
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()

        val migrated = roomDb.songDao().getAllSongsSnapshot()
        assertEquals(1, migrated.size)
        assertEquals("Migrated Track", migrated[0].title)
        assertEquals(0, migrated[0].playCount)
        assertEquals("", migrated[0].composer)
        assertEquals(0, roomDb.scrobbleDao().getAllScrobblesChronological().size)
        assertEquals(0, roomDb.savedLyricsDao().getAllSnapshot().size)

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
    fun `deviceAudioProfileCodec round-trips all device profiles`() {
        val custom = DeviceAudioProfileCodec.defaultProfiles().toMutableMap().apply {
            this[AudioOutputDeviceType.USB_DAC] = DeviceAudioProfile(
                deviceType = AudioOutputDeviceType.USB_DAC,
                eqEnabled = true,
                eqPresetName = "Acústico",
                replayGainEnabled = true,
                normalizationEnabled = false,
                monoEnabled = false,
                swapChannels = false,
                invertPhase = true,
                crossfeedEnabled = true,
                crossfeedLevelPercent = 45,
                compressorEnabled = true,
                ditherEnabled = true,
                ditherTargetBits = 24,
                updatedAt = 123456L
            )
        }
        val decoded = DeviceAudioProfileCodec.decodeMap(DeviceAudioProfileCodec.encodeMap(custom))
        val usb = decoded[AudioOutputDeviceType.USB_DAC]!!
        assertEquals("Acústico", usb.eqPresetName)
        assertEquals(true, usb.replayGainEnabled)
        assertEquals(true, usb.invertPhase)
        assertEquals(45, usb.crossfeedLevelPercent)
        assertEquals(24, usb.ditherTargetBits)
        assertEquals(123456L, usb.updatedAt)
    }

    @Test
    fun `backupManager exports and restores settings playlists audioDsp and deviceProfiles in JSON`(): Unit = runBlocking {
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
        settingsRepo.updateAudioDsp {
            AudioDspSettings(
                outputEncodingPreference = OutputEncodingPreference.PCM_24,
                replayGainEnabled = true,
                replayGainMode = ReplayGainMode.ALBUM,
                crossfeedEnabled = true,
                crossfeedPreset = CrossfeedPreset.MEIER,
                ditherEnabled = true,
                ditherTargetBits = 24
            )
        }
        settingsRepo.setDeviceProfilesAutoSwitch(false)
        settingsRepo.saveDeviceProfile(
            DeviceAudioProfile(
                deviceType = AudioOutputDeviceType.BLUETOOTH,
                eqPresetName = "Jazz",
                crossfeedEnabled = true,
                ditherEnabled = true,
                ditherTargetBits = 20
            )
        )
        settingsRepo.updateNotificationSettings {
            NotificationCustomizationSettings(
                showSeekButtons = false,
                showFavoriteButton = true,
                showShuffleButton = false,
                showFormatInSubtitle = true,
                colorized = false
            )
        }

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
        assertTrue(json.contains("audioDsp"))
        assertTrue(json.contains("deviceProfiles"))

        // Modificar estado actual y restaurar desde el JSON exportado
        settingsRepo.setThemeMode(AppThemeMode.LIGHT)
        settingsRepo.updateAudioDsp { AudioDspSettings() }
        settingsRepo.setDeviceProfilesAutoSwitch(true)
        settingsRepo.updateNotificationSettings { NotificationCustomizationSettings() }
        db.playlistDao().deletePlaylist(plId)

        val report = manager.importBackupJson(json)
        assertTrue(report.success)
        assertEquals(1, report.playlistsRestored)
        assertEquals(1, report.songsMatched)

        val restored = settingsRepo.getCurrentSettings()
        assertEquals(AppThemeMode.AMOLED, restored.themeMode)
        assertEquals(OutputEncodingPreference.PCM_24, restored.audioDsp.outputEncodingPreference)
        assertTrue(restored.audioDsp.replayGainEnabled)
        assertEquals(ReplayGainMode.ALBUM, restored.audioDsp.replayGainMode)
        assertTrue(restored.audioDsp.crossfeedEnabled)
        assertEquals(CrossfeedPreset.MEIER, restored.audioDsp.crossfeedPreset)
        assertEquals(24, restored.audioDsp.ditherTargetBits)
        assertFalse(restored.deviceProfilesAutoSwitch)
        assertEquals("Jazz", restored.deviceProfiles[AudioOutputDeviceType.BLUETOOTH]?.eqPresetName)
        assertFalse(restored.notificationSettings.showSeekButtons)
        assertFalse(restored.notificationSettings.colorized)

        db.close()
    }

    @Test
    fun `terminal audio and device commands configure DSP notifications and device profiles`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val terminalEngine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()

        val rgRes = terminalEngine.executeCommand("audio replaygain on")
        assertFalse(rgRes.isError)
        val ditherRes = terminalEngine.executeCommand("audio dither bits 24")
        assertFalse(ditherRes.isError)
        val cfRes = terminalEngine.executeCommand("audio crossfeed preset meier")
        assertFalse(cfRes.isError)
        val notifRes = terminalEngine.executeCommand("audio notif seek off")
        assertFalse(notifRes.isError)
        val diagRes = terminalEngine.executeCommand("audio diag")
        assertFalse(diagRes.isError)
        assertTrue(diagRes.message.contains("Diagnóstico de Audio Zephyr"))

        val autoRes = terminalEngine.executeCommand("device autoswitch off")
        assertFalse(autoRes.isError)
        val showRes = terminalEngine.executeCommand("device profile show")
        assertFalse(showRes.isError)
        assertTrue(showRes.message.contains("Perfiles por Dispositivo"))
        val listRes = terminalEngine.executeCommand("device list")
        assertFalse(listRes.isError)
        assertTrue(listRes.message.contains("Dispositivos de Salida"))

        val settings = settingsRepo.getCurrentSettings()
        assertTrue(settings.audioDsp.replayGainEnabled)
        assertTrue(settings.audioDsp.ditherEnabled)
        assertEquals(24, settings.audioDsp.ditherTargetBits)
        assertEquals(CrossfeedPreset.MEIER, settings.audioDsp.crossfeedPreset)
        assertFalse(settings.notificationSettings.showSeekButtons)
        assertFalse(settings.deviceProfilesAutoSwitch)
    }

    @Test
    fun `terminal zx script supports variables aliases conditionals functions and sandbox`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val terminalEngine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()

        // Comandos lab y personalize
        assertFalse(terminalEngine.executeCommand("lab lufs on").isError)
        assertFalse(terminalEngine.executeCommand("lab convolver preset hall").isError)
        assertFalse(terminalEngine.executeCommand("lab visualizer radial").isError)
        assertFalse(terminalEngine.executeCommand("personalize waveform mirrored 64 50").isError)
        assertFalse(terminalEngine.executeCommand("personalize swipe left play_next").isError)
        assertFalse(terminalEngine.executeCommand("personalize covertheme on").isError)

        // Alias persistente
        val aliasRes = terminalEngine.executeCommand("alias noche=\"theme set amoled\"")
        assertFalse(aliasRes.isError)
        assertFalse(terminalEngine.executeCommand("noche").isError)

        // Script .zx con variables, if/else/endif y fn/endfn vía ScriptRepository + 'script run'
        val scriptRepo: com.example.data.preferences.ScriptRepository = koin.get()
        val script = """
            set modo = "oscuro"
            fn configurar_lab(vis_mode)
              if ${'$'}modo == "oscuro"
                lab visualizer ${'$'}vis_mode
              else
                lab visualizer spectrum
              endif
            endfn
            configurar_lab vu_lufs
        """.trimIndent()
        scriptRepo.saveScript("test_lab.zx", script)
        val scriptRes = terminalEngine.executeCommand("script run test_lab.zx")
        assertFalse(scriptRes.isError)

        // Sandbox bloquea inyección
        val blocked = terminalEngine.executeCommand("echo ok && rm -rf /")
        assertTrue(blocked.isError)

        val settings = settingsRepo.getCurrentSettings()
        assertEquals(AppThemeMode.AMOLED, settings.themeMode)
        assertEquals("theme set amoled", settings.terminalAliases["noche"])
        assertTrue(settings.zephyrLab.lufsAnalysisEnabled)
        assertTrue(settings.zephyrLab.convolverEnabled)
        assertEquals(ExperimentalVisualizerStyle.VU_LUFS, settings.zephyrLab.experimentalVisualizerStyle)
        assertEquals(WaveformStyle.MIRRORED, settings.personalization.waveform.style)
        assertEquals(64, settings.personalization.waveform.barCount)
        assertEquals(SongSwipeAction.PLAY_NEXT, settings.personalization.songSwipeLeftAction)
        assertTrue(settings.personalization.coverBasedThemeEnabled)
    }

    @Test
    fun `fileExplorerRepository manages directories copy move rename delete and recents`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val repo: FileExplorerRepository = koin.get()
        val settingsRepo: SettingsRepository = koin.get()

        val sandboxDir = File(context.filesDir, "explorer_test_root").apply {
            deleteRecursively()
            mkdirs()
        }
        val rootUri = android.net.Uri.fromFile(sandboxDir).toString()

        // Crear carpeta y archivo dummy de audio
        val subFolder = repo.createFolder(rootUri, "AlbumTest").getOrThrow()
        File(sandboxDir, "pista.flac").apply { writeBytes(byteArrayOf(0x66, 0x4C, 0x61, 0x43)) }

        val items = repo.listDirectory(rootUri, audioOnly = false).getOrThrow()
        assertTrue(items.any { it.isDirectory && it.name == "AlbumTest" })
        val foundAudio = items.first { it.name == "pista.flac" }
        assertTrue(foundAudio.isAudio)

        // Renombrar y copiar a subcarpeta
        val renamedItem = repo.renameItem(foundAudio, "pista_renombrada.flac").getOrThrow()
        val copyRes = repo.copyOrMoveItems(listOf(renamedItem), subFolder.uri, move = false)
        assertEquals(1, copyRes.successCount)
        val subItems = repo.listDirectory(subFolder.uri, audioOnly = true).getOrThrow()
        assertEquals(1, subItems.size)
        assertEquals("pista_renombrada.flac", subItems[0].name)

        // Recientes (buildExternalSongFromUri registra en explorerRecents)
        val recentSong = repo.buildExternalSongFromUri(
            uriStr = subItems[0].uri,
            displayNameHint = subItems[0].name,
            sizeHint = subItems[0].sizeBytes,
            folderLabel = "AlbumTest"
        )
        assertTrue(recentSong != null && recentSong.id < 0L)
        assertTrue(settingsRepo.getCurrentSettings().explorerRecents.any { it.uri == subItems[0].uri })

        // Eliminar copia
        val delRes = repo.deleteItems(listOf(subItems[0]))
        assertEquals(1, delRes.successCount)
        assertTrue(repo.listDirectory(subFolder.uri, audioOnly = false).getOrThrow().isEmpty())

        sandboxDir.deleteRecursively()
    }

    @Test
    fun `backupManager round-trips personalization zephyrLab and terminalAliases`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val eqProcessor = ZephyrEqualizerAudioProcessor()
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, eqProcessor)
        val manager = ZephyrBackupManager(
            context = context,
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            eqPresetDao = db.eqPresetDao(),
            playlistDao = db.playlistDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            songDao = db.songDao()
        )

        settingsRepo.updatePersonalization {
            it.copy(
                playerBackgroundMode = PlayerBackgroundMode.AURORA_MESH,
                coverBasedThemeEnabled = true,
                songSwipeRightAction = SongSwipeAction.PLAY_NEXT
            )
        }
        settingsRepo.updateZephyrLab {
            it.copy(
                lufsAnalysisEnabled = true,
                convolverMixPercent = 55,
                experimentalVisualizerStyle = ExperimentalVisualizerStyle.OSCILLOSCOPE
            )
        }
        settingsRepo.setTerminalAlias("dspdiag", "audio diag")

        val json = manager.exportBackupJson()

        // Resetear y restaurar
        settingsRepo.updatePersonalization { com.example.model.PersonalizationSettings() }
        settingsRepo.updateZephyrLab { com.example.model.ZephyrLabSettings() }
        settingsRepo.removeTerminalAlias("dspdiag")

        val report = manager.importBackupJson(json)
        assertTrue(report.success)
        val restored = settingsRepo.getCurrentSettings()
        assertEquals(PlayerBackgroundMode.AURORA_MESH, restored.personalization.playerBackgroundMode)
        assertTrue(restored.personalization.coverBasedThemeEnabled)
        assertEquals(SongSwipeAction.PLAY_NEXT, restored.personalization.songSwipeRightAction)
        assertTrue(restored.zephyrLab.lufsAnalysisEnabled)
        assertEquals(55, restored.zephyrLab.convolverMixPercent)
        assertEquals(ExperimentalVisualizerStyle.OSCILLOSCOPE, restored.zephyrLab.experimentalVisualizerStyle)
        assertEquals("audio diag", restored.terminalAliases["dspdiag"])
        db.close()
    }

    @Test
    fun `customizationAndLabCodec round-trips all fields`() {
        val personalization = com.example.model.PersonalizationSettings(
            waveform = com.example.model.WaveformConfig(WaveformStyle.MIRRORED, barCount = 72, roundnessPercent = 40, glowEnabled = false),
            songSwipeLeftAction = SongSwipeAction.PLAY_NEXT,
            songSwipeRightAction = SongSwipeAction.TOGGLE_SINGLE,
            playerBackgroundMode = PlayerBackgroundMode.AURORA_MESH,
            playerBackgroundOpacity = 0.82f,
            coverBasedThemeEnabled = true
        )
        val decodedP = com.example.model.CustomizationAndLabCodec.decodePersonalization(
            com.example.model.CustomizationAndLabCodec.encodePersonalization(personalization)
        )
        assertEquals(WaveformStyle.MIRRORED, decodedP.waveform.style)
        assertEquals(72, decodedP.waveform.barCount)
        assertEquals(40, decodedP.waveform.roundnessPercent)
        assertFalse(decodedP.waveform.glowEnabled)
        assertEquals(SongSwipeAction.PLAY_NEXT, decodedP.songSwipeLeftAction)
        assertEquals(SongSwipeAction.TOGGLE_SINGLE, decodedP.songSwipeRightAction)
        assertEquals(PlayerBackgroundMode.AURORA_MESH, decodedP.playerBackgroundMode)
        assertTrue(decodedP.coverBasedThemeEnabled)

        val lab = com.example.model.ZephyrLabSettings(
            lufsAnalysisEnabled = true,
            convolverEnabled = true,
            convolverIrUri = "builtin://hall",
            convolverIrName = "Sala Sinfónica",
            convolverMixPercent = 45,
            convolverPreampDb = -2.5f,
            experimentalVisualizerStyle = ExperimentalVisualizerStyle.RADIAL
        )
        val decodedL = com.example.model.CustomizationAndLabCodec.decodeLab(
            com.example.model.CustomizationAndLabCodec.encodeLab(lab)
        )
        assertEquals(lab, decodedL)
    }

    @Test
    fun `capabilityManager enforces modes preserves settings handles warnings and supports extensions`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        capManager.resetForTesting()

        // 1. Estado inicial antes de elegir experiencia
        val initialSnap = capManager.getCurrentSnapshot()
        assertFalse(initialSnap.hasSelectedExperience)
        assertEquals(com.example.experience.ExperienceMode.SIMPLE, initialSnap.mode)

        // Guardar ajustes avanzados del usuario para verificar que NUNCA se pierden al cambiar de modo
        settingsRepo.setThemeMode(AppThemeMode.AMOLED)
        settingsRepo.setCrossfadeSeconds(7)
        settingsRepo.updatePersonalization {
            it.copy(
                coverBasedThemeEnabled = true,
                waveform = it.waveform.copy(style = WaveformStyle.MIRRORED, barCount = 64)
            )
        }

        // 2. Selección inicial: Simple y básico
        capManager.completeInitialSelection(com.example.experience.ExperienceMode.SIMPLE)
        val simpleSnap = capManager.getCurrentSnapshot()
        assertTrue(simpleSnap.hasSelectedExperience)
        assertEquals(com.example.experience.ExperienceMode.SIMPLE, simpleSnap.mode)
        assertTrue(simpleSnap.isEnabled(com.example.experience.CapabilityIds.PLAYBACK_HI_RES))
        assertTrue(simpleSnap.isEnabled(com.example.experience.CapabilityIds.EQ_BASIC))
        assertTrue(simpleSnap.isEnabled(com.example.experience.CapabilityIds.THEME_BASIC))
        assertFalse(simpleSnap.isEnabled(com.example.experience.CapabilityIds.EQ_PARAMETRIC))
        assertFalse(simpleSnap.isEnabled(com.example.experience.CapabilityIds.FILE_EXPLORER))
        assertFalse(simpleSnap.isEnabled(com.example.experience.CapabilityIds.TERMINAL_SHELL))
        assertFalse(simpleSnap.isEnabled(com.example.experience.CapabilityIds.UPCOMING_LAN_SYNC))

        // 3. Cambio a Avanzado sin reinicio requerido
        val advSwitch = capManager.switchExperience(com.example.experience.ExperienceMode.ADVANCED, hasCustomStartupScript = false)
        assertFalse(advSwitch.requiresRestart)
        val advSnap = capManager.getCurrentSnapshot()
        assertEquals(com.example.experience.ExperienceMode.ADVANCED, advSnap.mode)
        assertTrue(advSnap.isEnabled(com.example.experience.CapabilityIds.EQ_PARAMETRIC))
        assertTrue(advSnap.isEnabled(com.example.experience.CapabilityIds.AUDIO_DSP_PRO))
        assertTrue(advSnap.isEnabled(com.example.experience.CapabilityIds.FILE_EXPLORER))
        assertTrue(advSnap.isEnabled(com.example.experience.CapabilityIds.CUSTOMIZATION_FULL))
        assertTrue(advSnap.isEnabled(com.example.experience.CapabilityIds.BACKUP_RESTORE))
        assertFalse(advSnap.isEnabled(com.example.experience.CapabilityIds.TERMINAL_SHELL))
        assertFalse(advSnap.isEnabled(com.example.experience.CapabilityIds.LAB_LUFS))

        // 4. Cambio a Experimental con script de inicio -> requiresRestart = true
        val expSwitch = capManager.switchExperience(com.example.experience.ExperienceMode.EXPERIMENTAL, hasCustomStartupScript = true)
        assertTrue(expSwitch.requiresRestart)
        val expSnap = capManager.getCurrentSnapshot()
        assertTrue(expSnap.isEnabled(com.example.experience.CapabilityIds.TERMINAL_SHELL))
        assertTrue(expSnap.isEnabled(com.example.experience.CapabilityIds.ZX_SCRIPTING))
        assertTrue(expSnap.isEnabled(com.example.experience.CapabilityIds.LAB_LUFS))
        assertTrue(expSnap.isEnabled(com.example.experience.CapabilityIds.LAB_CONVOLVER_IR))
        assertTrue(expSnap.isEnabled(com.example.experience.CapabilityIds.DEVELOPER_TOOLS))
        assertFalse(expSnap.isEnabled(com.example.experience.CapabilityIds.UPCOMING_LAN_SYNC))

        // 5. Advertencia explícita antes de activar capacidad experimental
        assertTrue(expSnap.requiresWarning(com.example.experience.CapabilityIds.LAB_LUFS))
        capManager.acknowledgeWarning(com.example.experience.CapabilityIds.LAB_LUFS)
        assertFalse(capManager.getCurrentSnapshot().requiresWarning(com.example.experience.CapabilityIds.LAB_LUFS))

        // 6. Registro dinámico de capacidad futura extensible sin tocar pantallas
        capManager.registerCapability(
            com.example.experience.CapabilityDescriptor(
                id = "custom_spectral_tilt",
                title = "Filtro Tilt",
                description = "Capacidad registrada dinámicamente",
                minimumMode = com.example.experience.ExperienceMode.ADVANCED,
                stability = com.example.experience.FeatureStability.BETA
            )
        )
        assertTrue(capManager.getCurrentSnapshot().isEnabled("custom_spectral_tilt"))

        // 7. Regresar a Simple conserva intactos los ajustes de UserSettings
        val backToSimple = capManager.switchExperience(com.example.experience.ExperienceMode.SIMPLE)
        assertFalse(backToSimple.requiresRestart)
        val afterSimpleSnap = capManager.getCurrentSnapshot()
        assertFalse(afterSimpleSnap.isEnabled("custom_spectral_tilt"))
        val savedSettings = settingsRepo.getCurrentSettings()
        assertEquals(AppThemeMode.AMOLED, savedSettings.themeMode)
        assertEquals(7, savedSettings.crossfadeSeconds)
        assertTrue(savedSettings.personalization.coverBasedThemeEnabled)
        assertEquals(WaveformStyle.MIRRORED, savedSettings.personalization.waveform.style)
        assertEquals(64, savedSettings.personalization.waveform.barCount)
    }

    @Test
    fun `capabilityManager toggles beta plugins without disabling playback and restores snapshot`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        capManager.resetForTesting()

        capManager.switchExperience(com.example.experience.ExperienceMode.EXPERIMENTAL)
        settingsRepo.setThemeMode(AppThemeMode.AMOLED)
        settingsRepo.setCrossfadeSeconds(5)

        // Guardar punto de restauración antes de cambiar plugins y ajustes
        val snap = backupManager.saveConfigSnapshot("Antes de prueba plugins", capManager)
        assertEquals(com.example.experience.ExperienceMode.EXPERIMENTAL.key, snap.experienceModeKey)

        // No se puede desactivar la reproducción principal
        val coreDisable = capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.PLAYBACK_HI_RES, false)
        assertTrue(coreDisable.isFailure)
        assertTrue(capManager.getCurrentSnapshot().isEnabled(com.example.experience.CapabilityIds.PLAYBACK_HI_RES))

        // Se pueden desactivar plugins individuales y la reproducción sigue activa
        assertTrue(capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.LAB_LUFS, false).isSuccess)
        assertTrue(capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.TERMINAL_SHELL, false).isSuccess)
        settingsRepo.setThemeMode(AppThemeMode.LIGHT)
        settingsRepo.setCrossfadeSeconds(0)

        val midSnap = capManager.getCurrentSnapshot()
        assertFalse(midSnap.isEnabled(com.example.experience.CapabilityIds.LAB_LUFS))
        assertFalse(midSnap.isEnabled(com.example.experience.CapabilityIds.TERMINAL_SHELL))
        assertTrue(midSnap.isEnabled(com.example.experience.CapabilityIds.PLAYBACK_HI_RES))
        assertTrue(midSnap.isEnabled(com.example.experience.CapabilityIds.LAB_CONVOLVER_IR))

        // Restaurar configuración anterior recupera tema, crossfade y reactiva los plugins
        val restoreReport = backupManager.restoreConfigSnapshot(snap.id, capManager)
        assertTrue(restoreReport.success)
        val restoredSnap = capManager.getCurrentSnapshot()
        assertTrue(restoredSnap.isEnabled(com.example.experience.CapabilityIds.LAB_LUFS))
        assertTrue(restoredSnap.isEnabled(com.example.experience.CapabilityIds.TERMINAL_SHELL))
        val restoredSettings = settingsRepo.getCurrentSettings()
        assertEquals(AppThemeMode.AMOLED, restoredSettings.themeMode)
        assertEquals(5, restoredSettings.crossfadeSeconds)
    }

    @Test
    fun `zephyrLogManager persists error archive across clearLiveLogs and reload`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = com.example.logging.ZephyrLogManager(context)
        manager.clearPersistedErrors()
        kotlinx.coroutines.delay(150)

        manager.i(com.example.logging.LogCategory.AUDIO, "TestAudio", "Reproducción iniciada")
        manager.w(com.example.logging.LogCategory.SCRIPT, "TestScript", "Operación sensible advertida")
        manager.e(com.example.logging.LogCategory.AUDIO, "TestCodec", "Archivo dañado", IllegalStateException("Bad header"))

        assertTrue(manager.liveLogs.value.any { it.tag == "TestAudio" })
        assertTrue(manager.persistedErrorLogs.value.any { it.tag == "TestCodec" && it.stackTraceSummary != null })

        manager.clearLiveLogs()
        assertTrue(manager.persistedErrorLogs.value.any { it.tag == "TestCodec" })

        kotlinx.coroutines.delay(250)
        val reloaded = com.example.logging.ZephyrLogManager(context)
        assertTrue(reloaded.persistedErrorLogs.value.any { it.tag == "TestCodec" })
        assertTrue(reloaded.formatForExport().contains("TestCodec"))
        reloaded.clearPersistedErrors()
    }

    @Test
    fun `terminalEngine runs macros custom commands protects builtins and guards startup`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val scriptRepo: com.example.data.preferences.ScriptRepository = koin.get()

        // 1. Macro multipaso
        val createMacroRes = engine.executeCommand("macro create \"NocheHiFi\" \"theme set amoled;;crossfade 6\"")
        assertFalse(createMacroRes.isError)
        val runMacroRes = engine.executeCommand("macro run \"NocheHiFi\"")
        assertFalse(runMacroRes.isError)
        assertEquals(AppThemeMode.AMOLED, settingsRepo.getCurrentSettings().themeMode)
        assertEquals(6, settingsRepo.getCurrentSettings().crossfadeSeconds)

        // 2. Comando personalizado no puede sobrescribir integrado
        val shadowRes = engine.executeCommand("cmd create theme \"Ilegal\" \"echo no\"")
        assertTrue(shadowRes.isError)

        val customRes = engine.executeCommand("cmd create perfil_estudio \"Activa LUFS y luz\" \"theme set light;;lab lufs on\"")
        assertFalse(customRes.isError)
        val execCustom = engine.executeCommand("perfil_estudio")
        assertFalse(execCustom.isError)
        assertEquals(AppThemeMode.LIGHT, settingsRepo.getCurrentSettings().themeMode)
        assertTrue(settingsRepo.getCurrentSettings().zephyrLab.lufsAnalysisEnabled)

        // 3. Startup bloquea operaciones sensibles (library prune) pero aplica comandos seguros (theme set amoled)
        scriptRepo.saveScript("startup.zx", "theme set amoled\nlibrary prune\n")
        settingsRepo.setStartupScriptName("startup.zx")
        engine.runStartupScriptIfConfigured()
        assertEquals(AppThemeMode.AMOLED, settingsRepo.getCurrentSettings().themeMode)
        assertTrue(engine.lines.value.any { it.text.contains("Operación sensible omitida") })
    }

    @Test
    fun `macroAndCommandCodec round-trips macros and custom commands`() {
        val macros = listOf(
            com.example.model.ZephyrMacro(
                id = "m1",
                name = "Modo Estudio",
                description = "AMOLED + LUFS",
                steps = listOf("theme set amoled", "lab lufs on"),
                createdAtMs = 1000L
            )
        )
        val decodedMacros = com.example.model.MacroAndCommandCodec.decodeMacros(
            com.example.model.MacroAndCommandCodec.encodeMacros(macros)
        )
        assertEquals(1, decodedMacros.size)
        assertEquals("Modo Estudio", decodedMacros[0].name)
        assertEquals(listOf("theme set amoled", "lab lufs on"), decodedMacros[0].steps)

        val cmds = listOf(
            com.example.model.CustomTerminalCommandDef(
                name = "noche_eq",
                syntax = "noche_eq",
                description = "Activa Rock y AMOLED",
                bodyLines = listOf("theme set amoled", "eq preset \"Rock\""),
                enabled = true,
                createdAtMs = 2000L
            )
        )
        val decodedCmds = com.example.model.MacroAndCommandCodec.decodeCustomCommands(
            com.example.model.MacroAndCommandCodec.encodeCustomCommands(cmds)
        )
        assertEquals(1, decodedCmds.size)
        assertEquals("noche_eq", decodedCmds[0].name)
        assertTrue(decodedCmds[0].enabled)
        assertEquals(2, decodedCmds[0].bodyLines.size)
    }

    @Test
    fun `cava config codec round-trips and hardware knob angle maps 270 degree sweep`() {
        val cava = com.example.model.CavaVisualizerConfig(
            enabledInPlayer = true,
            useAsPlayerBackground = true,
            barCount = 48,
            barThicknessDp = 9f,
            barSpacingDp = 4.5f,
            cornerRadiusDp = 6f,
            mirrorMode = true,
            colorMode = com.example.model.CavaColorMode.SOLID,
            solidColorHex = "#FF4081",
            gradientStartHex = "#112233",
            gradientEndHex = "#445566",
            sensitivity = 2.1f,
            smoothing = 0.85f
        )
        val decoded = com.example.model.CustomizationAndLabCodec.decodePersonalization(
            com.example.model.CustomizationAndLabCodec.encodePersonalization(
                com.example.model.PersonalizationSettings(cava = cava)
            )
        )
        assertEquals(cava, decoded.cava)

        // Arriba-centro (270° en pantalla = 12 en punto) debe corresponder a ~0.5
        val midFrac = com.example.ui.components.pointToKnobFraction(100f, 20f, 100f, 100f)
        assertEquals(0.5f, midFrac, 0.03f)
        // Abajo-izquierda (135°) debe estar en ~0.0
        val minFrac = com.example.ui.components.pointToKnobFraction(40f, 160f, 100f, 100f)
        assertEquals(0.0f, minFrac, 0.03f)
        // Abajo-derecha (45°) debe estar en ~1.0
        val maxFrac = com.example.ui.components.pointToKnobFraction(160f, 160f, 100f, 100f)
        assertEquals(1.0f, maxFrac, 0.03f)
    }

    @Test
    fun `scrobbleRecordRule and scrobblerLogFormatter generate valid Lastfm scrobbler log`() {
        assertFalse(com.example.model.ScrobbleRecordRule.isValidScrobble(durationMs = 25_000L, playedMs = 24_000L))
        assertFalse(com.example.model.ScrobbleRecordRule.isValidScrobble(durationMs = 180_000L, playedMs = 60_000L))
        assertTrue(com.example.model.ScrobbleRecordRule.isValidScrobble(durationMs = 180_000L, playedMs = 95_000L))
        assertTrue(com.example.model.ScrobbleRecordRule.isValidScrobble(durationMs = 600_000L, playedMs = 240_000L))

        val formatted = com.example.model.ScrobblerLogFormatter.format(
            listOf(
                com.example.model.ScrobbleEntry(
                    id = 1L,
                    artist = "Pink\tFloyd",
                    album = "Wish You Were Here",
                    title = "Shine On\nYou Crazy Diamond",
                    trackNumber = 1,
                    durationSeconds = 810,
                    playedAtEpochSec = 1700000000L,
                    rating = "L"
                )
            )
        )
        val lines = formatted.lines().filter { it.isNotBlank() }
        assertEquals("#AUDIOSCROBBLER/1.1", lines[0])
        assertEquals("#TZ/UTC", lines[1])
        assertEquals("#CLIENT/Zephyr Offline 1.0", lines[2])
        assertEquals(
            "Pink Floyd\tWish You Were Here\tShine On You Crazy Diamond\t1\t810\tL\t1700000000\t",
            lines[3]
        )
    }

    @Test
    fun `terminal commands configure skeuomorphic player, now_playing tab, cava, and scrobble export`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val libraryRepo: com.example.data.repository.LibraryRepository = koin.get()

        assertFalse(engine.executeCommand("ui player skeuomorphic").isError)
        assertFalse(engine.executeCommand("tabs show now_playing").isError)
        assertFalse(engine.executeCommand("cava on").isError)
        assertFalse(engine.executeCommand("cava bg on").isError)
        assertFalse(engine.executeCommand("cava bars 40").isError)
        assertFalse(engine.executeCommand("cava thickness 8").isError)
        assertFalse(engine.executeCommand("cava spacing 4").isError)
        assertFalse(engine.executeCommand("cava radius 6").isError)
        assertFalse(engine.executeCommand("cava mirror on").isError)
        assertFalse(engine.executeCommand("cava color gradient #112233 #445566").isError)
        assertFalse(engine.executeCommand("cava sensitivity 1.8").isError)
        assertFalse(engine.executeCommand("cava smoothing 0.65").isError)

        val settings = settingsRepo.getCurrentSettings()
        assertEquals(com.example.model.PlayerStyle.SKEUOMORPHIC, settings.playerStyle)
        assertTrue(com.example.model.LibraryTab.NOW_PLAYING in settings.visibleTabs)
        assertTrue(settings.personalization.cava.enabledInPlayer)
        assertTrue(settings.personalization.cava.useAsPlayerBackground)
        assertEquals(40, settings.personalization.cava.barCount)
        assertEquals(8f, settings.personalization.cava.barThicknessDp, 0.01f)
        assertEquals(4f, settings.personalization.cava.barSpacingDp, 0.01f)
        assertEquals(6f, settings.personalization.cava.cornerRadiusDp, 0.01f)
        assertTrue(settings.personalization.cava.mirrorMode)
        assertEquals(com.example.model.CavaColorMode.GRADIENT, settings.personalization.cava.colorMode)
        assertEquals("#112233", settings.personalization.cava.gradientStartHex)
        assertEquals("#445566", settings.personalization.cava.gradientEndHex)
        assertEquals(1.8f, settings.personalization.cava.sensitivity, 0.01f)
        assertEquals(0.65f, settings.personalization.cava.smoothing, 0.01f)

        assertFalse(engine.executeCommand("tabs hide now_playing").isError)
        assertFalse(com.example.model.LibraryTab.NOW_PLAYING in settingsRepo.getCurrentSettings().visibleTabs)

        // Registrar scrobble válido y exportar con 'scrobble export'
        libraryRepo.clearScrobbles()
        val testSong = Song(
            id = 99L,
            uri = "content://track/scrobble99",
            fileName = "echoes.flac",
            folderPath = "/music",
            folderUri = "tree://1",
            title = "Echoes",
            artist = "Pink Floyd",
            album = "Meddle",
            albumArtist = "Pink Floyd",
            year = 1971,
            genre = "Progressive Rock",
            composer = "",
            trackNumber = 6,
            discNumber = 1,
            durationMs = 240_000L,
            sizeBytes = 40_000_000L,
            format = "FLAC",
            bitDepth = 24,
            sampleRate = 96_000,
            bitrateKbps = 2900,
            channels = 2,
            lrcUri = null,
            isSingle = false,
            isFavorite = false,
            dateAdded = 0L,
            dateModified = 0L
        )
        assertTrue(libraryRepo.recordValidScrobble(testSong, playedAtEpochSec = 1710000000L) > 0L)

        val exportRes = engine.executeCommand("scrobble export test_scrobbler.log")
        assertFalse(exportRes.isError)
        val exportedFile = File(File(context.filesDir, "exports"), "test_scrobbler.log")
        assertTrue(exportedFile.exists())
        val exportedText = exportedFile.readText(Charsets.UTF_8)
        assertTrue(exportedText.startsWith("#AUDIOSCROBBLER/1.1"))
        assertTrue(exportedText.contains("Pink Floyd\tMeddle\tEchoes\t6\t240\tL\t1710000000\t"))
        exportedFile.delete()
        libraryRepo.clearScrobbles()
    }

    @Test
    fun `adaptive eq capability is registered as advanced beta and terminal commands persist settings`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val eqRepo: EqRepository = koin.get()
        val engine: TerminalEngine = koin.get()
        capManager.resetForTesting()

        // 1. Oculto en SIMPLE, habilitado con aviso BETA en ADVANCED y desactivable individualmente
        capManager.completeInitialSelection(com.example.experience.ExperienceMode.SIMPLE)
        assertFalse(capManager.getCurrentSnapshot().isEnabled(com.example.experience.CapabilityIds.EQ_ADAPTIVE))

        capManager.switchExperience(com.example.experience.ExperienceMode.ADVANCED)
        val advSnap = capManager.getCurrentSnapshot()
        assertTrue(advSnap.isEnabled(com.example.experience.CapabilityIds.EQ_ADAPTIVE))
        assertTrue(advSnap.requiresWarning(com.example.experience.CapabilityIds.EQ_ADAPTIVE))
        val desc = advSnap.descriptor(com.example.experience.CapabilityIds.EQ_ADAPTIVE)
        assertEquals(com.example.experience.ExperienceMode.ADVANCED, desc?.minimumMode)
        assertEquals(com.example.experience.FeatureStability.BETA, desc?.stability)

        capManager.acknowledgeWarning(com.example.experience.CapabilityIds.EQ_ADAPTIVE)
        assertFalse(capManager.getCurrentSnapshot().requiresWarning(com.example.experience.CapabilityIds.EQ_ADAPTIVE))

        assertTrue(capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.EQ_ADAPTIVE, false).isSuccess)
        assertFalse(capManager.getCurrentSnapshot().isEnabled(com.example.experience.CapabilityIds.EQ_ADAPTIVE))
        assertTrue(capManager.getCurrentSnapshot().isEnabled(com.example.experience.CapabilityIds.PLAYBACK_HI_RES))
        assertTrue(capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.EQ_ADAPTIVE, true).isSuccess)

        // 2. Comandos de terminal eq adaptive y audio diag
        assertFalse(engine.executeCommand("eq adaptive on").isError)
        assertFalse(engine.executeCommand("eq adaptive intensity 80").isError)
        assertFalse(engine.executeCommand("eq adaptive speed fast").isError)
        assertFalse(engine.executeCommand("eq adaptive mode genre").isError)
        assertFalse(engine.executeCommand("eq adaptive freeze on").isError)

        val state = eqRepo.eqState.value
        assertTrue(state.adaptive.enabled)
        assertEquals(80, state.adaptive.intensityPercent)
        assertEquals(com.example.model.AdaptiveEqSpeed.FAST, state.adaptive.speed)
        assertEquals(com.example.model.AdaptiveEqMode.GENRE, state.adaptive.mode)
        assertTrue(state.adaptive.frozen)

        val statusRes = engine.executeCommand("eq adaptive status")
        assertFalse(statusRes.isError)
        assertTrue(statusRes.message.contains("EQ Adaptativo:"))

        val diagRes = engine.executeCommand("audio diag")
        assertFalse(diagRes.isError)
        assertTrue(diagRes.message.contains("Procesador EQ:"))
        assertTrue(diagRes.message.contains("EQ Adaptativo:"))

        assertFalse(engine.executeCommand("eq adaptive freeze off").isError)
        assertFalse(engine.executeCommand("eq adaptive off").isError)
        assertFalse(eqRepo.eqState.value.adaptive.enabled)
    }

    @Test
    fun `animationLevel persists, syncs animationsEnabled, round-trips backup JSON, and responds to terminal ui anim`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val engine: TerminalEngine = koin.get()

        // 1. Persistencia y sincronización con animationsEnabled
        settingsRepo.setAnimationLevel(com.example.model.AnimationLevel.OFF)
        var current = settingsRepo.getCurrentSettings()
        assertEquals(com.example.model.AnimationLevel.OFF, current.animationLevel)
        assertFalse(current.animationsEnabled)

        settingsRepo.setAnimationsEnabled(true)
        current = settingsRepo.getCurrentSettings()
        assertEquals(com.example.model.AnimationLevel.NORMAL, current.animationLevel)
        assertTrue(current.animationsEnabled)

        settingsRepo.setAnimationLevel(com.example.model.AnimationLevel.REDUCED)
        current = settingsRepo.getCurrentSettings()
        assertEquals(com.example.model.AnimationLevel.REDUCED, current.animationLevel)
        assertTrue(current.animationsEnabled)

        // 2. Respaldo y restauración JSON preserva REDUCED
        val json = backupManager.exportBackupJson()
        val parsedSettings = org.json.JSONObject(json).getJSONObject("settings")
        assertEquals("reduced", parsedSettings.getString("animationLevel"))
        settingsRepo.setAnimationLevel(com.example.model.AnimationLevel.NORMAL)
        val report = backupManager.importBackupJson(json)
        assertTrue(report.success)
        assertEquals(com.example.model.AnimationLevel.REDUCED, settingsRepo.getCurrentSettings().animationLevel)

        // 3. Comando de terminal ui anim <normal|reduced|off>
        assertFalse(engine.executeCommand("ui anim off").isError)
        assertEquals(com.example.model.AnimationLevel.OFF, settingsRepo.getCurrentSettings().animationLevel)
        assertFalse(settingsRepo.getCurrentSettings().animationsEnabled)

        assertFalse(engine.executeCommand("ui anim reduced").isError)
        assertEquals(com.example.model.AnimationLevel.REDUCED, settingsRepo.getCurrentSettings().animationLevel)
        assertTrue(settingsRepo.getCurrentSettings().animationsEnabled)

        assertFalse(engine.executeCommand("ui anim normal").isError)
        assertEquals(com.example.model.AnimationLevel.NORMAL, settingsRepo.getCurrentSettings().animationLevel)
        assertTrue(settingsRepo.getCurrentSettings().animationsEnabled)
    }

    @Test
    fun `onlineLyrics parses LRCLIB JSON array and picks best synced word-timed candidate`() {
        val rawArray = """
            [
              {
                "id": 1,
                "trackName": "Starlight",
                "artistName": "Muse",
                "albumName": "Black Holes",
                "duration": 240.0,
                "instrumental": false,
                "syncedLyrics": "",
                "plainLyrics": "Far away"
              },
              {
                "id": 2,
                "trackName": "Starlight",
                "artistName": "Muse",
                "albumName": "Black Holes",
                "duration": 241.0,
                "instrumental": false,
                "syncedLyrics": "[00:10.00]<00:10.00>Far <00:10.50>away",
                "plainLyrics": "Far away"
              },
              {
                "id": 3,
                "trackName": "Starlight (Instrumental)",
                "artistName": "Muse",
                "duration": 240.0,
                "instrumental": true,
                "syncedLyrics": "[00:01.00]♪",
                "plainLyrics": ""
              }
            ]
        """.trimIndent()
        val parsed = com.example.data.repository.OnlineLyricsRepository.parseLrclibArray(rawArray)
        assertEquals(3, parsed.size)
        val best = com.example.data.repository.OnlineLyricsRepository.pickBestCandidate(parsed, targetDurationSec = 240)
        org.junit.Assert.assertNotNull(best)
        assertEquals(2L, best!!.id)
        assertTrue(best.isSynced)
        assertTrue(best.hasWordTiming)
    }

    @Test
    fun `onlineLyricsRepository strictly blocks network when disabled and persists LRCLIB matches when enabled`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        var networkCalls = 0
        val fakeJson = """
            {
              "id": 77,
              "trackName": "Time",
              "artistName": "Pink Floyd",
              "albumName": "DSOTM",
              "duration": 420.0,
              "instrumental": false,
              "syncedLyrics": "[00:10.00]<00:10.00>Ticking <00:10.80>away",
              "plainLyrics": "Ticking away"
            }
        """.trimIndent()
        val repo = com.example.data.repository.OnlineLyricsRepository(
            context = context,
            settingsRepository = settingsRepo,
            savedLyricsDao = db.savedLyricsDao(),
            songDao = db.songDao(),
            httpFetcher = {
                networkCalls++
                200 to fakeJson
            },
            networkAvailabilityChecker = { true }
        )

        val testSong = Song(
            id = 55L, uri = "content://song/55", fileName = "time.flac", folderPath = "/music", folderUri = "tree://m",
            title = "Time", artist = "Pink Floyd", album = "DSOTM", albumArtist = "Pink Floyd",
            year = 1973, genre = "Prog Rock", composer = "Waters", trackNumber = 4, discNumber = 1,
            durationMs = 420_000L, sizeBytes = 40_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
            bitrateKbps = 2800, channels = 2, lrcUri = null, isSingle = false, isFavorite = false,
            dateAdded = 0L, dateModified = 0L
        )

        // Por defecto debe estar desactivado y no hacer ninguna llamada de red
        assertFalse(settingsRepo.getCurrentSettings().onlineLyricsSearchEnabled)
        assertEquals(null, repo.fetchBestForSong(testSong))
        assertEquals(0, networkCalls)

        var disabledThrown = false
        try {
            repo.searchCandidates("Time", "Pink Floyd")
        } catch (_: com.example.data.repository.OnlineLyricsDisabledException) {
            disabledThrown = true
        }
        assertTrue(disabledThrown)
        assertEquals(0, networkCalls)

        // Al activar explícitamente el ajuste opcional, permite buscar y guardar en saved_lyrics
        settingsRepo.setOnlineLyricsSearchEnabled(true)
        val matched = repo.fetchBestForSong(testSong)
        assertTrue(matched != null && matched.isSynced && matched.hasWordTiming)
        assertEquals(1, networkCalls)

        val saved = repo.applyCandidateToSong(testSong, matched!!)
        assertEquals("lrclib", saved.source)
        assertTrue(saved.isSynced)
        assertTrue(saved.hasWordTiming)
        assertEquals(saved.rawLrc, db.savedLyricsDao().getBySongUri(testSong.uri)?.rawLrc)
        assertEquals(saved.rawLrc, db.savedLyricsDao().findByMetadata("time", "pink floyd")?.rawLrc)

        db.savedLyricsDao().deleteBySongUri(testSong.uri)
        assertEquals(null, db.savedLyricsDao().getBySongUri(testSong.uri))
        db.close()
    }

    @Test
    fun `effectsLevel extended lyrics and terminal commands persist and round-trip backup`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val engine: TerminalEngine = koin.get()

        assertTrue(DefaultLyricsPresets.builtInPresets.any { it.name == "Pixel" })
        assertTrue(DefaultLyricsPresets.builtInPresets.any { it.name == "Apple" })
        assertTrue(DefaultLyricsPresets.builtInPresets.any { it.name == "Neón" })

        assertFalse(engine.executeCommand("ui effects balanced").isError)
        assertFalse(engine.executeCommand("ui haptics off").isError)
        assertFalse(engine.executeCommand("lyrics wordeffect wave").isError)
        assertFalse(engine.executeCommand("lyrics wordintensity 85").isError)
        assertFalse(engine.executeCommand("lyrics wordduration 340").isError)
        assertFalse(engine.executeCommand("lyrics transition zoom").isError)
        assertFalse(engine.executeCommand("lyrics wordcolor #FFD54F").isError)
        assertFalse(engine.executeCommand("lyrics sungcolor #80DEEA").isError)
        assertFalse(engine.executeCommand("lyrics translated off").isError)
        assertFalse(engine.executeCommand("lyrics online off").isError)

        val configured = settingsRepo.getCurrentSettings()
        assertEquals(com.example.model.EffectsLevel.BALANCED, configured.effectsLevel)
        assertEquals(com.example.model.AnimationLevel.NORMAL, configured.animationLevel)
        assertFalse(configured.hapticsEnabled)
        assertEquals(com.example.model.LyricsWordEffect.WAVE, configured.lyrics.wordEffect)
        assertEquals(0.85f, configured.lyrics.wordEffectIntensity, 0.01f)
        assertEquals(340, configured.lyrics.wordEffectDurationMs)
        assertEquals(com.example.model.LyricsLineTransition.ZOOM, configured.lyrics.lineTransition)
        assertEquals("#FFD54F", configured.lyrics.activeWordColorHex)
        assertEquals("#80DEEA", configured.lyrics.sungWordColorHex)
        assertFalse(configured.lyrics.showTranslatedLyrics)
        assertFalse(configured.onlineLyricsSearchEnabled)

        val backupJson = backupManager.exportBackupJson()
        assertFalse(engine.executeCommand("ui effects min").isError)
        assertFalse(engine.executeCommand("ui haptics on").isError)
        assertFalse(engine.executeCommand("lyrics wordeffect fill").isError)

        val report = backupManager.importBackupJson(backupJson)
        assertTrue(report.success)
        val restored = settingsRepo.getCurrentSettings()
        assertEquals(com.example.model.EffectsLevel.BALANCED, restored.effectsLevel)
        assertFalse(restored.hapticsEnabled)
        assertEquals(com.example.model.LyricsWordEffect.WAVE, restored.lyrics.wordEffect)
        assertEquals(com.example.model.LyricsLineTransition.ZOOM, restored.lyrics.lineTransition)
        assertEquals("#FFD54F", restored.lyrics.activeWordColorHex)
        assertEquals("#80DEEA", restored.lyrics.sungWordColorHex)
        assertFalse(restored.lyrics.showTranslatedLyrics)
    }

    @Test
    fun `room migration 5 to 6 preserves playlists and adds description and coverImagePath`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_v5_v6.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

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
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL,
                `playCount` INTEGER NOT NULL DEFAULT 0, `lastPlayedAt` INTEGER NOT NULL DEFAULT 0,
                `totalPlayedMs` INTEGER NOT NULL DEFAULT 0, `composer` TEXT NOT NULL DEFAULT '',
                `fileHash` TEXT NOT NULL DEFAULT ''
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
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
            "CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `scrobbles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `title` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `playedAtEpochSec` INTEGER NOT NULL, `rating` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL("INSERT INTO playlists (name, createdAt) VALUES ('Roadtrip', 123456)")
        sqlite.version = 5
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_5_6,
                ZephyrDatabase.MIGRATION_6_7,
                ZephyrDatabase.MIGRATION_7_8,
                ZephyrDatabase.MIGRATION_8_9,
                ZephyrDatabase.MIGRATION_9_10,
                ZephyrDatabase.MIGRATION_10_11,
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()

        val existing = roomDb.playlistDao().getPlaylistByName("Roadtrip")
        org.junit.Assert.assertNotNull(existing)
        assertEquals("", existing!!.description)
        assertEquals("", existing.coverImagePath)

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `playlist repository supports details edit, custom cover, reorder, undo insert, and duplicate`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val scanner = com.example.data.scanner.LibraryScanner(context, db.songDao(), db.folderDao())
        val tagEditor = AudioTagEditor(context)
        val repo = com.example.data.repository.LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = tagEditor,
            scrobbleDao = db.scrobbleDao(),
            savedLyricsDao = db.savedLyricsDao()
        )

        db.songDao().insertSongsIgnore(
            listOf(
                SongEntity(
                    uri = "content://pl/1", fileName = "a.flac", folderPath = "/music", folderUri = "tree://m",
                    title = "Track A", artist = "Artist 1", album = "Album 1", albumArtist = "Artist 1",
                    year = 2022, genre = "Electronic", trackNumber = 1, discNumber = 1,
                    durationMs = 180_000L, sizeBytes = 10_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2400, channels = 2, isSingle = false, isFavorite = false, dateAdded = 10L, dateModified = 10L
                ),
                SongEntity(
                    uri = "content://pl/2", fileName = "b.flac", folderPath = "/music", folderUri = "tree://m",
                    title = "Track B", artist = "Artist 2", album = "Album 2", albumArtist = "Artist 2",
                    year = 2023, genre = "Jazz", trackNumber = 2, discNumber = 1,
                    durationMs = 210_000L, sizeBytes = 12_000_000L, format = "FLAC", bitDepth = 16, sampleRate = 44_100,
                    bitrateKbps = 900, channels = 2, isSingle = false, isFavorite = false, dateAdded = 20L, dateModified = 20L
                ),
                SongEntity(
                    uri = "content://pl/3", fileName = "c.mp3", folderPath = "/music", folderUri = "tree://m",
                    title = "Track C", artist = "Artist 3", album = "Album 3", albumArtist = "Artist 3",
                    year = 2024, genre = "Rock", trackNumber = 3, discNumber = 1,
                    durationMs = 150_000L, sizeBytes = 5_000_000L, format = "MP3", bitDepth = 0, sampleRate = 44_100,
                    bitrateKbps = 320, channels = 2, isSingle = false, isFavorite = false, dateAdded = 30L, dateModified = 30L
                )
            )
        )
        val songs = db.songDao().getAllSongsSnapshot()
        val plId = repo.createPlaylist("Focus Mix", "Inicial")
        songs.forEach { repo.addSongToPlaylist(plId, it.id) }

        repo.updatePlaylistDetails(plId, "Late Night Hi-Res", "Sesión nocturna FLAC")
        val updated = repo.getPlaylistByName("Late Night Hi-Res")
        org.junit.Assert.assertNotNull(updated)
        assertEquals("Sesión nocturna FLAC", updated!!.description)

        val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        val savedCoverPath = repo.savePlaylistCustomCoverBitmap(plId, bmp)
        bmp.recycle()
        org.junit.Assert.assertNotNull(savedCoverPath)
        assertTrue(File(savedCoverPath!!).exists())

        // Reordenar [C, A, B]
        repo.reorderPlaylistSongs(plId, listOf(songs[2].id, songs[0].id, songs[1].id))
        var ordered = repo.getPlaylistSongsSnapshot(plId)
        assertEquals(listOf("Track C", "Track A", "Track B"), ordered.map { it.title })

        // Quitar Track A y deshacer insertándola de nuevo en índice 1
        repo.removeSongFromPlaylist(plId, songs[0].id)
        assertEquals(listOf("Track C", "Track B"), repo.getPlaylistSongsSnapshot(plId).map { it.title })
        repo.insertSongInPlaylistAt(plId, songs[0].id, 1)
        ordered = repo.getPlaylistSongsSnapshot(plId)
        assertEquals(listOf("Track C", "Track A", "Track B"), ordered.map { it.title })

        // Duplicar playlist (copia nombre, descripción, canciones y archivo de portada)
        val copy = repo.duplicatePlaylist(plId)
        org.junit.Assert.assertNotNull(copy)
        assertEquals("Late Night Hi-Res (Copia)", copy!!.name)
        assertEquals("Sesión nocturna FLAC", copy.description)
        assertEquals(3, copy.songCount)
        assertTrue(copy.coverImagePath.isNotBlank() && File(copy.coverImagePath).exists())
        assertEquals(listOf("Track C", "Track A", "Track B"), repo.getPlaylistSongsSnapshot(copy.id).map { it.title })

        repo.clearPlaylistCustomCover(plId)
        assertFalse(File(savedCoverPath).exists())
        assertEquals("", repo.getPlaylistByName("Late Night Hi-Res")!!.coverImagePath)

        repo.deletePlaylist(copy.id)
        db.close()
    }

    @Test
    fun `detail cover style, quality badges, terminal ui detail, and backup round-trip work`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val engine: TerminalEngine = koin.get()

        assertFalse(engine.executeCommand("ui detail cover compact").isError)
        assertFalse(engine.executeCommand("ui detail badges off").isError)

        val configured = settingsRepo.getCurrentSettings()
        assertEquals(com.example.model.DetailCoverStyle.COMPACT, configured.detailCoverStyle)
        assertFalse(configured.showQualityBadges)

        val backupJson = backupManager.exportBackupJson()
        val parsedSettings = org.json.JSONObject(backupJson).getJSONObject("settings")
        assertEquals("compact", parsedSettings.getString("detailCoverStyle"))
        assertFalse(parsedSettings.getBoolean("showQualityBadges"))

        assertFalse(engine.executeCommand("ui detail cover large").isError)
        assertFalse(engine.executeCommand("ui detail badges on").isError)
        assertEquals(com.example.model.DetailCoverStyle.LARGE, settingsRepo.getCurrentSettings().detailCoverStyle)
        assertTrue(settingsRepo.getCurrentSettings().showQualityBadges)

        val report = backupManager.importBackupJson(backupJson)
        assertTrue(report.success)
        assertEquals(com.example.model.DetailCoverStyle.COMPACT, settingsRepo.getCurrentSettings().detailCoverStyle)
        assertFalse(settingsRepo.getCurrentSettings().showQualityBadges)
    }

    @Test
    fun `detail formatting, quality badges, multi-disc grouping, and sorting helpers work accurately`() {
        assertEquals("1 h 21 min", com.example.ui.components.formatCollectionDuration(4_860_000L))
        assertEquals("42 min", com.example.ui.components.formatCollectionDuration(2_520_000L))
        assertEquals("< 1 min", com.example.ui.components.formatCollectionDuration(45_000L))
        assertEquals(
            "2012 • 13 canciones • 1 h 21 min",
            com.example.ui.components.buildDetailStatsLine(year = 2012, songCount = 13, totalDurationMs = 4_860_000L)
        )

        val hiRes = Song(
            id = 1L, uri = "content://1", fileName = "01.flac", folderPath = "/m", folderUri = "tree://m",
            title = "Alpha", artist = "Muse", album = "Origin", albumArtist = "Muse",
            year = 2012, genre = "Rock", trackNumber = 1, discNumber = 1,
            durationMs = 240_000L, sizeBytes = 100L, format = "flac", bitDepth = 24, sampleRate = 96_000,
            bitrateKbps = 2900, channels = 2, lrcUri = null, isSingle = false, isFavorite = false,
            dateAdded = 100L, dateModified = 100L
        )
        val disc2 = hiRes.copy(id = 2L, title = "Beta", discNumber = 2, trackNumber = 1, format = "mp3", bitDepth = 0, sampleRate = 44_100, bitrateKbps = 320, durationMs = 180_000L, dateAdded = 200L)

        assertEquals("FLAC 24/96", com.example.ui.components.formatCompactTrackBadge(hiRes))
        assertEquals("MP3 320", com.example.ui.components.formatCompactTrackBadge(disc2))

        val singleDiscGroups = com.example.ui.components.groupAlbumTracksByDisc(listOf(hiRes))
        assertEquals(1, singleDiscGroups.size)
        assertEquals("", singleDiscGroups[0].label)

        val multiDiscGroups = com.example.ui.components.groupAlbumTracksByDisc(listOf(disc2, hiRes))
        assertEquals(2, multiDiscGroups.size)
        assertEquals("Disco 1", multiDiscGroups[0].label)
        assertEquals("Disco 2", multiDiscGroups[1].label)

        val sortedByDuration = com.example.ui.components.sortDetailSongs(listOf(disc2, hiRes), com.example.model.DetailSortOption.DURATION, preserveDefaultOrder = false)
        assertEquals(listOf("Alpha", "Beta"), sortedByDuration.map { it.title })

        val sortedAlbumOrder = com.example.ui.components.sortDetailSongs(listOf(disc2, hiRes), com.example.model.DetailSortOption.ALBUM_ORDER, preserveDefaultOrder = false)
        assertEquals(listOf("Alpha", "Beta"), sortedAlbumOrder.map { it.title })
    }

    @Test
    fun `lyrics smooth scroll stagger codec and lab fps persist via terminal repository and backup`(): Unit = runBlocking {
        assertEquals(com.example.model.LyricsScrollSpeed.SLOW, com.example.model.LyricsScrollSpeed.fromKey("lento"))
        assertEquals(com.example.model.LyricsScrollSpeed.FAST, com.example.model.LyricsScrollSpeed.fromKey("fast"))

        val preset = LyricsPreset(
            name = "CustomFluid",
            isBuiltIn = false,
            settings = LyricsSettings(
                presetName = "CustomFluid",
                smoothClockEnabled = false,
                scrollSpeed = com.example.model.LyricsScrollSpeed.FAST,
                staggerEnabled = false
            )
        )
        val decodedPreset = LyricsPresetCodec.decodePresets(LyricsPresetCodec.encodePresets(listOf(preset)))
        assertEquals(1, decodedPreset.size)
        assertFalse(decodedPreset[0].settings.smoothClockEnabled)
        assertEquals(com.example.model.LyricsScrollSpeed.FAST, decodedPreset[0].settings.scrollSpeed)
        assertFalse(decodedPreset[0].settings.staggerEnabled)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val engine: TerminalEngine = koin.get()

        assertFalse(engine.executeCommand("lyrics smooth off").isError)
        assertFalse(engine.executeCommand("lyrics scroll fast").isError)
        assertFalse(engine.executeCommand("lyrics stagger off").isError)
        assertFalse(engine.executeCommand("lab fps on").isError)

        val current = settingsRepo.getCurrentSettings()
        assertFalse(current.lyrics.smoothClockEnabled)
        assertEquals(com.example.model.LyricsScrollSpeed.FAST, current.lyrics.scrollSpeed)
        assertFalse(current.lyrics.staggerEnabled)
        assertTrue(current.zephyrLab.lyricsFpsMeterEnabled)

        val backupJson = backupManager.exportBackupJson()

        assertFalse(engine.executeCommand("lyrics smooth on").isError)
        assertFalse(engine.executeCommand("lyrics scroll slow").isError)
        assertFalse(engine.executeCommand("lyrics stagger on").isError)
        assertFalse(engine.executeCommand("lab fps off").isError)

        val afterReset = settingsRepo.getCurrentSettings()
        assertTrue(afterReset.lyrics.smoothClockEnabled)
        assertEquals(com.example.model.LyricsScrollSpeed.SLOW, afterReset.lyrics.scrollSpeed)
        assertTrue(afterReset.lyrics.staggerEnabled)
        assertFalse(afterReset.zephyrLab.lyricsFpsMeterEnabled)

        val restoreReport = backupManager.importBackupJson(backupJson)
        assertTrue(restoreReport.success)

        val restored = settingsRepo.getCurrentSettings()
        assertFalse(restored.lyrics.smoothClockEnabled)
        assertEquals(com.example.model.LyricsScrollSpeed.FAST, restored.lyrics.scrollSpeed)
        assertFalse(restored.lyrics.staggerEnabled)
        assertTrue(restored.zephyrLab.lyricsFpsMeterEnabled)
    }

    @Test
    fun `room migration 6 to 7 preserves v6 scrobbles as LOCAL_ONLY and creates lastfm tables`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_v6_v7.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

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
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL,
                `playCount` INTEGER NOT NULL DEFAULT 0, `lastPlayedAt` INTEGER NOT NULL DEFAULT 0,
                `totalPlayedMs` INTEGER NOT NULL DEFAULT 0, `composer` TEXT NOT NULL DEFAULT '',
                `fileHash` TEXT NOT NULL DEFAULT ''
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL DEFAULT '', `coverImagePath` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL)"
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
            "CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `scrobbles` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `songId` INTEGER NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `trackNumber` INTEGER NOT NULL,
                `durationSeconds` INTEGER NOT NULL,
                `playedAtEpochSec` INTEGER NOT NULL,
                `rating` TEXT NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL(
            """
            INSERT INTO scrobbles (songId, artist, album, title, trackNumber, durationSeconds, playedAtEpochSec, rating)
            VALUES (42, 'Radiohead', 'OK Computer', 'Paranoid Android', 2, 383, 1700000123, 'L')
            """.trimIndent()
        )
        sqlite.version = 6
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_6_7,
                ZephyrDatabase.MIGRATION_7_8,
                ZephyrDatabase.MIGRATION_8_9,
                ZephyrDatabase.MIGRATION_9_10,
                ZephyrDatabase.MIGRATION_10_11,
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()

        val migratedScrobbles = roomDb.scrobbleDao().getAllScrobblesChronological()
        assertEquals(1, migratedScrobbles.size)
        assertEquals("Paranoid Android", migratedScrobbles[0].title)
        assertEquals(com.example.model.ScrobbleSyncStatus.LOCAL_ONLY, migratedScrobbles[0].syncStatus)
        assertTrue(roomDb.lastFmDao().getPendingActions(10).isEmpty())

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `lastFmCredentialStore prioritizes user keys encrypts session and excludes secrets from backup`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(com.example.data.security.LastFmCredentialStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()

        val store = com.example.data.security.LastFmCredentialStore(
            context = context,
            buildConfigApiKeyProvider = { "build_key" },
            buildConfigApiSecretProvider = { "build_secret" }
        )

        val defaultCreds = store.getEffectiveCredentials()!!
        assertEquals("build_key", defaultCreds.apiKey)
        assertEquals("build_secret", defaultCreds.apiSecret)
        assertFalse(defaultCreds.fromUser)

        store.saveUserCredentials("user_api_key_abc", "user_secret_xyz_never_leak")
        val overrideCreds = store.getEffectiveCredentials()!!
        assertEquals("user_api_key_abc", overrideCreds.apiKey)
        assertEquals("user_secret_xyz_never_leak", overrideCreds.apiSecret)
        assertTrue(overrideCreds.fromUser)
        assertEquals("user_api_key_abc", store.getUserApiKeyForDisplay())

        store.saveSession("zephyr_listener", "session_secret_token_999")
        assertTrue(store.status.value.isConnected)
        assertEquals("zephyr_listener", store.getConnectedUsername())
        assertEquals("session_secret_token_999", store.getSessionKey())

        // Verificar que las preferencias guardadas están cifradas (no en texto plano)
        val rawPrefs = context.getSharedPreferences(
            com.example.data.security.LastFmCredentialStore.PREFS_NAME,
            Context.MODE_PRIVATE
        ).all.values.joinToString("|")
        assertFalse(rawPrefs.contains("user_secret_xyz_never_leak"))
        assertFalse(rawPrefs.contains("session_secret_token_999"))

        // Verificar que el respaldo JSON tampoco contiene secretos ni sessionKey
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val eqRepo = EqRepository(db.eqPresetDao(), settingsRepo, ZephyrEqualizerAudioProcessor())
        val backupManager = ZephyrBackupManager(
            context = context,
            settingsRepository = settingsRepo,
            eqRepository = eqRepo,
            eqPresetDao = db.eqPresetDao(),
            playlistDao = db.playlistDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            songDao = db.songDao()
        )
        val backupJson = backupManager.exportBackupJson()
        assertFalse(backupJson.contains("user_secret_xyz_never_leak"))
        assertFalse(backupJson.contains("session_secret_token_999"))
        assertFalse(backupJson.contains("user_api_key_abc"))

        store.clearUserCredentials()
        assertEquals("build_key", store.getEffectiveCredentials()!!.apiKey)
        store.clearSession()
        assertFalse(store.status.value.isConnected)
        db.close()
    }

    @Test
    fun `lastFmRepository enforces strict network gate filters tracks and syncs 50-item batches plus loves`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(com.example.data.security.LastFmCredentialStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val credStore = com.example.data.security.LastFmCredentialStore(
            context = context,
            buildConfigApiKeyProvider = { "test_api_key" },
            buildConfigApiSecretProvider = { "test_api_secret" }
        )
        credStore.saveSession("listener_one", "valid_sk")

        val requests = java.util.Collections.synchronizedList(mutableListOf<com.example.data.remote.LastFmHttpRequest>())
        val fakeClient = com.example.data.remote.LastFmApiClient { req ->
            requests += req
            val method = req.formBody.orEmpty()
            val body = when {
                method.contains("method=track.scrobble") -> """{"scrobbles":{"@attr":{"accepted":50,"ignored":0}}}"""
                else -> "{}"
            }
            com.example.data.remote.LastFmHttpResponse(200, body)
        }
        var simulatedOnline = true
        val repo = com.example.data.repository.LastFmRepository(
            context = context,
            settingsRepository = settingsRepo,
            credentialStore = credStore,
            scrobbleDao = db.scrobbleDao(),
            lastFmDao = db.lastFmDao(),
            songDao = db.songDao(),
            apiClient = fakeClient,
            onlineChecker = { simulatedOnline }
        )

        // 1. Habilitar Last.fm pero con interruptor de red APAGADO (cero peticiones HTTP permitidas)
        settingsRepo.updateLastFmSettings {
            com.example.model.LastFmSettings(
                enabled = true,
                networkEnabled = false,
                minTrackDurationSec = 40,
                cleanFeaturing = true,
                syncLikesEnabled = true,
                autoSyncOnReconnect = false,
                excludedFolders = listOf("/podcasts"),
                excludedArtists = listOf("Blocked Artist")
            )
        }

        val validSong = Song(
            id = 1L, uri = "content://local/1", fileName = "01.flac", folderPath = "/music/rock", folderUri = "tree://1",
            title = "Runaway (feat. Pusha T)", artist = "Kanye West", album = "MBDTF", albumArtist = "Kanye West",
            year = 2010, genre = "Hip-Hop", trackNumber = 1, discNumber = 1,
            durationMs = 180_000L, sizeBytes = 30_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
            bitrateKbps = 2900, channels = 2, lrcUri = null, isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L
        )
        val shortSong = validSong.copy(id = 2L, title = "Interlude", durationMs = 20_000L)
        val excludedFolderSong = validSong.copy(id = 3L, title = "Episode 1", folderPath = "/podcasts/daily")
        val excludedArtistSong = validSong.copy(id = 4L, title = "Skip Me", artist = "Blocked Artist")

        repo.onTrackStarted(validSong)
        assertEquals(0, requests.size)

        // Las filtradas se guardan localmente (LOCAL_ONLY) pero NO entran a la cola Last.fm
        repo.recordPlaybackScrobble(shortSong, 1700000001L)
        repo.recordPlaybackScrobble(excludedFolderSong, 1700000002L)
        repo.recordPlaybackScrobble(excludedArtistSong, 1700000003L)
        assertEquals(0, db.scrobbleDao().getPendingOrFailedScrobblesBatch(50).size)

        // 55 reproducciones válidas quedan en cola PENDING mientras red está apagada, con título limpio sin "(feat. ...)"
        repeat(55) { i ->
            repo.recordPlaybackScrobble(validSong.copy(id = 100L + i), 1700001000L + i * 200L)
        }
        repo.onFavoriteChanged(listOf(validSong), isFavorite = true)

        assertEquals(0, requests.size)
        val pendingBatch = db.scrobbleDao().getPendingOrFailedScrobblesBatch(50)
        assertEquals(50, pendingBatch.size)
        assertEquals("Runaway", pendingBatch[0].title)
        assertEquals(1, db.lastFmDao().getPendingActions(10).size)

        val blockedSync = repo.syncPendingQueue()
        assertFalse(blockedSync.success)
        assertEquals(0, requests.size)

        // 2. Activar interruptor de red y sincronizar: debe enviar lotes de 50 + 5 y 1 track.love
        settingsRepo.updateLastFmSettings { it.copy(networkEnabled = true) }
        val syncResult = repo.syncPendingQueue()
        assertTrue(syncResult.success)
        assertEquals(55, syncResult.sentScrobbles)
        assertEquals(1, syncResult.syncedActions)
        assertEquals(0, syncResult.remainingPending)

        val scrobbleCalls = requests.filter { it.formBody.orEmpty().contains("method=track.scrobble") }
        val loveCalls = requests.filter { it.formBody.orEmpty().contains("method=track.love") }
        assertEquals(2, scrobbleCalls.size)
        assertEquals(1, loveCalls.size)
        assertTrue(scrobbleCalls[0].formBody.orEmpty().contains("artist%5B49%5D="))
        assertFalse(scrobbleCalls[1].formBody.orEmpty().contains("artist%5B5%5D="))

        db.close()
    }

    @Test
    fun `lastFmTerminalCommand respects experience mode gating and exposes status and privacy notice`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val engine: TerminalEngine = koin.get()
        capManager.resetForTesting()

        capManager.switchExperience(com.example.experience.ExperienceMode.SIMPLE)
        val blockedSimple = engine.executeCommand("lastfm status")
        assertTrue(blockedSimple.isError)

        capManager.switchExperience(com.example.experience.ExperienceMode.ADVANCED)
        val statusRes = engine.executeCommand("lastfm status")
        assertFalse(statusRes.isError)
        assertTrue(statusRes.message.contains("Estado Last.fm"))

        val queueRes = engine.executeCommand("lastfm queue")
        assertFalse(queueRes.isError)
        assertTrue(queueRes.message.contains("Cola Offline Last.fm"))

        assertEquals(
            "Los datos de escucha se envían a Last.fm solo si activas esta función",
            com.example.model.LASTFM_PRIVACY_DISCLOSURE
        )
    }

    @Test
    fun `iconPackManager imports sanitized packs rejects unsafe entries exports and deletes cleanly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val packManager: com.example.data.icons.IconPackManager = koin.get()
        val settingsRepo: SettingsRepository = koin.get()

        val rawPackJson = """
            {
              "name": "Neon Vectors",
              "icons": {
                "play": "M6,4 L20,12 L6,20 Z",
                "pause": "<svg viewBox=\"0 0 24 24\"><rect x=\"6\" y=\"4\" width=\"4\" height=\"16\"/><rect x=\"14\" y=\"4\" width=\"4\" height=\"16\"/></svg>",
                "album": "<svg><script>alert(1)</script><circle cx=\"12\" cy=\"12\" r=\"9\"/></svg>",
                "search": "javascript:evil()"
              }
            }
        """.trimIndent()

        val report = packManager.importFromJsonString(rawPackJson, "fallback")
        assertTrue(report.success)
        assertEquals(2, report.importedCount)
        assertEquals(2, report.rejectedCount)
        assertEquals("Neon_Vectors", packManager.activePack.value?.name)
        assertEquals("Neon_Vectors", settingsRepo.getCurrentSettings().icons.activePackName)

        val exportedJson = packManager.exportActivePackJson()
        assertTrue(exportedJson.contains("M6,4 L20,12 L6,20 Z"))

        assertTrue(packManager.activatePack(com.example.model.IconCustomizationSettings.PACK_BUILTIN).isSuccess)
        assertEquals(null, packManager.activePack.value)
        assertTrue(packManager.deletePack("Neon_Vectors"))
    }

    @Test
    fun `iconsTerminalCommand configures icons and round-trips through json backup`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()

        assertFalse(engine.executeCommand("icons style custom").isError)
        assertFalse(engine.executeCommand("icons stroke 2.6").isError)
        assertFalse(engine.executeCommand("icons roundness 20").isError)
        assertFalse(engine.executeCommand("icons fill duotone").isError)
        assertFalse(engine.executeCommand("icons opacity 45").isError)
        assertFalse(engine.executeCommand("icons color #11AAFF").isError)

        val statusRes = engine.executeCommand("icons status")
        assertFalse(statusRes.isError)
        assertTrue(statusRes.message.contains("AppIcons"))

        val backupJson = backupManager.exportBackupJson()
        assertFalse(engine.executeCommand("icons reset").isError)
        assertEquals(com.example.model.AppIconStyle.MODERN, settingsRepo.getCurrentSettings().icons.style)

        val restoreReport = backupManager.importBackupJson(backupJson)
        assertTrue(restoreReport.success)
        val restored = settingsRepo.getCurrentSettings().icons
        assertEquals(com.example.model.AppIconStyle.CUSTOM, restored.style)
        assertEquals(2.6f, restored.strokeWidthDp, 0.05f)
        assertEquals(20, restored.cornerRoundnessPercent)
        assertEquals(com.example.model.AppIconFillMode.DUOTONE, restored.fillMode)
        assertEquals(45, restored.fillOpacityPercent)
        assertEquals(com.example.model.AppIconColorMode.CUSTOM, restored.colorMode)
        assertEquals("#11AAFF", restored.customColorHex)
    }

    @Test
    fun `iconSettingsCodec and proceduralCoverBitmapRenderer behave deterministically without raster assets`() {
        val custom = com.example.model.IconCustomizationSettings(
            style = com.example.model.AppIconStyle.CUSTOM,
            strokeWidthDp = 2.75f,
            cornerRoundnessPercent = 35,
            fillMode = com.example.model.AppIconFillMode.DUOTONE,
            fillOpacityPercent = 42,
            colorMode = com.example.model.AppIconColorMode.CUSTOM,
            customColorHex = "#aa44ff",
            activePackName = "StudioPack"
        )
        val decoded = com.example.model.IconSettingsCodec.decode(
            com.example.model.IconSettingsCodec.encode(custom)
        )
        assertEquals(com.example.model.AppIconStyle.CUSTOM, decoded.style)
        assertEquals(2.75f, decoded.strokeWidthDp, 0.01f)
        assertEquals(35, decoded.cornerRoundnessPercent)
        assertEquals(42, decoded.fillOpacityPercent)
        assertEquals("#AA44FF", decoded.customColorHex)
        assertEquals("StudioPack", decoded.activePackName)

        assertEquals(
            com.example.ui.components.fnv1aHash("Dark Side Of The Moon"),
            com.example.ui.components.fnv1aHash("Dark Side Of The Moon")
        )
        assertFalse(
            com.example.ui.components.fnv1aHash("Dark Side Of The Moon") ==
                com.example.ui.components.fnv1aHash("Random Access Memories")
        )

        val b1 = com.example.ui.components.ProceduralCoverBitmapRenderer.render(
            seed = "Dark Side Of The Moon",
            sizePx = 128,
            style = com.example.model.AppIconStyle.MODERN
        )
        val b2 = com.example.ui.components.ProceduralCoverBitmapRenderer.render(
            seed = "Random Access Memories",
            sizePx = 128,
            style = com.example.model.AppIconStyle.SHARP
        )
        assertEquals(128, b1.width)
        assertEquals(128, b1.height)
        assertEquals(android.graphics.Bitmap.Config.ARGB_8888, b1.config)
        assertFalse(b1.isRecycled)
        assertEquals(128, b2.width)
        assertEquals(128, b2.height)
        assertFalse(b2.isRecycled)
    }

    @Test
    fun `room migration 7 to 8 creates dj_track_analysis and mix_projects and persists hot cues and json projects`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("zephyr_migration_v7_v8.db")
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val sqlite = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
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
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL,
                `playCount` INTEGER NOT NULL DEFAULT 0, `lastPlayedAt` INTEGER NOT NULL DEFAULT 0,
                `totalPlayedMs` INTEGER NOT NULL DEFAULT 0, `composer` TEXT NOT NULL DEFAULT '',
                `fileHash` TEXT NOT NULL DEFAULT ''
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL DEFAULT '', `coverImagePath` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL)"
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
            "CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `scrobbles` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `songId` INTEGER NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `trackNumber` INTEGER NOT NULL,
                `durationSeconds` INTEGER NOT NULL,
                `playedAtEpochSec` INTEGER NOT NULL,
                `rating` TEXT NOT NULL,
                `albumArtist` TEXT NOT NULL DEFAULT '',
                `sourceType` TEXT NOT NULL DEFAULT 'LOCAL',
                `syncStatus` TEXT NOT NULL DEFAULT 'LOCAL_ONLY',
                `retryCount` INTEGER NOT NULL DEFAULT 0,
                `lastError` TEXT NOT NULL DEFAULT '',
                `syncedAtEpochSec` INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_syncStatus` ON `scrobbles` (`syncStatus`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lastfm_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `actionType` TEXT NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `createdAtEpochSec` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lastfm_actions_createdAtEpochSec` ON `pending_lastfm_actions` (`createdAtEpochSec`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `lastfm_metadata_cache` (`cacheKey` TEXT NOT NULL PRIMARY KEY, `kind` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_kind` ON `lastfm_metadata_cache` (`kind`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_updatedAtMs` ON `lastfm_metadata_cache` (`updatedAtMs`)")
        sqlite.version = 7
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_7_8,
                ZephyrDatabase.MIGRATION_8_9,
                ZephyrDatabase.MIGRATION_9_10,
                ZephyrDatabase.MIGRATION_10_11,
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()

        val analysis = com.example.dj.model.DjTrackAnalysis(
            songUri = "content://song/dj1",
            bpm = 128.5f,
            firstBeatMs = 240L,
            beatGridMs = listOf(240L, 707L, 1174L),
            musicalKey = "8A Am",
            energyScore = 0.78f,
            waveformPeaks = floatArrayOf(0.2f, 0.9f, 0.5f),
            analyzedSampleRate = 48_000,
            durationMs = 210_000L,
            hotCues = listOf(com.example.dj.model.HotCuePoint(0, 12_000L, "Drop"))
        )
        roomDb.djDao().upsertTrackAnalysis(com.example.data.db.DjTrackAnalysisEntity.fromDomain(analysis))
        val restoredAn = roomDb.djDao().getTrackAnalysis("content://song/dj1")?.toDomain()!!
        assertEquals(128.5f, restoredAn.bpm, 0.01f)
        assertEquals(1, restoredAn.hotCues.size)
        assertEquals("Drop", restoredAn.hotCues[0].label)

        val project = com.example.dj.model.MixProject(
            name = "Club Session",
            tracks = listOf(
                com.example.dj.model.MixTimelineTrack(
                    id = "t1",
                    songUri = "content://song/dj1",
                    title = "Intro",
                    artist = "DJ Test",
                    durationMs = 180_000L,
                    bpm = 128.5f,
                    transitionType = com.example.dj.model.MixTransitionType.FILTER,
                    transitionCurve = com.example.dj.model.MixTransitionCurve.S_CURVE
                )
            )
        )
        val projectId = roomDb.djDao().upsertMixProject(com.example.data.db.MixProjectEntity.fromDomain(project))
        val loadedProject = roomDb.djDao().getMixProjectById(projectId)?.toDomain()!!
        assertEquals("Club Session", loadedProject.name)
        assertEquals(com.example.dj.model.MixTransitionType.FILTER, loadedProject.tracks.first().transitionType)

        val json = com.example.dj.model.MixProjectCodec.exportProjectJson(loadedProject)
        val reimported = com.example.dj.model.MixProjectCodec.importProjectJson(json)!!
        assertEquals("Club Session", reimported.name)
        assertEquals(1, reimported.tracks.size)

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `dj capability gating stays off by default even in experimental and dj terminal command respects it`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val engine: TerminalEngine = koin.get()
        val djEngine: com.example.dj.audio.DjAudioEngine = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(com.example.experience.ExperienceMode.EXPERIMENTAL)

            val snapBefore = capManager.getCurrentSnapshot()
            assertFalse(snapBefore.isEnabled(com.example.experience.CapabilityIds.LAB_DJ_MODE))
            assertFalse(snapBefore.isEnabled(com.example.experience.CapabilityIds.LAB_DJ_MIX_BUILDER))
            assertTrue(snapBefore.requiresWarning(com.example.experience.CapabilityIds.LAB_DJ_MODE))

            val blocked = engine.executeCommand("dj status")
            assertTrue(blocked.isError)
            assertTrue(blocked.message.contains("BETA"))

            // Activar solo modo DJ (sigue apagado mix builder)
            capManager.acknowledgeWarning(com.example.experience.CapabilityIds.LAB_DJ_MODE)
            capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.LAB_DJ_MODE, true)
            val allowedStatus = engine.executeCommand("dj crossfader 25")
            assertFalse(allowedStatus.isError)
            assertEquals(0.25f, djEngine.mixer.value.crossfader, 0.01f)

            val blockedAuto = engine.executeCommand("dj auto Mix1")
            assertTrue(blockedAuto.isError)
            assertTrue(blockedAuto.message.contains("INESTABLE"))

            // Verificación WAV 24-bit y 32-bit float headers
            val hdr24 = com.example.dj.audio.DjAudioFileWriter.buildWavHeader(1, 48_000, 2, 24, 960L)
            assertEquals("RIFF", String(hdr24, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(hdr24, 8, 4, Charsets.US_ASCII))
            val scratch = ByteArray(12)
            val written24 = com.example.dj.audio.DjAudioFileWriter.encodeStereoFloatTo24BitLe(floatArrayOf(0.5f, -0.5f, 0f, 1f), 2, scratch)
            assertEquals(12, written24)
        } finally {
            djEngine.setCrossfader(0.5f)
            capManager.resetForTesting()
        }
    }

    @Test
    fun `room migration 8 to 9 backfills saved lyrics quality and creates pending_lyrics_jobs`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_v8_v9.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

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
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL,
                `playCount` INTEGER NOT NULL DEFAULT 0, `lastPlayedAt` INTEGER NOT NULL DEFAULT 0,
                `totalPlayedMs` INTEGER NOT NULL DEFAULT 0, `composer` TEXT NOT NULL DEFAULT '',
                `fileHash` TEXT NOT NULL DEFAULT ''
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL DEFAULT '', `coverImagePath` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL)"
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
            "CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `scrobbles` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `songId` INTEGER NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `trackNumber` INTEGER NOT NULL,
                `durationSeconds` INTEGER NOT NULL,
                `playedAtEpochSec` INTEGER NOT NULL,
                `rating` TEXT NOT NULL,
                `albumArtist` TEXT NOT NULL DEFAULT '',
                `sourceType` TEXT NOT NULL DEFAULT 'LOCAL',
                `syncStatus` TEXT NOT NULL DEFAULT 'LOCAL_ONLY',
                `retryCount` INTEGER NOT NULL DEFAULT 0,
                `lastError` TEXT NOT NULL DEFAULT '',
                `syncedAtEpochSec` INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_syncStatus` ON `scrobbles` (`syncStatus`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lastfm_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `actionType` TEXT NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `createdAtEpochSec` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lastfm_actions_createdAtEpochSec` ON `pending_lastfm_actions` (`createdAtEpochSec`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `lastfm_metadata_cache` (`cacheKey` TEXT NOT NULL PRIMARY KEY, `kind` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_kind` ON `lastfm_metadata_cache` (`kind`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_updatedAtMs` ON `lastfm_metadata_cache` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `dj_track_analysis` (`songUri` TEXT NOT NULL PRIMARY KEY, `bpm` REAL NOT NULL, `firstBeatMs` INTEGER NOT NULL, `beatGridJson` TEXT NOT NULL, `musicalKey` TEXT NOT NULL, `energyScore` REAL NOT NULL, `waveformPeaksJson` TEXT NOT NULL, `hotCuesJson` TEXT NOT NULL, `analyzedSampleRate` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_bpm` ON `dj_track_analysis` (`bpm`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_updatedAtMs` ON `dj_track_analysis` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `mix_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `tracksJson` TEXT NOT NULL, `targetSampleRateHz` INTEGER NOT NULL, `exportFormatKey` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_mix_projects_updatedAtMs` ON `mix_projects` (`updatedAtMs`)")
        sqlite.execSQL(
            """
            INSERT INTO saved_lyrics (songUri, title, artist, album, durationMs, rawLrc, source, isSynced, hasWordTiming, hasTranslation, updatedAt)
            VALUES ('content://song/v8', 'V8 Track', 'Artist V8', 'Album V8', 180000, '[00:10.00]Linea V8', 'lrclib', 1, 0, 0, 1700000000)
            """.trimIndent()
        )
        sqlite.version = 8
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_8_9,
                ZephyrDatabase.MIGRATION_9_10,
                ZephyrDatabase.MIGRATION_10_11,
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()

        val saved = roomDb.savedLyricsDao().getBySongUri("content://song/v8")
        org.junit.Assert.assertNotNull(saved)
        assertEquals(2, saved!!.qualityRank)
        assertEquals("ONLINE", saved.activeVersion)
        assertEquals("[00:10.00]Linea V8", saved.onlineRawLrc)
        assertEquals(2, saved.onlineQualityRank)

        roomDb.pendingLyricsDao().upsert(
            com.example.data.db.PendingLyricsJobEntity(
                songUri = "content://song/v8",
                title = "V8 Track",
                artist = "Artist V8",
                reason = "AUTO_UPGRADE"
            )
        )
        assertEquals(1, roomDb.pendingLyricsDao().getAllSnapshot().size)
        roomDb.pendingLyricsDao().deleteBySongUri("content://song/v8")
        assertEquals(0, roomDb.pendingLyricsDao().getAllSnapshot().size)

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `onlineLyricsRepository enforces wifi gating offline retry queue capability gating and non destructive upgrade`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val capManager = com.example.experience.CapabilityManager(context)
        capManager.resetForTesting()

        val networkAllowed = java.util.concurrent.atomic.AtomicBoolean(false)
        val fakeProvider = object : com.example.lyrics.LyricsProvider {
            override val id = "fakeprov"
            override val displayName = "FakeProv"
            override suspend fun getBestMatch(query: com.example.lyrics.LyricsSearchQuery) =
                com.example.lyrics.LyricsProviderResult(
                    providerId = id,
                    providerName = displayName,
                    remoteId = 99L,
                    title = query.title,
                    artist = query.artist,
                    album = query.album,
                    durationSec = 200.0,
                    instrumental = false,
                    syncedLyrics = "[00:05.00]<00:05.00>Mejor <00:05.50>letra",
                    plainLyrics = "Mejor letra"
                )
            override suspend fun search(query: com.example.lyrics.LyricsSearchQuery) = listOfNotNull(getBestMatch(query))
        }

        val repo = com.example.data.repository.OnlineLyricsRepository(
            context = context,
            settingsRepository = settingsRepo,
            savedLyricsDao = db.savedLyricsDao(),
            pendingLyricsDao = db.pendingLyricsDao(),
            providers = listOf(fakeProvider),
            capabilityManager = capManager,
            networkAvailabilityChecker = { _ -> networkAllowed.get() },
            minRequestIntervalMs = 0L
        )

        val testSong = Song(
            id = 1L, uri = "content://lyrics/song1", fileName = "s1.flac", folderPath = "/m", folderUri = "u",
            title = "Song One", artist = "Artist One", album = "Alb", albumArtist = "Artist One",
            year = 2024, genre = "Pop", trackNumber = 1, discNumber = 1, durationMs = 200_000L, sizeBytes = 1000L,
            format = "FLAC", bitDepth = 16, sampleRate = 44_100, bitrateKbps = 900, channels = 2,
            lrcUri = null, isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L
        )

        try {
            // 1. Modo SIMPLE bloquea auto-letras aunque onlineLyricsMode sea AUTO_UPGRADE
            capManager.completeInitialSelection(com.example.experience.ExperienceMode.SIMPLE)
            settingsRepo.setOnlineLyricsSearchEnabled(true)
            settingsRepo.setOnlineLyricsMode(com.example.model.OnlineLyricsMode.AUTO_UPGRADE)
            settingsRepo.setOnlineLyricsWifiOnly(true)
            assertFalse(repo.isAutoLyricsAllowed())

            // 2. Modo ADVANCED habilita auto-letras y cola offline cuando Wi-Fi no está disponible
            capManager.completeInitialSelection(com.example.experience.ExperienceMode.ADVANCED)
            assertTrue(repo.isAutoLyricsAllowed())

            var blockedThrown = false
            try {
                repo.searchCandidates("Song One", "Artist One")
            } catch (_: com.example.data.repository.OnlineLyricsNetworkBlockedException) {
                blockedThrown = true
            }
            assertTrue(blockedThrown)

            // Sembrar letra inferior (LINE_BY_LINE) y encolar trabajo pendiente por falta de Wi-Fi
            db.savedLyricsDao().upsert(
                com.example.data.db.SavedLyricsEntity(
                    songUri = testSong.uri,
                    title = testSong.title,
                    artist = testSong.artist,
                    rawLrc = "[00:05.00]Solo linea previa",
                    source = "local",
                    isSynced = true,
                    hasWordTiming = false,
                    qualityRank = com.example.model.LyricsQualityType.LINE_BY_LINE.rank
                )
            )
            repo.enqueuePendingJob(testSong, reason = "AUTO_UPGRADE", error = "Sin Wi-Fi")
            assertEquals(1, db.pendingLyricsDao().getAllSnapshot().size)

            // No debe drenar mientras no haya red
            assertEquals(0, repo.processPendingQueue())
            assertEquals(1, db.pendingLyricsDao().getAllSnapshot().size)

            // Al reconectar Wi-Fi, drena cola y actualiza de forma no destructiva preservando previousRawLrc
            networkAllowed.set(true)
            val resolvedCount = repo.processPendingQueue()
            assertEquals(1, resolvedCount)
            assertEquals(0, db.pendingLyricsDao().getAllSnapshot().size)

            val upgraded = db.savedLyricsDao().getBySongUri(testSong.uri)!!
            assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD.rank, upgraded.qualityRank)
            assertEquals("[00:05.00]Solo linea previa", upgraded.previousRawLrc)
            assertEquals("local", upgraded.previousSource)

            // Nunca degrada de WORD_BY_WORD a LINE_BY_LINE si onlyIfUpgrade = true
            val downgraded = repo.applyCandidateToSong(
                song = testSong,
                candidate = com.example.data.repository.LrclibLyricsCandidate(
                    id = 200L, trackName = testSong.title, artistName = testSong.artist,
                    albumName = "", durationSeconds = 200, instrumental = false,
                    syncedLyrics = "[00:05.00]Peor linea", plainLyrics = null
                ),
                onlyIfUpgrade = true
            )
            assertEquals(null, downgraded)

            // Bulk upgrade omite canciones que ya son WORD_BY_WORD
            repo.startBulkUpgrade(listOf(testSong))
            var attempts = 0
            while (!repo.bulkProgress.value.finished && attempts < 80) {
                kotlinx.coroutines.delay(25L)
                attempts++
            }
            assertTrue(repo.bulkProgress.value.finished)
            assertEquals(1, repo.bulkProgress.value.skipped)
            assertEquals(0, repo.bulkProgress.value.upgraded)
        } finally {
            capManager.resetForTesting()
            db.close()
        }
    }

    @Test
    fun `libraryRepository respects PREFER_LOCAL and switches between Local Online and Original versions`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val scanner = com.example.data.scanner.LibraryScanner(context, db.songDao(), db.folderDao())
        val tagEditor = AudioTagEditor(context)
        val localLrcFile = File(context.cacheDir, "local_pref_test.lrc").apply {
            writeText("[00:02.00]Letra local de linea", Charsets.UTF_8)
        }
        val song = Song(
            id = 5L, uri = "content://song/localpref", fileName = "localpref.flac", folderPath = "/m", folderUri = "u",
            title = "Local Pref", artist = "Artist LP", album = "Album LP", albumArtist = "Artist LP",
            year = 2024, genre = "Rock", trackNumber = 1, discNumber = 1, durationMs = 180_000L, sizeBytes = 1000L,
            format = "FLAC", bitDepth = 16, sampleRate = 44_100, bitrateKbps = 900, channels = 2,
            lrcUri = android.net.Uri.fromFile(localLrcFile).toString(),
            isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L
        )
        val repo = com.example.data.repository.LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = tagEditor,
            savedLyricsDao = db.savedLyricsDao(),
            settingsRepository = settingsRepo
        )

        // Guardar en Room una versión online WORD_BY_WORD más una versión previa Original
        db.savedLyricsDao().upsert(
            com.example.data.db.SavedLyricsEntity(
                songUri = song.uri,
                title = song.title,
                artist = song.artist,
                rawLrc = "[00:02.00]<00:02.00>Online <00:02.50>palabra",
                source = "lrclib",
                isSynced = true,
                hasWordTiming = true,
                qualityRank = 3,
                activeVersion = "ONLINE",
                previousRawLrc = "Texto original previo",
                previousSource = "manual",
                previousQualityRank = 1,
                onlineRawLrc = "[00:02.00]<00:02.00>Online <00:02.50>palabra",
                onlineSource = "lrclib",
                onlineQualityRank = 3
            )
        )

        // PREFER_LOCAL debe elegir la letra .lrc local incluso si la online tiene mayor calidad
        settingsRepo.setOnlineLyricsMode(com.example.model.OnlineLyricsMode.PREFER_LOCAL)
        val localPreferred = repo.resolveLyricsForSong(song, triggerBackgroundAuto = false)
        assertEquals(com.example.model.LyricsVersionChoice.LOCAL, localPreferred.activeVersion)
        assertEquals("local", localPreferred.sourceLabel)
        assertTrue(localPreferred.availableVersions.containsAll(setOf(
            com.example.model.LyricsVersionChoice.LOCAL,
            com.example.model.LyricsVersionChoice.ONLINE,
            com.example.model.LyricsVersionChoice.ORIGINAL
        )))

        // El usuario puede cambiar explícitamente a ONLINE y luego a ORIGINAL
        val switchedOnline = repo.switchLyricsVersion(song, com.example.model.LyricsVersionChoice.ONLINE)
        assertEquals(com.example.model.LyricsVersionChoice.ONLINE, switchedOnline.activeVersion)
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, switchedOnline.qualityType)

        val switchedOriginal = repo.switchLyricsVersion(song, com.example.model.LyricsVersionChoice.ORIGINAL)
        assertEquals(com.example.model.LyricsVersionChoice.ORIGINAL, switchedOriginal.activeVersion)
        assertEquals("Texto original previo", switchedOriginal.rawText)

        localLrcFile.delete()
        db.close()
    }

    @Test
    fun `terminal lyrics online and panel commands work and backup preserves lyrics settings`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(com.example.experience.ExperienceMode.ADVANCED)

            val panelRes = engine.executeCommand("lyrics panel full")
            assertFalse(panelRes.isError)
            assertEquals(com.example.model.LyricsPanelSize.FULL, settingsRepo.getCurrentSettings().lyrics.panelSize)

            val onlineModeRes = engine.executeCommand("lyrics online auto-upgrade")
            assertFalse(onlineModeRes.isError)
            assertTrue(settingsRepo.getCurrentSettings().onlineLyricsSearchEnabled)
            assertEquals(com.example.model.OnlineLyricsMode.AUTO_UPGRADE, settingsRepo.getCurrentSettings().onlineLyricsMode)

            val wifiRes = engine.executeCommand("lyrics online wifi on")
            assertFalse(wifiRes.isError)
            assertTrue(settingsRepo.getCurrentSettings().onlineLyricsWifiOnly)

            val exportedJson = backupManager.exportBackupJson()
            settingsRepo.setLyricsPanelSize(com.example.model.LyricsPanelSize.HALF)
            settingsRepo.setOnlineLyricsMode(com.example.model.OnlineLyricsMode.MANUAL)
            settingsRepo.setOnlineLyricsWifiOnly(false)

            val report = backupManager.importBackupJson(exportedJson)
            assertTrue(report.success)
            val restored = settingsRepo.getCurrentSettings()
            assertEquals(com.example.model.LyricsPanelSize.FULL, restored.lyrics.panelSize)
            assertEquals(com.example.model.OnlineLyricsMode.AUTO_UPGRADE, restored.onlineLyricsMode)
            assertTrue(restored.onlineLyricsWifiOnly)
        } finally {
            capManager.resetForTesting()
        }
    }

    @Test
    fun `migration v9 to v10 creates hidden_songs table and preserves existing songs`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("test_v9_v10_migration.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val sqlite = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `songs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, `fileName` TEXT NOT NULL,
                `folderPath` TEXT NOT NULL, `folderUri` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `year` INTEGER NOT NULL, `genre` TEXT NOT NULL,
                `composer` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `format` TEXT NOT NULL,
                `bitDepth` INTEGER NOT NULL, `sampleRate` INTEGER NOT NULL, `bitrateKbps` INTEGER NOT NULL,
                `channels` INTEGER NOT NULL, `lrcUri` TEXT, `isSingle` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL,
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL, `playCount` INTEGER NOT NULL DEFAULT 0,
                `lastPlayedAt` INTEGER NOT NULL DEFAULT 0, `totalPlayedMs` INTEGER NOT NULL DEFAULT 0, `fileHash` TEXT NOT NULL DEFAULT ''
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL DEFAULT '', `coverImagePath` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL)"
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
            "CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `scrobbles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `title` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `playedAtEpochSec` INTEGER NOT NULL, `rating` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL, `syncedAtEpochSec` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_syncStatus` ON `scrobbles` (`syncStatus`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `qualityRank` INTEGER NOT NULL, `activeVersion` TEXT NOT NULL, `previousRawLrc` TEXT NOT NULL, `previousSource` TEXT NOT NULL, `previousQualityRank` INTEGER NOT NULL, `onlineRawLrc` TEXT NOT NULL, `onlineSource` TEXT NOT NULL, `onlineQualityRank` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lyrics_jobs` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `reason` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `lastAttemptAtMs` INTEGER NOT NULL, `nextRetryAtMs` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lyrics_jobs_nextRetryAtMs` ON `pending_lyrics_jobs` (`nextRetryAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lastfm_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `actionType` TEXT NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `createdAtEpochSec` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lastfm_actions_createdAtEpochSec` ON `pending_lastfm_actions` (`createdAtEpochSec`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `lastfm_metadata_cache` (`cacheKey` TEXT NOT NULL PRIMARY KEY, `kind` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_kind` ON `lastfm_metadata_cache` (`kind`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_updatedAtMs` ON `lastfm_metadata_cache` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `dj_track_analysis` (`songUri` TEXT NOT NULL PRIMARY KEY, `bpm` REAL NOT NULL, `firstBeatMs` INTEGER NOT NULL, `beatGridJson` TEXT NOT NULL, `musicalKey` TEXT NOT NULL, `energyScore` REAL NOT NULL, `waveformPeaksJson` TEXT NOT NULL, `hotCuesJson` TEXT NOT NULL, `analyzedSampleRate` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_bpm` ON `dj_track_analysis` (`bpm`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_updatedAtMs` ON `dj_track_analysis` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `mix_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `tracksJson` TEXT NOT NULL, `targetSampleRateHz` INTEGER NOT NULL, `exportFormatKey` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_mix_projects_updatedAtMs` ON `mix_projects` (`updatedAtMs`)")
        sqlite.execSQL(
            """
            INSERT INTO songs (uri, fileName, folderPath, folderUri, title, artist, album, albumArtist, year, genre, composer, trackNumber, discNumber, durationMs, sizeBytes, format, bitDepth, sampleRate, bitrateKbps, channels, lrcUri, isSingle, isFavorite, dateAdded, dateModified, playCount, lastPlayedAt, totalPlayedMs, fileHash)
            VALUES ('content://song/v9', 'v9track.flac', '/Music', 'tree://music', 'V9 Song', 'Artist V9', 'Album V9', 'Artist V9', 2023, 'Electronic', '', 1, 1, 210000, 12000000, 'FLAC', 24, 96000, 2200, 2, NULL, 0, 1, 1000, 1000, 3, 2000, 500000, 'hash9')
            """.trimIndent()
        )
        sqlite.version = 9
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_9_10,
                ZephyrDatabase.MIGRATION_10_11,
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()

        val songs = roomDb.songDao().getAllSongsSnapshot()
        assertEquals(1, songs.size)
        assertEquals("V9 Song", songs[0].title)
        assertEquals(0, roomDb.hiddenSongDao().getAllSnapshot().size)

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `hideSongs and restoreHiddenSongs preserve playlists history stats and never delete audio files`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val scanner = com.example.data.scanner.LibraryScanner(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            hiddenSongDao = db.hiddenSongDao()
        )
        val repo = com.example.data.repository.LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = com.example.data.scanner.AudioTagEditor(context),
            scrobbleDao = db.scrobbleDao(),
            savedLyricsDao = db.savedLyricsDao(),
            settingsRepository = settingsRepo,
            hiddenSongDao = db.hiddenSongDao(),
            eqPresetDao = db.eqPresetDao(),
            pendingLyricsDao = db.pendingLyricsDao()
        )

        val audioFile = File(context.filesDir, "hidden_test_track.flac").apply {
            writeBytes(byteArrayOf(0x66, 0x4C, 0x61, 0x43))
        }
        val audioUri = android.net.Uri.fromFile(audioFile).toString()

        db.folderDao().upsertFolder(
            com.example.data.db.FolderEntity(
                treeUri = "tree://local",
                displayName = "Local",
                songCount = 1,
                lastScannedAt = 1000L
            )
        )
        val insertedId = db.songDao().upsertSong(
            com.example.data.db.SongEntity(
                uri = audioUri,
                fileName = audioFile.name,
                folderPath = audioFile.parentFile?.absolutePath ?: "",
                folderUri = "tree://local",
                title = "Hidden Gem",
                artist = "Zephyr Artist",
                album = "Midnight LP",
                albumArtist = "Zephyr Artist",
                year = 2024,
                genre = "Ambient",
                trackNumber = 2,
                discNumber = 1,
                durationMs = 240_000L,
                sizeBytes = 4L,
                format = "FLAC",
                bitDepth = 24,
                sampleRate = 96_000,
                bitrateKbps = 2400,
                channels = 2,
                isFavorite = true,
                playCount = 7,
                lastPlayedAt = 99_999L,
                totalPlayedMs = 480_000L
            )
        )
        val playlistId = repo.createPlaylist("Chill")
        repo.addSongToPlaylist(playlistId, insertedId)
        db.playbackHistoryDao().insertHistory(
            com.example.data.db.PlaybackHistoryEntity(songId = insertedId, playedAt = 99_999L, listenedMs = 120_000L)
        )

        val activeSong = repo.getAllSongsSnapshot().first()
        val snapshots = repo.hideSongs(listOf(activeSong))
        assertEquals(1, snapshots.size)
        assertTrue("El archivo de audio físico NO debe borrarse al ocultar", audioFile.exists())
        assertTrue(repo.getAllSongsSnapshot().isEmpty())
        assertEquals(1, repo.getHiddenSongsSnapshot().size)
        assertEquals(0, repo.getPlaylistSongsSnapshot(playlistId).size)

        val restored = repo.restoreHiddenSongs(snapshots.map { it.id })
        assertEquals(1, restored.size)
        assertTrue(repo.getHiddenSongsSnapshot().isEmpty())
        val activeAfter = repo.getAllSongsSnapshot().first()
        assertEquals("Hidden Gem", activeAfter.title)
        assertEquals(7, activeAfter.playCount)
        assertTrue(activeAfter.isFavorite)
        assertEquals(1, repo.getPlaylistSongsSnapshot(playlistId).size)
        assertEquals(1, db.playbackHistoryDao().getHistoryForSong(activeAfter.id).size)

        audioFile.delete()
        db.close()
    }

    @Test
    fun `deleteSongFiles deletes file and optional lrc cleans all db metadata and offers hide fallback when deletion fails`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val scanner = com.example.data.scanner.LibraryScanner(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            hiddenSongDao = db.hiddenSongDao()
        )
        val repo = com.example.data.repository.LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = com.example.data.scanner.AudioTagEditor(context),
            scrobbleDao = db.scrobbleDao(),
            savedLyricsDao = db.savedLyricsDao(),
            settingsRepository = settingsRepo,
            hiddenSongDao = db.hiddenSongDao(),
            eqPresetDao = db.eqPresetDao(),
            pendingLyricsDao = db.pendingLyricsDao()
        )

        val audioFile = File(context.filesDir, "delete_me_song.flac").apply {
            writeBytes(byteArrayOf(0x66, 0x4C, 0x61, 0x43))
        }
        val lrcFile = File(context.filesDir, "delete_me_song.lrc").apply {
            writeText("[00:01.00]Line 1")
        }
        val audioUri = android.net.Uri.fromFile(audioFile).toString()
        val lrcUri = android.net.Uri.fromFile(lrcFile).toString()

        val songId = db.songDao().upsertSong(
            com.example.data.db.SongEntity(
                uri = audioUri,
                fileName = audioFile.name,
                folderPath = context.filesDir.absolutePath,
                folderUri = "tree://local",
                title = "Delete Me",
                artist = "Artist D",
                album = "Album D",
                albumArtist = "Artist D",
                year = 2024,
                genre = "Rock",
                trackNumber = 1,
                discNumber = 1,
                durationMs = 180_000L,
                sizeBytes = 4L,
                format = "FLAC",
                bitDepth = 16,
                sampleRate = 44_100,
                bitrateKbps = 900,
                channels = 2,
                lrcUri = lrcUri
            )
        )
        val playlistId = repo.createPlaylist("To Clean")
        repo.addSongToPlaylist(playlistId, songId)
        db.playbackHistoryDao().insertHistory(
            com.example.data.db.PlaybackHistoryEntity(songId = songId, playedAt = 5000L, listenedMs = 30_000L)
        )
        db.savedLyricsDao().upsert(
            com.example.data.db.SavedLyricsEntity(
                songUri = audioUri,
                title = "Delete Me",
                artist = "Artist D",
                rawLrc = "[00:01.00]Line 1"
            )
        )
        db.pendingLyricsDao().upsert(
            com.example.data.db.PendingLyricsJobEntity(
                songUri = audioUri,
                title = "Delete Me",
                artist = "Artist D"
            )
        )
        db.eqPresetDao().setAssignment(com.example.data.db.EqAssignmentEntity("song:$audioUri", "Rock"))

        val unremovableSongId = db.songDao().upsertSong(
            com.example.data.db.SongEntity(
                uri = "content://com.example.unremovable/document/999",
                fileName = "protected.flac",
                folderPath = "/Protected",
                folderUri = "content://com.example.unremovable/tree/1",
                title = "Protected Track",
                artist = "Artist P",
                album = "Album P",
                albumArtist = "Artist P",
                year = 2024,
                genre = "Jazz",
                trackNumber = 1,
                discNumber = 1,
                durationMs = 150_000L,
                sizeBytes = 100L,
                format = "FLAC",
                bitDepth = 24,
                sampleRate = 48_000,
                bitrateKbps = 1500,
                channels = 2
            )
        )

        val songs = repo.getSongsByIds(listOf(songId, unremovableSongId))
        val batch = repo.deleteSongFiles(
            targets = songs.map { com.example.data.repository.AudioDeleteTarget(it) },
            deleteCompanionLrc = true
        )

        assertEquals(2, batch.totalCount)
        assertEquals(1, batch.deletedCount)
        assertEquals(1, batch.failedCount)
        assertFalse(audioFile.exists())
        assertFalse(lrcFile.exists())
        assertEquals(0, repo.getPlaylistSongsSnapshot(playlistId).size)
        assertEquals(0, db.playbackHistoryDao().getHistoryForSong(songId).size)
        org.junit.Assert.assertNull(db.savedLyricsDao().getBySongUri(audioUri))
        assertTrue(db.pendingLyricsDao().getAllSnapshot().none { it.songUri == audioUri })
        org.junit.Assert.assertNull(db.eqPresetDao().getAssignedPresetName("song:$audioUri"))

        val failedRes = batch.results.first { !it.deleted }
        assertTrue(failedRes.canOfferHideFallback)
        assertEquals(1, repo.getAllSongsSnapshot().size)

        db.close()
    }

    @Test
    fun `terminal song hide delete and hidden list restore clear commands and script sandbox checks work`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val db: ZephyrDatabase = koin.get()
        val repo: com.example.data.repository.LibraryRepository = koin.get()

        val tempAudio = File(context.filesDir, "terminal_delete_song.flac").apply {
            writeBytes(byteArrayOf(0x66, 0x4C, 0x61, 0x43))
        }
        val tempLrc = File(context.filesDir, "terminal_delete_song.lrc").apply {
            writeText("[00:02.00]Terminal Lyrics")
        }
        val tempUri = android.net.Uri.fromFile(tempAudio).toString()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(com.example.experience.ExperienceMode.EXPERIMENTAL)

            val songId = db.songDao().upsertSong(
                com.example.data.db.SongEntity(
                    uri = tempUri,
                    fileName = tempAudio.name,
                    folderPath = context.filesDir.absolutePath,
                    folderUri = "tree://terminal",
                    title = "Terminal Track",
                    artist = "Terminal Artist",
                    album = "Terminal Album",
                    albumArtist = "Terminal Artist",
                    year = 2025,
                    genre = "Synth",
                    trackNumber = 1,
                    discNumber = 1,
                    durationMs = 190_000L,
                    sizeBytes = 4L,
                    format = "FLAC",
                    bitDepth = 24,
                    sampleRate = 48_000,
                    bitrateKbps = 1800,
                    channels = 2,
                    lrcUri = android.net.Uri.fromFile(tempLrc).toString()
                )
            )

            // 1. Ocultar vía terminal
            val hideRes = engine.executeCommand("song hide $songId")
            assertFalse(hideRes.isError)
            assertTrue(tempAudio.exists())
            assertTrue(repo.getHiddenSongsSnapshot().any { it.uri == tempUri })

            val listRes = engine.executeCommand("hidden list")
            assertFalse(listRes.isError)
            assertTrue(listRes.message.contains("Terminal Track"))

            // 2. Restaurar vía terminal
            val restoreRes = engine.executeCommand("hidden restore \"$tempUri\"")
            assertFalse(restoreRes.isError)
            assertTrue(repo.getHiddenSongsSnapshot().none { it.uri == tempUri })
            assertTrue(repo.getAllSongsSnapshot().any { it.uri == tempUri })

            // 3. Eliminar sin --confirm no borra el archivo
            val warnRes = engine.executeCommand("song delete \"Terminal Track\"")
            assertFalse(warnRes.isError)
            assertTrue(warnRes.message.contains("--confirm"))
            assertTrue(tempAudio.exists())
            assertTrue(tempLrc.exists())

            // 4. Eliminar con --confirm y --keep-lrc conserva el .lrc
            val deleteRes = engine.executeCommand("song delete \"Terminal Track\" --confirm --keep-lrc")
            assertFalse(deleteRes.isError)
            assertFalse(tempAudio.exists())
            assertTrue(tempLrc.exists())
            assertTrue(repo.getAllSongsSnapshot().none { it.uri == tempUri })

            // 5. Detección de operación sensible en .zx
            val sandbox = engine.analyzeScriptContent("song delete \"algo\" --confirm\nhidden clear")
            assertEquals(2, sandbox.sensitiveOperations.size)
            assertEquals(com.example.terminal.SensitiveOpRisk.HIGH, sandbox.sensitiveOperations[0].risk)
            assertEquals(com.example.terminal.SensitiveOpRisk.MEDIUM, sandbox.sensitiveOperations[1].risk)
        } finally {
            db.songDao().deleteAllSongsInFolder("tree://terminal")
            db.hiddenSongDao().deleteByUri(tempUri)
            tempAudio.delete()
            tempLrc.delete()
            capManager.resetForTesting()
        }
    }

    @Test
    fun `audioHeaderParser sniffs content regardless of extension and flags unsupported formats`() {
        // 1. FLAC 24/96 nombrado incorrectamente como .mp3
        val flacBytes = buildFlacHeaderBytes(sampleRate = 96_000, channels = 2, bitsPerSample = 24, totalSamples = 96_000L * 10L)
        val wrongExtFlac = com.example.data.scanner.AudioHeaderParser.parseFromBytes(
            bytes = flacBytes,
            fileName = "renamed_hires.mp3",
            sizeBytes = 5_000_000L
        )
        assertEquals("FLAC", wrongExtFlac.format)
        assertEquals("FLAC", wrongExtFlac.containerFormat)
        assertEquals("FLAC", wrongExtFlac.codecName)
        assertEquals(96_000, wrongExtFlac.sampleRate)
        assertEquals(24, wrongExtFlac.bitDepth)
        assertTrue(wrongExtFlac.isPlayable)

        // 2. OGG Opus nombrado como .m4a
        val opusBytes = buildOggOpusHeaderBytes(sampleRate = 48_000, channels = 2)
        val wrongExtOpus = com.example.data.scanner.AudioHeaderParser.parseFromBytes(
            bytes = opusBytes,
            fileName = "misnamed_opus.m4a",
            sizeBytes = 1_200_000L
        )
        assertEquals("OPUS", wrongExtOpus.format)
        assertEquals("OGG", wrongExtOpus.containerFormat)
        assertEquals("Opus", wrongExtOpus.codecName)
        assertTrue(wrongExtOpus.isPlayable)

        // 3. WAV IEEE Float 32-bit / 192 kHz
        val wavFloat = buildWavHeaderBytes(formatTag = 3, channels = 2, sampleRate = 192_000, bitsPerSample = 32, dataSize = 192_000 * 8)
        val parsedWav = com.example.data.scanner.AudioHeaderParser.parseFromBytes(wavFloat, "master.wav", wavFloat.size.toLong())
        assertEquals("WAV", parsedWav.format)
        assertEquals("IEEE Float 32-bit", parsedWav.codecName)
        assertEquals(32, parsedWav.bitDepth)
        assertEquals(192_000, parsedWav.sampleRate)
        assertTrue(parsedWav.isPlayable)

        // 4. AIFF 24-bit / 96 kHz
        val aiffBytes = buildAiffPcmBytes(channels = 2, bitsPerSample = 24, sampleRate = 96_000.0, frames = 48_000, compression = null)
        val parsedAiff = com.example.data.scanner.AudioHeaderParser.parseFromBytes(aiffBytes, "studio.aiff", aiffBytes.size.toLong())
        assertEquals("AIFF", parsedAiff.format)
        assertEquals(24, parsedAiff.bitDepth)
        assertEquals(96_000, parsedAiff.sampleRate)
        assertTrue(parsedAiff.isPlayable)

        // 5. MP4 ALAC (stsd -> alac)
        val m4aAlac = buildM4aAlacBytes()
        val parsedAlac = com.example.data.scanner.AudioHeaderParser.parseFromBytes(m4aAlac, "lossless.m4a", 3_000_000L)
        assertEquals("ALAC", parsedAlac.format)
        assertEquals("M4A", parsedAlac.containerFormat)
        assertEquals("ALAC", parsedAlac.codecName)
        assertTrue(parsedAlac.isPlayable)

        // 6. Matroska / MKA (EBML + matroska + A_OPUS)
        val mkaBytes = buildMkaOpusBytes()
        val parsedMka = com.example.data.scanner.AudioHeaderParser.parseFromBytes(mkaBytes, "track.mka", 1_000_000L)
        assertEquals("MKA", parsedMka.containerFormat)
        assertEquals("Opus", parsedMka.codecName)
        assertTrue(parsedMka.isPlayable)

        // 7. AC-3 frame de sincronización (0B 77)
        val ac3Bytes = byteArrayOf(0x0B, 0x77, 0x00, 0x00, 0x10, 0x40, 0x20, 0x00, 0x00, 0x00, 0x00, 0x00)
        val parsedAc3 = com.example.data.scanner.AudioHeaderParser.parseFromBytes(ac3Bytes, "surround.ac3", 2_000_000L)
        assertEquals("AC3", parsedAc3.format)
        assertEquals("AC-3", parsedAc3.codecName)
        assertTrue(parsedAc3.isPlayable)

        // 8. Formatos no viables marcados sin bloquear
        val apeBytes = "MAC \u0097\u000F\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray(Charsets.ISO_8859_1)
        val parsedApe = com.example.data.scanner.AudioHeaderParser.parseFromBytes(apeBytes, "monkey.ape", 4_000_000L)
        assertFalse(parsedApe.isPlayable)
        assertEquals("APE", parsedApe.format)
        assertTrue(!parsedApe.unsupportedReason.isNullOrBlank())

        val wvBytes = "wvpk\u0020\u0000\u0000\u0000\u0010\u0004\u0000\u0000".toByteArray(Charsets.ISO_8859_1)
        val parsedWv = com.example.data.scanner.AudioHeaderParser.parseFromBytes(wvBytes, "pack.wv", 4_000_000L)
        assertFalse(parsedWv.isPlayable)
        assertEquals("WV", parsedWv.format)

        val ttaBytes = "TTA1\u0001\u0000\u0002\u0000\u0010\u0000\u0044\u00AC".toByteArray(Charsets.ISO_8859_1)
        val parsedTta = com.example.data.scanner.AudioHeaderParser.parseFromBytes(ttaBytes, "true.tta", 4_000_000L)
        assertFalse(parsedTta.isPlayable)
        assertEquals("TTA", parsedTta.format)

        val wmaBytes = byteArrayOf(
            0x30, 0x26, 0xB2.toByte(), 0x75, 0x8E.toByte(), 0x66, 0xCF.toByte(), 0x11,
            0xA6.toByte(), 0xD9.toByte(), 0x00, 0xAA.toByte(), 0x00, 0x62, 0xCE.toByte(), 0x6C
        )
        val parsedWma = com.example.data.scanner.AudioHeaderParser.parseFromBytes(wmaBytes, "old.wma", 4_000_000L)
        assertFalse(parsedWma.isPlayable)
        assertEquals("WMA", parsedWma.format)

        val midiBytes = "MThd\u0000\u0000\u0000\u0006\u0000\u0001\u0000\u0004\u0001\u00E0".toByteArray(Charsets.ISO_8859_1)
        val parsedMidi = com.example.data.scanner.AudioHeaderParser.parseFromBytes(midiBytes, "synth.mid", 25_000L)
        assertFalse(parsedMidi.isPlayable)
        assertEquals("MIDI", parsedMidi.format)

        val dtsRawBytes = byteArrayOf(0x7F, 0xFE.toByte(), 0x80.toByte(), 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val parsedDts = com.example.data.scanner.AudioHeaderParser.parseFromBytes(dtsRawBytes, "raw.dts", 3_000_000L)
        assertFalse(parsedDts.isPlayable)
        assertEquals("DTS", parsedDts.format)

        val aifcUlaw = buildAiffPcmBytes(channels = 2, bitsPerSample = 16, sampleRate = 44_100.0, frames = 1000, compression = "ulaw")
        val parsedAifc = com.example.data.scanner.AudioHeaderParser.parseFromBytes(aifcUlaw, "comp.aifc", aifcUlaw.size.toLong())
        assertFalse(parsedAifc.isPlayable)

        val dffDst = buildDffBytes(channels = 2, dsdSampleRate = 2_822_400, compression = "DST ", dsdBytesPerChannel = 64)
        val parsedDffDst = com.example.data.scanner.AudioHeaderParser.parseFromBytes(dffDst, "sacd_dst.dff", dffDst.size.toLong())
        assertFalse(parsedDffDst.isPlayable)
        assertTrue(parsedDffDst.codecName.contains("DST"))
    }

    @Test
    fun `replayGain parser reads Vorbis REPLAYGAIN and Opus R128 gains`() {
        val opusWithR128 = ("OggS".toByteArray() + "OpusHead".toByteArray() + "OpusTags".toByteArray() +
            "R128_TRACK_GAIN=-512\u0000R128_ALBUM_GAIN=-768\u0000".toByteArray())
        val rgOpus = com.example.data.scanner.AudioHeaderParser.parseReplayGainFromBytes(opusWithR128, "opus")
        // RFC 7845 R128 (-23 LUFS) -> ReplayGain (-18 LUFS): (-512/256)+5 = +3.0 dB, (-768/256)+5 = +2.0 dB
        assertEquals(3.0f, rgOpus.trackGainDb ?: 0f, 0.01f)
        assertEquals(2.0f, rgOpus.albumGainDb ?: 0f, 0.01f)

        val flacWithRg = ("fLaC".toByteArray() +
            "REPLAYGAIN_TRACK_GAIN=-4.25 dB\u0000REPLAYGAIN_TRACK_PEAK=0.9812\u0000".toByteArray())
        val rgFlac = com.example.data.scanner.AudioHeaderParser.parseReplayGainFromBytes(flacWithRg, "flac")
        assertEquals(-4.25f, rgFlac.trackGainDb ?: 0f, 0.01f)
        assertEquals(0.9812f, rgFlac.trackPeak ?: 0f, 0.001f)
    }

    @Test
    fun `dsdAwareDataSource bridges DSF DFF and AIFF variants into valid WAV streams`() {
        // 1. DSF -> IEEE Float WAV
        val dsf = buildDsfBytes(channels = 2, dsdSampleRate = 2_822_400)
        val dsfWav = com.example.audio.DsdAwareDataSource.decodeDsfBytes(dsf)
        org.junit.Assert.assertNotNull(dsfWav)
        assertEquals("RIFF", String(dsfWav!!, 0, 4))
        val dsfHdr = ByteBuffer.wrap(dsfWav, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(3, dsfHdr.getShort(20).toInt())
        assertEquals(88_200, dsfHdr.getInt(24))

        // 2. DFF sin compresión DST -> IEEE Float WAV
        val dff = buildDffBytes(channels = 2, dsdSampleRate = 2_822_400, compression = "DSD ", dsdBytesPerChannel = 16)
        val dffWav = com.example.audio.DsdAwareDataSource.decodeDffBytes(dff)
        org.junit.Assert.assertNotNull(dffWav)
        val dffHdr = ByteBuffer.wrap(dffWav!!, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(3, dffHdr.getShort(20).toInt())
        assertEquals(88_200, dffHdr.getInt(24))

        // DFF DST debe devolver null
        val dffDst = buildDffBytes(channels = 2, dsdSampleRate = 2_822_400, compression = "DST ", dsdBytesPerChannel = 16)
        org.junit.Assert.assertNull(com.example.audio.DsdAwareDataSource.decodeDffBytes(dffDst))

        // 3. AIFF Big-Endian 16-bit -> WAV PCM 16-bit LE
        val aiffBe16 = buildAiffPcmBytes(channels = 1, bitsPerSample = 16, sampleRate = 48_000.0, frames = 2, compression = null)
        val wavFromAiff = com.example.audio.DsdAwareDataSource.decodeAiffBytes(aiffBe16)
        org.junit.Assert.assertNotNull(wavFromAiff)
        val aiffHdr = ByteBuffer.wrap(wavFromAiff!!, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, aiffHdr.getShort(20).toInt())
        assertEquals(48_000, aiffHdr.getInt(24))
        assertEquals(16, aiffHdr.getShort(34).toInt())
        assertEquals(0x34.toByte(), wavFromAiff[44])
        assertEquals(0x12.toByte(), wavFromAiff[45])

        // 4. AIFC Float 32-bit (fl32 BE) -> WAV IEEE Float LE
        val aifcFloat = buildAiffPcmBytes(channels = 1, bitsPerSample = 32, sampleRate = 96_000.0, frames = 1, compression = "fl32")
        val wavFromFloat = com.example.audio.DsdAwareDataSource.decodeAiffBytes(aifcFloat)
        org.junit.Assert.assertNotNull(wavFromFloat)
        val fltHdr = ByteBuffer.wrap(wavFromFloat!!, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(3, fltHdr.getShort(20).toInt())
        assertEquals(96_000, fltHdr.getInt(24))
        assertEquals(0.5f, ByteBuffer.wrap(wavFromFloat, 44, 4).order(ByteOrder.LITTLE_ENDIAN).float, 0.0001f)
    }

    @Test
    fun `embedded artwork fallback extracts FLAC PICTURE block`() {
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09)
        val picBlock = ByteArrayOutputStream().apply {
            val mime = "image/png".toByteArray(Charsets.US_ASCII)
            val bb = ByteBuffer.allocate(32 + mime.size + fakePng.size).order(ByteOrder.BIG_ENDIAN)
            bb.putInt(3)
            bb.putInt(mime.size)
            bb.put(mime)
            bb.putInt(0)
            bb.putInt(0)
            bb.putInt(0)
            bb.putInt(24)
            bb.putInt(0)
            bb.putInt(fakePng.size)
            bb.put(fakePng)
            write(bb.array())
        }.toByteArray()
        val flacWithArt = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.US_ASCII))
            write(0x86)
            write((picBlock.size ushr 16) and 0xFF)
            write((picBlock.size ushr 8) and 0xFF)
            write(picBlock.size and 0xFF)
            write(picBlock)
        }.toByteArray()

        val extracted = com.example.data.coil.AudioArtworkFetcher.extractEmbeddedPictureFromBytes(flacWithArt)
        org.junit.Assert.assertArrayEquals(fakePng, extracted)
    }

    @Test
    fun `decoderPreference persists in DataStore, backup JSON, terminal commands, and Room migration 10 to 11`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val settingsRepo: SettingsRepository = koin.get()
        val engine: TerminalEngine = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val capManager: com.example.experience.CapabilityManager = koin.get()

        try {
            capManager.resetForTesting()
            capManager.completeInitialSelection(com.example.experience.ExperienceMode.EXPERIMENTAL)

            val resFfmpeg = engine.executeCommand("audio decoder ffmpeg")
            assertFalse(resFfmpeg.isError)
            assertEquals(com.example.model.DecoderPreference.PREFER_FFMPEG, settingsRepo.getCurrentSettings().audioDsp.decoderPreference)

            val diagRes = engine.executeCommand("audio diag")
            assertFalse(diagRes.isError)
            assertTrue(diagRes.message.contains("Decodificador"))

            val json = backupManager.exportBackupJson()
            assertTrue(json.contains("\"decoderPreference\": \"ffmpeg\""))
            settingsRepo.updateAudioDsp { it.copy(decoderPreference = com.example.model.DecoderPreference.NATIVE_ONLY) }
            val importRes = backupManager.importBackupJson(json)
            assertTrue(importRes.success)
            assertEquals(com.example.model.DecoderPreference.PREFER_FFMPEG, settingsRepo.getCurrentSettings().audioDsp.decoderPreference)
        } finally {
            settingsRepo.updateAudioDsp { it.copy(decoderPreference = com.example.model.DecoderPreference.AUTO) }
            capManager.resetForTesting()
        }

        val dbFile = context.getDatabasePath("test_v10_v11_migration.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `songs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, `fileName` TEXT NOT NULL,
                `folderPath` TEXT NOT NULL, `folderUri` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `year` INTEGER NOT NULL, `genre` TEXT NOT NULL,
                `composer` TEXT NOT NULL DEFAULT '', `trackNumber` INTEGER NOT NULL, `discNumber` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `format` TEXT NOT NULL,
                `bitDepth` INTEGER NOT NULL, `sampleRate` INTEGER NOT NULL, `bitrateKbps` INTEGER NOT NULL,
                `channels` INTEGER NOT NULL, `lrcUri` TEXT, `isSingle` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL,
                `dateAdded` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL, `playCount` INTEGER NOT NULL DEFAULT 0,
                `lastPlayedAt` INTEGER NOT NULL DEFAULT 0, `totalPlayedMs` INTEGER NOT NULL DEFAULT 0, `fileHash` TEXT NOT NULL DEFAULT ''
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `hidden_songs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `originalSongId` INTEGER NOT NULL,
                `uri` TEXT NOT NULL,
                `fileName` TEXT NOT NULL,
                `folderPath` TEXT NOT NULL,
                `folderUri` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL,
                `albumArtist` TEXT NOT NULL,
                `year` INTEGER NOT NULL,
                `genre` TEXT NOT NULL,
                `composer` TEXT NOT NULL,
                `trackNumber` INTEGER NOT NULL,
                `discNumber` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `format` TEXT NOT NULL,
                `bitDepth` INTEGER NOT NULL,
                `sampleRate` INTEGER NOT NULL,
                `bitrateKbps` INTEGER NOT NULL,
                `channels` INTEGER NOT NULL,
                `lrcUri` TEXT,
                `isSingle` INTEGER NOT NULL,
                `isFavorite` INTEGER NOT NULL,
                `dateAdded` INTEGER NOT NULL,
                `dateModified` INTEGER NOT NULL,
                `playCount` INTEGER NOT NULL,
                `lastPlayedAt` INTEGER NOT NULL,
                `totalPlayedMs` INTEGER NOT NULL,
                `fileHash` TEXT NOT NULL,
                `playlistRefsJson` TEXT NOT NULL,
                `historyRefsJson` TEXT NOT NULL,
                `hiddenAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_hidden_songs_uri` ON `hidden_songs` (`uri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_songs_hiddenAt` ON `hidden_songs` (`hiddenAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL DEFAULT '', `coverImagePath` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL)"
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
            "CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `scrobbles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `title` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `playedAtEpochSec` INTEGER NOT NULL, `rating` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL, `syncedAtEpochSec` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_syncStatus` ON `scrobbles` (`syncStatus`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `qualityRank` INTEGER NOT NULL, `activeVersion` TEXT NOT NULL, `previousRawLrc` TEXT NOT NULL, `previousSource` TEXT NOT NULL, `previousQualityRank` INTEGER NOT NULL, `onlineRawLrc` TEXT NOT NULL, `onlineSource` TEXT NOT NULL, `onlineQualityRank` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lyrics_jobs` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `reason` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `lastAttemptAtMs` INTEGER NOT NULL, `nextRetryAtMs` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lyrics_jobs_nextRetryAtMs` ON `pending_lyrics_jobs` (`nextRetryAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lastfm_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `actionType` TEXT NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `createdAtEpochSec` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lastfm_actions_createdAtEpochSec` ON `pending_lastfm_actions` (`createdAtEpochSec`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `lastfm_metadata_cache` (`cacheKey` TEXT NOT NULL PRIMARY KEY, `kind` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_kind` ON `lastfm_metadata_cache` (`kind`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_updatedAtMs` ON `lastfm_metadata_cache` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `dj_track_analysis` (`songUri` TEXT NOT NULL PRIMARY KEY, `bpm` REAL NOT NULL, `firstBeatMs` INTEGER NOT NULL, `beatGridJson` TEXT NOT NULL, `musicalKey` TEXT NOT NULL, `energyScore` REAL NOT NULL, `waveformPeaksJson` TEXT NOT NULL, `hotCuesJson` TEXT NOT NULL, `analyzedSampleRate` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_bpm` ON `dj_track_analysis` (`bpm`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_updatedAtMs` ON `dj_track_analysis` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `mix_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `tracksJson` TEXT NOT NULL, `targetSampleRateHz` INTEGER NOT NULL, `exportFormatKey` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_mix_projects_updatedAtMs` ON `mix_projects` (`updatedAtMs`)")
        sqlite.execSQL(
            """
            INSERT INTO songs (uri, fileName, folderPath, folderUri, title, artist, album, albumArtist, year, genre, composer, trackNumber, discNumber, durationMs, sizeBytes, format, bitDepth, sampleRate, bitrateKbps, channels, lrcUri, isSingle, isFavorite, dateAdded, dateModified, playCount, lastPlayedAt, totalPlayedMs, fileHash)
            VALUES ('content://song/v10', 'v10.flac', '/Music', 'tree://music', 'V10 Song', 'Artist 10', 'Album 10', 'Artist 10', 2025, 'Jazz', '', 1, 1, 180000, 9000000, 'FLAC', 24, 96000, 2000, 2, NULL, 0, 1, 1000, 1000, 2, 2000, 300000, 'h10')
            """.trimIndent()
        )
        sqlite.version = 10
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_10_11,
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()
        val migrated = roomDb.songDao().getAllSongsSnapshot()
        assertEquals(1, migrated.size)
        assertTrue(migrated[0].isPlayable)
        assertEquals("", migrated[0].containerFormat)

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `fontFileParser validates sfnt ttf headers os2 weight fvar axis and rejects invalid payloads`() {
        val htmlInvalid = com.example.data.fonts.FontFileParser.inspectBytes("<html>404</html>".toByteArray(), "bad.ttf")
        assertTrue(htmlInvalid is com.example.data.fonts.FontParseResult.Invalid)

        val validBytes = buildSyntheticSfntTtf(
            familyName = "Aurora Sans",
            subfamilyName = "SemiBold Italic",
            weight = 600,
            isItalic = true,
            includeWghtAxis = true
        )
        val parsed = com.example.data.fonts.FontFileParser.inspectBytes(validBytes, "aurora.ttf")
        assertTrue(parsed is com.example.data.fonts.FontParseResult.Success)
        val meta = (parsed as com.example.data.fonts.FontParseResult.Success).metadata
        assertEquals("Aurora Sans", meta.familyName)
        assertEquals(600, meta.weight)
        assertTrue(meta.isItalic)
        assertTrue(meta.isVariable)
        assertEquals("wght", meta.axes.first().tag)
        assertEquals(100f, meta.axes.first().minValue, 0.01f)
        assertEquals(900f, meta.axes.first().maxValue, 0.01f)
    }

    @Test
    fun `fontsourceApiClient blocks network when disabled and caches plus downloads ttf when allowed`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheFile = File(context.cacheDir, "test_fontsource_catalog.json").apply { delete() }
        val previewOut = File(context.cacheDir, "test_preview_roboto.ttf").apply { delete() }
        var requestsMade = 0

        val syntheticTtf = buildSyntheticSfntTtf("Roboto Mono", "Regular", weight = 400, isItalic = false, includeWghtAxis = false)
        val client = com.example.data.remote.FontsourceApiClient(cacheFile) { url ->
            requestsMade++
            when {
                url.endsWith("/fonts") -> com.example.data.remote.FontsourceHttpResponse(
                    code = 200,
                    bodyBytes = """
                        [
                          {"id":"roboto-mono","family":"Roboto Mono","category":"monospace","subsets":["latin","latin-ext"],"weights":[400,700],"styles":["normal","italic"],"variable":false,"license":"Apache-2.0","lastModified":"2026-01-10"},
                          {"id":"lora","family":"Lora","category":"serif","subsets":["latin"],"weights":[400,700],"styles":["normal"],"variable":true,"license":"OFL-1.1","lastModified":"2026-02-01"}
                        ]
                    """.trimIndent().toByteArray()
                )
                url.endsWith(".ttf") -> com.example.data.remote.FontsourceHttpResponse(
                    code = 200,
                    bodyBytes = syntheticTtf
                )
                else -> com.example.data.remote.FontsourceHttpResponse(code = 404, bodyBytes = ByteArray(0))
            }
        }

        // Con red apagada y sin caché: cero llamadas HTTP
        val blockedCatalog = client.fetchCatalog(forceRefresh = true, allowNetwork = false)
        assertTrue(blockedCatalog.isFailure)
        assertEquals(0, requestsMade)

        val blockedDl = client.downloadTtfFile("roboto-mono", "latin", 400, "normal", false, previewOut, allowNetwork = false)
        assertTrue(blockedDl.isFailure)
        assertEquals(0, requestsMade)

        // Con red habilitada: descarga catálogo, guarda caché y filtra localmente
        val fetched = client.fetchCatalog(forceRefresh = true, allowNetwork = true)
        assertTrue(fetched.isSuccess)
        assertTrue(cacheFile.exists())
        val entries = fetched.getOrThrow().entries
        assertEquals(2, entries.size)
        val filtered = com.example.data.remote.FontsourceApiClient.filterCatalog(
            entries = entries,
            query = "lora",
            category = "serif",
            variableOnly = true,
            sort = com.example.model.FontCatalogSort.RECENT
        )
        assertEquals(listOf("lora"), filtered.map { it.id })

        // Descarga TTF válida
        val dlOk = client.downloadTtfFile("roboto-mono", "latin", 400, "normal", false, previewOut, allowNetwork = true)
        assertTrue(dlOk.isSuccess)
        assertTrue(previewOut.exists() && previewOut.length() >= syntheticTtf.size)

        cacheFile.delete()
        previewOut.delete()
    }

    @Test
    fun `fontRepository seeds builtin catalog manages favorites renames deletes and roundtrips presets and json`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val fontDao = koin.get<com.example.data.db.FontDao>()
        val fontRepo = koin.get<com.example.data.repository.FontRepository>()
        val settingsRepo = koin.get<SettingsRepository>()

        val seeded = fontRepo.ensureSeeded()
        assertTrue(seeded.any { it.id == com.example.model.FontIds.SYSTEM_DEFAULT && it.origin == com.example.model.FontOrigin.SYSTEM })
        assertTrue(seeded.any { it.id == com.example.model.FontIds.INTER && it.origin == com.example.model.FontOrigin.BUILT_IN })
        assertTrue(seeded.any { it.id == com.example.model.FontIds.JETBRAINS_MONO })

        // Insertar fuente de usuario en disco + Room y verificar rename/favorite/delete
        val customDir = File(context.filesDir, "fonts/imported/test_custom").apply { mkdirs() }
        val customFile = File(customDir, "test_custom_w400.ttf").apply {
            writeBytes(buildSyntheticSfntTtf("Test Custom", "Regular", 400, false, false))
        }
        val customId = com.example.model.FontIds.importedId("test_custom")
        val customRecord = com.example.model.FontFamilyRecord(
            id = customId,
            displayName = "Test Custom",
            familyName = "Test Custom",
            origin = com.example.model.FontOrigin.IMPORTED,
            variants = listOf(com.example.model.FontVariantInfo(familyId = customId, weight = 400, filePath = customFile.absolutePath, sizeBytes = customFile.length())),
            sizeBytes = customFile.length()
        )
        fontDao.upsertFamily(com.example.data.db.FontFamilyEntity.fromDomain(customRecord))
        fontDao.deleteVariantsForFamily(customId)
        fontDao.insertVariants(customRecord.variants.map { com.example.data.db.FontVariantEntity.fromDomain(it) })

        fontRepo.applyFontToZone(com.example.model.FontZone.TITLES, customRecord)
        assertEquals(customId, settingsRepo.getCurrentSettings().typography.styleForZone(com.example.model.FontZone.TITLES).fontId)

        assertTrue(fontRepo.toggleFavorite(customId))
        assertTrue(fontRepo.renameFont(customId, "Mi Fuente Custom").isSuccess)
        assertEquals("Mi Fuente Custom", settingsRepo.getCurrentSettings().typography.styleForZone(com.example.model.FontZone.TITLES).fontName)

        // Borrado elimina archivo del disco y revierte la zona
        assertTrue(fontRepo.deleteFont(customId).isSuccess)
        assertFalse(customFile.exists())
        assertEquals(
            com.example.model.FontZone.TITLES.defaultFontId,
            settingsRepo.getCurrentSettings().typography.styleForZone(com.example.model.FontZone.TITLES).fontId
        )

        // Paquete JSON + Presets
        val editorial = com.example.model.DefaultTypographyPresets.findByName("Editorial", emptyList())!!
        fontRepo.applyPreset(editorial)
        assertTrue(fontRepo.saveCustomPreset("Mi Editorial").isSuccess)
        val pkgJson = com.example.model.TypographySettingsCodec.encodeTypographyPackage(
            settingsRepo.getCurrentSettings().typography.copy(internetSearchEnabled = true)
        )
        val decodedPkg = com.example.model.TypographySettingsCodec.decodeTypographyPackage(pkgJson)
        org.junit.Assert.assertNotNull(decodedPkg)
        assertFalse(decodedPkg!!.internetSearchEnabled)
        assertEquals(com.example.model.FontIds.PLAYFAIR_DISPLAY, decodedPkg.styleForZone(com.example.model.FontZone.TITLES).fontId)
        assertTrue(decodedPkg.customPresets.any { it.name == "Mi Editorial" })
    }

    @Test
    fun `zephyrFontResolver applies text transform tabular numbers and font command executes cleanly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val engine: TerminalEngine = koin.get()

        capManager.resetForTesting()
        capManager.completeInitialSelection(com.example.experience.ExperienceMode.ADVANCED)
        val snap = capManager.getCurrentSnapshot()
        val basicDesc = snap.descriptor(com.example.experience.CapabilityIds.TYPOGRAPHY_BASIC)!!
        val advDesc = snap.descriptor(com.example.experience.CapabilityIds.TYPOGRAPHY_ADVANCED)!!
        assertFalse(basicDesc.canBeDisabledIndividually)
        assertTrue(advDesc.canBeDisabledIndividually)
        assertTrue(snap.isEnabled(com.example.experience.CapabilityIds.TYPOGRAPHY_BASIC))
        assertTrue(snap.isEnabled(com.example.experience.CapabilityIds.TYPOGRAPHY_ADVANCED))
        assertTrue(capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.TYPOGRAPHY_BASIC, false).isFailure)
        assertTrue(capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.TYPOGRAPHY_ADVANCED, false).isSuccess)
        assertTrue(capManager.setCapabilityEnabled(com.example.experience.CapabilityIds.TYPOGRAPHY_ADVANCED, true).isSuccess)

        assertEquals("MUZICBIT", com.example.ui.theme.ZephyrFontResolver.applyTransform("MuZicBit", com.example.model.ZoneTextTransform.UPPERCASE))
        assertEquals("muzicbit", com.example.ui.theme.ZephyrFontResolver.applyTransform("MuZicBit", com.example.model.ZoneTextTransform.LOWERCASE))

        val listRes = engine.executeCommand("font list")
        assertFalse(listRes.isError)
        assertTrue(listRes.message.contains("Fuente del sistema"))

        assertFalse(engine.executeCommand("font set titles \"Playfair Display\"").isError)
        assertFalse(engine.executeCommand("font size numbers 120").isError)
        assertFalse(engine.executeCommand("font color player #FF4081").isError)
        assertFalse(engine.executeCommand("font weight titles 700").isError)

        val curTyp = settingsRepo.getCurrentSettings().typography
        assertEquals(com.example.model.FontIds.PLAYFAIR_DISPLAY, curTyp.styleForZone(com.example.model.FontZone.TITLES).fontId)
        assertEquals(120, curTyp.styleForZone(com.example.model.FontZone.NUMBERS).sizeScalePercent)
        assertEquals("#FF4081", curTyp.styleForZone(com.example.model.FontZone.PLAYER).customColorHex)
        assertEquals(700, curTyp.styleForZone(com.example.model.FontZone.TITLES).weight)

        val resolvedNumbers = com.example.ui.theme.ZephyrFontResolver.resolveZoneTextStyle(
            baseStyle = androidx.compose.ui.text.TextStyle(fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)),
            zone = com.example.model.FontZone.NUMBERS,
            settings = curTyp,
            advancedZonesEnabled = true
        )
        assertEquals("tnum", resolvedNumbers.fontFeatureSettings)

        // Búsqueda online bloqueada por defecto
        val offlineSearch = engine.executeCommand("font search inter")
        assertTrue(offlineSearch.isError)
        assertTrue(offlineSearch.message.contains("desactivada"))

        assertFalse(engine.executeCommand("font preset \"Código\"").isError)
        assertEquals("Código", settingsRepo.getCurrentSettings().typography.activePresetName)

        assertFalse(engine.executeCommand("font reset").isError)
        assertEquals(com.example.model.FontIds.SYSTEM_DEFAULT, settingsRepo.getCurrentSettings().typography.allStyle.fontId)
    }

    @Test
    fun `room migration 11 to 12 creates font_families and font_variants and seeds builtin fonts`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_v11_v12.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isSingle` ON `songs` (`isSingle`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isFavorite` ON `songs` (`isFavorite`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_folderUri` ON `songs` (`folderUri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_title` ON `songs` (`title`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `folders` (`treeUri` TEXT NOT NULL PRIMARY KEY, `displayName` TEXT NOT NULL, `songCount` INTEGER NOT NULL, `lastScannedAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `coverImagePath` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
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
            "CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `smart_playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `matchAll` INTEGER NOT NULL, `rulesJson` TEXT NOT NULL, `sortBy` TEXT NOT NULL, `limitCount` INTEGER NOT NULL, `isBuiltIn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `scrobbles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `title` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL, `durationSeconds` INTEGER NOT NULL, `playedAtEpochSec` INTEGER NOT NULL, `rating` TEXT NOT NULL, `albumArtist` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `syncStatus` TEXT NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL, `syncedAtEpochSec` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_syncStatus` ON `scrobbles` (`syncStatus`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_lyrics` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `rawLrc` TEXT NOT NULL, `source` TEXT NOT NULL, `isSynced` INTEGER NOT NULL, `hasWordTiming` INTEGER NOT NULL, `hasTranslation` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `qualityRank` INTEGER NOT NULL, `activeVersion` TEXT NOT NULL, `previousRawLrc` TEXT NOT NULL, `previousSource` TEXT NOT NULL, `previousQualityRank` INTEGER NOT NULL, `onlineRawLrc` TEXT NOT NULL, `onlineSource` TEXT NOT NULL, `onlineQualityRank` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lyrics_jobs` (`songUri` TEXT NOT NULL PRIMARY KEY, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `reason` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `lastAttemptAtMs` INTEGER NOT NULL, `nextRetryAtMs` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lyrics_jobs_nextRetryAtMs` ON `pending_lyrics_jobs` (`nextRetryAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_lastfm_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `actionType` TEXT NOT NULL, `artist` TEXT NOT NULL, `track` TEXT NOT NULL, `createdAtEpochSec` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lastfm_actions_createdAtEpochSec` ON `pending_lastfm_actions` (`createdAtEpochSec`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `lastfm_metadata_cache` (`cacheKey` TEXT NOT NULL PRIMARY KEY, `kind` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_kind` ON `lastfm_metadata_cache` (`kind`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_updatedAtMs` ON `lastfm_metadata_cache` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `dj_track_analysis` (`songUri` TEXT NOT NULL PRIMARY KEY, `bpm` REAL NOT NULL, `firstBeatMs` INTEGER NOT NULL, `beatGridJson` TEXT NOT NULL, `musicalKey` TEXT NOT NULL, `energyScore` REAL NOT NULL, `waveformPeaksJson` TEXT NOT NULL, `hotCuesJson` TEXT NOT NULL, `analyzedSampleRate` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_bpm` ON `dj_track_analysis` (`bpm`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_updatedAtMs` ON `dj_track_analysis` (`updatedAtMs`)")
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `mix_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `tracksJson` TEXT NOT NULL, `targetSampleRateHz` INTEGER NOT NULL, `exportFormatKey` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_mix_projects_updatedAtMs` ON `mix_projects` (`updatedAtMs`)")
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
        sqlite.version = 11
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_11_12,
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()
        ZephyrDatabase.ensureBuiltInFontsSeeded(roomDb.fontDao())
        val fonts = roomDb.fontDao().getAllWithVariantsSnapshot()
        assertTrue(fonts.size >= com.example.model.BuiltInFontCatalog.entries.size)
        assertTrue(fonts.any { it.family.id == com.example.model.FontIds.SYSTEM_DEFAULT })
        assertTrue(fonts.any { it.family.id == com.example.model.FontIds.INTER })

        roomDb.close()
        dbFile.delete()
    }

    private fun buildSyntheticSfntTtf(
        familyName: String,
        subfamilyName: String,
        weight: Int,
        isItalic: Boolean,
        includeWghtAxis: Boolean
    ): ByteArray {
        val tables = mutableListOf<Pair<String, ByteArray>>()
        tables += "head" to ByteArray(54)

        // Tabla OS/2 mínima de 64 bytes con usWeightClass y fsSelection
        val os2 = ByteBuffer.allocate(64).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(4, weight.toShort())
            putShort(62, (if (isItalic) 0x0001 else 0x0040).toShort())
        }.array()
        tables += "OS/2" to os2

        // Tabla name UTF-16BE platform=3 language=0x0409 (nameId 1=family, 2=subfamily)
        val famUtf16 = familyName.toByteArray(Charsets.UTF_16BE)
        val subUtf16 = subfamilyName.toByteArray(Charsets.UTF_16BE)
        val nameHeaderSize = 6 + 2 * 12
        val nameBuf = ByteBuffer.allocate(nameHeaderSize + famUtf16.size + subUtf16.size).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(0) // format
            putShort(2) // count
            putShort(nameHeaderSize.toShort()) // stringOffset
            // Rec 0: family (id=1)
            putShort(3); putShort(1); putShort(0x0409); putShort(1); putShort(famUtf16.size.toShort()); putShort(0)
            // Rec 1: subfamily (id=2)
            putShort(3); putShort(1); putShort(0x0409); putShort(2); putShort(subUtf16.size.toShort()); putShort(famUtf16.size.toShort())
            put(famUtf16)
            put(subUtf16)
        }.array()
        tables += "name" to nameBuf

        if (includeWghtAxis) {
            val fvar = ByteBuffer.allocate(36).order(ByteOrder.BIG_ENDIAN).apply {
                putShort(1); putShort(0) // version 1.0
                putShort(16) // axesArrayOffset
                putShort(2)  // reserved
                putShort(1)  // axisCount
                putShort(20) // axisSize
                putShort(0); putShort(0)
                // Axis record (20 bytes)
                put("wght".toByteArray(Charsets.ISO_8859_1))
                putInt(100 shl 16)
                putInt(400 shl 16)
                putInt(900 shl 16)
                putShort(0); putShort(256)
            }.array()
            tables += "fvar" to fvar
        }

        val numTables = tables.size
        val dirSize = 12 + numTables * 16
        val totalPayload = tables.sumOf { it.second.size }
        val out = ByteBuffer.allocate(dirSize + totalPayload).order(ByteOrder.BIG_ENDIAN)
        out.putInt(0x00010000)
        out.putShort(numTables.toShort())
        out.putShort(16); out.putShort(0); out.putShort(0)
        var cursor = dirSize
        tables.forEach { (tag, payload) ->
            out.put(tag.toByteArray(Charsets.ISO_8859_1))
            out.putInt(0) // checkSum
            out.putInt(cursor)
            out.putInt(payload.size)
            cursor += payload.size
        }
        tables.forEach { (_, payload) -> out.put(payload) }
        return out.array()
    }

    private fun buildFlacHeaderBytes(sampleRate: Int, channels: Int, bitsPerSample: Int, totalSamples: Long): ByteArray {
        val out = ByteArray(42)
        System.arraycopy("fLaC".toByteArray(Charsets.US_ASCII), 0, out, 0, 4)
        out[4] = 0x80.toByte()
        out[5] = 0
        out[6] = 0
        out[7] = 34
        val b10 = ((sampleRate ushr 12) and 0xFF)
        val b11 = ((sampleRate ushr 4) and 0xFF)
        val b12 = (((sampleRate and 0x0F) shl 4) or (((channels - 1) and 0x07) shl 1) or (((bitsPerSample - 1) ushr 4) and 0x01))
        val b13 = ((((bitsPerSample - 1) and 0x0F) shl 4) or ((totalSamples ushr 32).toInt() and 0x0F))
        out[18] = b10.toByte()
        out[19] = b11.toByte()
        out[20] = b12.toByte()
        out[21] = b13.toByte()
        out[22] = ((totalSamples ushr 24) and 0xFF).toByte()
        out[23] = ((totalSamples ushr 16) and 0xFF).toByte()
        out[24] = ((totalSamples ushr 8) and 0xFF).toByte()
        out[25] = (totalSamples and 0xFF).toByte()
        return out
    }

    private fun buildOggOpusHeaderBytes(sampleRate: Int, channels: Int): ByteArray {
        val opusHead = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusHead".toByteArray(Charsets.US_ASCII))
            put(1)
            put(channels.toByte())
            putShort(312)
            putInt(sampleRate)
            putShort(0)
            put(0)
        }.array()
        return ByteBuffer.allocate(28 + opusHead.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OggS".toByteArray(Charsets.US_ASCII))
            put(0)
            put(2)
            putLong(0L)
            putInt(1)
            putInt(0)
            putInt(0)
            put(1)
            put(opusHead.size.toByte())
            put(opusHead)
        }.array()
    }

    private fun buildWavHeaderBytes(formatTag: Int, channels: Int, sampleRate: Int, bitsPerSample: Int, dataSize: Int): ByteArray {
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(formatTag.toShort())
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * (bitsPerSample / 8))
            putShort((channels * (bitsPerSample / 8)).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
    }

    private fun buildAiffPcmBytes(
        channels: Int,
        bitsPerSample: Int,
        sampleRate: Double,
        frames: Int,
        compression: String?
    ): ByteArray {
        val isAifc = compression != null
        val commSize = if (isAifc) 22 else 18
        val bps = bitsPerSample / 8
        val audioBytes = ByteArray(frames * channels * bps).apply {
            if (compression == "fl32" && size >= 4) {
                ByteBuffer.wrap(this).order(ByteOrder.BIG_ENDIAN).putFloat(0.5f)
            } else if (bitsPerSample == 16 && size >= 2) {
                this[0] = 0x12
                this[1] = 0x34
            }
        }
        val ssndSize = 8 + audioBytes.size
        val totalFormSize = 4 + (8 + commSize) + (8 + ssndSize)
        return ByteBuffer.allocate(8 + totalFormSize).order(ByteOrder.BIG_ENDIAN).apply {
            put("FORM".toByteArray(Charsets.US_ASCII))
            putInt(totalFormSize)
            put((if (isAifc) "AIFC" else "AIFF").toByteArray(Charsets.US_ASCII))
            put("COMM".toByteArray(Charsets.US_ASCII))
            putInt(commSize)
            putShort(channels.toShort())
            putInt(frames)
            putShort(bitsPerSample.toShort())
            put(encodeIeee80Extended(sampleRate))
            if (compression != null) put(compression.toByteArray(Charsets.US_ASCII))
            put("SSND".toByteArray(Charsets.US_ASCII))
            putInt(ssndSize)
            putInt(0)
            putInt(0)
            put(audioBytes)
        }.array()
    }

    private fun encodeIeee80Extended(value: Double): ByteArray {
        val bits = java.lang.Double.doubleToRawLongBits(value)
        val exp = ((bits ushr 52) and 0x7FFL) - 1023 + 16383
        val mantissa = ((bits and 0x000F_FFFF_FFFF_FFFFL) or 0x0010_0000_0000_0000L) shl 11
        return ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(exp.toShort())
            putLong(mantissa)
        }.array()
    }

    private fun buildM4aAlacBytes(): ByteArray {
        val ftyp = mp4Box("ftyp", "M4A \u0000\u0000\u0000\u0000M4A isom".toByteArray(Charsets.ISO_8859_1))
        val alacBox = mp4Box("alac", ByteArray(28).apply {
            ByteBuffer.wrap(this).order(ByteOrder.BIG_ENDIAN).apply {
                put(9, 24.toByte())
                put(13, 2.toByte())
                putInt(24, 44_100)
            }
        })
        val stsd = ByteBuffer.allocate(16 + alacBox.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(16 + alacBox.size)
            put("stsd".toByteArray(Charsets.ISO_8859_1))
            putInt(0)
            putInt(1)
            put(alacBox)
        }.array()
        val moov = mp4Box("moov", mp4Box("trak", mp4Box("mdia", mp4Box("minf", mp4Box("stbl", stsd)))))
        return ftyp + moov
    }

    private fun buildMkaOpusBytes(): ByteArray {
        val docType = byteArrayOf(0x42, 0x82.toByte(), 0x88.toByte()) + "matroska".toByteArray(Charsets.US_ASCII)
        val ebmlHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), (0x80 or docType.size).toByte()) + docType
        val trackTypeAudio = byteArrayOf(0x83.toByte(), 0x81.toByte(), 0x02)
        val codecOpus = byteArrayOf(0x86.toByte(), 0x86.toByte()) + "A_OPUS".toByteArray(Charsets.US_ASCII)
        val trackEntryPayload = trackTypeAudio + codecOpus
        val trackEntry = byteArrayOf(0xAE.toByte(), (0x80 or trackEntryPayload.size).toByte()) + trackEntryPayload
        val tracks = byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B, (0x80 or trackEntry.size).toByte()) + trackEntry
        return ebmlHeader + tracks
    }

    private fun buildDsfBytes(channels: Int, dsdSampleRate: Int): ByteArray {
        val blockSize = 4096
        val dsdPayload = ByteArray(blockSize * channels)
        val bb = ByteBuffer.allocate(92 + dsdPayload.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("DSD ".toByteArray(Charsets.US_ASCII))
        bb.putLong(28L)
        bb.putLong((92 + dsdPayload.size).toLong())
        bb.putLong(0L)
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putLong(52L)
        bb.putInt(1)
        bb.putInt(0)
        bb.putInt(if (channels == 1) 1 else 2)
        bb.putInt(channels)
        bb.putInt(dsdSampleRate)
        bb.putInt(1)
        bb.putLong(blockSize * 8L)
        bb.putInt(blockSize)
        bb.putInt(0)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putLong((12 + dsdPayload.size).toLong())
        bb.put(dsdPayload)
        return bb.array()
    }

    private fun buildDffBytes(channels: Int, dsdSampleRate: Int, compression: String, dsdBytesPerChannel: Int): ByteArray {
        val fsChunk = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).apply {
            put("FS  ".toByteArray(Charsets.US_ASCII))
            putLong(4L)
            putInt(dsdSampleRate)
        }.array()
        val chnlChunk = ByteBuffer.allocate(14).order(ByteOrder.BIG_ENDIAN).apply {
            put("CHNL".toByteArray(Charsets.US_ASCII))
            putLong(2L)
            putShort(channels.toShort())
        }.array()
        val cmprChunk = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).apply {
            put("CMPR".toByteArray(Charsets.US_ASCII))
            putLong(4L)
            put(compression.toByteArray(Charsets.US_ASCII))
        }.array()
        val propPayload = "SND ".toByteArray(Charsets.US_ASCII) + fsChunk + chnlChunk + cmprChunk
        val propChunk = ByteBuffer.allocate(12 + propPayload.size).order(ByteOrder.BIG_ENDIAN).apply {
            put("PROP".toByteArray(Charsets.US_ASCII))
            putLong(propPayload.size.toLong())
            put(propPayload)
        }.array()
        val dsdPayload = ByteArray(dsdBytesPerChannel * channels)
        val dataChunk = ByteBuffer.allocate(12 + dsdPayload.size).order(ByteOrder.BIG_ENDIAN).apply {
            put(compression.toByteArray(Charsets.US_ASCII))
            putLong(dsdPayload.size.toLong())
            put(dsdPayload)
        }.array()
        val innerSize = 4L + propChunk.size + dataChunk.size
        return ByteBuffer.allocate(16 + propChunk.size + dataChunk.size).order(ByteOrder.BIG_ENDIAN).apply {
            put("FRM8".toByteArray(Charsets.US_ASCII))
            putLong(innerSize)
            put("DSD ".toByteArray(Charsets.US_ASCII))
            put(propChunk)
            put(dataChunk)
        }.array()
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

    @Test
    fun `lyricsFormatParser parses ttml richsync plain qrc yrc krc and rejects encrypted files`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="00:01.000" end="00:03.500">
                    <span begin="00:01.000" end="00:01.500">Hello</span>
                    <span begin="00:01.600" end="00:02.400">world</span>
                    <span ttm:role="x-translation">Hola mundo</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        val ttmlRes = com.example.lyrics.LyricsFormatParser.parseBytes(ttml.toByteArray(), "song.ttml")
        assertTrue(ttmlRes is com.example.lyrics.LyricsParseResult.Success)
        ttmlRes as com.example.lyrics.LyricsParseResult.Success
        assertEquals(com.example.lyrics.LyricsFileFormat.TTML, ttmlRes.format)
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, ttmlRes.qualityType)
        assertEquals(1, ttmlRes.document.lines.size)
        assertEquals(2, ttmlRes.document.lines[0].words.size)
        assertEquals("Hola mundo", ttmlRes.document.lines[0].secondaryText)

        val richSyncJson = """
            {
              "lines": [
                {
                  "ts": 2000,
                  "te": 4200,
                  "t": "Brilla fuerte",
                  "l": [
                    { "c": "Shine", "o": 0, "d": 500 },
                    { "c": " bright", "o": 500, "d": 700 }
                  ]
                }
              ]
            }
        """.trimIndent()
        val richRes = com.example.lyrics.LyricsFormatParser.parseBytes(richSyncJson.toByteArray(), "track.json")
        assertTrue(richRes is com.example.lyrics.LyricsParseResult.Success)
        richRes as com.example.lyrics.LyricsParseResult.Success
        assertEquals(com.example.lyrics.LyricsFileFormat.RICHSYNC_JSON, richRes.format)
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, richRes.qualityType)
        assertEquals(2000L, richRes.document.lines[0].words[0].startMs)
        assertEquals(2500L, richRes.document.lines[0].words[1].startMs)
        assertEquals("Brilla fuerte", richRes.document.lines[0].secondaryText)

        val plainQrc = "[1000,1500]Hello(1000,400) World(1400,600)"
        val qrcRes = com.example.lyrics.LyricsFormatParser.parseBytes(plainQrc.toByteArray(), "plain.qrc")
        assertTrue(qrcRes is com.example.lyrics.LyricsParseResult.Success)
        assertEquals(com.example.lyrics.LyricsFileFormat.QRC, (qrcRes as com.example.lyrics.LyricsParseResult.Success).format)
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, qrcRes.qualityType)

        val plainYrc = "[2000,1200](2000,300)Shine(2300,500) on"
        val yrcRes = com.example.lyrics.LyricsFormatParser.parseBytes(plainYrc.toByteArray(), "plain.yrc")
        assertTrue(yrcRes is com.example.lyrics.LyricsParseResult.Success)
        assertEquals(com.example.lyrics.LyricsFileFormat.YRC, (yrcRes as com.example.lyrics.LyricsParseResult.Success).format)
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, yrcRes.qualityType)

        val plainKrc = "[3000,1500]<0,500,0>Echo <500,700,0>here"
        val krcRes = com.example.lyrics.LyricsFormatParser.parseBytes(plainKrc.toByteArray(), "plain.krc")
        assertTrue(krcRes is com.example.lyrics.LyricsParseResult.Success)
        krcRes as com.example.lyrics.LyricsParseResult.Success
        assertEquals(com.example.lyrics.LyricsFileFormat.KRC, krcRes.format)
        assertEquals(3000L, krcRes.document.lines[0].words[0].startMs)
        assertEquals(3500L, krcRes.document.lines[0].words[1].startMs)

        // Rechazo estricto sin descifrado de KRC binario, hex QRC y JSON marcado como cifrado
        val krcBinary = "krc1".toByteArray() + byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val krcErr = com.example.lyrics.LyricsFormatParser.parseBytes(krcBinary, "encrypted.krc")
        assertTrue(krcErr is com.example.lyrics.LyricsParseResult.Error)
        assertTrue((krcErr as com.example.lyrics.LyricsParseResult.Error).isEncrypted)
        assertEquals(com.example.lyrics.LyricsFormatParser.ENCRYPTED_LYRICS_ERROR, krcErr.message)

        val hexQrc = "A1B2C3D4".repeat(16)
        val qrcErr = com.example.lyrics.LyricsFormatParser.parseBytes(hexQrc.toByteArray(), "encrypted.qrc")
        assertTrue(qrcErr is com.example.lyrics.LyricsParseResult.Error && qrcErr.isEncrypted)

        val encryptedJson = """{"encrypted":true,"payload":"abc"}"""
        val jsonErr = com.example.lyrics.LyricsFormatParser.parseBytes(encryptedJson.toByteArray(), "locked.json")
        assertTrue(jsonErr is com.example.lyrics.LyricsParseResult.Error && jsonErr.isEncrypted)
    }

    @Test
    fun `lyrics batch import provider preferences terminal commands and backup roundtrip work end to end`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = SettingsRepository(context)
        val scanner = com.example.data.scanner.LibraryScanner(context, db.songDao(), db.folderDao())
        val tagEditor = AudioTagEditor(context)

        val providerA = object : com.example.lyrics.LyricsProvider {
            override val id = "provider_a"
            override val displayName = "Provider A"
            override val priority = 90
            override suspend fun getBestMatch(query: com.example.lyrics.LyricsSearchQuery): com.example.lyrics.LyricsProviderResult? {
                return search(query).firstOrNull()
            }
            override suspend fun search(query: com.example.lyrics.LyricsSearchQuery): List<com.example.lyrics.LyricsProviderResult> {
                return listOf(
                    com.example.lyrics.LyricsProviderResult(
                        providerId = id,
                        providerName = displayName,
                        remoteId = 1L,
                        title = query.title,
                        artist = query.artist,
                        album = query.album,
                        durationSec = (query.durationMs / 1000.0),
                        instrumental = false,
                        syncedLyrics = "[00:01.00] Line from A",
                        plainLyrics = "",
                        qualityType = com.example.model.LyricsQualityType.LINE_BY_LINE
                    )
                )
            }
        }
        val providerB = object : com.example.lyrics.LyricsProvider {
            override val id = "provider_b"
            override val displayName = "Provider B"
            override val priority = 50
            override suspend fun getBestMatch(query: com.example.lyrics.LyricsSearchQuery): com.example.lyrics.LyricsProviderResult? {
                return search(query).firstOrNull()
            }
            override suspend fun search(query: com.example.lyrics.LyricsSearchQuery): List<com.example.lyrics.LyricsProviderResult> {
                return listOf(
                    com.example.lyrics.LyricsProviderResult(
                        providerId = id,
                        providerName = displayName,
                        remoteId = 2L,
                        title = query.title,
                        artist = query.artist,
                        album = query.album,
                        durationSec = (query.durationMs / 1000.0),
                        instrumental = false,
                        syncedLyrics = "[00:01.00] <00:01.00>Word <00:01.50>from <00:02.00>B",
                        plainLyrics = "",
                        qualityType = com.example.model.LyricsQualityType.WORD_BY_WORD
                    )
                )
            }
        }

        val onlineRepo = com.example.data.repository.OnlineLyricsRepository(
            context = context,
            settingsRepository = settingsRepo,
            savedLyricsDao = db.savedLyricsDao(),
            songDao = db.songDao(),
            pendingLyricsDao = db.pendingLyricsDao(),
            providers = listOf(providerA, providerB),
            networkAvailabilityChecker = { true },
            minRequestIntervalMs = 0L
        )
        val libRepo = com.example.data.repository.LibraryRepository(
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
            onlineLyricsRepository = onlineRepo,
            settingsRepository = settingsRepo
        )

        db.songDao().insertSongsIgnore(
            listOf(
                SongEntity(
                    uri = "content://imp/1", fileName = "01 - Starlight.flac", folderPath = "/music", folderUri = "tree://m",
                    title = "Starlight", artist = "Muse", album = "Black Holes", albumArtist = "Muse",
                    year = 2006, genre = "Rock", trackNumber = 1, discNumber = 1,
                    durationMs = 240_000L, sizeBytes = 10_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2500, channels = 2, isSingle = false, isFavorite = false, dateAdded = 10L, dateModified = 10L
                )
            )
        )
        val song = db.songDao().getAllSongsSnapshot().first().toDomain()

        // Matcher & importación por lotes SAF (incluyendo rechazo de archivo cifrado sin interrumpir lote)
        val matched = com.example.lyrics.LyricsFilenameMatcher.findBestSongMatch("01 - Muse - Starlight.ttml", listOf(song))
        assertEquals(song.uri, matched?.uri)

        val tempDir = File(context.cacheDir, "lyrics_batch_test").apply { mkdirs() }
        val okFile = File(tempDir, "01 - Muse - Starlight.ttml").apply {
            writeText("""<tt><body><div><p begin="00:01.000" end="00:03.000"><span begin="00:01.000" end="00:02.000">Far</span> <span begin="00:02.000" end="00:03.000">away</span></p></div></body></tt>""")
        }
        val encFile = File(tempDir, "secret.krc").apply {
            writeBytes("krc1".toByteArray() + byteArrayOf(0x05, 0x06, 0x07))
        }
        val unmatchedFile = File(tempDir, "Unknown Song.lrc").apply {
            writeText("[00:02.00] Unmatched lyric line")
        }

        val batchReport = libRepo.importLyricsBatch(
            listOf(
                android.net.Uri.fromFile(okFile),
                android.net.Uri.fromFile(encFile),
                android.net.Uri.fromFile(unmatchedFile)
            )
        )
        assertEquals(3, batchReport.totalFiles)
        assertEquals(1, batchReport.importedCount)
        assertEquals(1, batchReport.encryptedCount)
        assertEquals(1, batchReport.noMatchCount)

        val resolved = libRepo.resolveLyricsForSong(song, triggerBackgroundAuto = false)
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, resolved.qualityType)
        assertEquals(com.example.model.LyricsVersionChoice.LOCAL, resolved.activeVersion)
        assertTrue(resolved.sourceLabel.startsWith("import:ttml"))

        // Proveedores configurables y ranking estricto (WORD_BY_WORD gana aunque provider_a tenga prioridad 90)
        settingsRepo.setOnlineLyricsSearchEnabled(true)
        val bestWord = onlineRepo.fetchBestForSong(song)
        assertEquals("provider_b", bestWord?.providerId)
        assertEquals(com.example.model.LyricsQualityType.WORD_BY_WORD, bestWord?.qualityType)

        // Desactivar provider_b deja solo provider_a
        settingsRepo.setLyricsProviderEnabled("provider_b", enabled = false)
        val bestAfterDisable = onlineRepo.fetchBestForSong(song)
        assertEquals("provider_a", bestAfterDisable?.providerId)

        // Comandos de terminal y round-trip en Backup JSON
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val engine: TerminalEngine = koin.get()
        val koinSettings: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()

        assertFalse(engine.executeCommand("lyrics providers disable lrclib").isError)
        assertFalse(engine.executeCommand("lyrics providers priority lrclib 220").isError)
        val prefBeforeBackup = koinSettings.getCurrentSettings().lyricsProviderPrefs.find { it.id == "lrclib" }!!
        assertFalse(prefBeforeBackup.enabled)
        assertEquals(220, prefBeforeBackup.priority)

        val json = backupManager.exportBackupJson()
        assertFalse(engine.executeCommand("lyrics providers enable lrclib").isError)
        assertFalse(engine.executeCommand("lyrics providers priority lrclib 100").isError)
        assertTrue(koinSettings.getCurrentSettings().lyricsProviderPrefs.find { it.id == "lrclib" }!!.enabled)

        val restore = backupManager.importBackupJson(json)
        assertTrue(restore.success)
        val prefRestored = koinSettings.getCurrentSettings().lyricsProviderPrefs.find { it.id == "lrclib" }!!
        assertFalse(prefRestored.enabled)
        assertEquals(220, prefRestored.priority)

        tempDir.deleteRecursively()
        db.close()
    }

    @Test
    fun `room migration 12 to 13 creates song_ratings table and seeds built-in rating smart playlists`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_v12_v13.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `songs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uri` TEXT NOT NULL, `fileName` TEXT NOT NULL, `folderPath` TEXT NOT NULL, `folderUri` TEXT NOT NULL,
                `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumArtist` TEXT NOT NULL,
                `year` INTEGER NOT NULL, `genre` TEXT NOT NULL, `composer` TEXT NOT NULL, `trackNumber` INTEGER NOT NULL,
                `discNumber` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, `format` TEXT NOT NULL,
                `bitDepth` INTEGER NOT NULL, `sampleRate` INTEGER NOT NULL, `bitrateKbps` INTEGER NOT NULL, `channels` INTEGER NOT NULL,
                `lrcUri` TEXT, `isSingle` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL, `dateAdded` INTEGER NOT NULL,
                `dateModified` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, `lastPlayedAt` INTEGER NOT NULL,
                `totalPlayedMs` INTEGER NOT NULL, `fileHash` TEXT NOT NULL, `containerFormat` TEXT NOT NULL,
                `codecName` TEXT NOT NULL, `isPlayable` INTEGER NOT NULL, `unsupportedReason` TEXT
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
            """
            INSERT INTO songs (uri, fileName, folderPath, folderUri, title, artist, album, albumArtist, year, genre, composer, trackNumber, discNumber, durationMs, sizeBytes, format, bitDepth, sampleRate, bitrateKbps, channels, lrcUri, isSingle, isFavorite, dateAdded, dateModified, playCount, lastPlayedAt, totalPlayedMs, fileHash, containerFormat, codecName, isPlayable, unsupportedReason)
            VALUES ('content://song/v12', 'v12.flac', '/Music', 'tree://music', 'V12 Song', 'Artist 12', 'Album 12', 'Artist 12', 2025, 'Electronic', '', 1, 1, 215000, 12000000, 'FLAC', 24, 96000, 2200, 2, NULL, 0, 0, 1000, 1000, 1, 2000, 100000, 'h12', 'FLAC', 'flac', 1, NULL)
            """.trimIndent()
        )
        sqlite.version = 12
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(
                ZephyrDatabase.MIGRATION_12_13,
                ZephyrDatabase.MIGRATION_13_14,
                ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16
            )
            .allowMainThreadQueries()
            .build()

        val migratedSongs = roomDb.songDao().getAllSongsSnapshot()
        assertEquals(1, migratedSongs.size)
        assertEquals("V12 Song", migratedSongs[0].title)
        assertEquals(0, roomDb.songRatingDao().getAllSnapshot().size)

        ZephyrDatabase.ensureDefaultSmartPlaylistsSeeded(roomDb.smartPlaylistDao())
        val smartNames = roomDb.smartPlaylistDao().getAllSmartPlaylistsSnapshot().map { it.name }.toSet()
        assertTrue(smartNames.contains("4+ estrellas"))
        assertTrue(smartNames.contains("5 estrellas"))
        assertTrue(smartNames.contains("Sin calificar"))

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `star ratings survive rescans moves hide-restore and metadata edits offline`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsRepo = SettingsRepository(context)
        val scanner = com.example.data.scanner.LibraryScanner(context, db.songDao(), db.folderDao(), db.hiddenSongDao())
        val tagEditor = AudioTagEditor(context)
        val repo = com.example.data.repository.LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = scanner,
            tagEditor = tagEditor,
            hiddenSongDao = db.hiddenSongDao(),
            settingsRepository = settingsRepo,
            songRatingDao = db.songRatingDao()
        )

        // Por defecto medias estrellas desactivadas -> redondea a entero 1..5
        settingsRepo.setAllowHalfStars(false)
        settingsRepo.setWriteRatingToFileTags(false)
        assertFalse(settingsRepo.getCurrentSettings().ratingSettings.writeRatingToFileTags)

        db.songDao().insertSongsIgnore(
            listOf(
                SongEntity(
                    uri = "content://rate/orig/1", fileName = "01.flac", folderPath = "/Music/A", folderUri = "tree://a",
                    title = "Time", artist = "Pink Floyd", album = "Dark Side", albumArtist = "Pink Floyd",
                    year = 1973, genre = "Rock", trackNumber = 4, discNumber = 1,
                    durationMs = 413_000L, sizeBytes = 40_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2900, channels = 2, isSingle = false, isFavorite = false, dateAdded = 100L, dateModified = 100L
                )
            )
        )
        val songOrig = db.songDao().getAllSongsSnapshot().first().toDomain()
        val wholeRes = repo.rateSong(songOrig, 4.3f)
        assertTrue(wholeRes.success)
        assertEquals(4f, wholeRes.rating, 0.001f)

        // Activar medias estrellas -> acepta 4.5 ★
        settingsRepo.setAllowHalfStars(true)
        val halfRes = repo.rateSong(songOrig, 4.5f)
        assertTrue(halfRes.success)
        assertEquals(4.5f, halfRes.rating, 0.001f)

        // Simular reescaneo / archivo movido a otra carpeta y distinto URI con mismos metadatos base
        val movedEntity = SongEntity(
            uri = "content://rate/moved/99", fileName = "01_renamed.flac", folderPath = "/Music/B", folderUri = "tree://b",
            title = "  time ", artist = "pink floyd", album = "Dark Side", albumArtist = "Pink Floyd",
            year = 1973, genre = "Rock", trackNumber = 4, discNumber = 1,
            durationMs = 413_000L, sizeBytes = 40_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
            bitrateKbps = 2900, channels = 2, isSingle = false, isFavorite = false, dateAdded = 200L, dateModified = 200L
        )
        db.songDao().insertSongsIgnore(listOf(movedEntity))
        val movedSong = db.songDao().getSongByUri("content://rate/moved/99")!!.toDomain()
        assertEquals(com.example.model.RatingKeyHelper.computeStableKey(songOrig), com.example.model.RatingKeyHelper.computeStableKey(movedSong))
        assertEquals(4.5f, repo.getRatingLookupSnapshot().ratingFor(movedSong), 0.001f)

        // Ocultar y volver a mostrar conserva la calificación intacta
        val hidden = repo.hideSongs(listOf(movedSong))
        assertEquals(1, hidden.size)
        assertEquals(null, db.songDao().getSongByUri("content://rate/moved/99"))
        val restored = repo.restoreHiddenSongs(hidden.map { it.id })
        assertEquals(1, restored.size)
        assertEquals(4.5f, repo.getRatingLookupSnapshot().ratingFor(restored.first()), 0.001f)

        // Editar título/álbum migra la clave estable automáticamente para conservar la calificación
        val (editedSong, _) = repo.editSongMetadata(
            restored.first(),
            AudioMetadataEdit(
                title = "Time (2023 Remaster)",
                artist = "Pink Floyd",
                album = "DSOTM 50th",
                albumArtist = "Pink Floyd",
                genre = "Prog Rock",
                composer = "Floyd",
                trackNumber = 4,
                discNumber = 1,
                year = 1973
            )
        )
        org.junit.Assert.assertNotNull(editedSong)
        assertEquals(4.5f, repo.getRatingLookupSnapshot().ratingFor(editedSong!!), 0.001f)

        // Quitar calificación (0f)
        val cleared = repo.rateSong(editedSong, 0f)
        assertTrue(cleared.success)
        assertEquals(0f, cleared.rating, 0.001f)
        assertEquals(0f, repo.getRatingLookupSnapshot().ratingFor(editedSong), 0.001f)

        db.close()
    }

    @Test
    fun `star ratings batching filters sorting smart playlists stats and file tag writing work properly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ZephyrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsRepo = SettingsRepository(context)
        val tagEditor = AudioTagEditor(context)
        val repo = com.example.data.repository.LibraryRepository(
            context = context,
            songDao = db.songDao(),
            folderDao = db.folderDao(),
            playlistDao = db.playlistDao(),
            playbackHistoryDao = db.playbackHistoryDao(),
            smartPlaylistDao = db.smartPlaylistDao(),
            scanner = com.example.data.scanner.LibraryScanner(context, db.songDao(), db.folderDao(), db.hiddenSongDao()),
            tagEditor = tagEditor,
            settingsRepository = settingsRepo,
            songRatingDao = db.songRatingDao()
        )
        settingsRepo.setAllowHalfStars(true)
        settingsRepo.setWriteRatingToFileTags(false)
        ZephyrDatabase.ensureDefaultSmartPlaylistsSeeded(db.smartPlaylistDao())

        db.songDao().insertSongsIgnore(
            listOf(
                SongEntity(
                    uri = "content://r/1", fileName = "a.flac", folderPath = "/Music", folderUri = "tree://m",
                    title = "Alpha", artist = "Band", album = "LP1", albumArtist = "Band",
                    year = 2024, genre = "Indie", trackNumber = 1, discNumber = 1,
                    durationMs = 180_000L, sizeBytes = 10_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2400, channels = 2, isSingle = false, isFavorite = false, dateAdded = 10L, dateModified = 10L
                ),
                SongEntity(
                    uri = "content://r/2", fileName = "b.flac", folderPath = "/Music", folderUri = "tree://m",
                    title = "Beta", artist = "Band", album = "LP1", albumArtist = "Band",
                    year = 2024, genre = "Indie", trackNumber = 2, discNumber = 1,
                    durationMs = 190_000L, sizeBytes = 10_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2400, channels = 2, isSingle = false, isFavorite = false, dateAdded = 20L, dateModified = 20L
                ),
                SongEntity(
                    uri = "content://r/3", fileName = "c.flac", folderPath = "/Music", folderUri = "tree://m",
                    title = "Gamma", artist = "Band", album = "LP1", albumArtist = "Band",
                    year = 2024, genre = "Indie", trackNumber = 3, discNumber = 1,
                    durationMs = 200_000L, sizeBytes = 10_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2400, channels = 2, isSingle = false, isFavorite = false, dateAdded = 30L, dateModified = 30L
                )
            )
        )
        val songs = db.songDao().getAllSongsSnapshot().map { it.toDomain() }
        val batchRes = repo.rateSongs(songs.take(2), 4.5f)
        assertEquals(2, batchRes.savedCount)
        repo.rateSong(songs[0], 5f)
        repo.rateSong(songs[1], 3.5f)

        val lookup = repo.getRatingLookupSnapshot()
        val albumSummary = lookup.summarizeCollection(songs)
        assertEquals(2, albumSummary.ratedCount)
        assertEquals(3, albumSummary.totalCount)
        assertEquals(4.25f, albumSummary.averageRating, 0.01f)

        // Filtros y ordenamiento
        val fourPlusFiltered = repo.filterAndSortSongsByRating(
            songs = songs,
            sortField = com.example.model.SortField.RATING,
            sortOrder = com.example.model.SortOrder.DESC,
            ratingFilter = com.example.model.RatingFilter.FOUR_PLUS,
            ratingLookup = lookup
        )
        assertEquals(listOf("Alpha"), fourPlusFiltered.map { it.title })

        val unratedFiltered = repo.filterAndSortSongsByRating(
            songs = songs,
            sortField = com.example.model.SortField.TITLE,
            sortOrder = com.example.model.SortOrder.ASC,
            ratingFilter = com.example.model.RatingFilter.UNRATED,
            ratingLookup = lookup
        )
        assertEquals(listOf("Gamma"), unratedFiltered.map { it.title })

        // Playlists inteligentes de calificación
        val fourPlusSp = repo.getSmartPlaylistByName("4+ estrellas")!!
        val fiveSp = repo.getSmartPlaylistByName("5 estrellas")!!
        val unratedSp = repo.getSmartPlaylistByName("Sin calificar")!!
        assertEquals(listOf("Alpha"), repo.evaluateSmartPlaylistNow(fourPlusSp).map { it.title })
        assertEquals(listOf("Alpha"), repo.evaluateSmartPlaylistNow(fiveSp).map { it.title })
        assertEquals(listOf("Gamma"), repo.evaluateSmartPlaylistNow(unratedSp).map { it.title })

        // Estadísticas
        val stats = repo.getRatingStatsSnapshot()
        assertEquals(3, stats.totalSongs)
        assertEquals(2, stats.ratedCount)
        assertEquals(1, stats.unratedCount)
        assertEquals(1, stats.starBuckets[5])
        assertEquals(1, stats.starBuckets[3])
        assertEquals("Alpha", stats.topRatedSongs.first().first.title)

        // Escritura en etiquetas FLAC (Vorbis RATING) y MP3 (ID3v2.3 POPM) conservando otros tags
        val tempDir = File(context.cacheDir, "rating_tag_test").apply { mkdirs() }
        val flacRaw = File(tempDir, "song.flac")
        val flacWithTags = File(tempDir, "song_tagged.flac")
        val flacRated = File(tempDir, "song_rated.flac")
        val flacCleared = File(tempDir, "song_cleared.flac")
        flacRaw.writeBytes(
            "fLaC".toByteArray(Charsets.ISO_8859_1) +
                byteArrayOf(0x80.toByte(), 0x00, 0x00, 34) +
                ByteArray(34) +
                byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x11, 0x22)
        )
        assertTrue(
            tagEditor.editFlacFile(
                flacRaw,
                flacWithTags,
                AudioMetadataEdit("Track A", "Artist A", "Album A", "Artist A", "Rock", "", 1, 1, 2024)
            )
        )
        assertTrue(tagEditor.writeFlacRating(flacWithTags, flacRated, 4.5f))
        val flacRatedStr = String(flacRated.readBytes(), Charsets.UTF_8)
        assertTrue(flacRatedStr.contains("TITLE=Track A"))
        assertTrue(flacRatedStr.contains("RATING=90"))
        assertTrue(tagEditor.writeFlacRating(flacRated, flacCleared, 0f))
        val flacClearedStr = String(flacCleared.readBytes(), Charsets.UTF_8)
        assertTrue(flacClearedStr.contains("TITLE=Track A"))
        assertFalse(flacClearedStr.contains("RATING="))

        val mp3Raw = File(tempDir, "song.mp3")
        val mp3WithTags = File(tempDir, "song_tagged.mp3")
        val mp3Rated = File(tempDir, "song_rated.mp3")
        val mp3Cleared = File(tempDir, "song_cleared.mp3")
        mp3Raw.writeBytes(
            byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 0) +
                byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x44)
        )
        assertTrue(
            tagEditor.editMp3File(
                mp3Raw,
                mp3WithTags,
                AudioMetadataEdit("Track B", "Artist B", "Album B", "Artist B", "Pop", "", 2, 1, 2024)
            )
        )
        assertTrue(tagEditor.writeMp3PopmRating(mp3WithTags, mp3Rated, 5f))
        val mp3RatedStr = String(mp3Rated.readBytes(), Charsets.ISO_8859_1)
        assertTrue(mp3RatedStr.contains("TIT2"))
        assertTrue(mp3RatedStr.contains("POPM"))
        assertTrue(mp3RatedStr.contains("MuZicBit"))
        assertTrue(tagEditor.writeMp3PopmRating(mp3Rated, mp3Cleared, 0f))
        val mp3ClearedStr = String(mp3Cleared.readBytes(), Charsets.ISO_8859_1)
        assertTrue(mp3ClearedStr.contains("TIT2"))
        assertFalse(mp3ClearedStr.contains("POPM"))

        tempDir.deleteRecursively()
        db.close()
    }

    @Test
    fun `star ratings backup merge terminal commands and mode capability gating work seamlessly`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin

        val db: ZephyrDatabase = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val repo: com.example.data.repository.LibraryRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val capManager: com.example.experience.CapabilityManager = koin.get()
        val engine: TerminalEngine = koin.get()

        db.songRatingDao().deleteAll()

        // Gating por modo Simple vs Avanzado
        capManager.resetForTesting()
        capManager.completeInitialSelection(com.example.experience.ExperienceMode.SIMPLE)
        assertTrue(capManager.isEnabled(com.example.experience.CapabilityIds.RATINGS_CORE))
        assertFalse(capManager.isEnabled(com.example.experience.CapabilityIds.RATINGS_ADVANCED))
        val simpleStatsRes = engine.executeCommand("ratings stats")
        assertTrue(simpleStatsRes.isError)

        capManager.completeInitialSelection(com.example.experience.ExperienceMode.ADVANCED)
        assertTrue(capManager.isEnabled(com.example.experience.CapabilityIds.RATINGS_CORE))
        assertTrue(capManager.isEnabled(com.example.experience.CapabilityIds.RATINGS_ADVANCED))

        // Insertar canción y calificar para probar comandos y backup merge
        db.songDao().insertSongsIgnore(
            listOf(
                SongEntity(
                    uri = "content://r/bak/1", fileName = "bak1.flac", folderPath = "/Music", folderUri = "tree://m",
                    title = "Backup Tune", artist = "Synth Artist", album = "Disk", albumArtist = "Synth Artist",
                    year = 2025, genre = "Synth", trackNumber = 1, discNumber = 1,
                    durationMs = 210_000L, sizeBytes = 9_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2200, channels = 2, isSingle = false, isFavorite = false, dateAdded = 50L, dateModified = 50L
                )
            )
        )
        val song = db.songDao().getSongByUri("content://r/bak/1")!!.toDomain()
        val stableKey = com.example.model.RatingKeyHelper.computeStableKey(song)

        settingsRepo.setAllowHalfStars(true)
        settingsRepo.setRatingDisplayMode(com.example.model.RatingDisplayMode.VISIBLE)
        repo.rateSong(song, 4.5f)

        val statsCmd = engine.executeCommand("ratings stats")
        assertFalse(statsCmd.isError)
        assertTrue(statsCmd.message.contains("Calificadas: 1"))

        val topCmd = engine.executeCommand("ratings top")
        assertFalse(topCmd.isError)
        assertTrue(topCmd.message.contains("Backup Tune"))

        val exportCmd = engine.executeCommand("ratings export test_ratings_out.json")
        assertFalse(exportCmd.isError)
        val exportedFile = File(exportCmd.message.substringAfter("en: ").trim())
        assertTrue(exportedFile.exists())
        exportedFile.delete()

        // Sin canción en reproducción `rate status` informa claramente sin crashear
        val rateNoSong = engine.executeCommand("rate status")
        assertTrue(rateNoSong.isError)

        // Backup JSON: exportar -> modificar localmente -> restaurar manteniendo el más reciente sin duplicar
        val backupJson = backupManager.exportBackupJson()
        val olderTs = 1_000L
        db.songRatingDao().upsert(
            com.example.data.db.SongRatingEntity(
                stableKey = stableKey,
                fallbackUri = song.uri,
                rating = 2f,
                ratedAtMs = olderTs,
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs
            )
        )
        settingsRepo.setAllowHalfStars(false)
        settingsRepo.setRatingDisplayMode(com.example.model.RatingDisplayMode.HIDDEN)

        val restore1 = backupManager.importBackupJson(backupJson)
        assertTrue(restore1.success)
        val afterRestore1 = db.songRatingDao().getAllSnapshot()
        assertEquals(1, afterRestore1.size)
        assertEquals(4.5f, afterRestore1.first().rating, 0.001f)
        assertTrue(settingsRepo.getCurrentSettings().ratingSettings.allowHalfStars)
        assertEquals(com.example.model.RatingDisplayMode.VISIBLE, settingsRepo.getCurrentSettings().ratingSettings.rowDisplayMode)

        // Si en local existe una calificación más nueva que la del respaldo, no la pisa al fusionar
        val newerTs = System.currentTimeMillis() + 60_000L
        db.songRatingDao().upsert(
            com.example.data.db.SongRatingEntity(
                stableKey = stableKey,
                fallbackUri = song.uri,
                rating = 5f,
                ratedAtMs = newerTs,
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs
            )
        )
        val restore2 = backupManager.importBackupJson(backupJson)
        assertTrue(restore2.success)
        val afterRestore2 = db.songRatingDao().getAllSnapshot()
        assertEquals(1, afterRestore2.size)
        assertEquals(5f, afterRestore2.first().rating, 0.001f)

        db.songRatingDao().deleteAll()
    }

    @Test
    fun `room migration 13 to 14 creates online_ratings_cache and strict default OFF makes zero http calls`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("migration_test_v13_v14.db")
        if (dbFile.exists()) dbFile.delete()
        dbFile.parentFile?.mkdirs()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isSingle` ON `songs` (`isSingle`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_isFavorite` ON `songs` (`isFavorite`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_folderUri` ON `songs` (`folderUri`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_title` ON `songs` (`title`)")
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
        sqlite.version = 13
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbFile.name)
            .addMigrations(ZephyrDatabase.MIGRATION_13_14, ZephyrDatabase.MIGRATION_14_15,
                ZephyrDatabase.MIGRATION_15_16)
            .allowMainThreadQueries()
            .build()

        assertEquals(0, roomDb.onlineRatingCacheDao().getAllSnapshot().size)

        val settingsRepo = SettingsRepository(context)
        settingsRepo.updateOnlineRatingSettings { com.example.model.OnlineRatingSettings() }
        assertFalse(settingsRepo.getCurrentSettings().onlineRatingSettings.enabled)

        var httpCalls = 0
        val mbClient = com.example.data.remote.MusicBrainzApiClient(
            delayProvider = {},
            transport = {
                httpCalls++
                com.example.data.remote.MusicBrainzHttpResponse(500, "{}")
            }
        )
        val lfmClient = com.example.data.remote.LastFmApiClient { _ ->
            httpCalls++
            com.example.data.remote.LastFmHttpResponse(500, "{}")
        }
        val discogsClient = com.example.data.remote.DiscogsApiClient(
            delayProvider = {},
            transport = {
                httpCalls++
                com.example.data.remote.DiscogsHttpResponse(500, "{}")
            }
        )
        val repo = com.example.data.repository.OnlineRatingsRepository(
            context = context,
            cacheDao = roomDb.onlineRatingCacheDao(),
            songDao = roomDb.songDao(),
            settingsRepository = settingsRepo,
            musicBrainzApiClient = mbClient,
            lastFmApiClient = lfmClient,
            lastFmCredentialStore = com.example.data.security.LastFmCredentialStore(context),
            discogsApiClient = discogsClient,
            discogsCredentialStore = com.example.data.security.DiscogsCredentialStore(context),
            nowMsProvider = { 1_000_000L },
            networkStatusProvider = { com.example.data.repository.OnlineNetworkStatus(isOnline = true, isWifiOrEthernet = true) }
        )

        val sampleSong = Song(
            id = 77L,
            uri = "content://mb/1",
            fileName = "teardrop.flac",
            folderPath = "/Music",
            folderUri = "tree://music",
            title = "Teardrop",
            artist = "Massive Attack",
            album = "Mezzanine",
            albumArtist = "Massive Attack",
            year = 1998,
            genre = "Trip-Hop",
            trackNumber = 3,
            discNumber = 1,
            durationMs = 330_000L,
            sizeBytes = 20_000_000L,
            format = "FLAC",
            bitDepth = 24,
            sampleRate = 96_000,
            bitrateKbps = 2400,
            channels = 2,
            lrcUri = null,
            isSingle = false,
            isFavorite = false,
            dateAdded = 10L,
            dateModified = 10L
        )
        // Apagado por defecto -> cero peticiones incluso con forceRefresh=true
        val skipped = repo.getOrFetchSongRating(sampleSong, forceRefresh = true)
        assertEquals(0, httpCalls)
        assertEquals(null, skipped.record)

        // Si existe caché local, la sirve offline aunque la red y la función estén apagadas
        val cacheKey = com.example.model.OnlineRatingKeyHelper.songCacheKey(sampleSong)
        roomDb.onlineRatingCacheDao().upsert(
            com.example.data.db.OnlineRatingCacheEntity(
                cacheKey = cacheKey,
                targetType = com.example.model.OnlineRatingTargetType.SONG.key,
                stableKey = com.example.model.RatingKeyHelper.computeStableKey(sampleSong),
                displayTitle = sampleSong.title,
                displayArtist = sampleSong.artist,
                displayAlbum = sampleSong.album,
                mbId = "mb-rec-1",
                mbRating = 4.6f,
                mbVoteCount = 128,
                mbTagsJson = "[\"trip-hop\"]",
                mbGenresJson = "[\"electronic\"]",
                fetchedAtMs = 999_000L
            )
        )
        val offlineCached = repo.getOrFetchSongRating(sampleSong, forceRefresh = false)
        assertEquals(0, httpCalls)
        assertTrue(offlineCached.fromCache)
        assertEquals(4.6f, offlineCached.record?.mbRating ?: 0f, 0.01f)
        assertEquals(128, offlineCached.record?.mbVoteCount)

        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `musicBrainzApiClient enforces user-agent 1req-per-sec queue duration matching and ratings parsing`(): Unit = runBlocking {
        var fakeClockMs = 10_000L
        val delaysRequested = mutableListOf<Long>()
        val capturedHeaders = mutableListOf<String>()

        val client = com.example.data.remote.MusicBrainzApiClient(
            userAgent = "MuZicBit/2.4 (test@muzicbit.local)",
            minIntervalMs = 1050L,
            nowMsProvider = { fakeClockMs },
            delayProvider = { ms ->
                delaysRequested += ms
                fakeClockMs += ms
            },
            transport = { req ->
                capturedHeaders += req.userAgent
                when {
                    req.url.contains("/recording?query=") -> com.example.data.remote.MusicBrainzHttpResponse(
                        statusCode = 200,
                        body = """
                            {
                              "recordings": [
                                {"id": "rec-wrong-dur", "title": "Pyramid Song", "length": 120000, "score": 98, "artist-credit": [{"name": "Radiohead"}]},
                                {"id": "rec-exact-dur", "title": "Pyramid Song", "length": 289500, "score": 96, "artist-credit": [{"name": "Radiohead"}], "releases": [{"title": "Amnesiac", "date": "2001-06-05"}]}
                              ]
                            }
                        """.trimIndent()
                    )
                    req.url.contains("/recording/rec-exact-dur") -> com.example.data.remote.MusicBrainzHttpResponse(
                        statusCode = 200,
                        body = """
                            {
                              "id": "rec-exact-dur",
                              "title": "Pyramid Song",
                              "rating": {"value": 4.75, "votes-count": 89},
                              "genres": [{"name": "art rock", "count": 12}],
                              "tags": [{"name": "experimental", "count": 9}]
                            }
                        """.trimIndent()
                    )
                    else -> com.example.data.remote.MusicBrainzHttpResponse(404, "{}")
                }
            }
        )

        val result = client.resolveRecordingRatings(
            title = "Pyramid Song",
            artist = "Radiohead",
            album = "Amnesiac",
            durationMs = 289_000L
        )
        org.junit.Assert.assertNotNull(result)
        assertEquals("rec-exact-dur", result!!.mbid)
        assertEquals(4.75f, result.rating!!, 0.01f)
        assertEquals(89, result.voteCount)
        assertTrue(result.genres.contains("art rock"))
        assertTrue(result.tags.contains("experimental"))
        assertTrue(capturedHeaders.all { it.startsWith("MuZicBit/") })
        assertTrue(delaysRequested.any { it >= 1050L })

        val manualCandidates = client.searchRecordings("Pyramid Song", "Radiohead", "Amnesiac", 289_000L)
        assertEquals("rec-exact-dur", manualCandidates.first().externalId)
        assertTrue(manualCandidates.first().exactDurationMatch)
    }

    @Test
    fun `lastFm popularity discogs encryption backup exclusion partial errors and terminal work`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koin = GlobalContext.getOrNull() ?: startKoin {
            androidContext(context)
            modules(appModule)
        }.koin

        val db: ZephyrDatabase = koin.get()
        val settingsRepo: SettingsRepository = koin.get()
        val backupManager: ZephyrBackupManager = koin.get()
        val engine: TerminalEngine = koin.get()
        val capManager: com.example.experience.CapabilityManager = koin.get()

        // 1. DiscogsCredentialStore cifra el token sin exponer texto plano ni en prefs ni en backup JSON
        val discogsStore = com.example.data.security.DiscogsCredentialStore(context)
        val secretToken = "DiscogsSecretToken_998877"
        discogsStore.saveToken(secretToken)
        assertTrue(discogsStore.hasToken())
        assertEquals(secretToken, discogsStore.getToken())
        val rawPrefs = context.getSharedPreferences(com.example.data.security.DiscogsCredentialStore.PREFS_NAME, Context.MODE_PRIVATE)
        val rawStored = rawPrefs.all.values.joinToString("|")
        assertFalse(rawStored.contains(secretToken))

        settingsRepo.updateOnlineRatingSettings {
            com.example.model.OnlineRatingSettings(
                enabled = true,
                wifiOnly = false,
                cacheTtlDays = 30
            )
        }
        val backupJson = backupManager.exportBackupJson()
        assertFalse(backupJson.contains(secretToken))
        assertTrue(backupJson.contains("onlineRatingSettings"))
        discogsStore.clearToken()
        assertFalse(discogsStore.hasToken())

        // 2. LastFmApiClient track/album/artist popularidad + DiscogsApiClient authorization header + fallo parcial
        val lfmClient = com.example.data.remote.LastFmApiClient { req ->
            when {
                req.url.contains("method=track.getInfo") -> com.example.data.remote.LastFmHttpResponse(
                    200,
                    """{"track":{"name":"Teardrop","listeners":"915400","playcount":"7820100","toptags":{"tag":[{"name":"trip-hop"}]}}}"""
                )
                req.url.contains("method=album.getInfo") -> com.example.data.remote.LastFmHttpResponse(
                    200,
                    """{"album":{"name":"Mezzanine","listeners":"1400000","playcount":"25000000","tags":{"tag":[{"name":"electronic"}]}}}"""
                )
                req.url.contains("method=artist.getInfo") -> com.example.data.remote.LastFmHttpResponse(
                    200,
                    """{"artist":{"name":"Massive Attack","stats":{"listeners":"2900000","playcount":"94000000"},"tags":{"tag":[{"name":"downtempo"}]}}}"""
                )
                else -> com.example.data.remote.LastFmHttpResponse(404, "{}")
            }
        }
        val trackPop = lfmClient.getTrackInfo(com.example.model.DEFAULT_LASTFM_API_URL, "k", "Massive Attack", "Teardrop")
        assertEquals(915_400L, trackPop.listeners)
        assertEquals(7_820_100L, trackPop.playCount)

        var seenDiscogsAuth = ""
        val discogsClient = com.example.data.remote.DiscogsApiClient(
            delayProvider = {},
            transport = { req ->
                seenDiscogsAuth = req.authorizationHeader
                when {
                    req.url.contains("database/search") -> com.example.data.remote.DiscogsHttpResponse(
                        200,
                        """{"results":[{"id":55123,"title":"Massive Attack - Mezzanine","year":"1998","format":["CD","Album"],"community":{"have":12000,"want":5000}}]}"""
                    )
                    req.url.contains("/releases/55123") -> com.example.data.remote.DiscogsHttpResponse(
                        200,
                        """{"id":55123,"title":"Mezzanine","community":{"rating":{"average":4.72,"count":3410}}}"""
                    )
                    else -> com.example.data.remote.DiscogsHttpResponse(404, "{}")
                }
            }
        )
        discogsStore.saveToken(secretToken)
        val discogsRes = discogsClient.resolveReleaseRating(secretToken, "Massive Attack", "Mezzanine", isAlbum = true)
        assertEquals("Discogs token=$secretToken", seenDiscogsAuth)
        assertEquals(4.72f, discogsRes?.rating ?: 0f, 0.01f)
        assertEquals(3410, discogsRes?.voteCount)

        // Fallo parcial en MusicBrainz: Last.fm y Discogs aún rellenan sus datos y MusicBrainz queda null ("Sin datos")
        val failingMbClient = com.example.data.remote.MusicBrainzApiClient(
            delayProvider = {},
            transport = { throw java.net.SocketTimeoutException("timeout") }
        )
        val fakeLfmStore = com.example.data.security.LastFmCredentialStore(context)
        fakeLfmStore.saveUserCredentials("k_test", "s_test")
        val partialRepo = com.example.data.repository.OnlineRatingsRepository(
            context = context,
            cacheDao = db.onlineRatingCacheDao(),
            songDao = db.songDao(),
            settingsRepository = settingsRepo,
            musicBrainzApiClient = failingMbClient,
            lastFmApiClient = lfmClient,
            lastFmCredentialStore = fakeLfmStore,
            discogsApiClient = discogsClient,
            discogsCredentialStore = discogsStore,
            networkStatusProvider = { com.example.data.repository.OnlineNetworkStatus(isOnline = true, isWifiOrEthernet = true) }
        )

        db.onlineRatingCacheDao().clearAll()
        val albumRes = partialRepo.getOrFetchAlbumRating("Massive Attack", "Mezzanine", forceRefresh = true)
        org.junit.Assert.assertNotNull(albumRes.record)
        val rec = albumRes.record!!
        assertFalse(rec.hasMusicBrainzRating) // "Sin datos", sin inventar valor
        assertTrue(rec.hasDiscogsRating)
        assertEquals(4.72f, rec.discogsRating!!, 0.01f)
        assertEquals(1_400_000L, rec.lastFmListeners)
        assertTrue(com.example.model.CommunityRatingFilter.HAS_DATA.matches(rec))

        // 3. Refresh de biblioteca completo + filtros y ordenamiento + capacidades + terminal
        db.songDao().insertSongsIgnore(
            listOf(
                SongEntity(
                    uri = "content://onl/1", fileName = "t1.flac", folderPath = "/Music", folderUri = "tree://m",
                    title = "Teardrop", artist = "Massive Attack", album = "Mezzanine", albumArtist = "Massive Attack",
                    year = 1998, genre = "Trip-Hop", trackNumber = 3, discNumber = 1,
                    durationMs = 330_000L, sizeBytes = 15_000_000L, format = "FLAC", bitDepth = 24, sampleRate = 96_000,
                    bitrateKbps = 2400, channels = 2, isSingle = false, isFavorite = false, dateAdded = 10L, dateModified = 10L
                )
            )
        )
        val batchSummary = partialRepo.refreshEntireLibrary(onlyMissingOrExpired = false)
        assertTrue(batchSummary.message.contains("Completado"))
        assertTrue(db.onlineRatingCacheDao().getAllSnapshot().isNotEmpty())

        capManager.resetForTesting()
        capManager.completeInitialSelection(com.example.experience.ExperienceMode.SIMPLE)
        assertFalse(capManager.isEnabled(com.example.experience.CapabilityIds.RATINGS_ONLINE))
        capManager.completeInitialSelection(com.example.experience.ExperienceMode.ADVANCED)
        assertTrue(capManager.isEnabled(com.example.experience.CapabilityIds.RATINGS_ONLINE))

        val statusCmd = engine.executeCommand("rating online status")
        assertFalse(statusCmd.isError)
        assertTrue(statusCmd.message.contains("Estado:"))

        assertFalse(engine.executeCommand("rating online ttl 7").isError)
        assertEquals(7, settingsRepo.getCurrentSettings().onlineRatingSettings.cacheTtlDays)

        assertFalse(engine.executeCommand("rating online off").isError)
        assertFalse(settingsRepo.getCurrentSettings().onlineRatingSettings.enabled)

        assertFalse(engine.executeCommand("rating online clear-cache").isError)
        assertEquals(0, db.onlineRatingCacheDao().getAllSnapshot().size)

        fakeLfmStore.clearUserCredentials()
        discogsStore.clearToken()
        settingsRepo.updateOnlineRatingSettings { com.example.model.OnlineRatingSettings() }
    }
}

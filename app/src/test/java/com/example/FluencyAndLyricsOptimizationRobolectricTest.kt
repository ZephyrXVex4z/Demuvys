// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.PlaybackController
import com.example.data.backup.ZephyrBackupManager
import com.example.data.db.ZephyrDatabase
import com.example.data.preferences.SettingsRepository
import com.example.di.appModule
import com.example.lyrics.LyricsFormatParser
import com.example.lyrics.LyricsParseResult
import com.example.model.AudioOutputDeviceType
import com.example.model.CustomizationAndLabCodec
import com.example.model.EffectsLevel
import com.example.model.LrcDocument
import com.example.model.LrcLine
import com.example.model.LrcParser
import com.example.model.LrcWordSpan
import com.example.model.LyricsOutputLatencyCodec
import com.example.model.LyricsPreset
import com.example.model.LyricsPresetCodec
import com.example.model.LyricsQualityType
import com.example.model.LyricsSettings
import com.example.model.LyricsWordEffect
import com.example.model.PerformanceMode
import com.example.model.PlaybackUiState
import com.example.model.Song
import com.example.model.ZephyrLabSettings
import com.example.performance.ZephyrPerformanceMonitor
import com.example.terminal.TerminalEngine
import com.example.ui.components.GlobalGlowHaloCache
import com.example.ui.components.GlowHaloKey
import com.example.ui.components.buildLyricsDebugReport
import com.example.ui.components.findActiveWordDebugInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FluencyAndLyricsOptimizationRobolectricTest {

    @Before
    fun setUp() {
        stopKoin()
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `word spans normalize monotonically without overlap across all lyric formats`() {
        fun assertNormalizedLine(line: LrcLine, nextLineMs: Long?) {
            assertTrue("Expected word spans in '${line.text}'", line.words.isNotEmpty())
            for (i in line.words.indices) {
                val w = line.words[i]
                assertTrue("Duration >= 40ms failed for '${w.text}': ${w.endMs - w.startMs}", w.endMs - w.startMs >= 40L)
                if (i > 0) {
                    val prev = line.words[i - 1]
                    assertTrue("Non-monotonic start at $i: ${prev.startMs} -> ${w.startMs}", w.startMs >= prev.startMs)
                    assertTrue("Overlap at $i: prev.end=${prev.endMs} > cur.start=${w.startMs}", prev.endMs <= w.startMs)
                }
            }
            val last = line.words.last()
            if (nextLineMs != null) {
                assertTrue("Last word end (${last.endMs}) exceeded next line ($nextLineMs)", last.endMs <= nextLineMs)
                if (nextLineMs - last.startMs > 2_500L) {
                    assertTrue("Long-gap last word span exceeded 1.5s cap: ${last.endMs - last.startMs}", last.endMs - last.startMs <= 1_500L)
                }
            }
        }

        // 1) Enhanced LRC with overlapping tags + trailing pause
        val lrcRaw = """
            [00:10.00]<00:10.00>Hello <00:10.10>world <00:10.15>now
            [00:25.00]<00:25.00>Next line
        """.trimIndent()
        val lrcDoc = LrcParser.parse(lrcRaw)
        assertNormalizedLine(lrcDoc.lines[0], lrcDoc.lines[1].timestampMs)

        // 2) TTML with overlapping spans and explicit non-overlapping endMs preservation check
        val ttmlRaw = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="00:05.000" end="00:08.000">
                  <span begin="00:05.000" end="00:05.600">First </span>
                  <span begin="00:05.400" end="00:06.000">second </span>
                  <span begin="00:06.000" end="00:09.500">tail</span>
                </p>
                <p begin="00:08.000" end="00:09.000">
                  <span begin="00:08.000" end="00:08.700">Explicit</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val ttmlRes = LyricsFormatParser.parseContent(ttmlRaw, "sample.ttml") as LyricsParseResult.Success
        assertNormalizedLine(ttmlRes.document.lines[0], ttmlRes.document.lines[1].timestampMs)
        assertEquals(8_700L, ttmlRes.document.lines[1].words.first().endMs)

        // 3) RichSync JSON
        val richJson = """
            [
              {"ts":1000,"te":5000,"l":[
                {"c":"One ","o":0,"d":800},
                {"c":"two ","o":400,"d":600},
                {"c":"three","o":1000,"d":4500}
              ]},
              {"ts":4000,"te":5500,"l":[{"c":"Second","o":0,"d":600}]}
            ]
        """.trimIndent()
        val richRes = LyricsFormatParser.parseContent(richJson, "rich.json") as LyricsParseResult.Success
        assertNormalizedLine(richRes.document.lines[0], richRes.document.lines[1].timestampMs)

        // 4) QRC plain text
        val qrcRaw = """
            [1000,6000]Alpha(1000,700) Beta(1500,600) Gamma(2100,4500)
            [5000,1000]End(5000,500)
        """.trimIndent()
        val qrcRes = LyricsFormatParser.parseContent(qrcRaw, "plain.qrc") as LyricsParseResult.Success
        assertNormalizedLine(qrcRes.document.lines[0], qrcRes.document.lines[1].timestampMs)

        // 5) YRC plain text
        val yrcRaw = """
            [1000,6000](1000,700,0)Alpha (1500,600,0)Beta (2100,4500,0)Gamma
            [5000,1000](5000,500,0)End
        """.trimIndent()
        val yrcRes = LyricsFormatParser.parseContent(yrcRaw, "plain.yrc") as LyricsParseResult.Success
        assertNormalizedLine(yrcRes.document.lines[0], yrcRes.document.lines[1].timestampMs)

        // 6) KRC plain text
        val krcRaw = """
            [1000,6000]<0,700,0>Alpha <500,600,0>Beta <1100,4500,0>Gamma
            [5000,1000]<0,500,0>End
        """.trimIndent()
        val krcRes = LyricsFormatParser.parseContent(krcRaw, "plain.krc") as LyricsParseResult.Success
        assertNormalizedLine(krcRes.document.lines[0], krcRes.document.lines[1].timestampMs)

        // Direct explicit non-overlapping endMs preserved without truncation
        val normalizedDirect = LrcParser.normalizeLineWordSpans(
            words = listOf(
                LrcWordSpan(startMs = 1_000L, endMs = 1_450L, text = "Hold "),
                LrcWordSpan(startMs = 1_450L, endMs = 2_400L, text = "note")
            ),
            lineStartMs = 1_000L,
            nextLineStartMs = 3_000L
        )
        assertEquals(2_400L, normalizedDirect.last().endMs)
    }

    @Test
    fun `playback state separates positionMs and output device latency settings round-trip`() = runBlocking {
        val fieldNames = PlaybackUiState::class.java.declaredFields.map { it.name }.toSet()
        assertFalse("PlaybackUiState must not carry positionMs", "positionMs" in fieldNames)

        val playbackPosGetter = runCatching {
            PlaybackController::class.java.getDeclaredMethod("getPlaybackPositionMs")
        }.getOrNull()
        assertNotNull("PlaybackController.playbackPositionMs StateFlow must exist", playbackPosGetter)

        assertEquals(-300L, LyricsOutputLatencyCodec.clamp(-999L))
        assertEquals(500L, LyricsOutputLatencyCodec.clamp(999L))
        assertEquals(180L, LyricsOutputLatencyCodec.clamp(180L))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        repo.resetLyricsOutputLatency()
        repo.setLyricsOutputLatency(AudioOutputDeviceType.BLUETOOTH, 800L) // clamped -> 500ms
        repo.setLyricsOutputLatency(AudioOutputDeviceType.WIRED_HEADSET, -450L) // clamped -> -300ms
        repo.setPerformanceMode(PerformanceMode.BALANCED)
        repo.setPerfMonitorEnabled(true)

        val settings = repo.settingsFlow.first()
        assertEquals(500L, settings.lyricsLatencyFor(AudioOutputDeviceType.BLUETOOTH))
        assertEquals(-300L, settings.lyricsLatencyFor(AudioOutputDeviceType.WIRED_HEADSET))
        assertEquals(0L, settings.lyricsLatencyFor(AudioOutputDeviceType.SPEAKER))
        assertEquals(PerformanceMode.BALANCED, settings.zephyrLab.performanceMode)
        assertTrue(settings.zephyrLab.perfMonitorEnabled)

        repo.resetLyricsOutputLatency(AudioOutputDeviceType.BLUETOOTH)
        val afterPartialReset = repo.getCurrentSettings()
        assertEquals(0L, afterPartialReset.lyricsLatencyFor(AudioOutputDeviceType.BLUETOOTH))
        assertEquals(-300L, afterPartialReset.lyricsLatencyFor(AudioOutputDeviceType.WIRED_HEADSET))
    }

    @Test
    fun `performance monitor downgrades effects on sustained jank and resets cleanly`() {
        val monitor = ZephyrPerformanceMonitor()
        monitor.setMonitoring(hudEnabled = true, mode = PerformanceMode.AUTO)

        var emittedNotice: String? = null
        val job = CoroutineScope(Dispatchers.Unconfined).launch {
            monitor.events.collect { emittedNotice = it }
        }

        // Primera ráfaga de jank sostenido (>= 10 de 30 frames) -> BALANCED
        for (i in 0 until 32) {
            monitor.recordSample(
                durationNanos = if (i % 2 == 0) 28_000_000L else 12_000_000L,
                isJank = (i % 2 == 0),
                uptimeMs = 1_000L + i * 16L
            )
        }
        assertEquals(EffectsLevel.BALANCED, monitor.snapshot.value.autoDowngradedEffectsLevel)
        assertEquals(EffectsLevel.BALANCED, monitor.effectiveEffectsLevel(EffectsLevel.MAX, PerformanceMode.AUTO))
        assertNotNull(emittedNotice)

        // Segunda ráfaga después del cooldown (4000ms) -> MIN
        for (i in 0 until 32) {
            monitor.recordSample(
                durationNanos = 35_000_000L,
                isJank = true,
                uptimeMs = 10_000L + i * 33L
            )
        }
        assertEquals(EffectsLevel.MIN, monitor.snapshot.value.autoDowngradedEffectsLevel)
        assertEquals(EffectsLevel.MIN, monitor.effectiveEffectsLevel(EffectsLevel.MAX, PerformanceMode.AUTO))

        // Reset limpia el nivel automático
        monitor.resetAutoDowngrade()
        assertNull(monitor.snapshot.value.autoDowngradedEffectsLevel)
        assertEquals(EffectsLevel.MAX, monitor.effectiveEffectsLevel(EffectsLevel.MAX, PerformanceMode.AUTO))
        job.cancel()
    }

    @Test
    fun `room migration 14 to 15 creates all 7 songs performance indices cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_14_15.db"
        val dbFile = context.getDatabasePath(dbName)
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
        sqlite.version = 14
        sqlite.close()

        val roomDb = Room.databaseBuilder(context, ZephyrDatabase::class.java, dbName)
            .addMigrations(ZephyrDatabase.MIGRATION_14_15, ZephyrDatabase.MIGRATION_15_16)
            .allowMainThreadQueries()
            .build()

        // Dispara apertura y valida esquema v15 en Room
        runBlocking {
            assertEquals(0, roomDb.songDao().getAllSongsSnapshot().size)
        }
        val indexNames = mutableSetOf<String>()
        roomDb.openHelper.writableDatabase.query("PRAGMA index_list('songs')").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) indexNames += cursor.getString(nameIdx)
            }
        }
        val expectedIndices = listOf(
            "index_songs_albumArtist",
            "index_songs_genre",
            "index_songs_year",
            "index_songs_durationMs",
            "index_songs_dateAdded",
            "index_songs_sampleRate",
            "index_songs_format"
        )
        expectedIndices.forEach { expected ->
            assertTrue("Missing migrated index: $expected in $indexNames", expected in indexNames)
        }
        roomDb.close()
        dbFile.delete()
    }

    @Test
    fun `terminal perf and lyrics latency commands update settings and monitor`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val koinApp = startKoin {
            androidContext(context)
            modules(appModule)
        }.koin

        val settingsRepo = koinApp.get<SettingsRepository>()
        val engine = koinApp.get<TerminalEngine>()

        assertFalse(engine.executeCommand("perf on").isError)
        assertTrue(settingsRepo.getCurrentSettings().zephyrLab.perfMonitorEnabled)

        assertFalse(engine.executeCommand("perf mode balanced").isError)
        assertEquals(PerformanceMode.BALANCED, settingsRepo.getCurrentSettings().zephyrLab.performanceMode)

        val status = engine.executeCommand("perf status")
        assertFalse(status.isError)
        assertTrue(status.message.contains("fps", ignoreCase = true))

        assertFalse(engine.executeCommand("perf off").isError)
        assertFalse(settingsRepo.getCurrentSettings().zephyrLab.perfMonitorEnabled)

        assertFalse(engine.executeCommand("lyrics latency bt 180").isError)
        assertEquals(180L, settingsRepo.getCurrentSettings().lyricsLatencyFor(AudioOutputDeviceType.BLUETOOTH))

        assertFalse(engine.executeCommand("lyrics latency reset").isError)
        assertEquals(0L, settingsRepo.getCurrentSettings().lyricsLatencyFor(AudioOutputDeviceType.BLUETOOTH))

        // Word offset & Lab debug terminal commands
        assertFalse(engine.executeCommand("lyrics wordoffset 145").isError)
        assertEquals(145, settingsRepo.getCurrentSettings().lyrics.wordOffsetMs)

        assertFalse(engine.executeCommand("lyrics wordoffset -450").isError)
        assertEquals(-300, settingsRepo.getCurrentSettings().lyrics.wordOffsetMs)

        assertFalse(engine.executeCommand("lyrics wordoffset reset").isError)
        assertEquals(0, settingsRepo.getCurrentSettings().lyrics.wordOffsetMs)

        assertFalse(engine.executeCommand("lab debug on").isError)
        assertTrue(settingsRepo.getCurrentSettings().zephyrLab.lyricsDebugOverlayEnabled)

        assertFalse(engine.executeCommand("lab debug off").isError)
        assertFalse(settingsRepo.getCurrentSettings().zephyrLab.lyricsDebugOverlayEnabled)
    }

    @Test
    fun `global glow halo cache preheats off-thread at half resolution within byte budget and reuses bitmaps cleanly`() = runBlocking {
        GlobalGlowHaloCache.invalidate()
        assertEquals(0, GlobalGlowHaloCache.cacheEntryCount())

        // Clave no contiene radio animado; el tamaño de caché está entre 8 y 16 MB
        val keyFields = GlowHaloKey::class.java.declaredFields.map { it.name }.toSet()
        assertFalse("GlowHaloKey must NOT contain radiusBucketPx", "radiusBucketPx" in keyFields)
        assertTrue(
            "Cache byte budget (${GlobalGlowHaloCache.MAX_CACHE_BYTES}) should be in 8..16 MB",
            GlobalGlowHaloCache.MAX_CACHE_BYTES in (8 * 1024 * 1024)..(16 * 1024 * 1024)
        )

        // En caché fría getIfReady es no-bloqueante y devuelve null sin generar en UI
        assertNull(
            GlobalGlowHaloCache.getIfReady(
                text = "Supernova",
                fontSizePx = 56f,
                typeface = null,
                weightValue = 700
            )
        )
        assertEquals(0, GlobalGlowHaloCache.cacheEntryCount())

        val lines = listOf(
            LrcLine(
                timestampMs = 1000L,
                text = "Supernova glow test",
                words = listOf(
                    LrcWordSpan(1000L, 1400L, "Supernova "),
                    LrcWordSpan(1400L, 1800L, "glow "),
                    LrcWordSpan(1800L, 2200L, "test")
                )
            ),
            LrcLine(
                timestampMs = 2500L,
                text = "Línea siguiente larga",
                words = listOf(
                    LrcWordSpan(2500L, 2900L, "Línea "),
                    LrcWordSpan(2900L, 3300L, "siguiente "),
                    LrcWordSpan(3300L, 3800L, "larga")
                )
            )
        )

        val maxRadius = GlobalGlowHaloCache.resolveMaxBlurRadiusPx(
            wordEffect = LyricsWordEffect.GLOW,
            haloMaxRadiusPx = 22f,
            intensity = 1.0f
        )
        GlobalGlowHaloCache.preheatLines(
            lines = lines,
            startIndex = 0,
            lookaheadLines = 2,
            fontSizePx = 56f,
            maxBlurRadiusPx = maxRadius,
            typeface = null,
            weightValue = 700,
            isFakeBold = true
        )

        val entry = GlobalGlowHaloCache.getIfReady(
            text = "Supernova",
            fontSizePx = 56f,
            typeface = null,
            weightValue = 700
        )
        assertNotNull("Expected preheated bitmap for 'Supernova'", entry)
        entry!!
        assertEquals(6, GlobalGlowHaloCache.cacheEntryCount())
        assertTrue(entry.rawBitmap.width <= GlobalGlowHaloCache.MAX_BITMAP_WIDTH_PX)
        assertTrue(entry.rawBitmap.height <= GlobalGlowHaloCache.MAX_BITMAP_HEIGHT_PX)
        // Media resolución 0.5x respecto al tamaño lógico
        assertTrue(
            "Expected half-resolution width <= 0.65 * logicalWidth (${entry.rawBitmap.width} vs ${entry.logicalWidthPx})",
            entry.rawBitmap.width <= (entry.logicalWidthPx * 0.65f)
        )
        assertTrue(entry.byteCount > 0)
        assertTrue(GlobalGlowHaloCache.cacheSizeBytes() <= GlobalGlowHaloCache.MAX_CACHE_BYTES)

        // Cambiar configuración invalida la caché actual y envía bitmaps mutables al pool de reúso
        GlobalGlowHaloCache.preheatLines(
            lines = lines,
            startIndex = 0,
            lookaheadLines = 0,
            fontSizePx = 72f,
            maxBlurRadiusPx = maxRadius,
            typeface = null,
            weightValue = 700,
            isFakeBold = true
        )
        assertTrue(GlobalGlowHaloCache.reusePoolCount() > 0)
        assertEquals(3, GlobalGlowHaloCache.cacheEntryCount())
        GlobalGlowHaloCache.invalidate()
    }

    @Test
    fun `wordOffsetMs and lyricsDebugOverlayEnabled persist in settings presets backup and report diagnostics accurately`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        repo.setLyricsWordOffsetMs(950)
        assertEquals(300, repo.getCurrentSettings().lyrics.wordOffsetMs)
        repo.setLyricsWordOffsetMs(-120)
        assertEquals(-120, repo.getCurrentSettings().lyrics.wordOffsetMs)

        // Preset round-trip
        val originalSettings = LyricsSettings(wordOffsetMs = -85, fontSizeSp = 28f)
        val encodedPreset = LyricsPresetCodec.encodePresets(listOf(LyricsPreset("Test", false, originalSettings)))
        val decodedPreset = LyricsPresetCodec.decodePresets(encodedPreset).first().settings
        assertEquals(-85, decodedPreset.wordOffsetMs)

        // ZephyrLab codec round-trip
        val labJson = CustomizationAndLabCodec.encodeLab(ZephyrLabSettings(lyricsDebugOverlayEnabled = true))
        val decodedLab = CustomizationAndLabCodec.decodeLab(labJson)
        assertTrue(decodedLab.lyricsDebugOverlayEnabled)

        // Backup round-trip via Koin
        val koinApp = startKoin {
            androidContext(context)
            modules(appModule)
        }.koin
        val backupManager = koinApp.get<ZephyrBackupManager>()
        val backupJson = backupManager.exportBackupJson()
        repo.setLyricsWordOffsetMs(0)
        assertEquals(0, repo.getCurrentSettings().lyrics.wordOffsetMs)
        val restoreReport = backupManager.importBackupJson(backupJson)
        assertTrue(restoreReport.success)
        assertEquals(-120, repo.getCurrentSettings().lyrics.wordOffsetMs)

        // Diagnóstico por palabra y efecto independiente del wordOffsetMs sobre la línea
        val doc = LrcDocument(
            lines = listOf(
                LrcLine(
                    timestampMs = 1000L,
                    text = "Uno dos tres",
                    words = listOf(
                        LrcWordSpan(1000L, 1500L, "Uno "),
                        LrcWordSpan(1500L, 2000L, "dos "),
                        LrcWordSpan(2000L, 2600L, "tres")
                    )
                ),
                LrcLine(timestampMs = 4000L, text = "Cuatro")
            ),
            sourceLabel = "local"
        )
        val song = Song(
            id = 1L, uri = "content://test/1.flac", fileName = "1.flac", folderPath = "/Music", folderUri = "tree://m",
            title = "Diag Song", artist = "Zephyr", album = "Lab", albumArtist = "Zephyr",
            year = 2026, genre = "Test", trackNumber = 1, discNumber = 1, durationMs = 10_000L,
            sizeBytes = 1000L, format = "FLAC", bitDepth = 24, sampleRate = 48000, bitrateKbps = 1000,
            channels = 2, lrcUri = null, isSingle = false, isFavorite = false, dateAdded = 0L, dateModified = 0L
        )
        // A los 1920ms con wordOffsetMs=+120ms -> palabra efectiva en 2040ms ("tres") mientras línea sigue siendo #0
        val report = buildLyricsDebugReport(
            song = song,
            lyrics = doc,
            activeIndex = 0,
            smoothClockMs = 1920L,
            lastPlayerSampleMs = 1880L,
            songOffsetMs = 0L,
            outputLatencyMs = 0L,
            wordOffsetMs = 120,
            effectiveQuality = LyricsQualityType.WORD_BY_WORD,
            effectiveSource = "local"
        )
        assertTrue(report.contains("Reloj suave: 1920 ms"))
        assertTrue(report.contains("Dif: +40 ms"))
        assertTrue(report.contains("Palabra activa #2 \"tres\" [2000..2600 ms]"))

        val activeWord = findActiveWordDebugInfo(doc.lines[0], 1920L + 120L)
        assertEquals(2, activeWord?.wordIndex)
        assertEquals(2000L, activeWord?.span?.startMs)
    }
}

package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.BuiltInFontCatalog
import com.example.model.DefaultEqPresets
import com.example.model.DefaultSmartPlaylists

/**
 * Base de datos local Room 100% offline.
 */
@Database(
    entities = [
        SongEntity::class,
        FolderEntity::class,
        PlaylistEntity::class,
        PlaylistSongCrossRef::class,
        EqPresetEntity::class,
        EqAssignmentEntity::class,
        PlaybackHistoryEntity::class,
        SmartPlaylistEntity::class,
        ScrobbleEntity::class,
        SavedLyricsEntity::class,
        PendingLastFmActionEntity::class,
        LastFmCacheEntity::class,
        DjTrackAnalysisEntity::class,
        MixProjectEntity::class,
        PendingLyricsJobEntity::class,
        HiddenSongEntity::class,
        FontFamilyEntity::class,
        FontVariantEntity::class,
        SongRatingEntity::class,
        OnlineRatingCacheEntity::class,
        PlaylistTransitionEntity::class,
        TagTextFixEntity::class,
        SongArtistEntity::class,
        AlbumReleaseTypeEntity::class
    ],
    version = 20,
    exportSchema = false
)
abstract class ZephyrDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun folderDao(): FolderDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun eqPresetDao(): EqPresetDao
    abstract fun playbackHistoryDao(): PlaybackHistoryDao
    abstract fun smartPlaylistDao(): SmartPlaylistDao
    abstract fun scrobbleDao(): ScrobbleDao
    abstract fun savedLyricsDao(): SavedLyricsDao
    abstract fun lastFmDao(): LastFmDao
    abstract fun djDao(): DjDao
    abstract fun pendingLyricsDao(): PendingLyricsDao
    abstract fun hiddenSongDao(): HiddenSongDao
    abstract fun fontDao(): FontDao
    abstract fun songRatingDao(): SongRatingDao
    abstract fun onlineRatingCacheDao(): OnlineRatingCacheDao
    abstract fun playlistTransitionDao(): PlaylistTransitionDao
    abstract fun tagTextFixDao(): TagTextFixDao
    abstract fun songArtistDao(): SongArtistDao
    abstract fun albumReleaseTypeDao(): AlbumReleaseTypeDao

    companion object {
        /**
         * Migración de v1 a v2: elimina canciones duplicadas conservando una sola fila por URI
         * y asegura el índice único sobre songs(uri).
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    DELETE FROM songs
                    WHERE id NOT IN (
                        SELECT MIN(id) FROM songs GROUP BY uri
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_songs_uri` ON `songs` (`uri`)")
            }
        }

        /**
         * Migración segura de v2 a v3:
         * - Agrega compositor, estadísticas de escucha y hash SHA-256 a songs
         * - Crea tabla playback_history con FK CASCADE hacia songs
         * - Crea tabla smart_playlists con índice único en name
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN composer TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE songs ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE songs ADD COLUMN lastPlayedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE songs ADD COLUMN totalPlayedMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE songs ADD COLUMN fileHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_playCount` ON `songs` (`playCount`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_lastPlayedAt` ON `songs` (`lastPlayedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `songId` INTEGER NOT NULL,
                        `playedAt` INTEGER NOT NULL,
                        `listenedMs` INTEGER NOT NULL,
                        FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_songId` ON `playback_history` (`songId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `smart_playlists` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `matchAll` INTEGER NOT NULL,
                        `rulesJson` TEXT NOT NULL,
                        `sortBy` TEXT NOT NULL,
                        `limitCount` INTEGER NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_smart_playlists_name` ON `smart_playlists` (`name`)")
            }
        }

        /**
         * Migración segura de v3 a v4: crea tabla local de scrobbles offline (.scrobbler.log).
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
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
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_playedAtEpochSec` ON `scrobbles` (`playedAtEpochSec`)")
            }
        }

        /**
         * Migración segura de v4 a v5: crea tabla local saved_lyrics para letras guardadas y búsqueda opcional LRCLIB.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_lyrics` (
                        `songUri` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `rawLrc` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `isSynced` INTEGER NOT NULL,
                        `hasWordTiming` INTEGER NOT NULL,
                        `hasTranslation` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`songUri`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_title_artist` ON `saved_lyrics` (`title`, `artist`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_lyrics_updatedAt` ON `saved_lyrics` (`updatedAt`)")
            }
        }

        /**
         * Migración segura de v5 a v6: agrega descripción y ruta de portada personalizada a playlists.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN description TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE playlists ADD COLUMN coverImagePath TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * Migración segura de v6 a v7:
         * - Extiende scrobbles para cola y estado de sincronización Last.fm (conservando filas existentes como LOCAL_ONLY)
         * - Crea tabla pending_lastfm_actions para Likes/Unlikes pendientes sin conexión
         * - Crea tabla lastfm_metadata_cache para caché offline de actividad, bio y similares
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE scrobbles ADD COLUMN albumArtist TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE scrobbles ADD COLUMN sourceType TEXT NOT NULL DEFAULT 'LOCAL'")
                db.execSQL("ALTER TABLE scrobbles ADD COLUMN syncStatus TEXT NOT NULL DEFAULT 'LOCAL_ONLY'")
                db.execSQL("ALTER TABLE scrobbles ADD COLUMN retryCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE scrobbles ADD COLUMN lastError TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE scrobbles ADD COLUMN syncedAtEpochSec INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_scrobbles_syncStatus` ON `scrobbles` (`syncStatus`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_lastfm_actions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `actionType` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `track` TEXT NOT NULL,
                        `createdAtEpochSec` INTEGER NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lastfm_actions_createdAtEpochSec` ON `pending_lastfm_actions` (`createdAtEpochSec`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lastfm_metadata_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_kind` ON `lastfm_metadata_cache` (`kind`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lastfm_metadata_cache_updatedAtMs` ON `lastfm_metadata_cache` (`updatedAtMs`)")
            }
        }

        /**
         * Migración segura de v7 a v8:
         * - Crea tabla `dj_track_analysis` para BPM, beatgrid, tonalidad, peaks y 8 hot cues por canción
         * - Crea tabla `mix_projects` para proyectos de mezclas pregrabadas y AutoDJ
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dj_track_analysis` (
                        `songUri` TEXT NOT NULL,
                        `bpm` REAL NOT NULL,
                        `firstBeatMs` INTEGER NOT NULL,
                        `beatGridJson` TEXT NOT NULL,
                        `musicalKey` TEXT NOT NULL,
                        `energyScore` REAL NOT NULL,
                        `waveformPeaksJson` TEXT NOT NULL,
                        `hotCuesJson` TEXT NOT NULL,
                        `analyzedSampleRate` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`songUri`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_bpm` ON `dj_track_analysis` (`bpm`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dj_track_analysis_updatedAtMs` ON `dj_track_analysis` (`updatedAtMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mix_projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `tracksJson` TEXT NOT NULL,
                        `targetSampleRateHz` INTEGER NOT NULL,
                        `exportFormatKey` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_mix_projects_updatedAtMs` ON `mix_projects` (`updatedAtMs`)")
            }
        }

        /**
         * Migración segura de v8 a v9:
         * - Extiende `saved_lyrics` con ranking de calidad, versión activa (`LOCAL`/`ONLINE`/`ORIGINAL`)
         *   y respaldo `previous*`/`online*` para revertir sin degradación
         * - Crea tabla `pending_lyrics_jobs` para reintentos pendientes de búsqueda/auto-mejora offline
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN qualityRank INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN activeVersion TEXT NOT NULL DEFAULT 'ONLINE'")
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN previousRawLrc TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN previousSource TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN previousQualityRank INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN onlineRawLrc TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN onlineSource TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE saved_lyrics ADD COLUMN onlineQualityRank INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE saved_lyrics
                    SET qualityRank = CASE
                        WHEN hasWordTiming = 1 THEN 3
                        WHEN isSynced = 1 THEN 2
                        ELSE 1
                    END,
                    onlineRawLrc = rawLrc,
                    onlineSource = source,
                    onlineQualityRank = CASE
                        WHEN hasWordTiming = 1 THEN 3
                        WHEN isSynced = 1 THEN 2
                        ELSE 1
                    END
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_lyrics_jobs` (
                        `songUri` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `reason` TEXT NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `lastAttemptAtMs` INTEGER NOT NULL,
                        `nextRetryAtMs` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        PRIMARY KEY(`songUri`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_lyrics_jobs_nextRetryAtMs` ON `pending_lyrics_jobs` (`nextRetryAtMs`)")
            }
        }

        /**
         * Migración segura de v9 a v10:
         * - Crea tabla `hidden_songs` para pistas ocultadas ("Quitar de la app") con instantánea
         *   de metadatos, playlists e historial para restaurar sin reescaneo.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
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
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_hidden_songs_uri` ON `hidden_songs` (`uri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_songs_hiddenAt` ON `hidden_songs` (`hiddenAt`)")
            }
        }

        /**
         * Migración segura de v10 a v11:
         * - Agrega `containerFormat`, `codecName`, `isPlayable` y `unsupportedReason`
         *   a las tablas `songs` y `hidden_songs` para detección real por contenido y manejo
         *   claro de códecs/contenedores incompatibles.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN containerFormat TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE songs ADD COLUMN codecName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE songs ADD COLUMN isPlayable INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE songs ADD COLUMN unsupportedReason TEXT DEFAULT NULL")

                db.execSQL("ALTER TABLE hidden_songs ADD COLUMN containerFormat TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE hidden_songs ADD COLUMN codecName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE hidden_songs ADD COLUMN isPlayable INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE hidden_songs ADD COLUMN unsupportedReason TEXT DEFAULT NULL")
            }
        }

        /**
         * Migración segura de v11 a v12:
         * - Crea tablas `font_families` y `font_variants` para el gestor completo de fuentes
         *   (Sistema, Incluidas, Importadas por SAF y Descargadas offline de Fontsource).
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `font_families` (
                        `id` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `familyName` TEXT NOT NULL,
                        `originKey` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `subsetsCsv` TEXT NOT NULL,
                        `weightsCsv` TEXT NOT NULL,
                        `supportsItalic` INTEGER NOT NULL,
                        `isVariable` INTEGER NOT NULL,
                        `axesJson` TEXT NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `licenseName` TEXT NOT NULL,
                        `licenseUrl` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_font_families_originKey` ON `font_families` (`originKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_font_families_isFavorite` ON `font_families` (`isFavorite`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_font_families_createdAt` ON `font_families` (`createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `font_variants` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `familyId` TEXT NOT NULL,
                        `weight` INTEGER NOT NULL,
                        `isItalic` INTEGER NOT NULL,
                        `subset` TEXT NOT NULL,
                        `filePath` TEXT,
                        `assetResName` TEXT,
                        `sizeBytes` INTEGER NOT NULL,
                        FOREIGN KEY(`familyId`) REFERENCES `font_families`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_font_variants_familyId` ON `font_variants` (`familyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_font_variants_familyId_weight_isItalic_subset` ON `font_variants` (`familyId`, `weight`, `isItalic`, `subset`)")
            }
        }

        /**
         * Migración segura de v12 a v13:
         * - Crea tabla `song_ratings` para calificaciones offline con clave estable (SHA-256)
         *   y respaldo por URI.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_ratings` (
                        `stableKey` TEXT NOT NULL,
                        `fallbackUri` TEXT NOT NULL,
                        `rating` REAL NOT NULL,
                        `ratedAtMs` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        PRIMARY KEY(`stableKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_ratings_fallbackUri` ON `song_ratings` (`fallbackUri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_ratings_rating` ON `song_ratings` (`rating`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_ratings_ratedAtMs` ON `song_ratings` (`ratedAtMs`)")
            }
        }

        /**
         * Migración segura de v13 a v14:
         * - Crea tabla `online_ratings_cache` para caché local (TTL configurable, 30 días por defecto)
         *   de valoraciones comunitarias (MusicBrainz/Discogs) y popularidad (Last.fm).
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `online_ratings_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `targetType` TEXT NOT NULL,
                        `stableKey` TEXT NOT NULL,
                        `displayTitle` TEXT NOT NULL,
                        `displayArtist` TEXT NOT NULL,
                        `displayAlbum` TEXT NOT NULL,
                        `mbId` TEXT NOT NULL,
                        `mbMatchedLabel` TEXT NOT NULL,
                        `mbRating` REAL,
                        `mbVoteCount` INTEGER NOT NULL,
                        `mbTagsJson` TEXT NOT NULL,
                        `mbGenresJson` TEXT NOT NULL,
                        `mbAmbiguous` INTEGER NOT NULL,
                        `lastFmListeners` INTEGER,
                        `lastFmPlayCount` INTEGER,
                        `lastFmTagsJson` TEXT NOT NULL,
                        `lastFmUrl` TEXT NOT NULL,
                        `discogsReleaseId` TEXT NOT NULL,
                        `discogsMatchedLabel` TEXT NOT NULL,
                        `discogsRating` REAL,
                        `discogsVoteCount` INTEGER NOT NULL,
                        `discogsAmbiguous` INTEGER NOT NULL,
                        `candidatesJson` TEXT NOT NULL,
                        `manualOverrideMbId` TEXT NOT NULL,
                        `manualOverrideDiscogsId` TEXT NOT NULL,
                        `fetchedAtMs` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_targetType` ON `online_ratings_cache` (`targetType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_stableKey` ON `online_ratings_cache` (`stableKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_fetchedAtMs` ON `online_ratings_cache` (`fetchedAtMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_mbRating` ON `online_ratings_cache` (`mbRating`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_online_ratings_cache_discogsRating` ON `online_ratings_cache` (`discogsRating`)")
            }
        }

        /**
         * Migración segura de v14 a v15:
         * - Añade índices SQLite en columnas de búsqueda y ordenamiento frecuentes de `songs`
         *   (`albumArtist`, `genre`, `year`, `durationMs`, `dateAdded`, `sampleRate`, `format`).
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_albumArtist` ON `songs` (`albumArtist`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_genre` ON `songs` (`genre`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_year` ON `songs` (`year`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_durationMs` ON `songs` (`durationMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_dateAdded` ON `songs` (`dateAdded`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_sampleRate` ON `songs` (`sampleRate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_songs_format` ON `songs` (`format`)")
            }
        }

        /**
         * Migración segura de v15 a v16:
         * - Añade columnas `lastPlaybackError` y `lastPlaybackErrorAt` a `songs` y `hidden_songs`
         *   para registrar fallos de ejecución sin bloquear canciones con `isPlayable = 0`.
         * - Restablece una sola vez (`isPlayable = 1`, `unsupportedReason = NULL`) en canciones
         *   marcadas previamente por errores de reproducción (AudioTrack, DSP, sink, Media3,
         *   decodificador, etc.) preservando intactos favoritos, calificaciones, historial y playlists,
         *   y manteniendo `isPlayable = 0` únicamente en fallos definitivos del analizador de cabecera.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `lastPlaybackError` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `lastPlaybackErrorAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hidden_songs` ADD COLUMN `lastPlaybackError` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `hidden_songs` ADD COLUMN `lastPlaybackErrorAt` INTEGER NOT NULL DEFAULT 0")

                val resetCondition = """
                    isPlayable = 0
                    AND (
                        unsupportedReason IS NULL
                        OR TRIM(unsupportedReason) = ''
                        OR (
                            LOWER(unsupportedReason) NOT LIKE '%drm%'
                            AND LOWER(unsupportedReason) NOT LIKE '%.m4p%'
                            AND LOWER(unsupportedReason) NOT LIKE '%dañad%'
                            AND LOWER(unsupportedReason) NOT LIKE '%truncad%'
                            AND LOWER(unsupportedReason) NOT LIKE '%incompleto%'
                            AND LOWER(unsupportedReason) NOT LIKE '%malformado%'
                            AND LOWER(unsupportedReason) NOT LIKE '%sin pista de audio%'
                            AND LOWER(unsupportedReason) NOT LIKE '%midi (%'
                            AND LOWER(unsupportedReason) NOT LIKE '%dsdiff comprimido%'
                            AND LOWER(unsupportedReason) NOT LIKE '%wma / asf%'
                            AND LOWER(unsupportedReason) NOT LIKE '%monkey''s audio%'
                            AND LOWER(unsupportedReason) NOT LIKE '%wavpack%'
                            AND LOWER(unsupportedReason) NOT LIKE '%true audio%'
                            AND LOWER(unsupportedReason) NOT LIKE '%dts suelto%'
                            AND LOWER(unsupportedReason) NOT LIKE '%aiff-c%'
                            AND LOWER(unsupportedReason) NOT LIKE '%perfil aac no soportado%'
                            AND LOWER(unsupportedReason) NOT LIKE '%en m4a no soportado%'
                            AND LOWER(unsupportedReason) NOT LIKE '%alac incompatible%'
                            AND LOWER(unsupportedReason) NOT LIKE '%archivo demasiado pequeño%'
                            AND LOWER(unsupportedReason) NOT LIKE '%archivo demasiado corto%'
                        )
                        OR LOWER(unsupportedReason) LIKE '%audio_track%'
                        OR LOWER(unsupportedReason) LIKE '%audiotrack%'
                        OR LOWER(unsupportedReason) LIKE '%unhandled%'
                        OR LOWER(unsupportedReason) LIKE '%sink%'
                        OR LOWER(unsupportedReason) LIKE '%dsp%'
                        OR LOWER(unsupportedReason) LIKE '%audioprocessor%'
                        OR LOWER(unsupportedReason) LIKE '%error_code_%'
                        OR LOWER(unsupportedReason) LIKE '%error de salida%'
                        OR LOWER(unsupportedReason) LIKE '%error al reproducir%'
                        OR LOWER(unsupportedReason) LIKE '%decodificador no disponible%'
                        OR LOWER(unsupportedReason) LIKE '%fallo de decodificaci%'
                        OR LOWER(unsupportedReason) LIKE '%media3%'
                        OR LOWER(unsupportedReason) LIKE '%mediacodec%'
                        OR LOWER(unsupportedReason) LIKE '%códec o contenedor no soportado%'
                        OR LOWER(unsupportedReason) LIKE '%codec o contenedor no soportado%'
                    )
                """.trimIndent()

                db.execSQL(
                    "UPDATE `songs` SET `isPlayable` = 1, `unsupportedReason` = NULL WHERE $resetCondition"
                )
                db.execSQL(
                    "UPDATE `hidden_songs` SET `isPlayable` = 1, `unsupportedReason` = NULL WHERE $resetCondition"
                )
            }
        }

        /**
         * Migración segura de v16 a v17:
         * - Agrega flags de playlist mixeada y mezcla automática a `playlists`.
         * - Crea la tabla `playlist_transitions` con parámetros de transición por par consecutivo (A -> B).
         */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `isMixed` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `autoMixEnabled` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `playlists` ADD COLUMN `autoMixSortModeKey` TEXT NOT NULL DEFAULT 'harmonic'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlist_transitions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `playlistId` INTEGER NOT NULL,
                        `pairIndex` INTEGER NOT NULL,
                        `fromSongId` INTEGER NOT NULL,
                        `toSongId` INTEGER NOT NULL,
                        `transitionTypeKey` TEXT NOT NULL,
                        `transitionCurveKey` TEXT NOT NULL,
                        `effectTypeKey` TEXT NOT NULL,
                        `effectParam` REAL NOT NULL,
                        `useBeats` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `beats` REAL NOT NULL,
                        `cueOutMs` INTEGER NOT NULL,
                        `cueInMs` INTEGER NOT NULL,
                        `matchBpm` INTEGER NOT NULL,
                        FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_playlist_transitions_playlistId` ON `playlist_transitions` (`playlistId`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_playlist_transitions_playlistId_pairIndex` ON `playlist_transitions` (`playlistId`, `pairIndex`)"
                )
            }
        }

        /**
         * Migración segura de v17 a v18:
         * - Crea tabla `tag_text_fixes` para recordar reparaciones de acentos "solo en la app"
         *   tras reescaneos y permitir deshacerlas.
         */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tag_text_fixes` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `songId` INTEGER NOT NULL,
                        `fieldName` TEXT NOT NULL,
                        `originalValue` TEXT NOT NULL,
                        `fixedValue` TEXT NOT NULL,
                        `fixedAtMs` INTEGER NOT NULL,
                        `isApplied` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tag_text_fixes_songId_fieldName` ON `tag_text_fixes` (`songId`, `fieldName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tag_text_fixes_isApplied` ON `tag_text_fixes` (`isApplied`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tag_text_fixes_fixedAtMs` ON `tag_text_fixes` (`fixedAtMs`)")
            }
        }

        /**
         * Migración de v18 a v19:
         * - Agrega artistsJson y artistDisplay a songs y hidden_songs
         * - Crea tabla song_artists con FK CASCADE hacia songs
         * - Crea tabla album_release_types para clasificación Álbum / EP
         */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `artistsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `songs` ADD COLUMN `artistDisplay` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `hidden_songs` ADD COLUMN `artistsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `hidden_songs` ADD COLUMN `artistDisplay` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_artists` (
                        `songId` INTEGER NOT NULL,
                        `artistName` TEXT NOT NULL,
                        `role` TEXT NOT NULL,
                        PRIMARY KEY(`songId`, `artistName`, `role`),
                        FOREIGN KEY(`songId`) REFERENCES `songs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artists_songId` ON `song_artists` (`songId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artists_artistName` ON `song_artists` (`artistName`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `album_release_types` (
                        `albumKey` TEXT NOT NULL,
                        `albumName` TEXT NOT NULL,
                        `albumArtist` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`albumKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_release_types_type` ON `album_release_types` (`type`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_release_types_source` ON `album_release_types` (`source`)")
            }
        }

        /**
         * Migración de v19 a v20:
         * Actualiza metadatos visibles de mezclas creadas por el motor DJ de
         * "MuZicBit DJ" / "MuZicBit DJ Engine" a "Demuvys DJ" / "Demuvys DJ Engine".
         */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE `songs` SET `artist` = 'Demuvys DJ' WHERE `artist` = 'MuZicBit DJ'")
                db.execSQL("UPDATE `songs` SET `albumArtist` = 'Demuvys DJ' WHERE `albumArtist` = 'MuZicBit DJ'")
                db.execSQL("UPDATE `songs` SET `artistDisplay` = REPLACE(`artistDisplay`, 'MuZicBit DJ', 'Demuvys DJ') WHERE `artistDisplay` LIKE '%MuZicBit DJ%'")
                db.execSQL("UPDATE `songs` SET `artistsJson` = REPLACE(`artistsJson`, 'MuZicBit DJ', 'Demuvys DJ') WHERE `artistsJson` LIKE '%MuZicBit DJ%'")
                db.execSQL("UPDATE `songs` SET `composer` = 'Demuvys DJ Engine' WHERE `composer` = 'MuZicBit DJ Engine'")

                db.execSQL("UPDATE `hidden_songs` SET `artist` = 'Demuvys DJ' WHERE `artist` = 'MuZicBit DJ'")
                db.execSQL("UPDATE `hidden_songs` SET `albumArtist` = 'Demuvys DJ' WHERE `albumArtist` = 'MuZicBit DJ'")
                db.execSQL("UPDATE `hidden_songs` SET `artistDisplay` = REPLACE(`artistDisplay`, 'MuZicBit DJ', 'Demuvys DJ') WHERE `artistDisplay` LIKE '%MuZicBit DJ%'")
                db.execSQL("UPDATE `hidden_songs` SET `artistsJson` = REPLACE(`artistsJson`, 'MuZicBit DJ', 'Demuvys DJ') WHERE `artistsJson` LIKE '%MuZicBit DJ%'")
                db.execSQL("UPDATE `hidden_songs` SET `composer` = 'Demuvys DJ Engine' WHERE `composer` = 'MuZicBit DJ Engine'")

                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `song_artists` (`songId`, `artistName`, `role`)
                    SELECT `songId`, 'Demuvys DJ', `role`
                    FROM `song_artists`
                    WHERE `artistName` = 'MuZicBit DJ'
                    """.trimIndent()
                )
                db.execSQL("DELETE FROM `song_artists` WHERE `artistName` = 'MuZicBit DJ'")
            }
        }

        fun build(context: Context): ZephyrDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ZephyrDatabase::class.java,
                "zephyr_music.db"
            )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                    MIGRATION_18_19,
                    MIGRATION_19_20
                )
                .build()
        }

        /** Garantiza que los 13 presets integrados existan en la base de datos. */
        suspend fun ensureDefaultPresetsSeeded(eqPresetDao: EqPresetDao) {
            val entities = DefaultEqPresets.builtInPresets.map { EqPresetEntity.fromDomain(it) }
            eqPresetDao.insertPresetsIgnore(entities)
        }

        /** Garantiza que las playlists inteligentes predeterminadas existan en Room. */
        suspend fun ensureDefaultSmartPlaylistsSeeded(smartPlaylistDao: SmartPlaylistDao) {
            val entities = DefaultSmartPlaylists.builtIn.map { SmartPlaylistEntity.fromDomain(it) }
            smartPlaylistDao.insertIgnore(entities)
        }

        /** Garantiza que la fuente del sistema y las fuentes incluidas existan en Room. */
        suspend fun ensureBuiltInFontsSeeded(fontDao: FontDao) {
            val families = BuiltInFontCatalog.entries.map { FontFamilyEntity.fromDomain(it) }
            fontDao.insertFamiliesIgnore(families)
            BuiltInFontCatalog.entries.forEach { rec ->
                val existing = fontDao.getVariantsForFamily(rec.id)
                if (existing.isEmpty() && rec.variants.isNotEmpty()) {
                    fontDao.insertVariants(rec.variants.map { FontVariantEntity.fromDomain(it) })
                }
            }
        }
    }
}

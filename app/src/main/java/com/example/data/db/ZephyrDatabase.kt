package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
        ScrobbleEntity::class
    ],
    version = 4,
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

        fun build(context: Context): ZephyrDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ZephyrDatabase::class.java,
                "zephyr_music.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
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
    }
}

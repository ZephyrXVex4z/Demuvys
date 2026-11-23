package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.DefaultEqPresets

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
        EqAssignmentEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class ZephyrDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun folderDao(): FolderDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun eqPresetDao(): EqPresetDao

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

        fun build(context: Context): ZephyrDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ZephyrDatabase::class.java,
                "zephyr_music.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }

        /** Garantiza que los 13 presets integrados existan en la base de datos. */
        suspend fun ensureDefaultPresetsSeeded(eqPresetDao: EqPresetDao) {
            val entities = DefaultEqPresets.builtInPresets.map { EqPresetEntity.fromDomain(it) }
            eqPresetDao.insertPresetsIgnore(entities)
        }
    }
}

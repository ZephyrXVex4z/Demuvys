package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
    version = 1,
    exportSchema = false
)
abstract class ZephyrDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun folderDao(): FolderDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun eqPresetDao(): EqPresetDao

    companion object {
        fun build(context: Context): ZephyrDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ZephyrDatabase::class.java,
                "zephyr_music.db"
            ).build()
        }

        /** Garantiza que los 13 presets integrados existan en la base de datos. */
        suspend fun ensureDefaultPresetsSeeded(eqPresetDao: EqPresetDao) {
            val entities = DefaultEqPresets.builtInPresets.map { EqPresetEntity.fromDomain(it) }
            eqPresetDao.insertPresetsIgnore(entities)
        }
    }
}

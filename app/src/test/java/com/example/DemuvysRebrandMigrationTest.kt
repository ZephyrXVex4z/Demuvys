// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.ZephyrDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DemuvysRebrandMigrationTest {

    @Test
    fun `MIGRATION_19_20 renames legacy MuZicBit DJ metadata in songs hidden_songs and song_artists`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "test_migration_19_20.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(19) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `songs` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `artist` TEXT NOT NULL,
                                `albumArtist` TEXT NOT NULL,
                                `artistDisplay` TEXT NOT NULL,
                                `artistsJson` TEXT NOT NULL,
                                `composer` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE `hidden_songs` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `artist` TEXT NOT NULL,
                                `albumArtist` TEXT NOT NULL,
                                `artistDisplay` TEXT NOT NULL,
                                `artistsJson` TEXT NOT NULL,
                                `composer` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE `song_artists` (
                                `songId` INTEGER NOT NULL,
                                `artistName` TEXT NOT NULL,
                                `role` TEXT NOT NULL,
                                PRIMARY KEY(`songId`, `artistName`, `role`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO `songs` (`id`, `artist`, `albumArtist`, `artistDisplay`, `artistsJson`, `composer`)
                            VALUES (1, 'MuZicBit DJ', 'MuZicBit DJ', 'MuZicBit DJ', '["MuZicBit DJ"]', 'MuZicBit DJ Engine')
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO `songs` (`id`, `artist`, `albumArtist`, `artistDisplay`, `artistsJson`, `composer`)
                            VALUES (2, 'Otro Artista', 'Otro Artista', 'Otro Artista', '["Otro Artista"]', 'Otro')
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO `hidden_songs` (`id`, `artist`, `albumArtist`, `artistDisplay`, `artistsJson`, `composer`)
                            VALUES (1, 'MuZicBit DJ', 'MuZicBit DJ', 'MuZicBit DJ', '["MuZicBit DJ"]', 'MuZicBit DJ Engine')
                            """.trimIndent()
                        )
                        db.execSQL("INSERT INTO `song_artists` (`songId`, `artistName`, `role`) VALUES (1, 'MuZicBit DJ', 'PRIMARY')")
                        db.execSQL("INSERT INTO `song_artists` (`songId`, `artistName`, `role`) VALUES (1, 'MuZicBit DJ', 'ALBUM_ARTIST')")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val db = helper.writableDatabase
        ZephyrDatabase.MIGRATION_19_20.migrate(db)

        db.query("SELECT `artist`, `albumArtist`, `artistDisplay`, `artistsJson`, `composer` FROM `songs` WHERE `id` = 1").use { c ->
            c.moveToFirst()
            assertEquals("Demuvys DJ", c.getString(0))
            assertEquals("Demuvys DJ", c.getString(1))
            assertEquals("Demuvys DJ", c.getString(2))
            assertEquals("[\"Demuvys DJ\"]", c.getString(3))
            assertEquals("Demuvys DJ Engine", c.getString(4))
        }
        db.query("SELECT `artist` FROM `songs` WHERE `id` = 2").use { c ->
            c.moveToFirst()
            assertEquals("Otro Artista", c.getString(0))
        }
        db.query("SELECT `artist`, `composer` FROM `hidden_songs` WHERE `id` = 1").use { c ->
            c.moveToFirst()
            assertEquals("Demuvys DJ", c.getString(0))
            assertEquals("Demuvys DJ Engine", c.getString(1))
        }
        db.query("SELECT COUNT(*) FROM `song_artists` WHERE `artistName` = 'MuZicBit DJ'").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM `song_artists` WHERE `artistName` = 'Demuvys DJ'").use { c ->
            c.moveToFirst()
            assertEquals(2, c.getInt(0))
        }

        db.close()
        helper.close()
        context.deleteDatabase(dbName)
    }
}

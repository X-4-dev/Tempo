package com.cappielloantonio.tempo.library.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.Executors

/**
 * An older library opened by this version. Version 2 to 3 (indexes) has a migration; version 4 adds the
 * smart playlist rule fields, which only a sync can fill, so a version 2 or 3 library is rebuilt and
 * synced again (plan 2026-10-21 Task B1; the update resets the app anyway, Task A0).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LibraryMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "library_migration_test.db"
    private var db: LibraryDatabase? = null

    @After
    fun tearDown() {
        db?.close()
        context.deleteDatabase(name)
    }

    /** A version 2 file (its schema as Room created it then) holding one album with one song. */
    private fun versionTwo() {
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            javaClass.getResourceAsStream("/library_v2_schema.sql")!!.bufferedReader().readLines()
                .filter { it.isNotBlank() }
                .forEach(old::execSQL)
            old.execSQL("INSERT INTO album (id, name, song_count, duration, min_year, max_year, compilation, imported_at, created_at, seen_scan) VALUES ('a1', 'Kept', 1, 0, 0, 1999, 0, 0, 5, 1)")
            old.execSQL("INSERT INTO song (id, album_id, title, track, disc, year, duration, bit_rate, sample_rate, bit_depth, channels, size, created_at, seen_scan) VALUES ('s1', 'a1', 'Kept too', 1, 1, 1999, 60, 0, 0, 0, 2, 0, 5, 1)")
            old.version = 2
        }
    }

    private fun indexes(table: String): Set<String> =
        db!!.openHelper.readableDatabase.query("PRAGMA index_list(`$table`)").use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }

    @Test
    fun aVersionTwoLibraryIsRebuiltWithTheRuleFieldTables() {
        versionTwo()

        db = LibraryDatabase.open(context, name)

        // Room reads off the main thread
        Executors.newSingleThreadExecutor().submit {
            assertEquals(null, db!!.browseDao().album("a1"))
            assertTrue(indexes("song_value").isNotEmpty())
            assertEquals(4, db!!.openHelper.readableDatabase.version)
            val album = indexes("album")
            assertTrue(album.toString(), album.containsAll(listOf("index_album_created_at_id", "index_album_max_year_created_at_id", "index_album_library_id")))
        }.get()
    }
}

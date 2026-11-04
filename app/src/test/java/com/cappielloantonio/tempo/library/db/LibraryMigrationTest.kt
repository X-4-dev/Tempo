package com.cappielloantonio.tempo.library.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.Executors

/**
 * An older library opened by this version. Version 9 to 10 (the genre rows' song rowids, filled in the
 * background) has a migration. Anything older is rebuilt and synced again: migrations 2 to 8 were
 * pruned once every device was on 9 or later (code health LIB-X1, owner 2026-11-04).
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
            assertEquals(10, db!!.openHelper.readableDatabase.version)
            val album = indexes("album")
            assertTrue(album.toString(), album.containsAll(listOf("index_album_created_at_id", "index_album_max_year_created_at_id", "index_album_library_id")))
        }.get()
    }

    /** A version 4 file (Room's schema then) with an album, a loved and played song, a loved artist and a finished sync. */
    private fun versionFour() {
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            javaClass.getResourceAsStream("/library_v4_schema.sql")!!.bufferedReader().readLines()
                .filter { it.isNotBlank() }
                .forEach(old::execSQL)
            old.execSQL("INSERT INTO album (id, name, song_count, duration, min_year, max_year, compilation, imported_at, created_at, seen_scan, rating) VALUES ('a1', 'Kept', 1, 0, 0, 1999, 0, 0, 5, 1, 0)")
            old.execSQL("INSERT INTO song (id, album_id, title, track, disc, year, duration, bit_rate, sample_rate, bit_depth, channels, size, created_at, seen_scan) VALUES ('s1', 'a1', 'Kept too', 1, 1, 1999, 60, 0, 0, 0, 2, 0, 5, 1)")
            old.execSQL("INSERT INTO song_facts (song_rowid, original_year, compilation, play_count, play_date, rating, starred, starred_at) VALUES (1, 0, 0, 3, 700, 0, 1, 600)")
            old.execSQL("INSERT INTO loved_artist (artist_id) VALUES ('ar1')")
            old.execSQL("INSERT INTO sync_state (id, scan_id, next_offset, stage_first_total, stage_last_total, stage_received, sweep_ok, scan_moved, started_at, finished_at, pending_watermark, watermark, ready_genres, ready_artists, ready_albums, ready_songs, full_scan_done, last_success_at, listening_mark) VALUES (1, 1, 0, -1, -1, 0, '', 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 0, 0)")
            old.version = 4
        }
    }

    @Test
    fun aVersionFourLibraryIsRebuiltToo() {
        // Migrations 2 to 8 are pruned (code health LIB-X1, owner 2026-11-04): a library below version
        // 9 starts empty and is synced again
        versionFour()

        db = LibraryDatabase.open(context, name)

        Executors.newSingleThreadExecutor().submit {
            val dao = db!!.browseDao()
            assertEquals(null, dao.album("a1"))
            assertTrue(dao.lovedSongs().isEmpty())
            assertEquals(null, db!!.syncDao().state())
            assertEquals(10, db!!.openHelper.readableDatabase.version)
        }.get()
    }

    @Test
    fun theListeningIndexesAreThereOnEveryOpen() {
        versionFour()

        db = LibraryDatabase.open(context, name)

        Executors.newSingleThreadExecutor().submit {
            assertTrue(indexes("song_facts").containsAll(listOf("song_facts_loved", "song_facts_played", "song_facts_rated", "song_facts_counted")))
            assertTrue(indexes("album").contains("album_rated"))
        }.get()
    }

    private fun count(sql: String): Int =
        db!!.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

    /** A version 9 file: two songs in a genre, its genre rows without the song_rowid column and its index. */
    private fun versionNine() {
        LibraryDatabase.open(context, name).apply { openHelper.writableDatabase; close() }
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            // Back to version 9's genre rows (the SQLite here can drop a column)
            old.execSQL("DROP INDEX ${com.cappielloantonio.tempo.search.SearchSql.GENRE_ROWID_INDEX}")
            old.execSQL("ALTER TABLE song_genre DROP COLUMN song_rowid")
            old.execSQL("INSERT INTO genre (id, name, song_count, album_count, seen_scan) VALUES ('g1', 'Pop', 2, 1, 1)")
            for ((rowid, id) in listOf(7 to "s1", 9 to "s2")) {
                old.execSQL("INSERT INTO song (rowid, id, album_id, title, track, disc, year, duration, bit_rate, sample_rate, bit_depth, channels, size, created_at, seen_scan) "
                    + "VALUES ($rowid, '$id', 'a1', 'Song $id', 1, 1, 2015, 60, 320, 44100, 16, 2, 0, 5, 1)")
            }
            old.execSQL("INSERT INTO song_genre (song_id, genre_id) VALUES ('s1', 'g1'), ('s2', 'g1')")
            old.version = 9
        }
    }

    @Test
    fun migratesNineToTenKeepingTheGenreRowsForTheBackgroundFill() {
        versionNine()
        db = androidx.room.Room.databaseBuilder(context, LibraryDatabase::class.java, name)
            .addMigrations(LibraryDatabase.MIGRATION_9_10)
            .addCallback(LibraryDatabase.TRIGGERS)
            .build()

        Executors.newSingleThreadExecutor().submit {
            val raw = db!!.openHelper.writableDatabase
            assertEquals(10, raw.version)
            // The rows are kept, their rowids not filled yet, and the search reads genres the old way
            assertEquals(2, count("SELECT COUNT(*) FROM song_genre WHERE song_rowid = 0"))
            assertFalse(GenreRowids.indexed(raw))
            var after: Long? = GenreRowids.start(raw)
            while (after != null) after = GenreRowids.step(raw, after)
            assertTrue(GenreRowids.indexed(raw))
            assertEquals(7, count("SELECT song_rowid FROM song_genre WHERE song_id = 's1'"))
            assertEquals(9, count("SELECT song_rowid FROM song_genre WHERE song_id = 's2'"))
        }.get()
    }

}

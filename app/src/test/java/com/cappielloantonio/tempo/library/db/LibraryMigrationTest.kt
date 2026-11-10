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
 * An older library opened by this version. None has a migration: version 11's word index needs every
 * name folded again (LIB-1), so anything older is rebuilt and synced again. Migrations 2 to 8 were
 * pruned once every device was on 9 or later (code health LIB-X1, owner 2026-11-04), 9 to 10 with
 * version 11.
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
            assertEquals(12, db!!.openHelper.readableDatabase.version)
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
            assertEquals(12, db!!.openHelper.readableDatabase.version)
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

    /** A file numbered version 10 (made with this schema; only the number decides): an album, a song and a finished sync. */
    private fun versionTen() {
        LibraryDatabase.open(context, name).apply { openHelper.writableDatabase; close() }
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            old.execSQL("INSERT INTO album (id, name, song_count, duration, min_year, max_year, compilation, imported_at, created_at, seen_scan, rating) VALUES ('a1', 'Αγάπη', 1, 0, 0, 1999, 0, 0, 5, 1, 0)")
            old.execSQL("INSERT INTO song (id, album_id, title, track, disc, year, duration, bit_rate, sample_rate, bit_depth, channels, size, created_at, seen_scan) "
                + "VALUES ('s1', 'a1', 'Αγάπη μου', 1, 1, 2015, 60, 320, 44100, 16, 2, 0, 5, 1)")
            old.execSQL("INSERT INTO sync_state (id, scan_id, next_offset, stage_first_total, stage_last_total, stage_received, sweep_ok, scan_moved, started_at, finished_at, pending_watermark, watermark, ready_genres, ready_artists, ready_albums, ready_songs, full_scan_done, last_success_at, listening_mark) VALUES (1, 1, 0, -1, -1, 0, '', 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 0, 0)")
            old.version = 10
        }
    }

    @Test
    fun aVersionElevenLibraryIsWiped() {
        // Version 12 (AudioMuse, spec 2026-11-09 §5.3) has no migration: the library is synced again
        versionTen()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 11 }

        db = LibraryDatabase.open(context, name)

        Executors.newSingleThreadExecutor().submit {
            assertEquals(null, db!!.browseDao().album("a1"))
            assertEquals(null, db!!.syncDao().state())
            assertEquals(0, count("SELECT COUNT(*) FROM song"))
            assertEquals(12, db!!.openHelper.readableDatabase.version)
            assertEquals(0, count("SELECT COUNT(*) FROM song_same_audio"))
            // The new deletion triggers are there on the rebuilt file
            assertEquals(2, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name IN ('album_gone', 'artist_gone')"))
        }.get()
    }

    @Test
    fun aVersionTenLibraryIsRebuiltForTheFoldedWordIndex() {
        // LIB-1: its word index holds Greek names with their accents; folding them needs every name again
        versionTen()

        db = LibraryDatabase.open(context, name)

        Executors.newSingleThreadExecutor().submit {
            assertEquals(null, db!!.browseDao().album("a1"))
            assertEquals(null, db!!.syncDao().state())
            assertEquals(0, count("SELECT COUNT(*) FROM song"))
            assertEquals(12, db!!.openHelper.readableDatabase.version)
            // The word indexes' update triggers are there for the new tables
            assertEquals(6, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'room_fts_content_sync_%_UPDATE'"))
        }.get()
    }

}

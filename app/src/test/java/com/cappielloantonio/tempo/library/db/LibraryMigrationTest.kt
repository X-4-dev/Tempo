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
 * synced again (plan 2026-10-21 Task B1; the update resets the app anyway, Task A0). Version 4 to 5 (album
 * loves, the listening check's flag) has a migration, and so have version 5 to 6 (synced artist data) and 6 to 7
 * (indexes for the unified search).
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
            assertEquals(8, db!!.openHelper.readableDatabase.version)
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
    fun aVersionFourLibraryKeepsItsRowsAndGainsAlbumLoves() {
        // Album loves (Home's Starred albums from the local copy, FOLLOWUPS 1.13, 2) need a table of their
        // own; a 48-minute resync for it would be too dear
        versionFour()

        db = LibraryDatabase.open(context, name)

        Executors.newSingleThreadExecutor().submit {
            val dao = db!!.browseDao()
            assertEquals("Kept", dao.album("a1")?.name)
            assertEquals(listOf("s1"), dao.lovedSongs().map { it.id })
            assertTrue(dao.lovedAlbums().isEmpty())
            // Not known until the listening check has read them from the server
            assertEquals(false, db!!.syncDao().state()?.listeningChecked)
            assertEquals(true, db!!.syncDao().state()?.fullScanDone)
            assertEquals(8, db!!.openHelper.readableDatabase.version)
        }.get()
    }

    /**
     * A version 5 file with a song and a finished sync: version 6 as Room makes it, with the artist data
     * tables and the two sync_state columns taken out again (no schema export or room-testing here).
     */
    private fun versionFive() {
        val current = LibraryDatabase.open(context, name)
        Executors.newSingleThreadExecutor().submit {
            current.syncDao().upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Kept")))
            current.syncDao().saveState(SyncStateRow(fullScanDone = true, readySongs = true))
        }.get()
        current.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            listOf("artist_data", "artist_similar", "artist_top_song").forEach { old.execSQL("DROP TABLE `$it`") }
            old.execSQL("ALTER TABLE sync_state DROP COLUMN artist_data_mark")
            old.execSQL("ALTER TABLE sync_state DROP COLUMN ready_artist_data")
            old.execSQL("ALTER TABLE sync_state DROP COLUMN waiting_for_scan")
            old.execSQL("ALTER TABLE sync_state DROP COLUMN artist_data_pass")
            old.execSQL("ALTER TABLE sync_state DROP COLUMN artist_data_offset")
            old.version = 5
        }
    }

    @Test
    fun migratesFiveToEightKeepingSongs() {
        versionFive()

        // No destructive fallback: a migration that leaves the schema wrong fails Room's check instead of wiping
        db = androidx.room.Room.databaseBuilder(context, LibraryDatabase::class.java, name)
            .addMigrations(LibraryDatabase.MIGRATION_5_6, LibraryDatabase.MIGRATION_6_7, LibraryDatabase.MIGRATION_7_8)
            .addCallback(LibraryDatabase.TRIGGERS)
            .build()

        Executors.newSingleThreadExecutor().submit {
            assertEquals("Kept", db!!.browseDao().songsByIds(listOf("s1")).single().title)
            val state = db!!.syncDao().state()!!
            assertEquals(true, state.fullScanDone)
            // No watermark yet: the next sync fetches all artist data
            assertEquals(null, state.artistDataMark)
            assertEquals(false, state.readyArtistData)
            assertEquals(null, db!!.syncDao().maxArtistDataChangedAt())
            assertEquals(emptyList<String>(), db!!.browseDao().topSongIds("ar1"))
            assertEquals(8, db!!.openHelper.readableDatabase.version)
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

    /** A version 6 file with a song and a finished sync: version 7 as Room makes it, without its new indexes. */
    private fun versionSix() {
        val current = LibraryDatabase.open(context, name)
        Executors.newSingleThreadExecutor().submit {
            current.syncDao().upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Kept", disc = 1, track = 2)))
            current.syncDao().saveState(SyncStateRow(fullScanDone = true, readySongs = true))
        }.get()
        current.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            listOf("index_song_album_id_disc_track", "index_song_library_id", "index_song_album_artist_id", "index_song_sort_title_id",
                "index_song_created_at_id", "index_song_artist_artist_id", "song_facts_rated", "song_facts_counted").forEach { old.execSQL("DROP INDEX `$it`") }
            old.execSQL("CREATE INDEX `index_song_album_id` ON `song` (`album_id`)")
            old.version = 6
        }
    }

    @Test
    fun migratesSixToEightKeepingSongsAndAddingTheIndexes() {
        versionSix()

        // No destructive fallback: an index the entities declare but the migration forgot fails Room's check
        db = androidx.room.Room.databaseBuilder(context, LibraryDatabase::class.java, name)
            .addMigrations(LibraryDatabase.MIGRATION_6_7, LibraryDatabase.MIGRATION_7_8)
            .addCallback(LibraryDatabase.TRIGGERS)
            .build()

        Executors.newSingleThreadExecutor().submit {
            assertEquals("Kept", db!!.browseDao().songsByIds(listOf("s1")).single().title)
            assertEquals(true, db!!.syncDao().state()!!.fullScanDone)
            val song = indexes("song")
            assertTrue(song.toString(), song.containsAll(listOf("index_song_album_id_disc_track", "index_song_library_id", "index_song_album_artist_id",
                "index_song_sort_title_id", "index_song_created_at_id")))
            assertTrue(song.toString(), "index_song_album_id" !in song)
            assertTrue(indexes("song_artist").contains("index_song_artist_artist_id"))
            assertTrue(indexes("song_facts").containsAll(listOf("song_facts_rated", "song_facts_counted")))
            assertEquals(8, db!!.openHelper.readableDatabase.version)
        }.get()
    }

    /** A version 7 file with an album and its song: version 8 as Room makes it, with the word indexes as they were (title and name only). */
    private fun versionSeven() {
        val current = LibraryDatabase.open(context, name)
        Executors.newSingleThreadExecutor().submit {
            current.syncDao().upsertAlbums(listOf(AlbumRow(id = "a1", name = "Badlands", albumArtist = "Halsey")))
            current.syncDao().upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Nightmare", artist = "Halsey", album = "Badlands")))
        }.get()
        current.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
            for ((fts, content, column) in listOf(Triple("song_fts", "song", "title"), Triple("album_fts", "album", "name"))) {
                listOf("BEFORE_UPDATE", "BEFORE_DELETE", "AFTER_UPDATE", "AFTER_INSERT").forEach { old.execSQL("DROP TRIGGER room_fts_content_sync_${fts}_$it") }
                old.execSQL("DROP TABLE `$fts`")
                old.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `$fts` USING FTS4(`$column` TEXT, tokenize=unicode61 `remove_diacritics=2`, content=`$content`)")
                old.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_${fts}_AFTER_INSERT AFTER INSERT ON `$content` BEGIN INSERT INTO `$fts`(`docid`, `$column`) VALUES (NEW.`rowid`, NEW.`$column`); END")
                old.execSQL("INSERT INTO `$fts`(`$fts`) VALUES('rebuild')")
            }
            old.version = 7
        }
    }

    private fun matches(fts: String, words: String): Int =
        db!!.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$fts` WHERE `$fts` MATCH ?", arrayOf(words)).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun migratesSevenToEightIndexingArtistsAndAlbums() {
        versionSeven()

        // No destructive fallback: an index or trigger unlike Room's fails its check instead of wiping
        db = androidx.room.Room.databaseBuilder(context, LibraryDatabase::class.java, name)
            .addMigrations(LibraryDatabase.MIGRATION_7_8)
            .addCallback(LibraryDatabase.TRIGGERS)
            .build()

        Executors.newSingleThreadExecutor().submit {
            // The kept rows, indexed again with their artist and album
            assertEquals(1, matches("song_fts", "nightmare halsey"))
            assertEquals(1, matches("song_fts", "nightmare badlands"))
            assertEquals(1, matches("album_fts", "badlands halsey"))
            // The new triggers index what the sync writes next
            db!!.syncDao().upsertSongs(listOf(SongRow(id = "s2", albumId = "a1", title = "Gasoline", artist = "Halsey", album = "Badlands")))
            assertEquals(1, matches("song_fts", "gasoline halsey"))
            assertEquals(2, matches("song_fts", "halsey"))
            assertEquals(8, db!!.openHelper.readableDatabase.version)
        }.get()
    }
}

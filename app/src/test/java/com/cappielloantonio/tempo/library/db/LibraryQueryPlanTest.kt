package com.cappielloantonio.tempo.library.db

import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * How SQLite runs the queries pages read on start-up and in the catalogues: on the owner's 1.44 M
 * song library a query that reads every album row, or sorts a whole table, took seconds with a cold
 * disk cache (emulator pass 2026-10-17). Each plan is checked with its parameters bound, as the app
 * binds them: literal NULLs would let SQLite simplify the plan away.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LibraryQueryPlanTest {
    private lateinit var db: LibraryDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java).allowMainThreadQueries().addCallback(LibraryDatabase.TRIGGERS).build()
    }

    @After
    fun tearDown() = db.close()

    /** The query plan of [sql], each `:name` bound from [args] (missing ones are null). */
    private fun plan(sql: String, args: Map<String, Any?> = emptyMap()): String {
        val names = Regex(":(\\w+)").findAll(sql).map { it.groupValues[1] }.toList()
        val query = SimpleSQLiteQuery("EXPLAIN QUERY PLAN " + sql.replace(Regex(":\\w+"), "?"), names.map { args[it] }.toTypedArray())
        return db.openHelper.readableDatabase.query(query).use { cursor ->
            buildString { while (cursor.moveToNext()) appendLine(cursor.getString(cursor.getColumnIndexOrThrow("detail"))) }
        }
    }

    private fun assertNoSort(plan: String) = assertFalse(plan, plan.contains("TEMP B-TREE"))

    @Test
    fun flashbacksDecadesLookUpTheYearIndex() {
        for (lib in listOf(null, 1)) {
            val plan = plan(BrowseDao.DECADES_WITH_MUSIC, mapOf("maxYear" to 2026, "lib" to lib))
            assertTrue("lib $lib: $plan", plan.contains("index_album_max_year"))
            assertFalse("lib $lib: $plan", plan.contains("SCAN album"))
        }
    }

    @Test
    fun newReleasesReadOnlyTheAlbumsShownInOrder() {
        val plan = plan(BrowseDao.ALBUMS_OF_YEAR, mapOf("year" to 2026, "size" to 20))
        assertTrue(plan, plan.contains("index_album_max_year_created_at_id"))
        assertNoSort(plan)
    }

    @Test
    fun recentlyAddedIsReadInIndexOrder() {
        val plan = plan(BrowseDao.NEWEST_ALBUMS, mapOf("size" to 20))
        assertTrue(plan, plan.contains("index_album_created_at_id"))
        assertNoSort(plan)
    }

    @Test
    fun theCataloguesCountAnIndex() {
        // CountedPagingSource's counts: Room's own, COUNT(*) FROM (the ordered query), reads every row
        for (lib in listOf(null, 1)) {
            val albums = plan(BrowseDao.ALBUM_COUNT, mapOf("lib" to lib))
            assertTrue("lib $lib: $albums", albums.contains("COVERING INDEX"))
        }
        val artists = plan(BrowseDao.ARTIST_COUNT)
        assertTrue(artists, artists.contains("COVERING INDEX"))
    }

    @Test
    fun theCataloguesPagesNeedNoSort() {
        for (sql in listOf(BrowseDao.ALBUMS_BY_NAME, BrowseDao.ALBUMS_BY_ARTIST, BrowseDao.ALBUMS_BY_YEAR, BrowseDao.ALBUMS_NEWEST, BrowseDao.ARTISTS_BY_NAME)) {
            for (lib in listOf(null, 1)) assertNoSort(plan("$sql LIMIT 60 OFFSET 120", mapOf("lib" to lib)))
        }
    }

    @Test
    fun theFolderIndexWithoutALibraryReadsNoAlbum() {
        val plan = plan(BrowseDao.ALBUM_ARTISTS_ALL)
        assertFalse(plan, plan.contains("SEARCH a ") || plan.contains("SCAN album"))
        assertNoSort(plan)
    }

    @Test
    fun anAlbumsSongsAreFoundByIndex() {
        val plan = plan(BrowseDao.SONGS_OF_ALBUM, mapOf("albumId" to "a"))
        assertTrue(plan, plan.contains("USING INDEX index_song_album_id"))
    }

    @Test
    fun theSyncedLibrariesFindTheirAlbumsByIndex() {
        val plan = plan(BrowseDao.SYNCED_LIBRARIES)
        assertTrue(plan, plan.contains("index_album_library_id"))
    }

    @Test
    fun randomSamplesWithoutALibraryReadOnlyIndexes() {
        val years = plan(BrowseDao.ALBUM_IDS_OF_YEARS_ALL, mapOf("fromYear" to 2000, "toYear" to 2009))
        assertTrue(years, years.contains("COVERING INDEX"))
        val songs = plan(BrowseDao.SONG_IDS_ALL)
        assertTrue(songs, songs.contains("COVERING INDEX"))
    }

    // ---- Home's listening sections from the local copy (FOLLOWUPS 1.13, 2) ------------------------

    @Test
    fun lovedSongsReadOnlyTheLovedRowsNewestFirst() {
        // One rule-fields row per song: 1.6 M on the owner's library, a handful loved
        val plan = plan(BrowseDao.LOVED_SONGS)
        assertTrue(plan, plan.contains("song_facts_loved"))
        assertNoSort(plan)
    }

    @Test
    fun recentlyPlayedReadsThePlayedRowsNewestFirst() {
        for (lib in listOf(null, 1)) {
            val plan = plan(BrowseDao.PLAYED_ALBUM_IDS, mapOf("lib" to lib))
            assertTrue("lib $lib: $plan", plan.contains("song_facts_played"))
            assertNoSort(plan)
        }
    }
}

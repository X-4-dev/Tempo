package com.cappielloantonio.tempo.library.db

import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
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
    fun theRandomOrdersSortAnIndexAndReadOnlyThePagesRows() {
        // LIB-P4/P5: sorting the table read every album row, 3.5 s cold on 199 k albums
        for (lib in listOf(null, 1)) {
            val args = mapOf("lib" to lib, "seed" to 7L, "limit" to 60, "offset" to 120)
            val albums = plan(BrowseDao.ALBUMS_RANDOM, args)
            assertTrue("lib $lib: $albums", albums.contains("COVERING INDEX index_album_library_id"))
            assertFalse("lib $lib: $albums", albums.contains("SCAN album\n"))
            val artists = plan(BrowseDao.ARTISTS_RANDOM, args)
            assertTrue("lib $lib: $artists", artists.contains("COVERING INDEX index_artist_sort_name_id"))
            assertFalse("lib $lib: $artists", artists.contains("SCAN artist\n"))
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

    @Test
    fun aTagsPageReadsItsSongsValuesByTheSongIndex() {
        // The kind-first key walked every mood and vocals row (4 M on production) per chunk: 5 h for a
        // full re-read (device check 2026-11-22). A tags page reads what it has stored, to write only what changed
        val plan = plan(SyncDao.VALUES_OF_KINDS.replace("(:rowids)", "(:a, :b)").replace("(:kinds)", "(:k1, :k2, :k3)"),
            mapOf("a" to 1L, "b" to 2L, "k1" to 1, "k2" to 2, "k3" to 3))
        assertTrue(plan, plan.contains("index_song_value_song_rowid"))
    }

    @Test
    fun trackInfoReadsASongsValuesByTheSongIndex() {
        // kind = ? walked the kind-first key: 20 s a kind on production, Track info a minute (device check 2026-11-23)
        val plan = plan(BrowseDao.VALUES_OF_SONG, mapOf("songRowid" to 1L, "kind" to 1))
        assertTrue(plan, plan.contains("index_song_value_song_rowid"))
    }

    // ---- Home's listening sections from the local copy (FOLLOWUPS 1.13, 2) ------------------------

    @Test
    fun lovedSongsReadOnlyTheLovedRowsNewestFirst() {
        // One rule-fields row per song: 1.6 M on the owner's library, a handful loved
        val plan = plan(BrowseDao.LOVED_SONGS)
        assertTrue(plan, plan.contains("song_facts_loved"))
        assertNoSort(plan)
    }

    // ---- Version 7's indexes (2026-10-29): what scanned the song table before ----

    /** The plan of a query the unified search builds, with its values bound. */
    private fun plan(query: androidx.sqlite.db.SupportSQLiteQuery): String {
        val explain = object : androidx.sqlite.db.SupportSQLiteQuery {
            override val sql = "EXPLAIN QUERY PLAN " + query.sql
            override val argCount = query.argCount
            override fun bindTo(statement: androidx.sqlite.db.SupportSQLiteProgram) = query.bindTo(statement)
        }
        return db.openHelper.readableDatabase.query(explain).use { cursor ->
            buildString { while (cursor.moveToNext()) appendLine(cursor.getString(cursor.getColumnIndexOrThrow("detail"))) }
        }
    }

    @Test
    fun aLibrarysSongsAreFoundByIndex() {
        val plan = plan(BrowseDao.SONG_IDS_OF_LIBRARY, mapOf("lib" to 1))
        assertTrue(plan, plan.contains("index_song_library_id"))
    }

    @Test
    fun theRatedAndPlayedSongsAreReadFromTheirOwnIndexes() {
        val rated = plan(SyncDao.RATED_ROWIDS)
        assertTrue(rated, rated.contains("song_facts_rated"))
        for (lib in listOf(null, 1)) {
            val genres = plan(BrowseDao.PLAYED_GENRE_NAMES, mapOf("limit" to 4, "lib" to lib))
            assertTrue("lib $lib: $genres", genres.contains("song_facts_counted"))
        }
    }

    @Test
    fun aSearchInsideAnArtistFindsTheirSongsByIndex() {
        val spec = com.cappielloantonio.tempo.search.SearchSpec(type = com.cappielloantonio.tempo.search.SearchType.SONGS,
            scope = com.cappielloantonio.tempo.search.SearchScope.artist("A", "ar1"))
        val plan = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(spec, null, null).single().select(60, 0))
        assertTrue(plan, plan.contains("index_song_album_artist_id"))
        assertTrue(plan, plan.contains("index_song_artist_artist_id"))
        assertFalse(plan, plan.contains("SCAN song_artist"))
    }

    @Test
    fun aSearchInsideAnAlbumReadsItsTracksInOrder() {
        val spec = com.cappielloantonio.tempo.search.SearchSpec(type = com.cappielloantonio.tempo.search.SearchType.SONGS,
            scope = com.cappielloantonio.tempo.search.SearchScope.album("A", "a1"))
        val plan = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(spec, null, null).single().select(60, 0))
        assertTrue(plan, plan.contains("index_song_album_id_disc_track"))
        // Read in track order; only songs sharing a disc and track are put in name order
        assertFalse(plan, plan.contains("TEMP B-TREE FOR ORDER BY"))
    }

    @Test
    fun typedWordsReadTheTitlesStartingWithThemFromTheIndexUnsorted() {
        for (lib in listOf(null, 1)) {
            val parts = com.cappielloantonio.tempo.search.SearchSql.songParts(com.cappielloantonio.tempo.search.SearchSpec("l"), lib, null)
            assertEquals(3, parts.size)
            val plan = plan(parts.first().select(6, 0))
            assertTrue("lib $lib: $plan", plan.contains("index_song_sort_title_id"))
            assertNoSort(plan)
            val albums = com.cappielloantonio.tempo.search.SearchSql.albumParts(com.cappielloantonio.tempo.search.SearchSpec("l"), lib, null)
            assertEquals(3, albums.size)
            val albumPlan = plan(albums.first().select(7, 0))
            assertTrue("lib $lib: $albumPlan", albumPlan.contains("index_album_sort_name_id"))
            assertNoSort(albumPlan)
        }
        // A filter keeps the index walk out: two runs from the words
        val filtered = com.cappielloantonio.tempo.search.SearchSpec("l", filters = com.cappielloantonio.tempo.search.SearchFilters(starred = true))
        assertEquals(2, com.cappielloantonio.tempo.search.SearchSql.songParts(filtered, null, null).size)
    }

    @Test
    fun ratedSongsAreReadFromTheRatedIndex() {
        // Tested per song, it walked all 1.7 M songs by name for a few rated ones: 3 s (emulator pass 2026-10-29)
        val spec = com.cappielloantonio.tempo.search.SearchSpec(type = com.cappielloantonio.tempo.search.SearchType.SONGS,
            filters = com.cappielloantonio.tempo.search.SearchFilters(ratedFourPlus = true))
        val plan = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(spec, null, null).single().select(60, 0))
        assertTrue(plan, plan.contains("song_facts_rated"))
        val albums = com.cappielloantonio.tempo.search.SearchSql.albumParts(spec.copy(type = com.cappielloantonio.tempo.search.SearchType.ALBUMS), null, null)
        val albumPlan = plan(albums.single().select(60, 0))
        assertTrue(albumPlan, albumPlan.contains("album_rated"))
    }

    @Test
    fun mostPlayedReadsThePlayedFromTheirIndexAndTheRestByName() {
        val songs = com.cappielloantonio.tempo.search.SearchSql.songParts(com.cappielloantonio.tempo.search.SearchSpec(
            type = com.cappielloantonio.tempo.search.SearchType.SONGS, sort = com.cappielloantonio.tempo.search.SearchSort.MOST_PLAYED,
            filters = com.cappielloantonio.tempo.search.SearchFilters(yearFrom = 1970)), null, null)
        assertEquals(2, songs.size)
        val played = plan(songs[0].select(60, 0))
        assertTrue(played, played.contains("song_facts_counted"))
        assertNoSort(plan(songs[1].select(60, 0)))
        // A big genre's list walks the name index
        val genre = com.cappielloantonio.tempo.search.SearchSpec(type = com.cappielloantonio.tempo.search.SearchType.SONGS,
            filters = com.cappielloantonio.tempo.search.SearchFilters(genres = setOf("Pop")))
        val walk = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(genre, null, null, true).single().select(60, 0))
        assertTrue(walk, walk.contains("index_song_sort_title_id"))
        assertNoSort(walk)
        val byYear = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(genre.copy(sort = com.cappielloantonio.tempo.search.SearchSort.YEAR), null, null, true)
            .single().select(60, 0))
        assertTrue(byYear, byYear.contains("index_song_year"))
        // Albums never played: the played songs' albums, from the played index
        val never = com.cappielloantonio.tempo.search.SearchSql.albumParts(com.cappielloantonio.tempo.search.SearchSpec(
            type = com.cappielloantonio.tempo.search.SearchType.ALBUMS, filters = com.cappielloantonio.tempo.search.SearchFilters(neverPlayed = true)), null, null)
        val neverPlan = plan(never.single().select(60, 0))
        assertTrue(neverPlan, neverPlan.contains("song_facts_counted"))
        assertNoSort(neverPlan)
    }

    @Test
    fun songsByNameOrNewestNeedNoSort() {
        for (sort in listOf(com.cappielloantonio.tempo.search.SearchSort.NAME, com.cappielloantonio.tempo.search.SearchSort.RECENTLY_ADDED)) {
            val spec = com.cappielloantonio.tempo.search.SearchSpec(type = com.cappielloantonio.tempo.search.SearchType.SONGS, sort = sort,
                filters = com.cappielloantonio.tempo.search.SearchFilters(yearFrom = 1970))
            val plan = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(spec, null, null).single().select(60, 0))
            assertNoSort(plan)
        }
    }

    @Test
    fun wordsWithAGenreTestTheGenresRowidsBeforeReadingASong() {
        // PERF-1: "love" in Orchestral read a row per word match to test the genre: 20.8 s cold
        com.cappielloantonio.tempo.search.SearchSql.genreRowids = true
        try {
            val spec = com.cappielloantonio.tempo.search.SearchSpec("love", com.cappielloantonio.tempo.search.SearchType.SONGS,
                com.cappielloantonio.tempo.search.SearchFilters(genres = setOf("Orchestral"), starred = true, releaseTypes = setOf("live")))
            for (part in com.cappielloantonio.tempo.search.SearchSql.songParts(spec, null, null)) {
                val plan = plan(part.select(60, 0))
                assertTrue(plan, plan.contains("SCAN song_fts VIRTUAL TABLE"))
                assertTrue(plan, plan.contains("COVERING INDEX ${com.cappielloantonio.tempo.search.SearchSql.GENRE_ROWID_INDEX}"))
                assertTrue(plan, plan.contains("song_facts_loved"))
                // No song looked up by its id
                assertFalse(plan, plan.contains("sqlite_autoindex_song_1"))
            }
            // The count reads the word index and the sets alone
            val count = plan(com.cappielloantonio.tempo.search.SearchSql.songCount(spec, null, null))
            assertFalse(count, count.contains("SEARCH song "))
        } finally {
            com.cappielloantonio.tempo.search.SearchSql.genreRowids = false
        }
    }

    @Test
    fun manyWordMatchesWalkTheOrderIndexUnsorted() {
        // PERF-1: "love" by name sorted 84 k matches, 64.9 s cold; walking the name index 0.28 s
        for (sort in listOf(com.cappielloantonio.tempo.search.SearchSort.NAME, com.cappielloantonio.tempo.search.SearchSort.BEST_MATCH)) {
            for (filters in listOf(com.cappielloantonio.tempo.search.SearchFilters(), com.cappielloantonio.tempo.search.SearchFilters(yearFrom = 1990, yearTo = 1999))) {
                val spec = com.cappielloantonio.tempo.search.SearchSpec("love", com.cappielloantonio.tempo.search.SearchType.SONGS, filters, sort)
                for (part in com.cappielloantonio.tempo.search.SearchSql.songParts(spec, null, null, false, true)) {
                    val plan = plan(part.select(60, 0))
                    assertTrue("$spec: $plan", plan.contains("index_song_sort_title_id"))
                    assertNoSort(plan)
                    assertFalse("$spec: $plan", plan.contains("SCAN song_fts VIRTUAL TABLE INDEX 0"))
                }
            }
        }
        val newest = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(com.cappielloantonio.tempo.search.SearchSpec("love",
            com.cappielloantonio.tempo.search.SearchType.SONGS, sort = com.cappielloantonio.tempo.search.SearchSort.RECENTLY_ADDED), null, null, false, true).single().select(60, 0))
        assertTrue(newest, newest.contains("index_song_created_at_id"))
        assertNoSort(newest)
    }

    @Test
    fun recentlyPlayedReadsThePlayedRowsNewestFirst() {
        for (lib in listOf(null, 1)) {
            val plan = plan(BrowseDao.PLAYED_ALBUM_IDS, mapOf("lib" to lib))
            assertTrue("lib $lib: $plan", plan.contains("song_facts_played"))
            assertNoSort(plan)
        }
    }

    // Describe's filters (plan 5 device check, 2026-11-12): AudioMuse's 196 songs in Rock started from the
    // genre's 154,587 rowids, reading each song to test it against the 196: 22.5 s cold
    @Test
    fun aListOfSongsWithFiltersStartsFromItsIds() {
        val ids = (1..196).map { "s$it" }
        for (rowids in listOf(true, false)) {
            com.cappielloantonio.tempo.search.SearchSql.genreRowids = rowids
            try {
                val spec = com.cappielloantonio.tempo.search.SearchSpec(type = com.cappielloantonio.tempo.search.SearchType.SONGS,
                    filters = com.cappielloantonio.tempo.search.SearchFilters(genres = setOf("Rock"), moods = setOf("calm"), yearFrom = 1990, yearTo = 1999),
                    scope = com.cappielloantonio.tempo.search.SearchScope.songs("", ids))
                for (lib in listOf(null, 1)) {
                    val plan = plan(com.cappielloantonio.tempo.search.SearchSql.songParts(spec, lib, null).single().select(196, 0))
                    assertTrue("rowids $rowids, lib $lib: $plan", plan.contains("SEARCH song USING INDEX sqlite_autoindex_song_1 (id=?)"))
                    assertFalse("rowids $rowids, lib $lib: $plan", plan.contains("SEARCH song USING INTEGER PRIMARY KEY"))
                    assertFalse("rowids $rowids, lib $lib: $plan", plan.contains("index_song_year"))
                    // Each filter a lookup per song, not the filter's whole set built first: Rock's 154,587
                    // rowids, read cold, took seconds even with the ids driving (Jazz: 1.35 s against 0.36 s)
                    assertTrue("rowids $rowids, lib $lib: $plan", plan.contains("sqlite_autoindex_song_genre_1 (song_id=? AND genre_id=?)"))
                    assertTrue("rowids $rowids, lib $lib: $plan", plan.lines().any { it.startsWith("SEARCH v USING") && it.contains("song_rowid=?") })
                    assertFalse("rowids $rowids, lib $lib: $plan", plan.contains("song_genre_rowid"))
                    // The filter sheet's count, from the same list
                    val count = plan(com.cappielloantonio.tempo.search.SearchSql.songCount(spec, lib, null))
                    assertTrue("rowids $rowids, lib $lib: $count", count.contains("sqlite_autoindex_song_1 (id=?)"))
                }
            } finally {
                com.cappielloantonio.tempo.search.SearchSql.genreRowids = false
            }
        }
    }
}

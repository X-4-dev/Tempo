package com.cappielloantonio.tempo.library.db

import androidx.room.Room
import com.cappielloantonio.tempo.navidrome.ArtistDataItem
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The local library's tables: upserts that keep join rows, cascades, the one-row sync state. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE) // the legacy SQLite has no unicode61 tokenizer
class LibraryDatabaseTest {
    private lateinit var db: LibraryDatabase
    private lateinit var dao: SyncDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.syncDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun count(sql: String): Int = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

    private fun text(sql: String): String? = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getString(0) }

    @Test
    fun aMigrationFromVersion10OnRestoresTheSongIndexesFirst() {
        // Code review 2026-11-03: a first scan stopped in SONGS leaves them dropped, and Room checks
        // the indexes after a migration: the next version's would have failed to open the library
        val sql = db.openHelper.writableDatabase
        LibraryDatabase.dropSongIndexes(sql)
        val seen = mutableListOf<Boolean>()
        val next = object : androidx.room.migration.Migration(10, 11) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                seen += LibraryDatabase.songIndexesDropped(db)
            }
        }
        val old = object : androidx.room.migration.Migration(9, 10) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                seen += LibraryDatabase.songIndexesDropped(db)
            }
        }

        val (fromNine, fromTen) = LibraryDatabase.restoringSongIndexes(old, next)
        fromNine.migrate(sql)
        fromTen.migrate(sql)

        // Before 10 nothing is touched (older tables may lack the columns); from 10 restored first
        assertEquals(listOf(true, false), seen)
        assertEquals(8, count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND tbl_name = 'song' AND name LIKE 'index_song_%'"))
    }

    @Test
    fun upsertingAGenreAgainKeepsItsSongs() {
        dao.upsertGenres(listOf(GenreRow(id = "g1", name = "Rock")))
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "One")))
        dao.insertIgnoreSongGenres(listOf(SongGenreRow("s1", "g1")))

        dao.upsertGenres(listOf(GenreRow(id = "g1", name = "Rock & Roll")))

        // REPLACE would have deleted the genre first and cascaded its join rows away
        assertEquals(1, count("SELECT COUNT(*) FROM song_genre WHERE genre_id = 'g1'"))
        assertEquals("Rock & Roll", text("SELECT name FROM genre WHERE id = 'g1'"))
    }

    @Test
    fun upsertingAnAlbumAgainKeepsItsGenresAndArtists() {
        dao.upsertGenres(listOf(GenreRow(id = "g1", name = "Rock")))
        dao.upsertArtists(listOf(ArtistRow(id = "ar1", name = "Band")))
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "First")))
        dao.insertIgnoreAlbumGenres(listOf(AlbumGenreRow("a1", "g1")))
        dao.insertIgnoreAlbumArtists(listOf(AlbumArtistRow("a1", "ar1")))

        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "First (remastered)")))

        assertEquals(1, count("SELECT COUNT(*) FROM album_genre"))
        assertEquals(1, count("SELECT COUNT(*) FROM album_artist"))
        assertEquals("First (remastered)", text("SELECT name FROM album WHERE id = 'a1'"))
    }

    @Test
    fun deletingASongDeletesItsGenreRows() {
        dao.upsertGenres(listOf(GenreRow(id = "g1", name = "Rock"), GenreRow(id = "g2", name = "Pop")))
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "One"), SongRow(id = "s2", albumId = "a1", title = "Two")))
        dao.insertIgnoreSongGenres(listOf(SongGenreRow("s1", "g1"), SongGenreRow("s1", "g2"), SongGenreRow("s2", "g1")))

        dao.deleteSongs(listOf("s1"))

        assertEquals(1, count("SELECT COUNT(*) FROM song_genre"))
        assertEquals(1, count("SELECT COUNT(*) FROM song_genre WHERE song_id = 's2'"))
        assertEquals(2, count("SELECT COUNT(*) FROM genre"))
    }

    @Test
    fun deletingAGenreDeletesItsJoinRowsOnly() {
        dao.upsertGenres(listOf(GenreRow(id = "g1", name = "Rock")))
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "One")))
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "First")))
        dao.insertIgnoreSongGenres(listOf(SongGenreRow("s1", "g1")))
        dao.insertIgnoreAlbumGenres(listOf(AlbumGenreRow("a1", "g1")))

        db.openHelper.writableDatabase.execSQL("DELETE FROM genre WHERE id = 'g1'")

        assertEquals(0, count("SELECT COUNT(*) FROM song_genre"))
        assertEquals(0, count("SELECT COUNT(*) FROM album_genre"))
        assertEquals(1, count("SELECT COUNT(*) FROM song"))
        assertEquals(1, count("SELECT COUNT(*) FROM album"))
    }

    @Test
    fun songsLeavingAlbumsAreFoundForAnyAlbumListThatFitsAndRefusedPastIt() {
        // LIB-7: the album list is bound into every chunk; at 900 albums the songs' chunks were empty
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "old"), SongRow(id = "s2", albumId = "a1")))
        val albums = listOf("a1") + (2..450).map { "a$it" }

        assertEquals(listOf("old"), dao.albumsSongsLeave(listOf("s1", "s2"), albums))
        assertEquals(IllegalArgumentException::class.java, runCatching { dao.albumsSongsLeave(listOf("s1"), albums + "a451") }.exceptionOrNull()?.javaClass)
    }

    @Test
    fun theSyncStateStartsEmptyAndKeepsOneRow() {
        assertNull(dao.state())

        dao.saveState(SyncStateRow(kind = ScanKind.FULL, scanId = 1, stage = "GENRES"))
        dao.saveState(SyncStateRow(kind = ScanKind.FULL, scanId = 1, stage = "SONGS", nextOffset = 10_000))

        assertEquals(1, count("SELECT COUNT(*) FROM sync_state"))
        assertEquals("SONGS", dao.state()!!.stage)
        assertEquals(10_000, dao.state()!!.nextOffset)
    }

    @Test
    fun aPageOfTwoThousandAlbumsReplacesItsJoins() {
        val ids = (1..2000).map { "a$it" }
        dao.upsertGenres(listOf("g1", "g2", "old").map { GenreRow(id = it, name = it) })
        dao.upsertAlbums(ids.map { AlbumRow(id = it, name = it) })
        dao.insertIgnoreAlbumGenres(ids.map { AlbumGenreRow(it, "old") })

        db.runInTransaction {
            dao.deleteAlbumGenres(ids)
            dao.insertIgnoreAlbumGenres(ids.flatMap { listOf(AlbumGenreRow(it, "g1"), AlbumGenreRow(it, "g2")) })
        }

        assertEquals(4000, count("SELECT COUNT(*) FROM album_genre"))
        assertEquals(0, count("SELECT COUNT(*) FROM album_genre WHERE genre_id = 'old'"))
    }

    @Test
    fun theLibraryListIsReplacedWhole() {
        dao.replaceLibraries(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Audiobooks")))

        dao.replaceLibraries(listOf(LibraryRow(1, "Music Library")))

        assertEquals(1, count("SELECT COUNT(*) FROM library"))
        assertEquals("Music Library", text("SELECT name FROM library WHERE id = 1"))
    }

    @Test
    fun touchingRowsMarksThemSeenInThisScan() {
        dao.upsertGenres((1..1000).map { GenreRow(id = "g$it", name = "G$it", seenScan = 1) })
        dao.upsertArtists(listOf(ArtistRow(id = "ar1", name = "Band", seenScan = 1), ArtistRow(id = "ar2", name = "Other", seenScan = 1)))

        dao.touchGenres((1..999).map { "g$it" }, 2)
        dao.touchArtists(listOf("ar2"), 2)

        assertEquals(999, count("SELECT COUNT(*) FROM genre WHERE seen_scan = 2"))
        assertEquals("ar2", text("SELECT id FROM artist WHERE seen_scan = 2"))
    }

    private fun data(id: String, top: List<String> = emptyList(), similar: List<String> = emptyList(), changedAt: Long = 1) =
        ArtistDataItem(id, "Bio of $id", similar, top, changedAt, changedAt)

    @Test
    fun replaceArtistDataReplacesAnArtistsLists() {
        dao.replaceArtistData(listOf(data("ar1", top = listOf("a", "b"), similar = listOf("ar2", "ar3"))), 1)

        dao.replaceArtistData(listOf(data("ar1", top = listOf("c"), similar = listOf("ar3"))), 2)

        val browse = db.browseDao()
        assertEquals(listOf("c"), browse.topSongIds("ar1"))
        assertEquals(listOf("ar3"), browse.similarIds("ar1"))
        assertEquals("Bio of ar1", browse.artistData("ar1")?.biography)
        assertEquals(2L, browse.artistData("ar1")?.seenScan)
    }

    @Test
    fun artistDataListsKeepTheServersOrder() {
        dao.replaceArtistData(listOf(data("ar1", top = listOf("z", "a", "m"), similar = listOf("ar9", "ar2"))), 1)

        assertEquals(listOf("z", "a", "m"), db.browseDao().topSongIds("ar1"))
        assertEquals(listOf("ar9", "ar2"), db.browseDao().similarIds("ar1"))
    }

    @Test
    fun sweepArtistDataRemovesUnseenRowsWithTheirLists() {
        dao.replaceArtistData(listOf(data("gone", top = listOf("s1"), similar = listOf("ar2")), data("kept", top = listOf("s2"))), 1)
        dao.replaceArtistData(listOf(data("kept", top = listOf("s2"))), 2)

        var swept = 0
        while (true) {
            val deleted = dao.sweepArtistData(2)
            if (deleted == 0) break
            swept += deleted
        }

        assertEquals(1, swept)
        assertNull(db.browseDao().artistData("gone"))
        assertEquals(0, count("SELECT COUNT(*) FROM artist_top_song WHERE artist_id = 'gone'"))
        assertEquals(0, count("SELECT COUNT(*) FROM artist_similar WHERE artist_id = 'gone'"))
        assertEquals(listOf("s2"), db.browseDao().topSongIds("kept"))
    }

    @Test
    fun theNewestChangeIsTheArtistDataMark() {
        assertNull(dao.maxArtistDataChangedAt())

        dao.replaceArtistData(listOf(data("ar1", changedAt = 500), data("ar2", changedAt = 900), data("ar3", changedAt = 700)), 1)

        assertEquals(900L, dao.maxArtistDataChangedAt())
    }

    // LIB-D4: the sync state's result and kinds are enums, stored as the text they always were, so
    // a library synced by an older build reads the same and the schema didn't change
    @Test
    fun theSyncStateKeepsItsTextColumns() {
        dao.saveState(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.DONE_PARTIAL, lastSuccessKind = ScanKind.QUICK))

        assertEquals("full", text("SELECT kind FROM sync_state"))
        assertEquals("DONE_PARTIAL", text("SELECT result FROM sync_state"))
        assertEquals("quick", text("SELECT last_success_kind FROM sync_state"))
        assertEquals(ScanResult.DONE_PARTIAL, dao.state()!!.result)
    }

    @Test
    fun aSyncResultNoBuildWritesReadsAsNone() {
        dao.saveState(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.DONE))
        db.openHelper.writableDatabase.execSQL("UPDATE sync_state SET result = 'SOMETHING_ELSE', kind = 'other'")

        val state = dao.state()!!
        assertNull(state.result)
        assertNull(state.kind)
    }
}

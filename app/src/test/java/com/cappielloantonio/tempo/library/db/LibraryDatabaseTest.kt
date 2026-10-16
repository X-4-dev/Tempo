package com.cappielloantonio.tempo.library.db

import androidx.room.Room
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
    fun theSyncStateStartsEmptyAndKeepsOneRow() {
        assertNull(dao.state())

        dao.saveState(SyncStateRow(kind = "full", scanId = 1, stage = "GENRES"))
        dao.saveState(SyncStateRow(kind = "full", scanId = 1, stage = "SONGS", nextOffset = 10_000))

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
}

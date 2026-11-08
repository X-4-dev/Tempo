package com.cappielloantonio.tempo.library.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.read.FtsQuery
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** Search over the synced names: case, accents and word starts. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE) // the legacy SQLite has no unicode61 tokenizer
class FtsTest {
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

    private fun songsMatching(text: String): List<String> {
        val match = FtsQuery.matchText(text)!!
        return db.openHelper.readableDatabase
            .query("SELECT s.id FROM song s JOIN song_fts f ON f.rowid = s.rowid WHERE song_fts MATCH ? ORDER BY s.id", arrayOf(match))
            .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
    }

    private fun matching(table: String, text: String): List<String> {
        val match = FtsQuery.matchText(text)!!
        return db.openHelper.readableDatabase
            .query("SELECT t.id FROM $table t JOIN ${table}_fts f ON f.rowid = t.rowid WHERE ${table}_fts MATCH ? ORDER BY t.id", arrayOf(match))
            .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
    }

    @Test
    fun searchIgnoresCaseAndAccents() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Café del Mar"), SongRow(id = "s2", albumId = "a1", title = "Other")))

        assertEquals(listOf("s1"), songsMatching("cafe"))
        assertEquals(listOf("s1"), songsMatching("CAFÉ"))
    }

    @Test
    fun searchMatchesTheStartOfAWord() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Miles Davis Blues")))

        assertEquals(listOf("s1"), songsMatching("dav"))
        assertEquals(emptyList<String>(), songsMatching("avis"))
    }

    @Test
    fun everyWordMustMatch() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Kind of Blue"), SongRow(id = "s2", albumId = "a1", title = "Blue Train")))

        assertEquals(listOf("s2"), songsMatching("blue tr"))
    }

    @Test
    fun aRenamedSongIsFoundByItsNewTitleOnly() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Yesterday")))

        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Tomorrow")))

        assertEquals(emptyList<String>(), songsMatching("yesterday"))
        assertEquals(listOf("s1"), songsMatching("tomorrow"))
    }

    @Test
    fun albumsAndArtistsAreSearchedByName() {
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "Homogenic")))
        dao.upsertArtists(listOf(ArtistRow(id = "ar1", name = "Björk")))

        assertEquals(listOf("a1"), matching("album", "homo"))
        assertEquals(listOf("ar1"), matching("artist", "bjork"))
    }

    @Test
    fun aDeletedSongIsNoLongerFound() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Yesterday")))

        dao.deleteSongs(listOf("s1"))

        assertEquals(emptyList<String>(), songsMatching("yesterday"))
    }

    // LIB-1: the tokenizer folds Latin accents only; the index holds the names folded by the app

    @Test
    fun greekWithoutAccentsFindsAnAccentedTitle() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Αγάπη μου"), SongRow(id = "s2", albumId = "a1", title = "κόσμος")))

        assertEquals(listOf("s1"), songsMatching("αγαπη"))
        assertEquals(listOf("s2"), songsMatching("κοσμος"))
    }

    @Test
    fun greekWithAccentsFindsAnAllCapsTitle() {
        // Greek capitals are usually written without tonos
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "ΚΟΣΜΟΣ"), SongRow(id = "s2", albumId = "a1", title = "Ο ΚΌΣΜΟΣ")))

        assertEquals(listOf("s1", "s2"), songsMatching("κόσμος"))
        assertEquals(listOf("s1", "s2"), songsMatching("Κόσμ"))
    }

    @Test
    fun aFinalSigmaTypedOrCapitalMatchesEitherWay() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "ΤΑΞΙΔΙΑΣ"), SongRow(id = "s2", albumId = "a1", title = "ταξιδιάς")))

        assertEquals(listOf("s1", "s2"), songsMatching("ταξιδιας"))
        assertEquals(listOf("s1", "s2"), songsMatching("ΤΑΞΙΔΙΑΣ"))
    }

    @Test
    fun greekArtistsAndAlbumsAreFoundWithoutAccentsToo() {
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "Τα Τραγούδια", albumArtist = "Μάλαμας")))
        dao.upsertArtists(listOf(ArtistRow(id = "ar1", name = "Σωκράτης Μάλαμας")))
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Other", artist = "Σωκράτης Μάλαμας", album = "Τα Τραγούδια")))

        assertEquals(listOf("a1"), matching("album", "τραγουδια"))
        assertEquals(listOf("a1"), matching("album", "μαλαμας"))
        assertEquals(listOf("ar1"), matching("artist", "ΜΑΛΑΜΑΣ"))
        assertEquals(listOf("s1"), songsMatching("σωκρατης τραγουδια"))
    }

    @Test
    fun anAlbumArtistStubWrittenByRoomIsFoundFolded() {
        // The stubs go in through Room's own insert, not the sync's upsert
        dao.insertIgnoreArtists(listOf(ArtistRow(id = "ar1", name = "Χατζιδάκις")))

        assertEquals(listOf("ar1"), matching("artist", "χατζιδακις"))
    }

    @Test
    fun aRenamedGreekSongIsFoundByItsNewTitleOnly() {
        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Χθες")))

        dao.upsertSongs(listOf(SongRow(id = "s1", albumId = "a1", title = "Αύριο")))

        assertEquals(emptyList<String>(), songsMatching("χθες"))
        assertEquals(listOf("s1"), songsMatching("αυριο"))
    }
}

package com.cappielloantonio.tempo.library.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The sync's row writes (code health LIB-P1): every column stored, and unchanged rows only stamped. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ChangedUpsertTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db
    private val sql get() = db.openHelper.writableDatabase

    @After
    fun tearDown() = library.close()

    private fun <T> one(query: String, read: (android.database.Cursor) -> T): T =
        sql.query(query).use { c -> check(c.moveToFirst()) { "no row for $query" }; read(c) }

    private fun rowid(table: String, id: String) = one("SELECT rowid FROM $table WHERE id = '$id'") { it.getLong(0) }

    private val song = SongRow(
        id = "s1", albumId = "a1", title = "Title", sortTitle = "title", artist = "Artist", artistId = "ar1", album = "Album",
        albumArtistId = "aa1", track = 2, disc = 1, year = 1999, duration = 201, bitRate = 320, sampleRate = 44100, bitDepth = 16,
        channels = 2, suffix = "mp3", contentType = "audio/mpeg", size = 1234, path = "a/b.mp3", coverArt = "c1", genre = "Rock",
        createdAt = 77, libraryId = 3, seenScan = 1,
    )
    private val album = AlbumRow(
        id = "a1", name = "Album", sortName = "album", albumArtistId = "aa1", albumArtist = "AA", albumArtistSort = "aa", minYear = 1998,
        maxYear = 1999, date = "1999-01-01", songCount = 9, duration = 2000, releaseType = "album", compilation = true, coverArt = "c1",
        importedAt = 5, createdAt = 6, libraryId = 3, genre = "Rock", seenScan = 1, rating = 4,
    )
    private val artist = ArtistRow(id = "ar1", name = "Artist", sortName = "artist", albumCount = 2, songCount = 20, coverArt = "c2", libraryId = 3, seenScan = 1)
    private val genre = GenreRow(id = "g1", name = "Rock", songCount = 20, albumCount = 2, seenScan = 1)

    @Test
    fun everyColumnIsStoredAndChangesReplaceIt() {
        val dao = db.syncDao()
        dao.upsertSongs(listOf(song))
        dao.upsertAlbums(listOf(album))
        dao.upsertArtists(listOf(artist))
        dao.upsertGenres(listOf(genre))

        assertEquals(listOf(song), db.browseDao().songsByIds(listOf("s1")))
        assertEquals(album, one("SELECT * FROM album") { AlbumRowReader(it) })
        assertEquals("Artist|artist|2|20|c2|3|1", one("SELECT name, sort_name, album_count, song_count, cover_art, library_id, seen_scan FROM artist") { c -> (0 until 7).joinToString("|") { c.getString(it) } })
        assertEquals("Rock|20|2|1", one("SELECT name, song_count, album_count, seen_scan FROM genre") { c -> (0 until 4).joinToString("|") { c.getString(it) } })

        val changed = song.copy(title = "New title", libraryId = null, seenScan = 2)
        dao.upsertSongs(listOf(changed))
        assertEquals(listOf(changed), db.browseDao().songsByIds(listOf("s1")))
    }

    @Test
    fun anUnchangedRowKeepsItsRowAndOnlyGetsTheNewScan() {
        val dao = db.syncDao()
        dao.upsertSongs(listOf(song))
        val before = rowid("song", "s1")

        dao.upsertSongs(listOf(song.copy(seenScan = 9)))

        assertEquals(before, rowid("song", "s1"))
        assertEquals(9L, one("SELECT seen_scan FROM song") { it.getLong(0) })
    }

    @Test
    fun theWordIndexFollowsAChangedTitleButNotAScanStamp() {
        val dao = db.syncDao()
        dao.upsertSongs(listOf(song))
        dao.upsertSongs(listOf(song.copy(seenScan = 2)))
        assertEquals(1, one("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'title'") { it.getInt(0) })

        dao.upsertSongs(listOf(song.copy(title = "Moonlight", seenScan = 3)))
        assertEquals(0, one("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'title'") { it.getInt(0) })
        assertEquals(1, one("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'moonlight'") { it.getInt(0) })
    }

    @Test
    fun theWordIndexTriggersFireOnlyOnTheIndexedColumns() {
        val triggers = sql.query("SELECT sql FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'room_fts_content_sync_%_UPDATE'").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        assertEquals(6, triggers.size)
        assertTrue(triggers.toString(), triggers.all { " UPDATE OF " in it })
    }

    private fun AlbumRowReader(c: android.database.Cursor): AlbumRow {
        fun s(n: String) = c.getString(c.getColumnIndexOrThrow(n))
        fun i(n: String) = c.getInt(c.getColumnIndexOrThrow(n))
        fun l(n: String) = c.getLong(c.getColumnIndexOrThrow(n))
        return AlbumRow(
            id = s("id"), name = s("name"), sortName = s("sort_name"), albumArtistId = s("album_artist_id"), albumArtist = s("album_artist"),
            albumArtistSort = s("album_artist_sort"), minYear = i("min_year"), maxYear = i("max_year"), date = s("date"), songCount = i("song_count"),
            duration = i("duration"), releaseType = s("release_type"), compilation = i("compilation") == 1, coverArt = s("cover_art"),
            importedAt = l("imported_at"), createdAt = l("created_at"),
            libraryId = if (c.isNull(c.getColumnIndexOrThrow("library_id"))) null else i("library_id"),
            genre = s("genre"), seenScan = l("seen_scan"), rating = i("rating"),
        )
    }
}

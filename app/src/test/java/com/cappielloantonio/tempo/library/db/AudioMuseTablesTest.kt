package com.cappielloantonio.tempo.library.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * The AudioMuse tables of library DB v12 (spec 2026-11-09 §5.3): "Sounds like" rows go with their
 * artist or album by every deletion path (triggers), same-audio rows are keyed by song id and
 * outlive a song written again under a new rowid.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AudioMuseTablesTest {
    // Built with LibraryDatabase.TRIGGERS, as the app's is
    private val library = InMemoryLibrary()
    private val db get() = library.db
    private val dao get() = db.syncDao()
    private val sql get() = db.openHelper.writableDatabase

    @After
    fun tearDown() = library.close()

    private fun count(sql: String, vararg args: Any): Int = db.query(sql, args).use { it.moveToFirst(); it.getInt(0) }

    private fun strings(query: String, vararg args: Any): List<String> = db.query(query, args).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
    }

    private fun album(id: String, seen: Long = 1) = dao.upsertAlbums(listOf(AlbumRow(id = id, name = id, seenScan = seen)))
    private fun artist(id: String, seen: Long = 1) = dao.upsertArtists(listOf(ArtistRow(id = id, name = id, seenScan = seen)))
    private fun song(id: String, album: String = "a1", seen: Long = 1) = dao.upsertSongs(listOf(SongRow(id = id, albumId = album, title = id, seenScan = seen)))

    private fun albumSoundsLike(id: String, vararg others: String) =
        others.forEachIndexed { i, o -> sql.execSQL("INSERT INTO album_sounds_like (album_id, rank, other_id) VALUES (?, ?, ?)", arrayOf(id, i, o)) }

    private fun artistSoundsLike(id: String, vararg others: String) =
        others.forEachIndexed { i, o -> sql.execSQL("INSERT INTO artist_sounds_like (artist_id, rank, other_id) VALUES (?, ?, ?)", arrayOf(id, i, o)) }

    private fun sameAudio(id: String, vararg others: String) =
        others.forEach { o -> sql.execSQL("INSERT INTO song_same_audio (song_id, other_id) VALUES (?, ?)", arrayOf(id, o)) }

    @Test
    fun sameAudioRowsSurviveASongWrittenAgainUnderANewRowid() {
        // Quick Scan deletes a re-keyed album's songs and writes them again (QuickScan.kt:179): new rowids
        album("a1"); song("s1"); song("s2")
        sameAudio("s1", "s2")
        val before = count("SELECT rowid FROM song WHERE id = 's1'")

        db.runInTransaction { dao.deleteSongs(listOf("s1")) }
        song("s1")

        assertEquals(listOf("s1|s2"), strings("SELECT song_id, other_id FROM song_same_audio"))
        assertNotEquals("the song kept its rowid: the test proves nothing", before, count("SELECT rowid FROM song WHERE id = 's1'"))
    }

    @Test
    fun orphanSameAudioRowsGo() {
        album("a1"); song("s1"); song("s2")
        sameAudio("s1", "s2", "s9")
        sameAudio("s9", "s1")

        db.runInTransaction { dao.deleteOrphanSameAudio() }

        // s9 isn't a song: its own group goes; s1's naming it stays (readers skip ids not synced)
        assertEquals(listOf("s1|s2", "s1|s9"), strings("SELECT song_id, other_id FROM song_same_audio ORDER BY song_id, other_id"))
    }

    @Test
    fun deletingAnAlbumTakesItsSoundsLikeRows() {
        for (delete in listOf<() -> Unit>(
            { dao.deleteAlbums(listOf("a1")) },
            { dao.deleteAlbumsWithSongs(listOf("a1")) },
            { dao.sweepAlbums(2) },
        )) {
            album("a1"); album("a2", seen = 2); song("s1")
            albumSoundsLike("a1", "a2", "a3")
            albumSoundsLike("a2", "a3")

            db.runInTransaction { delete() }

            assertEquals(0, count("SELECT COUNT(*) FROM album_sounds_like WHERE album_id = 'a1'"))
            assertEquals(1, count("SELECT COUNT(*) FROM album_sounds_like WHERE album_id = 'a2'"))
            sql.execSQL("DELETE FROM album_sounds_like")
        }
    }

    @Test
    fun deletingAnArtistTakesItsSoundsLikeRows() {
        for (delete in listOf<() -> Unit>(
            { dao.deleteArtists(listOf("ar1")) },
            { dao.sweepArtists(2) },
        )) {
            artist("ar1"); artist("ar2", seen = 2)
            artistSoundsLike("ar1", "ar2")
            artistSoundsLike("ar2", "ar3")

            db.runInTransaction { delete() }

            assertEquals(0, count("SELECT COUNT(*) FROM artist_sounds_like WHERE artist_id = 'ar1'"))
            assertEquals(1, count("SELECT COUNT(*) FROM artist_sounds_like WHERE artist_id = 'ar2'"))
            sql.execSQL("DELETE FROM artist_sounds_like")
        }
    }

    @Test
    fun rowsNamingADeletedItemAsOtherStay() {
        artist("ar1"); artist("ar2")
        artistSoundsLike("ar2", "ar1")
        album("a1"); album("a2")
        albumSoundsLike("a2", "a1")

        db.runInTransaction {
            dao.deleteArtists(listOf("ar1"))
            dao.deleteAlbums(listOf("a1"))
        }

        assertEquals(listOf("ar2|0|ar1"), strings("SELECT * FROM artist_sounds_like"))
        assertEquals(listOf("a2|0|a1"), strings("SELECT * FROM album_sounds_like"))
    }

    @Test
    fun upsertingAnAlbumKeepsItsSoundsLikeRows() {
        album("a1"); artist("ar1")
        albumSoundsLike("a1", "a2")
        artistSoundsLike("ar1", "ar2")

        // Written again, changed and unchanged: an upsert in place, never a REPLACE (which deletes)
        album("a1", seen = 2)
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "Renamed", seenScan = 3)))
        artist("ar1", seen = 2)
        dao.upsertArtists(listOf(ArtistRow(id = "ar1", name = "Renamed", seenScan = 3)))

        assertEquals(1, count("SELECT COUNT(*) FROM album_sounds_like"))
        assertEquals(1, count("SELECT COUNT(*) FROM artist_sounds_like"))
    }
}

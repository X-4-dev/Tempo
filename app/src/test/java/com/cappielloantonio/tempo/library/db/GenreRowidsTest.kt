package com.cappielloantonio.tempo.library.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.search.SearchSql
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The background fill of the genre rows' song rowids (PERF-1), as after the update to version 10. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GenreRowidsTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db.openHelper.writableDatabase

    @After
    fun tearDown() = library.close()

    private fun strings(sql: String): List<String> = db.query(sql).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
    }

    /** [songs] songs, each in genre g1 and the even ones in g2 too, their genre rows written as a version 9 library holds them (no rowid), no index. */
    private fun versionNineRows(songs: Int) {
        library.seed {
            genre("g1", "Tango")
            genre("g2", "Jazz")
            album(AlbumRow(id = "al", name = "Album"))
            for (i in 1..songs) song(SongRow(id = "s$i", albumId = "al", title = "Song $i"))
        }
        db.execSQL("DROP INDEX ${SearchSql.GENRE_ROWID_INDEX}")
        for (i in 1..songs) {
            db.execSQL("INSERT INTO song_genre (song_id, genre_id) VALUES ('s$i', 'g1')")
            if (i % 2 == 0) db.execSQL("INSERT INTO song_genre (song_id, genre_id) VALUES ('s$i', 'g2')")
        }
    }

    @Test
    fun aNewLibraryIsIndexedFromTheStart() {
        assertTrue(GenreRowids.indexed(db))
    }

    @Test
    fun stepsFillEveryRowThenMakeTheIndex() {
        versionNineRows(5)
        assertFalse(GenreRowids.indexed(db))
        var after: Long? = GenreRowids.start(db)
        var steps = 0
        while (after != null) {
            after = GenreRowids.step(db, after)
            steps++
        }
        assertTrue(GenreRowids.indexed(db))
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM song_genre WHERE song_rowid != (SELECT s.rowid FROM song s WHERE s.id = song_genre.song_id)"))
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM song_genre WHERE song_rowid = 0"))
        // One step for the 8 rows, one that finds none left and makes the index
        assertEquals(2, steps)
    }

    @Test
    fun aStepFillsOnlyItsChunk() {
        versionNineRows(3)
        val start = GenreRowids.start(db)
        // Rows past the chunk keep 0 until their step
        db.execSQL("UPDATE song_genre SET rowid = rowid + ${GenreRowids.CHUNK} WHERE song_id = 's3'")
        val next = GenreRowids.step(db, start)
        assertEquals(start + GenreRowids.CHUNK, next)
        assertEquals(listOf("s3|0"), strings("SELECT song_id, song_rowid FROM song_genre WHERE song_rowid = 0 OR song_id = 's3' ORDER BY song_id"))
        assertNull(GenreRowids.step(db, GenreRowids.step(db, next!!)!!))
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM song_genre WHERE song_rowid = 0"))
    }

    @Test
    fun anEmptyLibraryIsDoneAtOnce() {
        db.execSQL("DROP INDEX ${SearchSql.GENRE_ROWID_INDEX}")
        assertNull(GenreRowids.step(db, GenreRowids.start(db)))
        assertTrue(GenreRowids.indexed(db))
    }
}

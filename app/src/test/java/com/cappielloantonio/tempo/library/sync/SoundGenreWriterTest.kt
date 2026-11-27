package com.cappielloantonio.tempo.library.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.navidrome.SongTagsItem
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** AudioMuse's sound genres and instruments written by a tags pass (spec 2026-11-22 §5.2). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SoundGenreWriterTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db
    private val dao get() = db.syncDao()

    @Before
    fun setUp() {
        library.seed {
            album(AlbumRow(id = "al", name = "Al"))
            song(SongRow(id = "s1", albumId = "al", title = "One", track = 1))
            song(SongRow(id = "s2", albumId = "al", title = "Two", track = 2))
            genreTree(Triple("Electronic", null, false), Triple("Techno", "Electronic", true), Triple("Minimal Techno", "Techno", false), Triple("House", "Electronic", true))
        }
    }

    @After
    fun tearDown() = library.close()

    private fun tags(id: String, genres: List<String>, instruments: List<String> = emptyList()) =
        SongTagsItem(id, emptyList(), null, null, 0, instruments, genres)

    private fun write(vararg items: SongTagsItem) = db.runInTransaction { SoundGenreWriter(dao).songTags(items.toList()) }

    private fun strings(sql: String, vararg args: Any): List<String> = db.query(sql, args).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
    }

    private val minimal = listOf("Electronic", "Techno", "Minimal Techno")

    @Test
    fun writesRankedGenresAndAlbumGenres() {
        library.seed { soundSource() }

        write(tags("s1", minimal), tags("s2", minimal))

        assertEquals(
            listOf("am:electronic|0", "am:techno|1", "am:minimal techno|2"),
            strings("SELECT genre_id, rank FROM song_genre WHERE song_id = 's1' ORDER BY rank"),
        )
        assertEquals(listOf("am:electronic", "am:minimal techno", "am:techno"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY genre_id"))
        assertEquals(listOf("Techno|2|1"), strings("SELECT name, song_count, album_count FROM genre WHERE id = 'am:techno'"))
        // Every sound genre row carries its song's rowid (the search reads genres by it, PERF-1)
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM song_genre WHERE song_rowid = 0"))
    }

    @Test
    fun aRetuneMovesTheSongAndItsAlbum() {
        library.seed { soundSource() }
        write(tags("s1", minimal), tags("s2", minimal))

        write(tags("s1", listOf("Electronic", "House")), tags("s2", listOf("Electronic", "House")))

        assertEquals(listOf("am:electronic", "am:house"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's1' ORDER BY rank"))
        assertEquals(listOf("am:electronic", "am:house"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY genre_id"))
        // Techno has no song left: gone, with Minimal Techno
        assertEquals(listOf("am:electronic|2|1", "am:house|2|1"), strings("SELECT id, song_count, album_count FROM genre ORDER BY id"))
    }

    @Test
    fun anAlbumGetsGenresAThirdOfItsTracksCarry() {
        library.seed { soundSource() }

        write(tags("s1", minimal), tags("s2", listOf("Electronic", "House")))

        // Both a half: both kept; the first track's main genre first in rowid order
        assertEquals(listOf("am:minimal techno", "am:electronic", "am:techno", "am:house"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY rowid"))
    }

    @Test
    fun fileSourceWritesNoGenres() {
        library.seed {
            genre("g1", "Jazz")
            song(SongRow(id = "s3", albumId = "al", title = "Three"), genres = listOf("g1"))
        }

        write(tags("s3", minimal, instruments = listOf("Piano")))

        assertEquals(listOf("g1"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's3'"))
        assertEquals(listOf("piano"), strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_INSTRUMENT}"))
    }

    @Test
    fun instrumentsAreWrittenWithTheirSpellingAndReplaced() {
        write(tags("s1", emptyList(), instruments = listOf("Drum Machine", "Synthesizer")))
        write(tags("s1", emptyList(), instruments = listOf("Drum Machine")))

        assertEquals(listOf("drum machine"), strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_INSTRUMENT}"))
        assertEquals(listOf("drum machine|Drum Machine", "synthesizer|Synthesizer"), strings("SELECT value, label FROM value_label WHERE kind = ${SongValueRow.KIND_INSTRUMENT} ORDER BY value"))
    }

    @Test
    fun aFullReReadLeavesAlbumsAndCountsToItsEnd() {
        // A full re-read refreshed every page's albums (an album over many pages each time): a third
        // of the 1.85M-row re-read on production (device check 2026-11-22). Its end derives them once.
        library.seed { soundSource() }
        val writer = SoundGenreWriter(dao, recount = false, deferAlbums = true)

        db.runInTransaction { writer.songTags(listOf(tags("s1", minimal))) }
        db.runInTransaction { writer.songTags(listOf(tags("s2", minimal))) }

        assertEquals(listOf("am:electronic|0", "am:techno|1", "am:minimal techno|2"), strings("SELECT genre_id, rank FROM song_genre WHERE song_id = 's2' ORDER BY rank"))
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM album_genre"))

        val done = mutableListOf<Int>()
        SoundGenreWriter.finishDeferred(db, dao, dao.allAlbumIds()) { n, _ -> done += n }

        assertEquals(listOf("am:electronic", "am:minimal techno", "am:techno"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY genre_id"))
        assertEquals(listOf("Techno|2|1"), strings("SELECT name, song_count, album_count FROM genre WHERE id = 'am:techno'"))
        assertEquals(1, done.last())
    }

    @Test
    fun aTagsPageWhoseGenresDidNotChangeLeavesTheAlbumAlone() {
        // An instruments retune lists 1.55M of 1.85M songs with the same genres: re-deriving their
        // albums and recounting the families on every page ran at ~4,000 rows a minute (~6.5 h, 2026-11-27)
        library.seed { soundSource() }
        write(tags("s1", minimal), tags("s2", minimal))
        // A probe: were the album derived again, its genres would come back
        db.openHelper.writableDatabase.execSQL("DELETE FROM album_genre")

        write(tags("s1", minimal, instruments = listOf("Piano")), tags("s2", minimal))

        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM album_genre"))
        assertEquals(listOf("piano"), strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_INSTRUMENT}"))
    }

    @Test
    fun aDeferredPassCollectsOnlyTheAlbumsOfSongsWhoseGenresChanged() {
        library.seed {
            soundSource()
            album(AlbumRow(id = "al2", name = "Al 2"))
            song(SongRow(id = "s3", albumId = "al2", title = "Three", track = 1))
        }
        write(tags("s1", minimal), tags("s2", minimal), tags("s3", minimal))
        val writer = SoundGenreWriter(dao, recount = false, deferAlbums = true)

        db.runInTransaction { writer.songTags(listOf(tags("s1", listOf("Electronic", "House")), tags("s3", minimal))) }
        db.runInTransaction { writer.songTags(listOf(tags("s2", listOf("Electronic", "House")))) }

        assertEquals(setOf("al"), writer.changedAlbums)
        // Nothing derived yet: the pass's end does it, once
        assertEquals(listOf("am:electronic", "am:minimal techno", "am:techno"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY genre_id"))

        SoundGenreWriter.finishDeferred(db, dao, writer.changedAlbums.toList()) { _, _ -> }

        assertEquals(listOf("am:electronic", "am:house"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY genre_id"))
        assertEquals(listOf("am:electronic", "am:minimal techno", "am:techno"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al2' ORDER BY genre_id"))
        assertEquals(listOf("am:electronic|3|2", "am:house|2|1", "am:minimal techno|1|1", "am:techno|1|1"), strings("SELECT id, song_count, album_count FROM genre ORDER BY id"))
    }
}

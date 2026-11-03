package com.cappielloantonio.tempo.library.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.navidrome.ArtistRef
import com.cappielloantonio.tempo.navidrome.SongFacts
import com.cappielloantonio.tempo.navidrome.SongItem
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The rule-field rows written with each song, and kept clean when songs go. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RowWriterTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db
    private val dao get() = db.syncDao()
    private val writer get() = RowWriter(dao)

    @After
    fun tearDown() = library.close()

    private fun facts(
        moods: List<String> = emptyList(),
        types: List<String> = emptyList(),
        artists: List<ArtistRef> = emptyList(),
        albumArtists: List<ArtistRef> = emptyList(),
        playCount: Long = 0,
    ) = SongFacts(bpm = 120, originalYear = 1965, compilation = false, playCount = playCount, playDate = 0, rating = 0,
        starred = false, starredAt = 0, moods = moods, releaseTypes = types, artists = artists, albumArtists = albumArtists)

    private fun item(id: String, album: String = "al", facts: SongFacts = facts()) =
        SongItem(SongRow(id = id, albumId = album, title = "T$id"), emptyList(), facts)

    private fun write(vararg items: SongItem, scan: Long = 1) = db.runInTransaction {
        dao.upsertAlbums(items.map { it.row.albumId!! }.distinct().map { AlbumRow(id = it, name = it, seenScan = scan) })
        writer.songs(items.toList(), scan)
    }

    private fun rowid(songId: String): Long = db.query("SELECT rowid FROM song WHERE id = ?", arrayOf(songId)).use { it.moveToFirst(); it.getLong(0) }

    private fun strings(sql: String, vararg args: Any): List<String> = db.query(sql, args).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
    }

    private fun count(table: String) = db.query("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun genreRowsCarryTheirSongsRowid() {
        // The search reads a genre's songs by these rowids (PERF-1): none may be left 0
        val genres = listOf(com.cappielloantonio.tempo.navidrome.GenreRef("g1", "Tango"), com.cappielloantonio.tempo.navidrome.GenreRef("g2", "Jazz"))
        write(SongItem(SongRow(id = "s1", albumId = "al", title = "T1"), genres, facts()), SongItem(SongRow(id = "s2", albumId = "al", title = "T2"), genres.take(1), facts()))
        val (r1, r2) = rowid("s1") to rowid("s2")
        assertEquals(listOf("s1|g1|$r1", "s1|g2|$r1", "s2|g1|$r2"), strings("SELECT song_id, genre_id, song_rowid FROM song_genre ORDER BY song_id, genre_id"))
        // Written again (a Quick Scan), still so
        write(SongItem(SongRow(id = "s1", albumId = "al", title = "T1 again"), genres.drop(1), facts()), scan = 2)
        assertEquals(listOf("s1|g2|$r1", "s2|g1|$r2"), strings("SELECT song_id, genre_id, song_rowid FROM song_genre ORDER BY song_id, genre_id"))
    }

    @Test
    fun factsValuesAndArtistsAreWrittenWithTheSong() {
        write(item("s1", facts = facts(
            moods = listOf("Calm", "Sad"), types = listOf("album", "live"),
            artists = listOf(ArtistRef("a1", "Gotan Project"), ArtistRef("a2", "Cristina Vilallonga")),
            albumArtists = listOf(ArtistRef("a1", "Gotan Project")),
        )))
        val r = rowid("s1")

        assertEquals(listOf("$r|120|1965"), strings("SELECT song_rowid, bpm, original_year FROM song_facts"))
        assertEquals(listOf("0|calm", "0|sad", "1|album", "1|live"), strings("SELECT kind, value FROM song_value WHERE song_rowid = ? ORDER BY kind, value", r))
        assertEquals(
            listOf("0|a1|gotan project", "0|a2|cristina vilallonga", "1|a1|gotan project"),
            strings("SELECT role, artist_id, name FROM song_artist WHERE song_rowid = ? ORDER BY role, artist_id", r),
        )
    }

    @Test
    fun rewritingASongReplacesItsValues() {
        write(item("s1", facts = facts(moods = listOf("Calm"), artists = listOf(ArtistRef("a1", "A")))))
        write(item("s1", facts = facts(moods = listOf("Sad"), artists = listOf(ArtistRef("a2", "B")), playCount = 7)), scan = 2)

        assertEquals(listOf("sad"), strings("SELECT value FROM song_value"))
        assertEquals(listOf("a2"), strings("SELECT artist_id FROM song_artist"))
        assertEquals(listOf("7"), strings("SELECT play_count FROM song_facts"))
    }

    private fun seededForDelete() {
        write(
            item("gone", album = "x", facts = facts(moods = listOf("m"), artists = listOf(ArtistRef("a", "A")))),
            item("kept", album = "y", facts = facts(moods = listOf("m"), artists = listOf(ArtistRef("a", "A")))),
        )
    }

    private fun assertOnlyKeptHasRows() {
        val kept = rowid("kept")
        assertEquals(listOf("$kept"), strings("SELECT song_rowid FROM song_facts"))
        assertEquals(listOf("$kept"), strings("SELECT song_rowid FROM song_value"))
        assertEquals(listOf("$kept"), strings("SELECT song_rowid FROM song_artist"))
    }

    @Test
    fun deletingSongsTakesTheirRowsWithThem() {
        seededForDelete()
        db.runInTransaction { dao.deleteSongs(listOf("gone")) }
        assertOnlyKeptHasRows()
    }

    @Test
    fun deletingTheSongsOfAnAlbumTakesTheirRowsWithThem() {
        seededForDelete()
        db.runInTransaction { dao.deleteSongsOfAlbumsNotSeen(listOf("x"), Long.MAX_VALUE) }
        assertOnlyKeptHasRows()
    }

    @Test
    fun deletingAlbumsWithSongsTakesTheirRowsWithThem() {
        seededForDelete()
        db.runInTransaction { dao.deleteAlbumsWithSongs(listOf("x")) }
        assertOnlyKeptHasRows()
    }

    @Test
    fun theSweepTakesTheRowsOfSongsItDeletes() {
        seededForDelete()
        db.runInTransaction {
            dao.upsertAlbums(listOf(AlbumRow(id = "y", name = "y", seenScan = 2)))
            writer.songs(listOf(item("kept", album = "y", facts = facts(moods = listOf("m"), artists = listOf(ArtistRef("a", "A"))))), 2)
        }

        db.runInTransaction { dao.sweepSongs(2) }

        assertOnlyKeptHasRows()
    }

    @Test
    fun aReinsertedSongGetsFreshRows() {
        write(item("s1", facts = facts(moods = listOf("m"))))
        db.runInTransaction { dao.deleteSongs(listOf("s1")) }

        write(item("s1", facts = facts(moods = listOf("m"))), scan = 2)

        assertEquals(1, count("song_facts"))
        assertEquals(listOf("${rowid("s1")}"), strings("SELECT song_rowid FROM song_facts"))
        assertEquals(listOf("${rowid("s1")}"), strings("SELECT song_rowid FROM song_value"))
    }

    @Test
    fun aQuickScanRewritesAnAlbumInPlaceAndDropsOnlyWhatDidntComeBack() {
        // LIB-P3: its songs were all deleted and written again, each with a new rowid
        write(item("s1", facts = facts(moods = listOf("m"))))
        write(item("s2"))
        val before = rowid("s1")

        db.runInTransaction {
            writer.songs(listOf(item("s1", facts = facts(moods = listOf("m")))), 2)
            dao.deleteSongsOfAlbumsNotSeen(listOf("al"), 2)
        }

        assertEquals(before, rowid("s1"))
        assertEquals(listOf("s1"), strings("SELECT id FROM song"))
        assertEquals(listOf("$before"), strings("SELECT song_rowid FROM song_facts"))
    }

    @Test
    fun theTriggerIsThereOnEveryOpen() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "library_trigger_test.db"
        context.deleteDatabase(name)
        repeat(2) {
            val opened = LibraryDatabase.open(context, name)
            try {
                val triggers = opened.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'trigger'").use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0)) }
                }
                assertTrue("triggers: $triggers", "song_facts_gone" in triggers)
            } finally {
                opened.close()
            }
        }
        context.deleteDatabase(name)
    }
}

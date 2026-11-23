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
        vocals: List<String> = emptyList(),
    ) = SongFacts(bpm = 120, originalYear = 1965, compilation = false, playCount = playCount, playDate = 0, rating = 0,
        starred = false, starredAt = 0, moods = moods, releaseTypes = types, artists = artists, albumArtists = albumArtists, vocals = vocals)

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
    fun factsWriteVocalsLowerCased() {
        write(item("s1", facts = facts(moods = listOf("Calm"), vocals = listOf("Female"))))

        assertEquals(listOf("0|calm", "2|female"), strings("SELECT kind, value FROM song_value WHERE song_rowid = ? ORDER BY kind, value", rowid("s1")))
    }

    @Test
    fun factsKeepVocalsWhenRewritten() {
        // RowWriter.facts diffs every value kind: a Quick Scan rewriting the song from /api/song keeps its vocals
        write(item("s1", facts = facts(types = listOf("album"), vocals = listOf("Male"))))
        write(item("s1", facts = facts(types = listOf("album"), vocals = listOf("Male"))), scan = 2)

        assertEquals(listOf("1|album", "2|male"), strings("SELECT kind, value FROM song_value ORDER BY kind"))
    }

    @Test
    fun factsDropVocalsTheSongLost() {
        write(item("s1", facts = facts(types = listOf("album"), vocals = listOf("Male"))))
        write(item("s1", facts = facts(types = listOf("album"))), scan = 2)

        assertEquals(listOf("1|album"), strings("SELECT kind, value FROM song_value"))
    }

    @Test
    fun rewritingASongReplacesItsValues() {
        write(item("s1", facts = facts(moods = listOf("Calm"), artists = listOf(ArtistRef("a1", "A")))))
        write(item("s1", facts = facts(moods = listOf("Sad"), artists = listOf(ArtistRef("a2", "B")), playCount = 7)), scan = 2)

        assertEquals(listOf("sad"), strings("SELECT value FROM song_value"))
        assertEquals(listOf("a2"), strings("SELECT artist_id FROM song_artist"))
        assertEquals(listOf("7"), strings("SELECT play_count FROM song_facts"))
    }

    /** Counts every delete and insert on the songs' join tables from now on. */
    private fun countJoinWrites() {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TEMP TABLE join_writes (what TEXT)")
        for (table in listOf("song_genre", "song_value", "song_artist")) {
            for (op in listOf("INSERT", "DELETE")) {
                sql.execSQL("CREATE TEMP TRIGGER count_${table}_$op AFTER $op ON main.$table BEGIN INSERT INTO join_writes VALUES ('$op $table'); END")
            }
        }
    }

    private fun joinWrites(): List<String> = strings("SELECT what FROM join_writes ORDER BY what")

    private val tango = com.cappielloantonio.tempo.navidrome.GenreRef("g1", "Tango")
    private val jazz = com.cappielloantonio.tempo.navidrome.GenreRef("g2", "Jazz")

    private fun rich(id: String, genres: List<com.cappielloantonio.tempo.navidrome.GenreRef> = listOf(tango, jazz), facts: SongFacts = facts(
        moods = listOf("Calm"), types = listOf("live"), artists = listOf(ArtistRef("a1", "A"), ArtistRef("a2", "B")), albumArtists = listOf(ArtistRef("a1", "A")),
    )) = SongItem(SongRow(id = id, albumId = "al", title = "T$id"), genres, facts)

    @Test
    fun aResyncOfUnchangedSongsWritesNoJoinRow() {
        // Code review 2026-11-03: every song's genre, value and credit rows were deleted and inserted
        // again on each resync; deleting a page's genre rows took 21.5 s cold on the device
        write(rich("s1"), rich("s2"))
        countJoinWrites()

        write(rich("s1"), rich("s2"), scan = 2)

        assertEquals(emptyList<String>(), joinWrites())
        assertEquals(4, count("song_genre"))
    }

    @Test
    fun aResyncWritesOnlyTheJoinRowsThatChanged() {
        write(rich("s1"), rich("s2"))
        val r1 = rowid("s1")
        countJoinWrites()

        // s1: Jazz gone, mood changed, a credit's name changed; s2 unchanged
        write(rich("s1", genres = listOf(tango), facts = facts(moods = listOf("Sad"), types = listOf("live"),
            artists = listOf(ArtistRef("a1", "A"), ArtistRef("a2", "B Renamed")), albumArtists = listOf(ArtistRef("a1", "A")))), rich("s2"), scan = 2)

        assertEquals(listOf("DELETE song_artist", "DELETE song_genre", "DELETE song_value", "INSERT song_artist", "INSERT song_value"), joinWrites())
        assertEquals(listOf("s1|g1|$r1"), strings("SELECT song_id, genre_id, song_rowid FROM song_genre WHERE song_id = 's1'"))
        assertEquals(listOf("0|sad", "1|live"), strings("SELECT kind, value FROM song_value WHERE song_rowid = ? ORDER BY kind, value", r1))
        assertEquals(listOf("0|a1|a", "0|a2|b renamed", "1|a1|a"), strings("SELECT role, artist_id, name FROM song_artist WHERE song_rowid = ? ORDER BY role, artist_id", r1))
        assertEquals(2, count("song_genre WHERE song_id = 's2'"))
    }

    @Test
    fun aGenreRowWithoutItsSongsRowidGetsIt() {
        // Rows from before version 10 hold 0 until GenreRowids fills them; a resync writes it
        write(rich("s1"))
        db.openHelper.writableDatabase.execSQL("UPDATE song_genre SET song_rowid = 0")

        write(rich("s1"), scan = 2)

        assertEquals(listOf("${rowid("s1")}", "${rowid("s1")}"), strings("SELECT song_rowid FROM song_genre"))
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

    // ---- Sound genres (spec 2026-11-22 §5.2) ----

    private fun soundItem(id: String, fileGenres: List<com.cappielloantonio.tempo.navidrome.GenreRef>, audioGenres: List<String>, instruments: List<String> = emptyList()) =
        SongItem(SongRow(id = id, albumId = "al", title = "T$id"), fileGenres, SongFacts(audioGenres = audioGenres, instruments = instruments))

    @Test
    fun soundSourceIgnoresFileGenres() {
        library.seed { soundSource() }

        write(soundItem("s1", listOf(com.cappielloantonio.tempo.navidrome.GenreRef("g1", "Jazz")), listOf("Jazz", "Bebop")))

        assertEquals(listOf("am:jazz|0", "am:bebop|1"), strings("SELECT genre_id, rank FROM song_genre ORDER BY rank"))
        assertEquals(listOf("am:bebop", "am:jazz"), strings("SELECT id FROM genre ORDER BY id"))
        assertEquals(listOf("am:bebop", "am:jazz"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY genre_id"))
    }

    @Test
    fun fileSourceKeepsFileGenresAndWritesInstruments() {
        write(soundItem("s1", listOf(com.cappielloantonio.tempo.navidrome.GenreRef("g1", "Jazz")), listOf("Jazz", "Bebop"), listOf("Trumpet")))

        assertEquals(listOf("g1"), strings("SELECT genre_id FROM song_genre"))
        assertEquals(listOf("trumpet"), strings("SELECT value FROM song_value WHERE kind = ${com.cappielloantonio.tempo.library.db.SongValueRow.KIND_INSTRUMENT}"))
        assertEquals(listOf("Trumpet"), strings("SELECT label FROM value_label WHERE kind = ${com.cappielloantonio.tempo.library.db.SongValueRow.KIND_INSTRUMENT}"))
    }

    @Test
    fun soundSourceKeepsAnAlbumsDerivedGenresWhenTheAlbumIsListedAgain() {
        library.seed { soundSource() }
        write(soundItem("s1", emptyList(), listOf("Jazz", "Bebop")))

        db.runInTransaction {
            writer.albums(listOf(com.cappielloantonio.tempo.navidrome.AlbumItem(AlbumRow(id = "al", name = "al"), listOf(com.cappielloantonio.tempo.navidrome.GenreRef("g1", "Jazz")), emptyList())), 2)
        }

        assertEquals(listOf("am:bebop", "am:jazz"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'al' ORDER BY genre_id"))
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM genre WHERE id = 'g1'"))
    }
}

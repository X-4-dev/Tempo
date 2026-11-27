package com.cappielloantonio.tempo.library.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.navidrome.SameAudioItem
import com.cappielloantonio.tempo.navidrome.SongFacts
import com.cappielloantonio.tempo.navidrome.SongItem
import com.cappielloantonio.tempo.navidrome.SongTagsItem
import com.cappielloantonio.tempo.navidrome.SoundsLikeItem
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    // ---- The listings' writers (Task 3) -----------------------------------------------------

    private fun storedSong(id: String, facts: SongFacts) = db.runInTransaction {
        album("a1")
        com.cappielloantonio.tempo.library.sync.RowWriter(dao).songs(listOf(SongItem(SongRow(id = id, albumId = "a1", title = id), emptyList(), facts)), 1)
    }

    private fun rowid(id: String): Long = db.query("SELECT rowid FROM song WHERE id = ?", arrayOf(id)).use { it.moveToFirst(); it.getLong(0) }

    private fun values(id: String, kind: Int): Set<String> =
        strings("SELECT value FROM song_value WHERE song_rowid = ? AND kind = ?", rowid(id), kind).toSet()

    private fun facts(id: String): SongFactsRow = db.query("SELECT bpm, play_count, rating, starred FROM song_facts WHERE song_rowid = ?", arrayOf(rowid(id))).use {
        it.moveToFirst()
        SongFactsRow(rowid(id), bpm = if (it.isNull(0)) null else it.getInt(0), playCount = it.getLong(1), rating = it.getInt(2), starred = it.getInt(3) == 1)
    }

    @Test
    fun songTagsReplaceMoodsAndVocalsOnly() {
        storedSong("s1", SongFacts(bpm = 100, playCount = 7, rating = 4, starred = true, moods = listOf("Sad"), releaseTypes = listOf("album"), vocals = listOf("Male")))

        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("s1", listOf("Happy"), "Female", 128, 0))) }

        assertEquals(setOf("happy"), values("s1", SongValueRow.KIND_MOOD))
        assertEquals(setOf("female"), values("s1", SongValueRow.KIND_VOCALS))
        assertEquals(setOf("album"), values("s1", SongValueRow.KIND_ALBUM_TYPE))
        val f = facts("s1")
        assertEquals(128, f.bpm)
        assertEquals(7L, f.playCount)
        assertEquals(4, f.rating)
        assertTrue(f.starred)
    }

    @Test
    fun aRetuneThatRemovesAMoodRemovesItLocally() {
        storedSong("s1", SongFacts())
        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("s1", listOf("Happy", "Calm"), "Male", 90, 0))) }

        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("s1", listOf("Happy"), null, 90, 0))) }

        assertEquals(setOf("happy"), values("s1", SongValueRow.KIND_MOOD))
        assertEquals(emptySet<String>(), values("s1", SongValueRow.KIND_VOCALS))
    }

    @Test
    fun songTagsSkipTracksNotStored() {
        storedSong("s1", SongFacts())

        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("nope", listOf("Happy"), "Male", 90, 0), SongTagsItem("s1", listOf("Calm"), null, null, 0))) }

        assertEquals(listOf("calm"), strings("SELECT value FROM song_value"))
        assertEquals(1, count("SELECT COUNT(*) FROM song_facts"))
    }

    @Test
    fun songTagsGiveASongWithoutFactsItsBpm() {
        album("a1"); song("s1") // no song_facts row yet
        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("s1", emptyList(), null, 95, 0))) }

        val f = facts("s1")
        assertEquals(95, f.bpm)
        assertEquals(0L, f.playCount)
    }

    /** Logs every value row deleted or added and every BPM update, by kind: what a tags page writes. */
    private fun logWrites() {
        sql.execSQL("CREATE TABLE writes (what TEXT)")
        sql.execSQL("CREATE TRIGGER value_gone AFTER DELETE ON song_value BEGIN INSERT INTO writes VALUES ('-' || old.kind || ':' || old.value); END")
        sql.execSQL("CREATE TRIGGER value_added AFTER INSERT ON song_value BEGIN INSERT INTO writes VALUES ('+' || new.kind || ':' || new.value); END")
        sql.execSQL("CREATE TRIGGER bpm_set AFTER UPDATE OF bpm ON song_facts BEGIN INSERT INTO writes VALUES ('bpm:' || ifnull(new.bpm, 'null')); END")
    }

    private fun writes() = strings("SELECT what FROM writes ORDER BY what")

    private fun tags(moods: List<String>, vocals: String?, bpm: Int?, instruments: List<String>) =
        SongTagsItem("s1", moods, vocals, bpm, 0, instruments, emptyList())

    @Test
    fun aTagsRowThatChangedNothingWritesNothing() {
        // A retune lists most of the library again (1.53M of 1.85M rows, 2026-11-27): rewriting every
        // song's moods, vocals, instruments and BPM cost ~2.7 s a page on production's library
        storedSong("s1", SongFacts())
        db.runInTransaction { dao.replaceSongTags(listOf(tags(listOf("Happy", "Calm"), "Male", 90, listOf("Piano")))) }
        logWrites()

        db.runInTransaction { dao.replaceSongTags(listOf(tags(listOf("Happy", "Calm"), "Male", 90, listOf("Piano")))) }

        assertEquals(emptyList<String>(), writes())
    }

    @Test
    fun aMoodRetuneWritesOnlyTheMoodsThatChanged() {
        storedSong("s1", SongFacts())
        db.runInTransaction { dao.replaceSongTags(listOf(tags(listOf("Happy", "Calm"), "Male", 90, listOf("Piano")))) }
        logWrites()

        db.runInTransaction { dao.replaceSongTags(listOf(tags(listOf("Happy", "Sad"), "Male", 92, listOf("Piano")))) }

        assertEquals(listOf("+0:sad", "-0:calm", "bpm:92"), writes())
        assertEquals(setOf("happy", "sad"), values("s1", SongValueRow.KIND_MOOD))
        assertEquals(setOf("piano"), values("s1", SongValueRow.KIND_INSTRUMENT))
        assertEquals(92, facts("s1").bpm)
    }

    @Test
    fun songTagsWithNullBpmClearIt() {
        storedSong("s1", SongFacts(bpm = 100))

        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("s1", emptyList(), null, null, 0))) }

        assertNull(facts("s1").bpm)
    }

    @Test
    fun soundsLikeKeepsTheServerRankAndTombstoneEmpties() {
        db.runInTransaction {
            dao.replaceArtistSoundsLike(listOf(SoundsLikeItem("ar1", listOf("ar3", "ar2"), 0), SoundsLikeItem("ar2", listOf("ar1"), 0)))
            dao.replaceAlbumSoundsLike(listOf(SoundsLikeItem("a1", listOf("a9", "a4"), 0)))
        }
        assertEquals(listOf("0|ar3", "1|ar2"), strings("SELECT rank, other_id FROM artist_sounds_like WHERE artist_id = 'ar1' ORDER BY rank"))
        assertEquals(listOf("0|a9", "1|a4"), strings("SELECT rank, other_id FROM album_sounds_like WHERE album_id = 'a1' ORDER BY rank"))

        // A shorter list replaces the longer one; a tombstone leaves none
        db.runInTransaction {
            dao.replaceArtistSoundsLike(listOf(SoundsLikeItem("ar1", listOf("ar2"), 0)))
            dao.replaceAlbumSoundsLike(listOf(SoundsLikeItem("a1", emptyList(), 0)))
        }
        assertEquals(listOf("0|ar2"), strings("SELECT rank, other_id FROM artist_sounds_like WHERE artist_id = 'ar1'"))
        assertEquals(listOf("0|ar1"), strings("SELECT rank, other_id FROM artist_sounds_like WHERE artist_id = 'ar2'"))
        assertEquals(0, count("SELECT COUNT(*) FROM album_sounds_like"))
    }

    @Test
    fun sameAudioReplacesTheGroupAndTombstoneEmpties() {
        // Tracks not synced yet are stored too: readers skip them
        db.runInTransaction { dao.replaceSameAudio(listOf(SameAudioItem("s1", listOf("s2", "s3"), 0), SameAudioItem("s4", listOf("s5"), 0))) }
        assertEquals(listOf("s1|s2", "s1|s3", "s4|s5"), strings("SELECT song_id, other_id FROM song_same_audio ORDER BY song_id, other_id"))

        db.runInTransaction { dao.replaceSameAudio(listOf(SameAudioItem("s1", listOf("s3"), 0), SameAudioItem("s4", emptyList(), 0))) }
        assertEquals(listOf("s1|s3"), strings("SELECT song_id, other_id FROM song_same_audio"))
    }

    @Test
    fun twoMoodsFoldingToOneValueDontFail() {
        storedSong("s1", SongFacts())

        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("s1", listOf("Happy", "happy"), null, null, 0))) }

        assertEquals(setOf("happy"), values("s1", SongValueRow.KIND_MOOD))
    }

    @Test
    fun listingPassRoundTrips() {
        assertNull(dao.listingPass("TAGS"))

        dao.saveListingPass(ListingPassRow("TAGS", mark = 1_700_000_000_123, offset = 40, pass = "1|2|3"))
        dao.saveListingPass(ListingPassRow("SAME_AUDIO", mark = null))
        dao.saveListingPass(ListingPassRow("TAGS", mark = 1_700_000_000_124, offset = 0, pass = null))

        assertEquals(ListingPassRow("TAGS", 1_700_000_000_124, 0, null), dao.listingPass("TAGS"))
        assertEquals(ListingPassRow("SAME_AUDIO", null, 0, null), dao.listingPass("SAME_AUDIO"))
    }

    @Test
    fun songTagsWriteTheMoodsSpelling() {
        storedSong("s1", SongFacts())

        db.runInTransaction { dao.replaceSongTags(listOf(SongTagsItem("s1", listOf("Happy", "Dark Ambient"), null, null, 0))) }

        assertEquals(listOf("dark ambient|Dark Ambient", "happy|Happy"), strings("SELECT value || '|' || label FROM value_label WHERE kind = ? ORDER BY value", SongValueRow.KIND_MOOD))
    }
}

package com.cappielloantonio.tempo.library.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.navidrome.TokenStore
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * The genre tree and the switch from file genres to AudioMuse's sound genres (spec 2026-11-22 §5.3):
 * only once the server has imported a tree, in either order of app update and server deploy, for good.
 * Each test starts from a Full Scan of a server with file genres that imported at [i1] with no tree.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class GenreTreeStepTest {
    private val fake = FakeNavidrome()
    private lateinit var db: LibraryDatabase
    private val engines = mutableListOf<SyncEngine>()
    private var now = 1_000L

    private val i1 = "2026-11-09T10:00:00.123Z"
    private val i2 = "2026-11-22T13:04:53.481Z"
    private val i3 = "2026-11-30T10:00:00.000Z"

    private val api = NativeApi(
        client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane()),
        baseUrl = { fake.baseUrl },
        credentials = { Credentials("test", "test") },
        tokens = object : TokenStore {
            @Volatile var token: String? = "test-token"
            override fun get() = token
            override fun set(token: String?) {
                this.token = token
            }
        },
        subsonicParams = { mapOf("u" to "test", "p" to "test", "v" to "1.16.1", "c" to "tempo", "f" to "json") },
        serverVersion = { "0.58.0" },
    )

    private val tree = arrayOf(
        Triple<String, String?, Boolean>("Electronic", null, false),
        Triple("Techno", "Electronic", true),
        Triple("Minimal Techno", "Techno", false),
        Triple("Jazz", null, false),
        Triple("Bebop", "Jazz", false),
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(LibraryDatabase.TRIGGERS)
            .build()
        val jazz = listOf("g1" to "Jazz")
        fake.genres += fake.genre("g1", "Jazz")
        fake.artists += fake.artist("ar1")
        fake.albums += fake.album("a1", artistId = "ar1", genres = jazz)
        fake.songs += listOf(fake.song("s1", "a1", genres = jazz), fake.song("s2", "a1", genres = jazz))
        fake.lastImport = i1
        fake.songTags += listOf(fake.songTags("s1", listOf("Calm"), null, null, i1), fake.songTags("s2", emptyList(), null, null, i1))
        val outcome = FullScan(engine()).run(resume = false)
        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
    }

    @After
    fun tearDown() {
        engines.forEach { it.close() }
        db.close()
        fake.close()
    }

    private class Kill : RuntimeException("killed")

    private val progress = java.util.Collections.synchronizedList(mutableListOf<SyncProgress>())

    private fun foreignKeys(): Int = db.openHelper.writableDatabase.query("PRAGMA foreign_keys").use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun theSwitchShowsItsStageAndLeavesForeignKeysAsTheyWere() {
        // The switch's deletes run with foreign keys off (7 M rows: 12 s instead of 6 min on a PC, device check 2026-11-22)
        db.openHelper.writableDatabase.execSQL("PRAGMA foreign_keys = ON")
        importWithTree(i2)
        progress.clear()

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_SOUND, source())
        assertEquals(1, foreignKeys())
        // Settings shows a stage while the old genres go, not only "Library sync"
        assertTrue(progress.toString(), progress.any { it.stage == Stage.GENRES && it.done == it.total && it.total > 0 })
    }

    private fun engine(artistDataPage: Int = 2, afterPage: (Stage, Int) -> Unit = { _, _ -> }) = SyncEngine(
        db = db, api = api, clock = { now }, progress = { progress += it }, isStopped = { false }, onReady = {}, afterPage = afterPage,
        pageSizes = PageSizes(songs = 2, albums = 2, artists = 2, artistData = artistDataPage), inFlight = 1,
    ).also { engines += it }

    private fun quick(artistDataPage: Int = 2, afterPage: (Stage, Int) -> Unit = { _, _ -> }): SyncOutcome {
        now += 1_000
        return QuickScan(engine(artistDataPage, afterPage)).run()
    }

    private fun strings(sql: String): List<String> = db.openHelper.readableDatabase.query(sql).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
    }

    private fun source() = db.syncDao().state()!!.genreSource

    /** The server's import [at] with a tree and every song's sound genres in its listing rows. */
    private fun importWithTree(at: String, s1: List<String> = listOf("Electronic", "Techno", "Minimal Techno"), s2: List<String> = listOf("Jazz", "Bebop")) {
        fake.lastImport = at
        fake.genreTree = fake.genreTree(at, *tree)
        // `/api/song` shows the same values as the listing (navidrome spec 4.4)
        fake.songs.clear()
        fake.songs += listOf(
            fake.song("s1", "a1", genres = listOf("g1" to "Jazz"), moods = listOf("Calm"), instruments = listOf("Synthesizer"), audioGenres = s1),
            fake.song("s2", "a1", genres = listOf("g1" to "Jazz"), audioGenres = s2),
        )
        fake.songTags.clear()
        fake.songTags += listOf(
            fake.songTags("s1", listOf("Calm"), null, null, at, instruments = listOf("Synthesizer"), audioGenres = s1),
            fake.songTags("s2", emptyList(), null, null, at, audioGenres = s2),
        )
    }

    @Test
    fun aTreeNotFoundKeepsFileGenres() {
        fake.lastImport = i2

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_FILE, source())
        assertEquals(listOf("g1|Jazz"), strings("SELECT id, name FROM genre"))
    }

    @Test
    fun aTreeWithoutChangedAtDoesNotSwitch() {
        // Deployed, not imported yet: every songtags row has audioGenres [] (navidrome handoff §2)
        fake.genreTree = fake.genreTree(null)
        fake.lastImport = i2

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_FILE, source())
        assertEquals(listOf("g1|Jazz"), strings("SELECT id, name FROM genre"))
    }

    @Test
    fun switchOnAnAlreadySyncedLibraryRefillsGenres() {
        importWithTree(i2)

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_SOUND, source())
        assertEquals(
            listOf("am:bebop", "am:electronic", "am:jazz", "am:minimal techno", "am:techno"),
            strings("SELECT id FROM genre ORDER BY id"),
        )
        assertEquals(listOf("am:electronic", "am:techno", "am:minimal techno"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's1' ORDER BY rank"))
        assertEquals(5, strings("SELECT * FROM genre_node").size)
        assertEquals(NativeRules.epochMillis(i2), db.syncDao().listingPass(Stage.TAGS.name)!!.mark)
        // The file genres went, with their joins
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM song_genre WHERE genre_id NOT LIKE 'am:%'"))
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM album_genre WHERE genre_id NOT LIKE 'am:%'"))
        // The tags pass read every row again, not only those changed since the last mark
        assertEquals("null", fake.requests("/api/songtags").last().url.queryParameter("changedSince").toString())
    }

    @Test
    fun aLaterQuickScanKeepsTheSoundGenres() {
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)
        fake.lastScan = "2026-11-25T08:00:00Z"

        assertTrue(quick() is SyncOutcome.Done)

        // Navidrome's genre listing and the genre sweep leave them alone
        assertEquals(5, strings("SELECT id FROM genre WHERE id LIKE 'am:%'").size)
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM genre WHERE id NOT LIKE 'am:%'"))
    }

    @Test
    fun aTreeRespellingRenamesTheGenre() {
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)

        fake.lastImport = i3
        fake.genreTree = fake.genreTree(i3, Triple("Electronic", null, false), Triple("Techno", "Electronic", true),
            Triple("Minimal techno", "Techno", false), Triple("Jazz", null, false), Triple("Bebop", "Jazz", false))
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(listOf("Minimal techno"), strings("SELECT name FROM genre WHERE id = 'am:minimal techno'"))
        assertEquals(listOf("Minimal techno"), strings("SELECT name FROM genre_node WHERE name_key = 'minimal techno'"))
    }

    @Test
    fun noSwitchBackOn404AfterSwitching() {
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)

        fake.genreTree = null
        fake.lastImport = i3
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_SOUND, source())
        assertEquals(5, strings("SELECT id FROM genre WHERE id LIKE 'am:%'").size)
    }

    @Test
    fun anEmptiedTreeKeepsSoundGenres() {
        // navidrome bfb586ea: a later import without the tree clears the server's
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)

        fake.lastImport = i3
        fake.genreTree = fake.genreTree(i3)
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_SOUND, source())
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM genre_node"))
        assertEquals(5, strings("SELECT id FROM genre WHERE id LIKE 'am:%'").size)
    }

    @Test
    fun anUpdateInstalledAfterTheImportStillSwitchesOnItsFirstSync() {
        // The old app synced after the server's deploy and import (it ignored the tree): nothing has
        // changed on the server since, so a Quick Scan would be "up to date"
        fake.lastImport = i2
        assertTrue(quick() is SyncOutcome.Done)
        assertEquals(SyncStateRow.GENRE_SOURCE_FILE, source())
        // The update: the same import, now with its tree read
        importWithTree(i2)

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_SOUND, source())
        assertEquals(listOf("am:electronic", "am:techno", "am:minimal techno"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's1' ORDER BY rank"))
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM genre WHERE id NOT LIKE 'am:%'"))
    }

    @Test
    fun anUpToDateLibraryOnSoundGenresAsksForNothingMore() {
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)
        val before = fake.requests("/api/audiogenretree").size

        assertEquals(SyncOutcome.UpToDate, quick())

        assertEquals(before, fake.requests("/api/audiogenretree").size)
    }

    @Test
    fun aMalformedTreeSkipsTheStepNotTheSync() {
        importWithTree(i2)
        // A node without a name: the tree can't be read, the songs and albums still sync
        fake.genreTree = fake.genreTree(i2, *tree).apply { getAsJsonArray("nodes").add(com.google.gson.JsonObject().apply { addProperty("level", 1) }) }

        val outcome = quick()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(SyncStateRow.GENRE_SOURCE_FILE, source())
        assertEquals(listOf("g1|Jazz"), strings("SELECT id, name FROM genre"))
    }

    @Test
    fun aSongDroppedByAQuickScanTakesItsGenresOffItsAlbum() {
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)
        assertTrue(strings("SELECT genre_id FROM album_genre WHERE album_id = 'a1'").contains("am:jazz"))

        // s2 (Jazz, Bebop) goes missing; the album changes with it
        fake.songs.first { it["id"].asString == "s2" }.addProperty("missing", true)
        fake.albums.first { it["id"].asString == "a1" }.addProperty("importedAt", "2026-11-25T00:00:00Z")
        fake.lastScan = "2026-11-25T08:00:00Z"
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM song WHERE id = 's2'"))
        assertEquals(listOf("am:electronic", "am:minimal techno", "am:techno"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'a1' ORDER BY genre_id"))
    }

    @Test
    fun aSongSweptByAFullScanTakesItsGenresOffItsAlbum() {
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)
        assertTrue(FullScan(engine()).run(resume = false) is SyncOutcome.Done)
        assertTrue(strings("SELECT genre_id FROM album_genre WHERE album_id = 'a1'").contains("am:jazz"))

        fake.songs.removeAll { it["id"].asString == "s2" }
        fake.songTags.removeAll { it["id"].asString == "s2" }
        now += 1_000
        assertTrue(FullScan(engine()).run(resume = false) is SyncOutcome.Done)

        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM song WHERE id = 's2'"))
        assertEquals(listOf("am:electronic", "am:minimal techno", "am:techno"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'a1' ORDER BY genre_id"))
    }

    @Test
    fun fullScanAfterSwitchSkipsFileGenres() {
        importWithTree(i2)
        fake.songs.clear()
        fake.songs += listOf(
            fake.song("s1", "a1", genres = listOf("g1" to "Jazz"), audioGenres = listOf("Electronic", "Techno", "Minimal Techno")),
            fake.song("s2", "a1", genres = listOf("g1" to "Jazz"), audioGenres = listOf("Jazz", "Bebop")),
        )
        assertTrue(quick() is SyncOutcome.Done)

        val outcome = FullScan(engine()).run(resume = false)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(listOf("0"), strings("SELECT COUNT(*) FROM genre WHERE id NOT LIKE 'am:%'"))
        assertEquals(listOf("am:electronic", "am:techno", "am:minimal techno"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's1' ORDER BY rank"))
        assertEquals(listOf("Techno|1|1"), strings("SELECT name, song_count, album_count FROM genre WHERE id = 'am:techno'"))
    }

    @Test
    fun aFirstFullScanOfADeployedServerStartsWithSoundGenres() {
        // A new library (a reinstall) on a server that already imported the tree
        importWithTree(i2)
        fake.songs.clear()
        fake.songs += listOf(
            fake.song("s1", "a1", genres = listOf("g1" to "Jazz"), audioGenres = listOf("Jazz", "Bebop")),
            fake.song("s2", "a1", genres = listOf("g1" to "Jazz"), audioGenres = listOf("Jazz")),
        )
        db.clearAllTables()

        val outcome = FullScan(engine()).run(resume = false)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(SyncStateRow.GENRE_SOURCE_SOUND, source())
        assertEquals(listOf("am:bebop", "am:jazz"), strings("SELECT id FROM genre ORDER BY id"))
        assertEquals(listOf("am:bebop", "am:jazz"), strings("SELECT genre_id FROM album_genre ORDER BY rowid"))
    }

    @Test
    fun aResumedFullScanLeavesTheSwitchToTheNextSync() {
        // Songs written before a resume carry file genres: switching there would leave them with none
        try {
            FullScan(engine(afterPage = { stage, next -> if (stage == Stage.SONGS && next == 2) throw Kill() })).run(resume = false)
            fail("expected the kill")
        } catch (e: Kill) {
        }
        importWithTree(i2)

        val resumed = FullScan(engine()).run(resume = true)

        assertTrue(resumed.toString(), resumed is SyncOutcome.Done)
        assertEquals(SyncStateRow.GENRE_SOURCE_FILE, source())
        assertEquals(listOf("g1"), strings("SELECT DISTINCT genre_id FROM song_genre"))

        fake.lastImport = i3
        fake.genreTree = fake.genreTree(i3, *tree)
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(SyncStateRow.GENRE_SOURCE_SOUND, source())
        assertEquals(listOf("am:jazz", "am:bebop"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's2' ORDER BY rank"))
        assertEquals(listOf("am:electronic", "am:techno", "am:minimal techno"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's1' ORDER BY rank"))
    }

    /** An import [at] that leaves the tree as it was and lists both songs again with these values. */
    private fun retune(at: String, s1: List<String>, s2: List<String> = listOf("Jazz", "Bebop"), s1Instruments: List<String> = listOf("Synthesizer")) {
        fake.lastImport = at
        // `/api/song` shows the same values as the listing (navidrome spec 4.4)
        val ours = setOf("s1", "s2")
        fake.songs.removeAll { it["id"].asString in ours }
        fake.songs += listOf(
            fake.song("s1", "a1", genres = listOf("g1" to "Jazz"), moods = listOf("Calm"), instruments = s1Instruments, audioGenres = s1),
            fake.song("s2", "a1", genres = listOf("g1" to "Jazz"), audioGenres = s2),
        )
        fake.songTags.removeAll { it["id"].asString in ours }
        fake.songTags += listOf(
            fake.songTags("s1", listOf("Calm"), null, null, at, instruments = s1Instruments, audioGenres = s1),
            fake.songTags("s2", emptyList(), null, null, at, audioGenres = s2),
        )
    }

    private val minimal = listOf("Electronic", "Techno", "Minimal Techno")

    /**
     * A probe on a1: its genres removed, so a pass that derives it again brings them back. A newer
     * album is scanned first, as Quick Scan's albums phase reads again those imported at its
     * watermark (and derives their genres): with a1 the only album, that would be a1 on every sync.
     */
    private fun clearA1Genres() {
        fake.albums += fake.album("a2", artistId = "ar1", importedAt = "2026-11-25T00:00:00Z")
        fake.songs += fake.song("s3", "a2", audioGenres = listOf("Jazz"))
        fake.lastScan = "2026-11-25T08:00:00Z"
        assertTrue(quick() is SyncOutcome.Done)
        db.openHelper.writableDatabase.execSQL("DELETE FROM album_genre WHERE album_id = 'a1'")
    }

    private fun a1Genres() = strings("SELECT genre_id FROM album_genre WHERE album_id = 'a1' ORDER BY rowid")

    @Test
    fun anInstrumentsRetuneLeavesTheAlbumsAlone() {
        // 1.55M of 1.85M songs listed again with the same genres: each page re-derived its ~2,000
        // albums and recounted the families, ~4,000 rows a minute on the emulator (~6.5 h, 2026-11-27)
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)
        clearA1Genres()

        retune(i3, minimal, s1Instruments = listOf("Piano"))
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(emptyList<String>(), a1Genres())
        assertEquals(listOf("piano"), strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_INSTRUMENT}"))
        assertEquals(NativeRules.epochMillis(i3), db.syncDao().listingPass(Stage.TAGS.name)!!.mark)
    }

    @Test
    fun aGenreRetuneDerivesTheAlbumAndDropsEmptiedGenres() {
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)

        retune(i3, listOf("Jazz", "Bebop"))
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(listOf("am:bebop", "am:jazz"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'a1' ORDER BY genre_id"))
        assertEquals(listOf("am:bebop|2|1", "am:jazz|2|1"), strings("SELECT id, song_count, album_count FROM genre ORDER BY id"))
    }

    @Test
    fun aTreeChangeDerivesEveryAlbumAgain() {
        // An album's main genre and spelling come from the tree: a new tree derives albums no song moved in
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)
        clearA1Genres()

        retune(i3, minimal)
        fake.genreTree = fake.genreTree(i3, Triple("Electronic", null, false), Triple("Techno", "Electronic", true),
            Triple("Minimal techno", "Techno", false), Triple("Jazz", null, false), Triple("Bebop", "Jazz", false))
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(listOf("am:minimal techno", "am:electronic", "am:techno", "am:jazz", "am:bebop"), a1Genres())
    }

    @Test
    fun aRetuneKilledPartWayDerivesEveryAlbumWhenItResumes() {
        // The albums the killed run collected are gone with it: the resumed pass can't tell which changed
        importWithTree(i2)
        assertTrue(quick() is SyncOutcome.Done)
        retune(i3, listOf("Jazz", "Bebop"))
        try {
            quick(artistDataPage = 1, afterPage = { stage, next -> if (stage == Stage.TAGS && next == 1) throw Kill() })
            fail("expected the kill")
        } catch (e: Kill) {
        }
        assertEquals(listOf("am:jazz", "am:bebop"), strings("SELECT genre_id FROM song_genre WHERE song_id = 's1' ORDER BY rank"))

        assertTrue(quick(artistDataPage = 1) is SyncOutcome.Done)

        assertEquals(listOf("am:bebop", "am:jazz"), strings("SELECT genre_id FROM album_genre WHERE album_id = 'a1' ORDER BY genre_id"))
        assertEquals(listOf("am:bebop|2|1", "am:jazz|2|1"), strings("SELECT id, song_count, album_count FROM genre ORDER BY id"))
    }
}

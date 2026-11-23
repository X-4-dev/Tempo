package com.cappielloantonio.tempo.library.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.navidrome.TokenStore
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * Quick Scan's AudioMuse listing passes (spec 2026-11-09 §5.2): run only after an import, read from
 * just after the mark, resume a killed pass, restart after a purging scan, skip a missing listing.
 * Each test starts from a Full Scan of a server that imported at [i1], every listing row stamped [i1].
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ListingPassTest {
    private val fake = FakeNavidrome()
    private lateinit var db: LibraryDatabase
    private val engines = mutableListOf<SyncEngine>()
    private var now = 1_000L

    private val i1 = "2026-11-09T10:00:00.123Z"
    private val i2 = "2026-11-10T10:00:00.456Z"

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

    private val listingPaths = listOf("/api/songtags", "/api/artistsoundslike", "/api/albumsoundslike", "/api/songsameaudio")

    private class Kill : RuntimeException("killed")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(LibraryDatabase.TRIGGERS)
            .build()
        fake.artists += listOf(fake.artist("ar1"), fake.artist("ar2"))
        fake.albums += listOf(fake.album("a1", artistId = "ar1"), fake.album("a2", artistId = "ar2"))
        fake.songs += listOf(fake.song("s1", "a1", moods = listOf("Sad")), fake.song("s2", "a1"), fake.song("s3", "a2"))
        fake.lastImport = i1
        fake.songTags += listOf(fake.songTags("s1", listOf("Sad"), null, null, i1), fake.songTags("s2", emptyList(), "Male", 100, i1))
        fake.artistSoundsLike += fake.soundsLike("ar1", listOf("ar2"), i1)
        fake.albumSoundsLike += listOf(fake.soundsLike("a1", listOf("a2"), i1), fake.soundsLike("a2", listOf("a1"), i1))
        fake.songSameAudio += fake.sameAudio("s1", listOf("s2"), i1)
    }

    private fun fullScan() {
        val outcome = FullScan(engine()).run(resume = false)
        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
    }

    @After
    fun tearDown() {
        engines.forEach { it.close() }
        db.close()
        fake.close()
    }

    private fun engine(artistDataPage: Int = 2, afterPage: (Stage, Int) -> Unit = { _, _ -> }) =
        SyncEngine(
            db = db, api = api, clock = { now }, progress = {}, isStopped = { false }, onReady = {}, afterPage = afterPage,
            pageSizes = PageSizes(songs = 2, albums = 2, artists = 2, artistData = artistDataPage), inFlight = 1,
        ).also { engines += it }

    /** A Quick Scan; Navidrome's lastScan stays as it was unless [serverScanned]. */
    private fun quick(serverScanned: Boolean = false, artistDataPage: Int = 2, afterPage: (Stage, Int) -> Unit = { _, _ -> }): SyncOutcome {
        if (serverScanned) fake.lastScan = "2026-11-10T08:00:00Z"
        now += 1_000
        return QuickScan(engine(artistDataPage, afterPage)).run()
    }

    /** A Quick Scan killed once [stage]'s pass has committed [offset]. */
    private fun killedAt(stage: Stage, offset: Int) {
        try {
            quick(artistDataPage = 1, afterPage = { s, next -> if (s == stage && next == offset) throw Kill() })
            fail("expected the kill")
        } catch (e: Kill) {
        }
    }

    private fun strings(sql: String): List<String> = db.openHelper.readableDatabase.query(sql).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) ?: "null" }) }
    }

    private fun moods(song: String) =
        strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_MOOD} AND song_rowid = (SELECT rowid FROM song WHERE id = '$song') ORDER BY value")

    private fun pass(stage: Stage) = db.syncDao().listingPass(stage.name)!!

    private fun listingRequests(from: Int = 0) = fake.requests.drop(from).filter { it.url.encodedPath in listingPaths }

    private fun ms(time: String) = NativeRules.epochMillis(time)

    @Test
    fun aSecondImportReadsOnlyItsOwnRows() {
        fullScan()
        fake.lastImport = i2
        fake.songTags += fake.songTags("s3", listOf("Calm"), null, null, i2)

        assertTrue(quick() is SyncOutcome.Done)

        val req = fake.requests("/api/songtags").single()
        // Just after the mark: "at or after" i1 would hand back the whole previous import
        assertEquals(NativeRules.rfc3339(ms(i1) + 1), req.url.queryParameter("changedSince"))
        assertEquals(listOf("calm"), moods("s3"))
        for (s in Stage.LISTINGS) assertEquals(s.name, ms(i2), pass(s).mark)
    }

    @Test
    fun anImportThatChangedNothingStillMovesTheMark() {
        fullScan()
        fake.lastImport = i2

        assertTrue(quick() is SyncOutcome.Done)
        assertEquals(ms(i2), pass(Stage.SAME_AUDIO).mark)
        val mark = fake.requests.size

        assertEquals(SyncOutcome.UpToDate, quick())
        assertEquals(emptyList<Any>(), listingRequests(mark))
    }

    @Test
    fun aScanWithNoImportDoesNotReadTheListings() {
        fullScan()
        val mark = fake.requests.size

        assertTrue(quick(serverScanned = true) is SyncOutcome.Done)

        assertEquals(emptyList<Any>(), listingRequests(mark))
    }

    @Test
    fun anImportWithNoScanIsPickedUp() {
        fullScan()
        fake.lastImport = i2
        fake.songTags += fake.songTags("s2", listOf("Happy", "Calm"), "Female", 128, i2)
        fake.albumSoundsLike += fake.soundsLike("a2", listOf("a9"), i2)

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(listOf("calm", "happy"), moods("s2"))
        assertEquals(listOf("128"), strings("SELECT bpm FROM song_facts WHERE song_rowid = (SELECT rowid FROM song WHERE id = 's2')"))
        // Only the i2 row is listed after the mark: it replaces a2's list
        assertEquals(listOf("a9"), strings("SELECT other_id FROM album_sounds_like WHERE album_id = 'a2'"))
    }

    @Test
    fun aKilledPassResumesAtItsOffset() {
        fullScan()
        fake.lastImport = i2
        fake.songTags += listOf(fake.songTags("s2", listOf("Calm"), null, null, i2), fake.songTags("s3", listOf("Happy"), null, null, i2))
        killedAt(Stage.TAGS, 1)
        assertEquals(1, pass(Stage.TAGS).offset)
        val mark = fake.requests.size

        val outcome = quick()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        val tags = fake.requests.drop(mark).filter { it.url.encodedPath == "/api/songtags" }
        assertEquals("1", tags.first().url.queryParameter("_start"))
        assertEquals(NativeRules.rfc3339(ms(i1) + 1), tags.first().url.queryParameter("changedSince"))
        assertEquals(listOf("happy"), moods("s3"))
        assertNull(pass(Stage.TAGS).pass)
    }

    @Test
    fun aPassUnderWayIsNeverUpToDate() {
        fullScan()
        fake.lastImport = i2
        fake.songTags += listOf(fake.songTags("s2", listOf("Calm"), null, null, i2), fake.songTags("s3", listOf("Happy"), null, null, i2))
        killedAt(Stage.TAGS, 1)
        // Even with the server as the last successful sync left it, the pass left part way runs on
        db.syncDao().saveState(db.syncDao().state()!!.apply { lastSuccessLastImport = i2 })

        val outcome = quick()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(listOf("happy"), moods("s3"))
    }

    @Test
    fun aPurgingScanRestartsThePassFromZero() {
        fullScan()
        fake.lastImport = i2
        fake.songTags += listOf(fake.songTags("s2", listOf("Calm"), null, null, i2), fake.songTags("s3", listOf("Happy"), null, null, i2))
        killedAt(Stage.TAGS, 1)
        val mark = fake.requests.size

        assertTrue(quick(serverScanned = true) is SyncOutcome.Done)

        assertEquals("0", fake.requests.drop(mark).first { it.url.encodedPath == "/api/songtags" }.url.queryParameter("_start"))
    }

    @Test
    fun aMissingListingIsSkippedAndKeepsItsRows() {
        fullScan()
        fake.unlisted += "/api/artistsoundslike"
        fake.lastImport = i2

        val outcome = quick()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(listOf("ar1|ar2"), strings("SELECT artist_id, other_id FROM artist_sounds_like"))
        // Its mark stays: not due again until a new import
        assertEquals(ms(i1), pass(Stage.ARTIST_SOUNDS_LIKE).mark)
        assertEquals(ms(i2), pass(Stage.TAGS).mark)
    }

    @Test
    fun aListingGoneMidPassIsNotRetriedForever() {
        fullScan()
        fake.lastImport = i2
        fake.songTags += listOf(fake.songTags("s2", listOf("Calm"), null, null, i2), fake.songTags("s3", listOf("Happy"), null, null, i2))
        killedAt(Stage.TAGS, 1)
        fake.unlisted += "/api/songtags"

        assertTrue(quick() is SyncOutcome.Done)

        assertNull(pass(Stage.TAGS).pass)
        assertEquals(SyncOutcome.UpToDate, quick())
    }

    @Test
    fun anOldServerRunsNoListingPassAndNoExtraCheck() {
        // A server without imports: the listings answer 404 and there is no lastImport
        fake.lastImport = null
        fake.unlisted += listingPaths
        fullScan()
        val mark = fake.requests.size

        assertTrue(quick(serverScanned = true) is SyncOutcome.Done)

        assertEquals(emptyList<Any>(), listingRequests(mark))
        // As before AudioMuse: the start, one check before each of the five phases, one after the last
        assertEquals(7, fake.requests.drop(mark).count { it.url.encodedPath == "/rest/getScanStatus" })
    }

    @Test
    fun aTombstoneDeletesTheRows() {
        fullScan()
        fake.lastImport = i2
        fake.albumSoundsLike[0] = fake.soundsLike("a1", emptyList(), i2)
        fake.songSameAudio[0] = fake.sameAudio("s1", emptyList(), i2)

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(emptyList<String>(), strings("SELECT other_id FROM album_sounds_like WHERE album_id = 'a1'"))
        assertEquals(emptyList<String>(), strings("SELECT other_id FROM song_same_audio"))
        assertEquals(listOf("a1"), strings("SELECT other_id FROM album_sounds_like WHERE album_id = 'a2'"))
    }

    @Test
    fun aTagPassLeavesListeningDataAndAlbumTypesAlone() {
        fullScan()
        val before = strings("SELECT play_count, rating, starred, starred_at, play_date FROM song_facts WHERE song_rowid = (SELECT rowid FROM song WHERE id = 's1')")
        val types = strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_ALBUM_TYPE} ORDER BY song_rowid")
        assertFalse(types.isEmpty())
        fake.lastImport = i2
        fake.songTags[0] = fake.songTags("s1", listOf("Happy"), "Female", 90, i2)

        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(before, strings("SELECT play_count, rating, starred, starred_at, play_date FROM song_facts WHERE song_rowid = (SELECT rowid FROM song WHERE id = 's1')"))
        assertEquals(types, strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_ALBUM_TYPE} ORDER BY song_rowid"))
        assertEquals(listOf("happy"), moods("s1"))
        assertEquals(listOf("female"), strings("SELECT value FROM song_value WHERE kind = ${SongValueRow.KIND_VOCALS}"))
    }

    @Test
    fun fullScanAndATagPassCountTheMoods() {
        // Spec 2026-11-22 G4: the filter sheet orders moods by these counts
        fullScan()
        assertEquals(listOf("sad|Sad|1"), strings("SELECT value, label, song_count FROM value_label ORDER BY value"))

        fake.lastImport = i2
        fake.songTags += fake.songTags("s3", listOf("Calm"), null, null, i2)
        assertTrue(quick() is SyncOutcome.Done)

        assertEquals(listOf("calm|Calm|1", "sad|Sad|1"), strings("SELECT value, label, song_count FROM value_label ORDER BY value"))
    }

    @Test
    fun theNextPageIsFetchedWhileOneIsWritten() {
        // A full tags re-read waited on the server for a third of its time (device check 2026-11-22)
        fullScan()
        db.syncDao().saveListingPass(com.cappielloantonio.tempo.library.db.ListingPassRow(Stage.TAGS.name))
        val secondAsked = java.util.concurrent.CountDownLatch(1)
        val written = mutableListOf<Int>()
        var prefetched = false
        val pass = ListingPass<Int>(engine(), Stage.TAGS, { start, _, _ ->
            if (start == 2) secondAsked.countDown()
            com.cappielloantonio.tempo.navidrome.NativePage((start until minOf(start + 2, 6)).toList(), emptyList(), 6)
        }, { items ->
            if (items.firstOrNull() == 0) prefetched = secondAsked.await(5, java.util.concurrent.TimeUnit.SECONDS)
            written += items
        })

        pass.run(db.syncDao().state()!!)

        assertTrue("page 2 asked for while page 1 was written", prefetched)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), written)
        assertNull(db.syncDao().listingPass(Stage.TAGS.name)!!.pass)
    }

    @Test
    fun aPrefetchedPageFailingFailsThePassAtThatPage() {
        fullScan()
        db.syncDao().saveListingPass(com.cappielloantonio.tempo.library.db.ListingPassRow(Stage.TAGS.name))
        val written = mutableListOf<Int>()
        val pass = ListingPass<Int>(engine(), Stage.TAGS, { start, _, _ ->
            if (start == 2) throw IllegalStateException("server down")
            com.cappielloantonio.tempo.navidrome.NativePage((start until start + 2).toList(), emptyList(), 6)
        }, { items -> written += items })

        try {
            pass.run(db.syncDao().state()!!)
            fail("the second page's failure should end the pass")
        } catch (e: IllegalStateException) {
            assertEquals("server down", e.message)
        }

        // The first page was written and the pass resumes after it
        assertEquals(listOf(0, 1), written)
        assertEquals(2, db.syncDao().listingPass(Stage.TAGS.name)!!.offset)
    }
}

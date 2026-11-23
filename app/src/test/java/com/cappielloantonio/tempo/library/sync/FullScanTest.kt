package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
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

/** Full Scan: every stage written with its joins, stubs, missing rows, ready flags, resume. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class FullScanTest {
    private val fake = FakeNavidrome()
    private lateinit var db: LibraryDatabase
    private val ready = mutableListOf<Stage>()
    private val engines = mutableListOf<SyncEngine>()
    private var now = 1_000L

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

    private class Kill : RuntimeException("killed")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        library()
    }

    @After
    fun tearDown() {
        engines.forEach { it.close() }
        db.close()
        fake.close()
    }

    /** 2 genres, 2 album artists, 3 albums, 5 songs. */
    private fun library() {
        val rock = "g1" to "Rock"
        val jazz = "g2" to "Jazz"
        fake.genres += listOf(fake.genre("g1", "Rock"), fake.genre("g2", "Jazz"))
        fake.artists += listOf(fake.artist("ar1"), fake.artist("ar2"))
        fake.albums += listOf(
            fake.album("a1", artistId = "ar1", genres = listOf(rock), importedAt = "2026-10-01T00:00:00Z"),
            fake.album("a2", artistId = "ar1", genres = listOf(rock, jazz), importedAt = "2026-10-03T00:00:00Z"),
            fake.album("a3", artistId = "ar2", genres = listOf(jazz), importedAt = "2026-10-02T00:00:00Z"),
        )
        fake.songs += listOf(
            fake.song("s1", "a1", genres = listOf(rock)),
            fake.song("s2", "a1", genres = listOf(rock)),
            fake.song("s3", "a2", genres = listOf(rock, jazz)),
            fake.song("s4", "a2", genres = listOf(jazz)),
            fake.song("s5", "a3"),
        )
    }

    private fun scan(resume: Boolean = false, inFlight: Int = 2, afterPage: (Stage, Int) -> Unit = { _, _ -> }): SyncOutcome {
        val engine = SyncEngine(
            db = db, api = api, clock = { now }, progress = {}, isStopped = { false }, onReady = { ready += it },
            afterPage = afterPage, pageSizes = PageSizes(songs = 2, albums = 2, artists = 2, artistData = 2), inFlight = inFlight,
        )
        engines += engine
        return FullScan(engine).run(resume)
    }

    /** A scan killed (a test exception from afterPage) once the songs stage has committed [offset]. Without
     * prefetch: a request still in flight from the killed scan could reach the server after the
     * resumed one has started. */
    private fun scanKilledAtSongs(offset: Int) {
        try {
            scan(inFlight = 1, afterPage = { stage, next -> if (stage == Stage.SONGS && next == offset) throw Kill() })
            fail("expected the kill")
        } catch (e: Kill) {
        }
    }

    private fun count(sql: String): Int = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

    private fun text(sql: String): String? = db.openHelper.readableDatabase.query(sql).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun state() = db.syncDao().state()!!

    private fun songStarts(from: Int = 0) =
        fake.requests.drop(from).filter { it.url.encodedPath == "/api/song" }.map { it.url.queryParameter("_start")!!.toInt() }

    @Test
    fun theFirstCheckAfterARebuildStartsFromTheSync() {
        // A Full Scan writes every song's listening data: the listening check starts from its start
        now = 4_242
        scan(afterPage = { _, _ -> now += 1 })

        assertEquals(4_242L, state().listeningMark)
    }

    @Test
    fun aFullScanWritesEveryStageWithItsJoins() {
        val outcome = scan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(2, count("SELECT COUNT(*) FROM genre"))
        assertEquals(2, count("SELECT COUNT(*) FROM artist"))
        assertEquals(3, count("SELECT COUNT(*) FROM album"))
        assertEquals(5, count("SELECT COUNT(*) FROM song"))
        assertEquals(4, count("SELECT COUNT(*) FROM album_genre")) // a1-g1, a2-g1, a2-g2, a3-g2
        assertEquals(1, count("SELECT COUNT(*) FROM album_genre WHERE album_id = 'a2' AND genre_id = 'g2'"))
        assertEquals(3, count("SELECT COUNT(*) FROM album_artist")) // a1-ar1, a2-ar1, a3-ar2
        assertEquals(1, count("SELECT COUNT(*) FROM album_artist WHERE album_id = 'a3' AND artist_id = 'ar2'"))
        assertEquals(5, count("SELECT COUNT(*) FROM song_genre")) // s1, s2: g1; s3: g1, g2; s4: g2
        assertEquals(2, count("SELECT COUNT(*) FROM song_genre WHERE song_id = 's3'"))
        assertEquals(12, count("SELECT COUNT(*) FROM (SELECT seen_scan FROM genre UNION ALL SELECT seen_scan FROM artist UNION ALL SELECT seen_scan FROM album UNION ALL SELECT seen_scan FROM song) WHERE seen_scan = 1"))
    }

    @Test
    fun theLibraryListIsReplacedEachScan() {
        fake.musicFolders = listOf(1 to "Music", 2 to "Audiobooks")
        scan()
        fake.musicFolders = listOf(1 to "Music")

        scan()

        assertEquals(1, count("SELECT COUNT(*) FROM library"))
        assertEquals("Music", text("SELECT name FROM library WHERE id = 1"))
    }

    @Test
    fun missingRowsAreNotWrittenAndStoredOnesAreDeleted() {
        db.syncDao().upsertSongs(listOf(SongRow(id = "s9", albumId = "a1", title = "Gone")))
        fake.songs += fake.song("s9", "a1", missing = true)
        fake.songs += fake.song("s10", "a1", missing = true)

        scan()

        assertEquals(0, count("SELECT COUNT(*) FROM song WHERE id IN ('s9', 's10')"))
        assertEquals(5, count("SELECT COUNT(*) FROM song"))
        assertTrue(state().sweepOk.split(",").contains("SONGS")) // missing rows count as received: 7 of a total of 7
    }

    @Test
    fun aGenreTheGenreStageDidNotSeeIsStillJoined() {
        fake.songs += fake.song("s6", "a3", genres = listOf("gX" to "Unlisted"))

        scan()

        assertEquals("Unlisted", text("SELECT name FROM genre WHERE id = 'gX'"))
        assertEquals(1, count("SELECT COUNT(*) FROM song_genre WHERE song_id = 's6' AND genre_id = 'gX'"))
    }

    @Test
    fun anAlbumArtistMissingFromTheArtistStageGetsAStub() {
        fake.albums += fake.album("a4", name = "Solo", artistId = "arX")

        scan()

        assertEquals("RarX", text("SELECT name FROM artist WHERE id = 'arX'"))
        assertEquals("rarx", text("SELECT sort_name FROM artist WHERE id = 'arX'"))
        assertEquals(1, count("SELECT COUNT(*) FROM album_artist WHERE album_id = 'a4' AND artist_id = 'arX'"))
    }

    @Test
    fun readyFlagsAreSetOncePerStageInOrder() {
        scan()
        // The tags come with the songs; the AudioMuse listings after the artist data
        assertEquals(
            listOf(Stage.GENRES, Stage.ARTISTS, Stage.ALBUMS, Stage.SONGS, Stage.TAGS, Stage.ARTIST_DATA,
                Stage.ARTIST_SOUNDS_LIKE, Stage.ALBUM_SOUNDS_LIKE, Stage.SAME_AUDIO),
            ready,
        )
        assertTrue(state().readyGenres && state().readyArtists && state().readyAlbums && state().readySongs && state().readyArtistData)

        ready.clear()
        scan()

        assertEquals(emptyList<Stage>(), ready)
    }

    @Test
    fun aStubGenreKeepsItsSongsOverTwoFullScans() {
        fake.songs += fake.song("s6", "a3", genres = listOf("gX" to "Unlisted"))

        scan()
        scan()

        assertEquals(1, count("SELECT COUNT(*) FROM genre WHERE id = 'gX'"))
        assertEquals(1, count("SELECT COUNT(*) FROM song_genre WHERE genre_id = 'gX'"))
        assertEquals(2L, text("SELECT seen_scan FROM genre WHERE id = 'gX'")!!.toLong())
    }

    @Test
    fun aStaleSweepOkFromTheLastScanNeverSweeps() {
        scan()
        assertTrue(state().sweepOk.split(",").contains("SONGS"))
        fake.songs.removeAt(4) // s5 is gone from the server...
        fake.extraTotal["/api/song"] = 1 // ...and this time the songs stage comes up short

        scan()

        assertFalse(state().sweepOk, state().sweepOk.split(",").contains("SONGS"))
        assertTrue(state().sweepOk.split(",").contains("ALBUMS"))
        assertEquals(1, count("SELECT COUNT(*) FROM song WHERE id = 's5'"))
    }

    @Test
    fun aResumeAfterAKillContinuesAtTheNextPage() {
        scanKilledAtSongs(4)
        val before = fake.requests.size

        val outcome = scan(resume = true)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(4, songStarts(before).first())
        assertEquals(0, fake.requests.drop(before).count { it.url.encodedPath == "/api/genre" })
        assertEquals(5, count("SELECT COUNT(*) FROM song"))
    }

    @Test
    fun aResumeKeepsTheScanId() {
        scanKilledAtSongs(2)

        scan(resume = true)

        assertEquals(1L, state().scanId)
        assertEquals(5, count("SELECT COUNT(*) FROM song WHERE seen_scan = 1"))
    }

    @Test
    fun aMovedLastScanOnResumeRestartsTheStageFromTheStart() {
        scanKilledAtSongs(4)
        fake.lastScan = "2026-10-12T08:00:00Z"
        val before = fake.requests.size

        scan(resume = true)

        assertEquals(0, songStarts(before).first())
        assertTrue(state().scanMoved)
        assertEquals(5, count("SELECT COUNT(*) FROM song"))
    }

    @Test
    fun aNewScanStartsAtGenresWithTheNextScanId() {
        scanKilledAtSongs(2)
        val before = fake.requests.size

        scan(resume = false)

        assertEquals(2L, state().scanId)
        val paths = fake.requests.drop(before).map { it.url.encodedPath }.distinct()
        assertEquals("/rest/getScanStatus", paths.first())
        // The sound genre tree is asked for first (spec 2026-11-22 §5.3), then the stages from genres
        assertEquals("/api/genre", paths.first { it.startsWith("/api/") && it != "/api/audiogenretree" })
        assertEquals(listOf(0, 2, 4), songStarts(before))
    }

    @Test
    fun aNewScanRecordsTheLastScanItStartedFrom() {
        fake.lastScan = "2026-10-11T21:50:03Z"
        now = 5_000

        scan()

        assertEquals("2026-10-11T21:50:03Z", state().lastScanAtStart)
        assertEquals(5_000L, state().startedAt)
        assertEquals(ScanKind.FULL, state().kind)
    }

    @Test
    fun theWatermarkCandidateIsTheNewestImportedAt() {
        scan()

        // a2's 2026-10-03T00:00:00Z: date -u -d 2026-10-03T00:00:00Z +%s = 1790985600
        assertEquals(1_790_985_600_000L, state().pendingWatermark)
    }

    // ---- Sweep and finish ----------------------------------------------------------------------

    private fun removeFromServer(vararg ids: String) {
        fake.albums.removeAll { it["id"].asString in ids }
        fake.songs.removeAll { it["id"].asString in ids }
        fake.artists.removeAll { it["id"].asString in ids }
        fake.genres.removeAll { it["id"].asString in ids }
    }

    @Test
    fun rowsTheServerNoLongerHasAreSwept() {
        scan()
        removeFromServer("a3", "s5", "s4")

        val outcome = scan()

        assertEquals(SyncOutcome.Done(emptySet()), outcome)
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a3'"))
        assertEquals(0, count("SELECT COUNT(*) FROM song WHERE id IN ('s4', 's5')"))
        assertEquals(0, count("SELECT COUNT(*) FROM album_genre WHERE album_id = 'a3'"))
        assertEquals(0, count("SELECT COUNT(*) FROM album_artist WHERE album_id = 'a3'"))
        assertEquals(0, count("SELECT COUNT(*) FROM song_genre WHERE song_id = 's4'"))
        assertEquals(3, count("SELECT COUNT(*) FROM song"))
        assertEquals(ScanResult.DONE, state().result)
    }

    @Test
    fun aShortStageSkipsOnlyItsOwnSweep() {
        scan()
        removeFromServer("a3", "s5")
        fake.extraTotal["/api/song"] = 1 // 4 rows answered, a total of 5

        val outcome = scan()

        assertEquals(SyncOutcome.Done(setOf(Stage.SONGS)), outcome)
        assertEquals(1, count("SELECT COUNT(*) FROM song WHERE id = 's5'"))
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a3'"))
        assertEquals(ScanResult.DONE_PARTIAL, state().result)
    }

    @Test
    fun aTotalThatChangedDuringTheStageSkipsItsSweep() {
        scan()
        removeFromServer("a3")
        fake.beforeAnswer("/api/song") { request ->
            if (request.url.queryParameter("_start") == "4") fake.extraTotal["/api/song"] = 1 // 5 at first, 6 at the end
        }

        val outcome = scan()

        assertEquals(SyncOutcome.Done(setOf(Stage.SONGS)), outcome)
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a3'"))
    }

    @Test
    fun aTotalThatShrankDuringTheStageSkipsItsSweep() {
        scan()
        removeFromServer("a3")
        // 6 on the first page, 5 after it: the 5 rows received match the last total, not the first
        fake.beforeAnswer("/api/song") { request ->
            fake.extraTotal["/api/song"] = if (request.url.queryParameter("_start") == "0") 1 else 0
        }

        val outcome = scan()

        assertEquals(SyncOutcome.Done(setOf(Stage.SONGS)), outcome)
    }

    @Test
    fun aScanMovedDuringTheSyncSkipsEverySweep() {
        scan()
        removeFromServer("a3", "s5")
        fake.beforeAnswer("/api/song") { request ->
            if (request.url.queryParameter("_start") == "2") fake.lastScan = "2026-10-12T08:00:00Z"
        }

        val outcome = scan()

        assertEquals(SyncOutcome.Done(Stage.SWEPT.toSet()), outcome)
        assertEquals(1, count("SELECT COUNT(*) FROM album WHERE id = 'a3'"))
        assertEquals(1, count("SELECT COUNT(*) FROM song WHERE id = 's5'"))
        assertEquals(ScanResult.DONE_PARTIAL, state().result)
    }

    @Test
    fun aRowListedAsMissingGoesEvenWhenTheSweepIsSkipped() {
        scan()
        fake.songs[4] = fake.song("s5", "a3", missing = true)
        fake.albums[2] = fake.album("a3", artistId = "ar2", missing = true)
        fake.beforeAnswer("/api/song") { fake.lastScan = "2026-10-12T08:00:00Z" } // every sweep is skipped

        scan()

        assertEquals(0, count("SELECT COUNT(*) FROM song WHERE id = 's5'"))
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a3'"))
        assertEquals(ScanResult.DONE_PARTIAL, state().result)
    }

    @Test
    fun aBrokenPageNeverDeletesStoredRows() {
        scan()
        removeFromServer("s5")
        var songRequests = 0
        fake.beforeAnswer("/api/song") { if (++songRequests == 2) fake.cutOffNext("/api/song") }

        val failed = scan()

        assertEquals(SyncOutcome.Reason.RESPONSE_CHANGED, (failed as SyncOutcome.Failed).reason)
        assertEquals(1, count("SELECT COUNT(*) FROM song WHERE id = 's5'"))

        val resumed = scan(resume = true)

        // The rerun picks up the songs stage where it broke; every row then counted, so the sweep runs
        assertEquals(SyncOutcome.Done(emptySet()), resumed)
        assertEquals(0, count("SELECT COUNT(*) FROM song WHERE id = 's5'"))
        assertEquals(4, count("SELECT COUNT(*) FROM song"))
    }

    @Test
    fun aResyncKeepsTheGenreCountsWhileItRuns() {
        // The server's genre listing has no counts: a resync wrote them as 0 until its recount at the end
        scan()
        val during = mutableListOf<Int>()

        scan(afterPage = { stage, _ -> if (stage == Stage.ARTISTS) during += count("SELECT song_count FROM genre WHERE id = 'g1'") })

        assertEquals(3, during.first())
        assertEquals(3, count("SELECT song_count FROM genre WHERE id = 'g1'"))
    }

    @Test
    fun genreCountsAreCountedLocally() {
        scan()

        assertEquals(3, count("SELECT song_count FROM genre WHERE id = 'g1'")) // s1, s2, s3
        assertEquals(2, count("SELECT album_count FROM genre WHERE id = 'g1'")) // a1, a2
        assertEquals(2, count("SELECT song_count FROM genre WHERE id = 'g2'")) // s3, s4
        assertEquals(2, count("SELECT album_count FROM genre WHERE id = 'g2'")) // a2, a3
    }

    @Test
    fun finishingStoresTheWatermarkAndTheLastScanAtStart() {
        fake.lastScan = "2026-10-11T21:50:03Z"
        now = 7_000

        scan()

        val state = state()
        assertEquals(1_790_985_600_000L, state.watermark) // a2's importedAt, 2026-10-03T00:00:00Z
        assertEquals("2026-10-11T21:50:03Z", state.lastSuccessLastScan)
        assertEquals(ScanKind.FULL, state.lastSuccessKind)
        assertEquals(7_000L, state.lastSuccessAt)
        assertEquals(7_000L, state.finishedAt)
        assertTrue(state.fullScanDone)
        assertEquals(ScanResult.DONE, state.result)
        assertEquals("FINISH", state.stage)
    }

    @Test
    fun aScanDuringTheFullScanKeepsTheWatermarkAtTheStart() {
        fake.lastScan = "2026-10-02T12:00:00Z" // before a2's importedAt (2026-10-03)
        fake.beforeAnswer("/api/song") { fake.lastScan = "2026-10-12T08:00:00Z" }

        scan()

        // date -u -d 2026-10-02T12:00:00Z +%s = 1790942400
        assertEquals(1_790_942_400_000L, state().watermark)
    }

    @Test
    fun aResumeAfterTheStagesFinishesWithoutRefetching() {
        scanKilledAtSongs(5)
        val before = fake.requests.size

        val outcome = scan(resume = true)

        assertEquals(SyncOutcome.Done(emptySet()), outcome)
        // Only the stages after songs (artist data, the AudioMuse listings) are fetched
        // and the sound genre tree, asked for on every run until the library switches (spec 2026-11-22 §5.3)
        val after = setOf("/api/song", "/api/artistdata", "/api/artistsoundslike", "/api/albumsoundslike", "/api/songsameaudio", "/api/audiogenretree")
        assertEquals(0, fake.requests.drop(before).count { it.url.encodedPath.startsWith("/api/") && it.url.encodedPath !in after })
        assertEquals(ScanResult.DONE, state().result)
    }

    // ---- Artist data (offline artist data, plan Task 3) -----------------------------------------

    private fun artistData() {
        fake.artistData += fake.artistData("ar1", bio = "Bio 1", similarIds = listOf("ar2"), topSongIds = listOf("s3", "s1"), changedAt = "2026-10-23T10:00:00Z")
        fake.artistData += fake.artistData("ar2", topSongIds = listOf("s5"), changedAt = "2026-10-23T12:00:00.5Z")
        fake.artistData += fake.artistData("ar3", changedAt = "2026-10-23T11:00:00Z") // not an album artist here: kept harmlessly
    }

    private fun paths(from: Int = 0) = fake.requests.drop(from).map { it.url.encodedPath }

    @Test
    fun fullScanFetchesArtistDataAfterSongsAndSweepsUnseenRows() {
        artistData()

        scan()

        val paths = paths()
        assertTrue(paths.lastIndexOf("/api/song") < paths.indexOf("/api/artistdata"))
        assertEquals(listOf("s3", "s1"), db.browseDao().topSongIds("ar1"))
        assertEquals(listOf("ar2"), db.browseDao().similarIds("ar1"))
        assertEquals("Bio 1", db.browseDao().artistData("ar1")?.biography)
        assertEquals(3, count("SELECT COUNT(*) FROM artist_data"))

        fake.artistData.removeAt(1) // ar2's row is gone from the listing
        scan()

        assertEquals(null, db.browseDao().artistData("ar2"))
        assertEquals(0, count("SELECT COUNT(*) FROM artist_top_song WHERE artist_id = 'ar2'"))
        assertEquals(2, count("SELECT COUNT(*) FROM artist_data"))
    }

    @Test
    fun finishingStoresTheNewestArtistDataChange() {
        artistData()

        scan()

        // ar2's 2026-10-23T12:00:00.5Z: date -u -d 2026-10-23T12:00:00Z +%s = 1792756800
        assertEquals(1_792_756_800_500L, state().artistDataMark)
    }

    @Test
    fun doesNotStartWhileNavidromeIsScanning() {
        fake.scanning = true

        val outcome = scan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null), outcome)
        assertEquals(listOf("/rest/getScanStatus"), paths())
        assertEquals(0, count("SELECT COUNT(*) FROM song"))
        assertTrue(state().waitingForScan)
    }

    @Test
    fun aResumeWaitsWhileNavidromeIsScanningThenContinues() {
        scanKilledAtSongs(2)
        fake.scanning = true
        val before = fake.requests.size

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null), scan(resume = true))
        assertEquals(listOf("/rest/getScanStatus"), paths(before))
        assertEquals(ScanResult.RUNNING, state().result) // still resumable

        fake.scanning = false
        assertTrue(scan(resume = true) is SyncOutcome.Done)
        assertFalse(state().waitingForScan)
        assertEquals(1L, state().scanId)
        assertEquals(5, count("SELECT COUNT(*) FROM song"))
    }

    @Test
    fun aKilledFullScanResumesTheArtistDataStageAtItsNextPage() {
        artistData()
        try {
            scan(inFlight = 1, afterPage = { stage, next -> if (stage == Stage.ARTIST_DATA && next == 2) throw Kill() })
            fail("expected the kill")
        } catch (e: Kill) {
        }
        val before = fake.requests.size

        assertTrue(scan(resume = true) is SyncOutcome.Done)

        val starts = fake.requests.drop(before).filter { it.url.encodedPath == "/api/artistdata" }.map { it.url.queryParameter("_start") }
        assertEquals(listOf("2"), starts)
        assertEquals(3, count("SELECT COUNT(*) FROM artist_data"))
        assertEquals(0, paths(before).count { it == "/api/song" })
    }

    /**
     * Navidrome starts scanning while the stage pages: its fill rewrites ar1 (already read) at 11:30,
     * before the newest row read (ar2, 12:00.5). The mark mustn't pass 11:30, or Quick Scan's
     * changedSince would skip ar1's new data until the next Full Scan.
     */
    @Test
    fun aScanDuringTheArtistDataStageKeepsTheMarkFromSkippingWhatItRewrote() {
        artistData()
        var artistDataRequests = 0
        fake.beforeAnswer("/api/artistdata") {
            if (++artistDataRequests == 2) {
                fake.scanning = true
                fake.artistData[0] = fake.artistData("ar1", topSongIds = listOf("s2"), changedAt = "2026-10-23T11:30:00Z")
            }
        }
        assertTrue(scan(inFlight = 1) is SyncOutcome.Done)

        fake.scanning = false
        fake.lastScan = "2026-10-23T13:00:00Z"
        now += 1_000
        val engine = SyncEngine(db = db, api = api, clock = { now }, progress = {}, isStopped = { false }, onReady = {}, inFlight = 1)
        engines += engine
        assertTrue(QuickScan(engine).run() is SyncOutcome.Done)

        assertEquals(listOf("s2"), db.browseDao().topSongIds("ar1"))
    }

    @Test
    fun aServerWithoutTheListingFinishesWithoutArtistData() {
        fake.artistDataListed = false

        val outcome = scan()

        assertEquals(SyncOutcome.Done(emptySet()), outcome)
        assertTrue(state().readyArtistData)
        assertEquals(null, state().artistDataMark)
        assertEquals(5, count("SELECT COUNT(*) FROM song"))
    }

    @Test
    fun theSweepWorksInChunks() {
        db.syncDao().upsertSongs((1..25_001).map { SongRow(id = "x$it", albumId = "a1", title = "T", seenScan = 1) })
        db.syncDao().upsertSongs(listOf(SongRow(id = "kept", albumId = "a1", title = "T", seenScan = 2)))

        val chunks = (1..4).map { db.syncDao().sweepSongs(2) }

        assertEquals(listOf(10_000, 10_000, 5_001, 0), chunks)
        assertEquals(1, count("SELECT COUNT(*) FROM song"))
    }

    // ---- LIB-P2: a first scan writes its songs without the song indexes and word-index triggers ----

    private fun dropped() = LibraryDatabase.songIndexesDropped(db.openHelper.writableDatabase)

    private fun songIndexes() = count("SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND tbl_name = 'song' AND name LIKE 'index_song_%'")

    // Every song found by a word of its title, so the word index holds them all
    private fun assertTheSongsAreIndexed(songs: Int) {
        assertFalse(dropped())
        assertEquals(8, songIndexes())
        assertEquals(songs, count("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'ts*'"))
        // The update triggers fire on the indexed columns only (LIB-P1), as on every open
        assertTrue(text("SELECT sql FROM sqlite_master WHERE name = 'room_fts_content_sync_song_fts_AFTER_UPDATE'")!!.contains("UPDATE OF"))
    }

    @Test
    fun aFirstScanWritesItsSongsWithoutTheIndexesThenMakesThem() {
        val duringSongs = mutableListOf<Boolean>()
        scan(afterPage = { stage, _ -> if (stage == Stage.SONGS) duringSongs += dropped() })

        assertTrue(duringSongs.toString(), duringSongs.isNotEmpty() && duringSongs.all { it })
        assertTheSongsAreIndexed(5)
    }

    @Test
    fun aLibraryThatHasSongsKeepsItsIndexes() {
        scan()
        val duringSongs = mutableListOf<Boolean>()
        scan(afterPage = { stage, _ -> if (stage == Stage.SONGS) duringSongs += dropped() })

        assertTrue(duringSongs.isNotEmpty() && duringSongs.none { it })
        assertTheSongsAreIndexed(5)
    }

    @Test
    fun aFirstScanStoppedInItsSongsResumesWithoutThemThenMakesThem() {
        scanKilledAtSongs(4)
        assertTrue(dropped())

        val outcome = scan(resume = true)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertTheSongsAreIndexed(5)
    }

    @Test
    fun aFirstScanStoppedInItsSongsThenStartedAnewMakesThemAtOnce() {
        scanKilledAtSongs(4)
        val duringSongs = mutableListOf<Boolean>()

        // Not a resume: it starts at the genres, with songs already stored
        scan(afterPage = { stage, _ -> if (stage == Stage.SONGS) duringSongs += dropped() })

        assertTrue(duringSongs.isNotEmpty() && duringSongs.none { it })
        assertTheSongsAreIndexed(5)
    }

    @Test
    fun aRestoreWhoseRebuildFailsIsMadeAgainNextTime() {
        // Code review 2026-11-03: the marker came back before the word index's rebuild, so a rebuild
        // that failed (a full disk) left a word index without the first scan's songs, for good
        scanKilledAtSongs(4)
        val sql = db.openHelper.writableDatabase
        // The rebuild fails: the word index is away under another name
        sql.execSQL("ALTER TABLE song_fts RENAME TO song_fts_away")
        try {
            LibraryDatabase.restoreSongIndexes(sql)
            fail("the rebuild should have failed")
        } catch (expected: android.database.SQLException) {
        }
        sql.execSQL("ALTER TABLE song_fts_away RENAME TO song_fts")

        assertTrue("still to restore", dropped())
        assertTrue(scan(resume = true) is SyncOutcome.Done)
        assertTheSongsAreIndexed(5)
    }

    @Test
    fun aDropStoppedPartWayIsStillSeenAsDropped() {
        // The marker goes first: the indexes dropped without it were never made again
        val sql = db.openHelper.writableDatabase
        sql.execSQL("DROP TRIGGER room_fts_content_sync_song_fts_AFTER_INSERT")
        sql.execSQL("DROP INDEX index_song_year")

        assertTrue(dropped())
        LibraryDatabase.restoreSongIndexes(sql)
        assertEquals(8, songIndexes())
    }

    // ---- AudioMuse imports (spec 2026-11-09 §5.1) -----------------------------------------------

    private val anImport = "2026-11-09T10:00:00.123Z"
    private val aLaterImport = "2026-11-09T11:00:00.000Z"

    @Test
    fun fullScanWaitsWhileNavidromeImports() {
        fake.importing = true

        val outcome = scan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null), outcome)
        assertEquals(listOf("/rest/getScanStatus"), paths())
        assertTrue(state().waitingForScan)
    }

    @Test
    fun fullScanRecordsLastImportAtStart() {
        fake.lastImport = anImport

        assertTrue(scan() is SyncOutcome.Done)

        assertEquals(anImport, state().lastImportAtStart)
        assertEquals(anImport, state().lastSuccessLastImport)
    }

    @Test
    fun anImportDuringAFullScanKeepsTheSweeps() {
        scan()
        removeFromServer("a3", "s5")
        fake.beforeAnswer("/api/album") { fake.lastImport = aLaterImport }

        val outcome = scan()

        // An import never shifts the song, album or artist listings: nothing is held back for it
        assertEquals(SyncOutcome.Done(emptySet()), outcome)
        assertFalse(state().scanMoved)
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a3'"))
        assertEquals(0, count("SELECT COUNT(*) FROM song WHERE id = 's5'"))
        // The marks come from the import seen at the start
        assertNull(state().lastSuccessLastImport)
    }

    // ---- AudioMuse listings (spec 2026-11-09 §5.2) ----------------------------------------------

    private fun mark(stage: Stage): Long? = db.syncDao().listingPass(stage.name)?.mark

    @Test
    fun fullScanReadsSoundsLikeAndSameAudioButNotTags() {
        fake.lastImport = anImport
        fake.songTags += fake.songTags("s1", listOf("Happy"), null, null, anImport)
        fake.artistSoundsLike += fake.soundsLike("ar1", listOf("ar2"), anImport)
        fake.albumSoundsLike += fake.soundsLike("a1", listOf("a3", "a2"), anImport)
        fake.songSameAudio += fake.sameAudio("s1", listOf("s2"), anImport)

        assertEquals(SyncOutcome.Done(emptySet()), scan())

        // The songs carry the same tags: the tag listing is never read by a Full Scan
        assertEquals(0, fake.requests("/api/songtags").size)
        assertEquals(1, count("SELECT COUNT(*) FROM artist_sounds_like WHERE artist_id = 'ar1' AND other_id = 'ar2'"))
        assertEquals(2, count("SELECT COUNT(*) FROM album_sounds_like WHERE album_id = 'a1'"))
        assertEquals(1, count("SELECT COUNT(*) FROM song_same_audio WHERE song_id = 's1' AND other_id = 's2'"))
        for (s in Stage.LISTINGS) assertEquals(s.name, NativeRules.epochMillis(anImport), mark(s))
    }

    @Test
    fun fullScanOnAnOldServerIsDoneNotPartial() {
        fake.unlisted += listOf("/api/songtags", "/api/artistsoundslike", "/api/albumsoundslike", "/api/songsameaudio")

        assertEquals(SyncOutcome.Done(emptySet()), scan())

        assertEquals(ScanResult.DONE, state().result)
        for (s in Stage.LISTINGS) assertNull(s.name, mark(s))
    }

    @Test
    fun aListingThatAnswered404HasNoMark() {
        // A server that adds the listing later is then read in full
        fake.lastImport = anImport
        fake.unlisted += "/api/albumsoundslike"

        assertEquals(SyncOutcome.Done(emptySet()), scan())

        assertNull(mark(Stage.ALBUM_SOUNDS_LIKE))
        for (s in Stage.LISTINGS - Stage.ALBUM_SOUNDS_LIKE) assertEquals(s.name, NativeRules.epochMillis(anImport), mark(s))
    }

    @Test
    fun aListingNotListedKeepsItsRowsFromAnEarlierScan() {
        fake.albumSoundsLike += fake.soundsLike("a1", listOf("a2"), anImport)
        scan()
        fake.unlisted += "/api/albumsoundslike"

        scan()

        assertEquals(1, count("SELECT COUNT(*) FROM album_sounds_like"))
    }

    @Test
    fun everyStageIsReadyAfterAFullScan() {
        fake.unlisted += "/api/songsameaudio"

        scan()

        assertTrue(Stage.values().all(state()::isReady))
    }

    @Test
    fun aKilledFullScanResumesInAListingStage() {
        fake.songSameAudio += listOf(fake.sameAudio("s1", listOf("s2"), anImport), fake.sameAudio("s2", listOf("s1"), anImport), fake.sameAudio("s3", listOf("s4"), anImport))
        try {
            scan(inFlight = 1, afterPage = { stage, next -> if (stage == Stage.SAME_AUDIO && next == 2) throw Kill() })
            fail("expected the kill")
        } catch (e: Kill) {
        }
        val before = fake.requests.size

        assertTrue(scan(resume = true) is SyncOutcome.Done)

        assertEquals(listOf("2"), fake.requests.drop(before).filter { it.url.encodedPath == "/api/songsameaudio" }.map { it.url.queryParameter("_start") })
        assertEquals(3, count("SELECT COUNT(*) FROM song_same_audio"))
    }

    @Test
    fun aFullScanDropsTheGroupsOfSongsNoLongerThere() {
        fake.songSameAudio += listOf(fake.sameAudio("s5", listOf("s1"), anImport), fake.sameAudio("s1", listOf("s5"), anImport))
        scan()
        removeFromServer("a3", "s5")
        fake.songSameAudio.removeAt(0) // Navidrome deleted the track: it drops out of the listing

        scan()

        assertEquals(listOf("s1"), db.openHelper.readableDatabase.query("SELECT song_id FROM song_same_audio").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } })
    }

    @Test
    fun anImportBeforeAResumeDoesntRestartTheStage() {
        // SONGS is up to 1.84M rows: an import alone mustn't start it again
        fake.lastImport = anImport
        scanKilledAtSongs(2)
        fake.lastImport = aLaterImport
        val before = fake.requests.size

        assertTrue(scan(resume = true) is SyncOutcome.Done)

        assertEquals(2, songStarts(before).first())
        assertEquals(anImport, state().lastImportAtStart)
    }
}

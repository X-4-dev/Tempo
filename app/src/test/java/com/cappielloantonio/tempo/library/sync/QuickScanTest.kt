package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.navidrome.TokenStore
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.google.gson.JsonObject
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
 * Quick Scan after a Full Scan: changed albums down to the watermark, their songs and artists, the
 * albums songs moved out of, and the guards (up to date, too many changes, Navidrome scanning).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class QuickScanTest {
    private val fake = FakeNavidrome()
    private lateinit var db: LibraryDatabase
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

    /** The newest album at the Full Scan, so the watermark. */
    private val w = "2026-10-03T00:00:00Z"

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

    /** 2 genres, 2 album artists, 3 albums, 5 songs: a1 (s1, s2) and a2 (s3, s4) by ar1, a3 (s5) by ar2. */
    private fun library() {
        val rock = "g1" to "Rock"
        val jazz = "g2" to "Jazz"
        fake.genres += listOf(fake.genre("g1", "Rock"), fake.genre("g2", "Jazz"))
        fake.artists += listOf(fake.artist("ar1"), fake.artist("ar2"))
        fake.albums += listOf(
            fake.album("a1", artistId = "ar1", genres = listOf(rock), importedAt = "2026-10-01T00:00:00Z"),
            fake.album("a2", artistId = "ar1", genres = listOf(rock, jazz), importedAt = w),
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

    private fun engine(
        pageSizes: PageSizes = PageSizes(songs = 2, albums = 2, artists = 2, artistData = 2),
        afterPage: (Stage, Int) -> Unit = { _, _ -> },
        isStopped: () -> Boolean = { false },
    ) =
        SyncEngine(db = db, api = api, clock = { now }, progress = {}, isStopped = isStopped, onReady = {}, afterPage = afterPage, pageSizes = pageSizes, inFlight = 1)
            .also { engines += it }

    private class Kill : RuntimeException("killed")

    private fun fullScan() {
        val outcome = FullScan(engine()).run(resume = false)
        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
    }

    /** A Quick Scan after Navidrome scanned again. */
    private fun quickScan(
        maxChangedAlbums: Int = 50_000, albumPage: Int = 500, songBatch: Int = 50, artistBatch: Int = 100,
        serverScanned: Boolean = true,
    ): SyncOutcome {
        if (serverScanned) fake.lastScan = "2026-10-12T08:00:00Z"
        now += 1_000
        return QuickScan(engine(), maxChangedAlbums, albumPage, songBatch, artistBatch).run()
    }

    private fun album(id: String): JsonObject = fake.albums.first { it["id"].asString == id }

    private fun song(id: String): JsonObject = fake.songs.first { it["id"].asString == id }

    private fun count(sql: String): Int = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

    private fun text(sql: String): String? = db.openHelper.readableDatabase.query(sql).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun state() = db.syncDao().state()!!

    private fun requestsSince(mark: Int, path: String) = fake.requests.drop(mark).count { it.url.encodedPath == path }

    @Test
    fun quickScanStopsAtTheWatermark() {
        fullScan()
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z") // W+2
        album("a3").addProperty("importedAt", "2026-10-04T00:00:00Z") // W+1
        fake.albums += fake.album("a4", importedAt = "2026-10-02T12:00:00Z") // W-1, never synced
        val mark = fake.requests.size

        val outcome = quickScan(albumPage = 1)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(4, requestsSince(mark, "/api/album")) // a1, a3, a2 (= W), then a4 (< W) ends it
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a4'"))
    }

    @Test
    fun albumsEqualToTheWatermarkAreFetchedAgain() {
        fullScan()
        album("a2").addProperty("name", "Renamed")

        quickScan()

        assertEquals("Renamed", text("SELECT name FROM album WHERE id = 'a2'"))
    }

    @Test
    fun aMissingAlbumIsDeletedWithItsSongs() {
        fullScan()
        album("a1").apply {
            addProperty("missing", true)
            addProperty("importedAt", "2026-10-05T00:00:00Z")
        }
        song("s1").addProperty("missing", true)
        song("s2").addProperty("missing", true)

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a1'"))
        assertEquals(0, count("SELECT COUNT(*) FROM song WHERE album_id = 'a1'"))
        assertEquals(3, count("SELECT COUNT(*) FROM song"))
    }

    @Test
    fun tooManyChangedAlbumsStopsWithoutMovingTheWatermark() {
        fullScan()
        val watermark = state().watermark
        for (day in 6..10) fake.albums += fake.album("n$day", importedAt = "2026-10-${"%02d".format(day)}T00:00:00Z")

        val outcome = quickScan(maxChangedAlbums = 3, albumPage = 2)

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.TOO_MANY_CHANGES, "4"), outcome)
        assertEquals(4, count("SELECT COUNT(*) FROM album WHERE id LIKE 'n%'"))
        assertEquals(watermark, state().watermark)
        assertEquals(ScanResult.FAILED, state().result)
        assertEquals(SyncOutcome.Reason.TOO_MANY_CHANGES.name, state().failureReason)
        assertEquals("4", state().error)
    }

    @Test
    fun aTimedOutAlbumPageStopsWithTheFullScanSuggestion() {
        fullScan()
        val watermark = state().watermark
        fake.failNext("/api/album", 504)

        val outcome = quickScan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.TOO_MANY_CHANGES, "0"), outcome)
        assertEquals(watermark, state().watermark)
    }

    @Test
    fun quickScanIsUpToDateWhenNavidromeHasNotScanned() {
        fullScan()
        val mark = fake.requests.size

        val outcome = quickScan(serverScanned = false)

        assertEquals(SyncOutcome.UpToDate, outcome)
        assertEquals(ScanResult.UP_TO_DATE, state().result)
        assertEquals(0, fake.requests.drop(mark).count { it.url.encodedPath.startsWith("/api/") })
    }

    @Test
    fun quickScanRefreshesGenresAndSweepsThemWithGuards() {
        fullScan()
        fake.genres.clear()
        fake.genres += fake.genre("g1", "Rock and Roll") // g2 gone from the server, and from what it lists
        val rock = "g1" to "Rock and Roll"
        fake.albums[1] = fake.album("a2", artistId = "ar1", genres = listOf(rock), importedAt = w)
        fake.songs[2] = fake.song("s3", "a2", genres = listOf(rock))
        fake.songs[3] = fake.song("s4", "a2")
        fake.extraTotal["/api/genre"] = 1 // the count doesn't hold: no sweep this time

        quickScan()

        assertEquals("Rock and Roll", text("SELECT name FROM genre WHERE id = 'g1'"))
        assertEquals(1, count("SELECT COUNT(*) FROM genre WHERE id = 'g2'"))

        fake.extraTotal.clear()
        fake.lastScan = "2026-10-12T09:00:00Z"
        quickScan(serverScanned = false)

        assertEquals(0, count("SELECT COUNT(*) FROM genre WHERE id = 'g2'"))
    }

    @Test
    fun aServerScanDuringAQuickScanRestartsItOnce() {
        fullScan()
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z")
        var albumRequests = 0
        // Navidrome scans while the first pass reads albums: the check before the songs phase sees it
        fake.beforeAnswer("/api/album") { if (++albumRequests == 1) fake.lastScan = "2026-10-12T09:00:00Z" }
        val mark = fake.requests.size

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(2, requestsSince(mark, "/api/genre"))
        assertEquals(ScanResult.DONE, state().result)
    }

    @Test
    fun aServerStillScanningEndsTheQuickScanWithARetry() {
        fullScan()
        val watermark = state().watermark
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z")
        var albumRequests = 0
        fake.beforeAnswer("/api/album") { fake.lastScan = "2026-10-12T1${++albumRequests}:00:00Z" }

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Retry)
        assertEquals(watermark, state().watermark)
    }

    @Test
    fun withoutAFullScanQuickScanWritesNothing() {
        val outcome = quickScan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.NEEDS_FULL_SCAN, null), outcome)
        assertNull(db.syncDao().state())
        assertEquals(0, count("SELECT COUNT(*) FROM genre"))
    }

    // ---- Artist photos found after the Full Scan -------------------------------------------------

    private fun artistIdsAsked(mark: Int) =
        fake.requests.drop(mark).filter { it.url.encodedPath == "/api/artist" }
            .flatMap { it.url.queryParameterValues("id") }

    @Test
    fun anArtistWithoutACoverTakesThePhotoTheServerFoundLaterThoughNothingElseChanged() {
        fake.artists.forEach { it.remove("imageHash") }
        fullScan()
        assertNull(text("SELECT cover_art FROM artist WHERE id = 'ar1'"))
        fake.artists.first { it["id"].asString == "ar1" }.addProperty("imageHash", "abc")

        val outcome = quickScan(serverScanned = false)

        assertTrue(outcome.toString(), outcome is SyncOutcome.UpToDate)
        assertEquals("ar-ar1_abc", text("SELECT cover_art FROM artist WHERE id = 'ar1'"))
    }

    @Test
    fun onlyArtistsWithoutACoverAreAskedAgain() {
        fake.artists.first { it["id"].asString == "ar1" }.remove("imageHash")
        fake.artists.first { it["id"].asString == "ar2" }.addProperty("imageHash", "abc")
        fullScan()
        val mark = fake.requests.size

        quickScan(serverScanned = false)

        assertEquals(listOf("ar1"), artistIdsAsked(mark))
    }

    @Test
    fun anArtistStillWithoutACoverStaysInTheLibrary() {
        fake.artists.forEach { it.remove("imageHash") }
        fullScan()

        quickScan(serverScanned = false)

        assertEquals(2, count("SELECT COUNT(*) FROM artist"))
    }

    @Test
    fun aPassAsksForAnArtistWithoutACoverOnceThoughNoAlbumOfItsChanged() {
        fake.artists.forEach { it.remove("imageHash") }
        fullScan()
        fake.artists.first { it["id"].asString == "ar2" }.addProperty("imageHash", "abc")
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z") // ar1 changed, ar2 not
        val mark = fake.requests.size

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(listOf("ar1", "ar2"), artistIdsAsked(mark).filterNotNull().sorted())
        assertEquals("ar-ar2_abc", text("SELECT cover_art FROM artist WHERE id = 'ar2'"))
    }

    @Test
    fun anArtistWithoutACoverIsAskedAgainAtMostOnceADay() {
        // LIB-2: every sync asked again for every artist without a photo
        fake.artists.forEach { it.remove("imageHash") }
        fullScan()
        quickScan(serverScanned = false)
        val mark = fake.requests.size

        quickScan(serverScanned = false)
        assertEquals(emptyList<String>(), artistIdsAsked(mark))

        now += QuickScan.COVER_RECHECK_MS
        val later = fake.requests.size
        quickScan(serverScanned = false)
        assertEquals(listOf("ar1", "ar2"), artistIdsAsked(later).filterNotNull().sorted())
    }

    @Test
    fun anArtistWithoutACoverWhoseAlbumChangedIsAskedThoughAskedToday() {
        fake.artists.forEach { it.remove("imageHash") }
        fullScan()
        quickScan(serverScanned = false)
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z")
        val mark = fake.requests.size

        quickScan()

        assertEquals(listOf("ar1"), artistIdsAsked(mark).filterNotNull())
    }

    @Test
    fun anArtistWithoutACoverGoneFromTheServerAndUnusedIsDeleted() {
        fake.artists += fake.artist("ar3").apply { remove("imageHash") }
        fullScan()
        fake.artists.removeAll { it["id"].asString == "ar3" }

        quickScan(serverScanned = false)

        assertEquals(0, count("SELECT COUNT(*) FROM artist WHERE id = 'ar3'"))
    }

    @Test
    fun aStopWhileAskingForPhotosLeavesTheFinishedFullScanFinished() {
        fake.artists.forEach { it.remove("imageHash") }
        fullScan()

        val outcome = QuickScan(engine(isStopped = { true })).run()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Stopped)
        assertEquals(ScanResult.DONE, state().result)
        assertFalse(state().isInterruptedFullScan())
    }

    @Test
    fun anUpToDateQuickScanLeavesAStoppedFullScanResumable() {
        fullScan()
        db.syncDao().saveState(state().apply { result = ScanResult.STOPPED })

        assertEquals(SyncOutcome.UpToDate, quickScan(serverScanned = false))

        assertTrue(state().isInterruptedFullScan())
    }

    @Test
    fun anUpToDateQuickScanLeavesARunThatSkippedRemovalsSayingSo() {
        fullScan()
        db.syncDao().saveState(state().apply { result = ScanResult.DONE_PARTIAL })

        assertEquals(SyncOutcome.UpToDate, quickScan(serverScanned = false))

        assertEquals(ScanResult.DONE_PARTIAL, state().result)
    }

    // ---- Artist data (offline artist data, plan Task 3) -----------------------------------------

    private fun artistDataRequests(mark: Int) =
        fake.requests.drop(mark).filter { it.url.encodedPath == "/api/artistdata" }.map { it.url }

    @Test
    fun quickScanSendsChangedSinceFromTheLastMark() {
        fake.artistData += fake.artistData("ar1", topSongIds = listOf("s1"), changedAt = "2026-10-23T10:00:00.25Z")
        fullScan()
        fake.artistData[0] = fake.artistData("ar1", topSongIds = listOf("s2"), changedAt = "2026-10-23T11:00:00Z")
        fake.artistData += fake.artistData("ar2", topSongIds = listOf("s5"), changedAt = "2026-10-23T11:00:00Z")
        val mark = fake.requests.size

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(listOf("2026-10-23T10:00:00.250Z"), artistDataRequests(mark).map { it.queryParameter("changedSince") })
        assertEquals(listOf("s2"), db.browseDao().topSongIds("ar1"))
        assertEquals(listOf("s5"), db.browseDao().topSongIds("ar2"))
        // 2026-10-23T11:00:00Z: date -u -d 2026-10-23T11:00:00Z +%s = 1792753200
        assertEquals(1_792_753_200_000L, state().artistDataMark)
    }

    @Test
    fun quickScanWithoutAWatermarkFetchesTheWholeListing() {
        fullScan()
        // As a library synced before artist data existed (database version 5)
        db.syncDao().saveState(state().apply { artistDataMark = null; readyArtistData = false })
        fake.artistData += fake.artistData("ar1", topSongIds = listOf("s1"))
        val mark = fake.requests.size

        // Navidrome hasn't scanned since, but the artist data was never read
        val outcome = quickScan(serverScanned = false)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(listOf<String?>(null), artistDataRequests(mark).map { it.queryParameter("changedSince") })
        assertEquals(listOf("s1"), db.browseDao().topSongIds("ar1"))
        assertTrue(state().readyArtistData)
        assertEquals(SyncOutcome.UpToDate, quickScan(serverScanned = false))
    }

    @Test
    fun quickScanDoesNotStartWhileNavidromeIsScanning() {
        fullScan()
        fake.scanning = true
        val mark = fake.requests.size

        val outcome = quickScan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null), outcome)
        assertEquals(listOf("/rest/getScanStatus"), fake.requests.drop(mark).map { it.url.encodedPath })
        assertEquals("2026-10-11T21:50:03.085972352Z", state().lastSuccessLastScan)
        // The finished Full Scan stays finished: not offered for resuming
        assertEquals(ScanResult.DONE, state().result)
        assertTrue(state().waitingForScan)

        fake.scanning = false
        assertTrue(quickScan() is SyncOutcome.Done)
        assertFalse(state().waitingForScan)
    }

    @Test
    fun waitingForAScanKeepsTheLastFailureAndItsReason() {
        fullScan()
        for (day in 6..10) fake.albums += fake.album("n$day", importedAt = "2026-10-${"%02d".format(day)}T00:00:00Z")
        quickScan(maxChangedAlbums = 3, albumPage = 2)
        fake.scanning = true

        quickScan()

        assertEquals(ScanResult.FAILED, state().result)
        assertEquals(SyncOutcome.Reason.TOO_MANY_CHANGES.name, state().failureReason)
        assertEquals("4", state().error)
        assertTrue(state().waitingForScan)
    }

    @Test
    fun aKilledQuickScanResumesTheArtistDataPhaseAtItsNextPage() {
        // An upgraded phone's first Quick Scan reads the whole listing (18 pages on production) as a
        // job Android may stop: a retry mustn't start the listing again from its first row
        fullScan()
        db.syncDao().saveState(state().apply { artistDataMark = null; readyArtistData = false })
        fake.artistData += listOf(fake.artistData("ar1"), fake.artistData("ar2"), fake.artistData("ar3", topSongIds = listOf("s1")))
        try {
            QuickScan(engine(afterPage = { stage, next -> if (stage == Stage.ARTIST_DATA && next == 2) throw Kill() })).run()
            fail("expected the kill")
        } catch (e: Kill) {
        }
        val mark = fake.requests.size

        val outcome = quickScan(serverScanned = false)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(listOf("2"), artistDataRequests(mark).map { it.queryParameter("_start") })
        assertEquals(listOf("s1"), db.browseDao().topSongIds("ar3"))
        assertEquals(3, count("SELECT COUNT(*) FROM artist_data"))
    }

    @Test
    fun aKilledQuickScanStartsTheListingAgainAfterNavidromeScanned() {
        fullScan()
        db.syncDao().saveState(state().apply { artistDataMark = null; readyArtistData = false })
        fake.artistData += listOf(fake.artistData("ar1"), fake.artistData("ar2"), fake.artistData("ar3"))
        try {
            QuickScan(engine(afterPage = { stage, next -> if (stage == Stage.ARTIST_DATA && next == 2) throw Kill() })).run()
            fail("expected the kill")
        } catch (e: Kill) {
        }
        val mark = fake.requests.size

        // The listing may have changed with that scan: the offset no longer holds
        quickScan(serverScanned = true)

        assertEquals("0", artistDataRequests(mark).first().queryParameter("_start"))
    }

    @Test
    fun aScanStillRunningAfterARestartWaitsInsteadOfRetrying() {
        fullScan()
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z")
        // Navidrome starts scanning while the first pass reads albums, and keeps on (a fill takes hours)
        fake.beforeAnswer("/api/album") { fake.scanning = true }

        val outcome = quickScan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null), outcome)
        assertTrue(state().waitingForScan)
    }

    @Test
    fun quickScanAgainstAServerWithoutTheListingStillFinishes() {
        fake.artistDataListed = false
        fullScan()

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertTrue(state().readyArtistData)
    }

    /**
     * Navidrome starts scanning while the phase pages: its fill rewrites ar1 (already read) at 11:30,
     * before the newest row read (ar2, 12:00). The mark mustn't pass 11:30, or the next Quick Scan's
     * changedSince would skip ar1's new data.
     */
    @Test
    fun aScanDuringTheArtistDataPhaseKeepsTheMarkFromSkippingWhatItRewrote() {
        fake.artistData += fake.artistData("ar1", topSongIds = listOf("s1"), changedAt = "2026-10-23T10:00:00Z")
        fullScan()
        fake.artistData[0] = fake.artistData("ar1", topSongIds = listOf("s3"), changedAt = "2026-10-23T11:00:00Z")
        fake.artistData += fake.artistData("ar2", topSongIds = listOf("s5"), changedAt = "2026-10-23T12:00:00Z")
        var artistDataRequests = 0
        fake.beforeAnswer("/api/artistdata") {
            if (++artistDataRequests == 2) {
                fake.scanning = true
                fake.artistData[0] = fake.artistData("ar1", topSongIds = listOf("s2"), changedAt = "2026-10-23T11:30:00Z")
            }
        }
        fake.lastScan = "2026-10-12T08:00:00Z"
        now += 1_000
        val paged = engine(PageSizes(songs = 2, albums = 2, artists = 2, artistData = 1))
        assertTrue(QuickScan(paged).run() is SyncOutcome.Done)
        assertEquals(listOf("s3"), db.browseDao().topSongIds("ar1"))

        fake.scanning = false
        fake.lastScan = "2026-10-23T13:00:00Z"
        assertTrue(quickScan(serverScanned = false) is SyncOutcome.Done)

        assertEquals(listOf("s2"), db.browseDao().topSongIds("ar1"))
    }

    // ---- Their songs and artists, finish (Task 5.2) ---------------------------------------------

    private fun bump(vararg albumIds: String) = albumIds.forEach { album(it).addProperty("importedAt", "2026-10-05T00:00:00Z") }

    private fun songAlbum(id: String) = text("SELECT album_id FROM song WHERE id = '$id'")

    @Test
    fun aMovedSongEndsUpOnlyInItsNewAlbum() {
        fullScan()
        song("s1").addProperty("albumId", "a2")
        bump("a1", "a2")

        quickScan()

        assertEquals(1, count("SELECT COUNT(*) FROM song WHERE id = 's1'"))
        assertEquals("a2", songAlbum("s1"))
        assertEquals(5, count("SELECT COUNT(*) FROM song"))
    }

    @Test
    fun aSongGoneMissingDropsOutWithItsAlbumsRefetch() {
        fullScan()
        song("s2").addProperty("missing", true)
        bump("a1")

        quickScan()

        assertEquals(0, count("SELECT COUNT(*) FROM song WHERE id = 's2'"))
        assertEquals(1, count("SELECT COUNT(*) FROM song WHERE id = 's1'"))
    }

    @Test
    fun anAlbumWithMoreThanAPageOfSongsIsFetchedWhole() {
        fullScan()
        fake.songs += fake.song("s6", "a2")
        bump("a2")
        val mark = fake.requests.size

        quickScan()

        // a1 and a3 unchanged: one batch, a2's three songs at two per page
        assertEquals(2, requestsSince(mark, "/api/song"))
        assertEquals(3, count("SELECT COUNT(*) FROM song WHERE album_id = 'a2'"))
    }

    @Test
    fun anArtistNoLongerReferencedIsDeleted() {
        fullScan()
        fake.albums[2] = fake.album("a3", artistId = "ar3", importedAt = "2026-10-05T00:00:00Z")
        fake.artists.removeAt(1) // ar2 is no longer an album artist
        fake.artists += fake.artist("ar3")

        quickScan()

        assertEquals(0, count("SELECT COUNT(*) FROM artist WHERE id = 'ar2'"))
        assertEquals(1, count("SELECT COUNT(*) FROM artist WHERE id = 'ar3'"))
    }

    @Test
    fun aDeletedArtistsDataGoesWithIt() {
        fake.artistData += fake.artistData("ar2", bio = "Bio", similarIds = listOf("ar1"), topSongIds = listOf("s5"))
        fullScan()
        fake.albums[2] = fake.album("a3", artistId = "ar3", importedAt = "2026-10-05T00:00:00Z")
        fake.artists.removeAt(1) // ar2 is no longer an album artist, so the listing drops it too
        fake.artistData.clear()
        fake.artists += fake.artist("ar3")

        quickScan()

        // Not left for the next Full Scan's sweep
        assertEquals(0, count("SELECT COUNT(*) FROM artist_data WHERE artist_id = 'ar2'"))
        assertEquals(0, count("SELECT COUNT(*) FROM artist_similar WHERE artist_id = 'ar2'"))
        assertEquals(0, count("SELECT COUNT(*) FROM artist_top_song WHERE artist_id = 'ar2'"))
    }

    @Test
    fun anArtistStillReferencedElsewhereStays() {
        fullScan()
        fake.albums[1] = fake.album("a2", artistId = "ar2", importedAt = "2026-10-05T00:00:00Z")
        fake.artists.removeAt(0) // ar1 isn't returned, but a1 still names it here

        quickScan()

        assertEquals(1, count("SELECT COUNT(*) FROM artist WHERE id = 'ar1'"))
    }

    @Test
    fun anAlbumAMoveLeavesEmptyIsDeletedWithItsArtist() {
        fullScan()
        // As Navidrome does (write tests, 2026-10-19): s5 retagged into a2 leaves a3 empty, and a3 is
        // deleted outright, never listed as missing; ar2 is no longer an album artist
        song("s5").addProperty("albumId", "a2")
        fake.albums.removeAt(2)
        fake.artists.removeAt(1)
        bump("a2")

        quickScan()

        assertEquals("a2", songAlbum("s5"))
        assertEquals(0, count("SELECT COUNT(*) FROM album WHERE id = 'a3'"))
        assertEquals(0, count("SELECT COUNT(*) FROM artist WHERE id = 'ar2'"))
    }

    @Test
    fun anAlbumAMoveLeavesWithSongsIsRecounted() {
        album("a1").addProperty("songCount", 2)
        fullScan()
        // s1 retagged into a2: Navidrome bumps a2 but not a1, whose row keeps its old counts
        song("s1").addProperty("albumId", "a2")
        bump("a2")

        quickScan()

        assertEquals(1, count("SELECT song_count FROM album WHERE id = 'a1'"))
        assertEquals(count("SELECT duration FROM song WHERE id = 's2'"), count("SELECT duration FROM album WHERE id = 'a1'"))
    }

    @Test
    fun finishingMovesTheWatermarkToTheNewestSeen() {
        fullScan()
        album("a1").addProperty("importedAt", "2026-10-05T10:00:00Z")
        fake.songs[1] = fake.song("s2", "a1") // no longer Rock

        quickScan()

        assertEquals(NativeRules.epochMillis("2026-10-05T10:00:00Z"), state().watermark)
        assertEquals(2, count("SELECT song_count FROM genre WHERE id = 'g1'")) // recounted: s1, s3
    }

    // ---- Genre counts (v1 review LIB-4) ------------------------------------------------------------

    private fun genreCounts(id: String) = "${count("SELECT song_count FROM genre WHERE id = '$id'")}/${count("SELECT album_count FROM genre WHERE id = '$id'")}"

    private fun setGenreCounts(id: String, songs: Int, albums: Int) =
        db.openHelper.writableDatabase.execSQL("UPDATE genre SET song_count = $songs, album_count = $albums WHERE id = '$id'")

    @Test
    fun onlyTheGenresAPassTouchedAreRecounted() {
        // Blues is only a3's, which this pass doesn't read (a2, at the watermark, is read again each time)
        fake.genres += fake.genre("g3", "Blues")
        fake.albums[2] = fake.album("a3", artistId = "ar2", genres = listOf("g3" to "Blues"), importedAt = "2026-10-02T00:00:00Z")
        fullScan()
        // A count no recount would give: it stays as it is
        setGenreCounts("g3", 99, 99)
        fake.songs[1] = fake.song("s2", "a1") // no longer Rock
        bump("a1")

        quickScan()

        assertEquals("s1, s3; a1, a2", "2/2", genreCounts("g1"))
        assertEquals("99/99", genreCounts("g3"))
    }

    @Test
    fun theGenrePhaseKeepsTheStoredCounts() {
        // The server's genre listing has no counts: they were written as 0 until the recount at the end
        fullScan()
        val during = mutableListOf<String>()
        val engine = SyncEngine(db = db, api = api, clock = { now }, isStopped = { false }, onReady = {},
            progress = { if (it.stage == Stage.ALBUMS) during += genreCounts("g2") },
            afterPage = { _, _ -> }, pageSizes = PageSizes(songs = 2, albums = 2, artists = 2, artistData = 2), inFlight = 1).also { engines += it }
        bump("a1")
        fake.lastScan = "2026-10-12T08:00:00Z"
        now += 1_000

        QuickScan(engine).run()

        assertEquals("Jazz while the albums are read", "2/2", during.first())
        assertEquals("2/2", genreCounts("g2"))
    }

    @Test
    fun anAlbumRetaggedIsTakenFromItsOldGenreAndGivenToItsNewOne() {
        fullScan()
        val jazz = "g2" to "Jazz"
        fake.albums[0] = fake.album("a1", artistId = "ar1", genres = listOf(jazz), importedAt = "2026-10-05T00:00:00Z")
        fake.songs[0] = fake.song("s1", "a1", genres = listOf(jazz))
        fake.songs[1] = fake.song("s2", "a1", genres = listOf(jazz))

        quickScan()

        assertEquals("s3; a2", "1/1", genreCounts("g1"))
        assertEquals("s1, s2, s3, s4; a1, a2, a3", "4/3", genreCounts("g2"))
    }

    @Test
    fun aSongMovedOutOfAnUnchangedAlbumLeavesItsOldGenreRecounted() {
        // s1 is the only Blues song, in a1, which this pass doesn't read
        fake.genres += fake.genre("g3", "Blues")
        fake.songs[0] = fake.song("s1", "a1", genres = listOf("g3" to "Blues"))
        fullScan()
        assertEquals("1/0", genreCounts("g3"))
        // s1 retagged into a3 as Jazz: only a3 is listed as changed
        fake.songs[0] = fake.song("s1", "a3", genres = listOf("g2" to "Jazz"))
        bump("a3")

        quickScan()

        assertEquals("0/0", genreCounts("g3"))
        assertEquals("s1, s3, s4; a2, a3", "3/2", genreCounts("g2"))
    }

    @Test
    fun aPassAfterOneThatDidntFinishRecountsEveryGenre() {
        // What the unfinished pass rewrote is no longer seen as changed: only a full recount finds it
        fake.genres += fake.genre("g3", "Blues")
        fake.albums[2] = fake.album("a3", artistId = "ar2", genres = listOf("g3" to "Blues"), importedAt = "2026-10-02T00:00:00Z")
        fullScan()
        setGenreCounts("g3", 99, 99)
        db.syncDao().saveState(state().apply { result = ScanResult.STOPPED })
        bump("a1")

        quickScan()

        assertEquals("no song; a3", "0/1", genreCounts("g3"))
    }

    @Test
    fun aSuccessfulQuickScanLeavesFullScanDoneAndReadyFlags() {
        fullScan()
        bump("a1")

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        state().apply {
            assertTrue(fullScanDone && readyGenres && readyArtists && readyAlbums && readySongs)
            assertEquals(ScanKind.QUICK, lastSuccessKind)
            assertEquals("2026-10-12T08:00:00Z", lastSuccessLastScan)
            assertEquals(now, lastSuccessAt)
            assertEquals(ScanResult.DONE, result)
        }
        assertEquals(SyncOutcome.UpToDate, quickScan(serverScanned = false))
    }

    @Test
    fun aBatchThatFailsToWriteKeepsTheAlbumsSongs() {
        fullScan()
        fake.songs += fake.song("s6", "a2")
        bump("a2")
        // the write of s6 fails partway through the batch's transaction, as a full disk would
        db.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER fail_s6 BEFORE INSERT ON song WHEN NEW.id = 's6' BEGIN SELECT RAISE(ABORT, 'write failed'); END"
        )

        try {
            quickScan()
            fail("expected the write to fail")
        } catch (e: SQLiteException) {
        }

        assertEquals(2, count("SELECT COUNT(*) FROM song WHERE album_id = 'a2'")) // s3 and s4, as before
    }

    // ---- AudioMuse imports (spec 2026-11-09 §5.1) -----------------------------------------------

    private val anImport = "2026-11-09T10:00:00.123Z"
    private val aLaterImport = "2026-11-09T11:00:00.000Z"

    @Test
    fun waitsWhileNavidromeImports() {
        fullScan()
        fake.importing = true
        val mark = fake.requests.size

        val outcome = quickScan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null), outcome)
        assertTrue(state().waitingForScan)
        assertEquals(0, requestsSince(mark, "/api/album"))
        assertEquals(ScanResult.DONE, state().result)
    }

    @Test
    fun anImportWithNoScanIsNotUpToDate() {
        fullScan()
        fake.lastImport = anImport

        val outcome = quickScan(serverScanned = false)

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(anImport, state().lastSuccessLastImport)
        // Seen once, it no longer counts as a change
        assertEquals(SyncOutcome.UpToDate, quickScan(serverScanned = false))
    }

    @Test
    fun anImportStartingMidSyncRestartsThePass() {
        fullScan()
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z")
        // AudioMuse's import starts and ends while the songs phase reads: the next phase check sees it
        fake.beforeAnswer("/api/song") { fake.lastImport = aLaterImport }
        val mark = fake.requests.size

        val outcome = quickScan()

        assertTrue(outcome.toString(), outcome is SyncOutcome.Done)
        assertEquals(2, requestsSince(mark, "/api/album"))
        assertEquals(aLaterImport, state().lastSuccessLastImport)
        // An import isn't a scan: the watermark and the sweeps aren't held back for it
        assertFalse(state().scanMoved)
    }

    @Test
    fun anImportStillRunningAfterARestartWaits() {
        fullScan()
        album("a1").addProperty("importedAt", "2026-10-05T00:00:00Z")
        fake.beforeAnswer("/api/album") { fake.importing = true }

        val outcome = quickScan()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null), outcome)
        assertTrue(state().waitingForScan)
    }

    @Test
    fun anOldServerIsUpToDateAsBefore() {
        // No importing or lastImport in getScanStatus: nothing changes for it
        fullScan()
        assertNull(state().lastImportAtStart)

        assertEquals(SyncOutcome.UpToDate, quickScan(serverScanned = false))
        assertNull(state().lastSuccessLastImport)
    }
}

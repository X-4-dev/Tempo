package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.SongItem
import com.cappielloantonio.tempo.navidrome.TokenStore
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import com.cappielloantonio.tempo.testing.eventually
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.atomic.AtomicInteger

/** The engine under every scan: pages, one transaction each, the resume state, stops and failures. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SyncEngineTest {
    private val fake = FakeNavidrome()
    private lateinit var db: LibraryDatabase
    private val progress = mutableListOf<SyncProgress>()
    private val engines = mutableListOf<SyncEngine>()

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

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .allowMainThreadQueries()
            .openHelperFactory(com.cappielloantonio.tempo.library.db.ClosedForGood(androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()))
            .build()
    }

    @After
    fun tearDown() {
        engines.forEach { it.close() }
        db.close()
        fake.close()
    }

    private fun engine(
        isStopped: () -> Boolean = { false },
        stopIsByUser: () -> Boolean = { true },
        afterPage: (Stage, Int) -> Unit = { _, _ -> },
        inFlight: Int = 2,
    ) = SyncEngine(
        db = db, api = api, clock = { 1_000L }, progress = { progress += it },
        isStopped = isStopped, onReady = {}, stopIsByUser = stopIsByUser, afterPage = afterPage,
        pageSizes = PageSizes(songs = 2, albums = 2, artists = 2), inFlight = inFlight,
    ).also { engines += it }

    private fun songs(count: Int) = (1..count).forEach { fake.songs += fake.song("s$it", "a1") }

    private val storeSongs: (NativePage<SongItem>, SyncStateRow) -> Unit = { page, _ ->
        db.syncDao().upsertSongs(page.items.map { it.row })
    }

    /** Pages through the songs at size 2 inside [SyncEngine.run], as a scan's stage would. */
    private fun SyncEngine.songStage(write: (NativePage<SongItem>, SyncStateRow) -> Unit = storeSongs, size: Int = 2): SyncOutcome = run {
        val state = state().apply { kind = ScanKind.FULL; stage = "SONGS"; result = ScanResult.RUNNING }
        save(state)
        pageThrough(Stage.SONGS, state, size, { start, end -> api.songs(start, end) }, write)
        SyncOutcome.Done(emptySet())
    }

    private fun starts(path: String = "/api/song") = fake.requests(path).map { it.url.queryParameter("_start")!!.toInt() }

    private fun storedSongs() = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM song").use { it.moveToFirst(); it.getInt(0) }

    private fun storedState() = db.syncDao().state()!!

    @Test
    fun aScanEndingWhileAnotherRunsLeavesTheLibrarySyncing() {
        // Code review 2026-11-03: one flag, cleared by the first run to end, sent the lists back to
        // refreshing on every page of the scan still running (LIB-P11)
        val outer = engine()
        val inner = engine()

        outer.run {
            inner.run { SyncOutcome.Done(emptySet()) }
            assertTrue("the outer scan still runs", com.cappielloantonio.tempo.library.LocalLibrary.syncing)
            SyncOutcome.Done(emptySet())
        }

        assertFalse(com.cappielloantonio.tempo.library.LocalLibrary.syncing)
    }

    @Test
    fun eachPageAndItsStateAreOneTransaction() {
        songs(5)
        val pages = AtomicInteger()
        val failure = RuntimeException("write failed")

        try {
            engine().songStage(write = { page, state ->
                storeSongs(page, state)
                if (pages.incrementAndGet() == 2) throw failure
            })
            fail("expected the write's exception")
        } catch (e: RuntimeException) {
            assertSame(failure, e)
        }

        assertEquals(2, storedState().nextOffset)
        assertEquals(2, storedState().stageReceived)
        assertEquals(2, storedSongs()) // page 2's rows went with its transaction
    }

    @Test
    fun aStageEndsOnAShortPage() {
        songs(5)

        val outcome = engine().songStage()

        assertEquals(SyncOutcome.Done(emptySet()), outcome)
        assertEquals(listOf(0, 2, 4), starts())
        assertEquals(5, storedSongs())
    }

    @Test
    fun noRequestIsSentPastTheLastPage() {
        songs(4)

        engine().songStage()

        assertEquals(listOf(0, 2), starts())
    }

    @Test
    fun aServerCappingThePageStillReadsEveryRow() {
        songs(10)
        fake.pageCap = 3

        engine().songStage(size = 5)

        assertEquals(10, storedSongs())
        assertEquals(10, storedState().stageReceived)
        assertEquals(10, storedState().nextOffset)
    }

    @Test
    fun anEmptyPageEndsTheStage() {
        songs(2)
        fake.extraTotal["/api/song"] = 1 // a total of 3: it promises a row the server never sends

        engine().songStage()

        assertEquals(listOf(0, 2), starts())
        assertEquals(2, storedState().stageReceived)
        assertEquals(3, storedState().stageFirstTotal)
    }

    @Test
    fun progressReportsTheFirstPagesTotal() {
        songs(5)

        engine().songStage()

        assertEquals(listOf(SyncProgress(Stage.SONGS, 2, 5), SyncProgress(Stage.SONGS, 4, 5), SyncProgress(Stage.SONGS, 5, 5)), progress)
    }

    @Test
    fun theNextPageDownloadsWhileThisOneIsWritten() {
        songs(5)
        var sawNext = false

        engine().songStage(write = { page, state ->
            if (state.nextOffset == 0) {
                sawNext = runCatching { eventually("the next page starts downloading") { 2 in starts() } }.isSuccess
            }
            storeSongs(page, state)
        })

        assertTrue(sawNext)
        assertEquals(5, storedSongs())
    }

    @Test
    fun withOneRequestInFlightNothingIsFetchedAhead() {
        songs(5)
        var aheadDuringWrite = false

        engine(inFlight = 1).songStage(write = { page, state ->
            if (fake.requests("/api/song").size > state.nextOffset / 2 + 1) aheadDuringWrite = true
            storeSongs(page, state)
        })

        assertFalse(aheadDuringWrite)
        assertEquals(listOf(0, 2, 4), starts())
    }

    @Test
    fun neverMoreThanTwoRequestsInFlight() {
        songs(20)
        fake.answerDelayMs = 30

        engine().songStage()

        assertTrue("peak ${fake.maxConcurrent}", fake.maxConcurrent <= 2)
        assertEquals(20, storedSongs())
    }

    @Test
    fun aStopBetweenPagesKeepsWhatIsWritten() {
        songs(5)

        val outcome = engine(isStopped = { storedSongs() >= 2 }).songStage()

        assertEquals(SyncOutcome.Stopped(Stage.SONGS, 2, 5), outcome)
        assertEquals(ScanResult.STOPPED, storedState().result)
        assertEquals(2, storedState().nextOffset)
        assertEquals(2, storedSongs())
    }

    @Test
    fun aSystemStopLeavesTheSyncResumable() {
        songs(5)

        val outcome = engine(isStopped = { storedSongs() >= 2 }, stopIsByUser = { false }).songStage()

        assertTrue(outcome is SyncOutcome.Retry)
        assertEquals(ScanResult.RUNNING, storedState().result)
        assertEquals(2, storedState().nextOffset)
    }

    @Test
    fun aNetworkDropAsksForARetryAndKeepsTheState() {
        songs(5)
        val seen = AtomicInteger()
        fake.beforeAnswer("/api/song") { if (seen.incrementAndGet() == 2) fake.failNext("/api/song", 503) }

        val outcome = engine().songStage()

        assertTrue(outcome is SyncOutcome.Retry)
        assertEquals(ScanResult.RUNNING, storedState().result)
        assertEquals(2, storedState().nextOffset)
        assertEquals(2, storedSongs())
    }

    @Test
    fun aBrokenPageIsNotWrittenAndStopsTheSync() {
        songs(5)
        val seen = AtomicInteger()
        fake.beforeAnswer("/api/song") { if (seen.incrementAndGet() == 2) fake.cutOffNext("/api/song") }

        val outcome = engine().songStage()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.RESPONSE_CHANGED, "0.58.0"), outcome)
        assertEquals(2, storedSongs())
        assertEquals(ScanResult.FAILED, storedState().result)
        assertEquals("RESPONSE_CHANGED", storedState().failureReason)
        assertTrue(storedState().error!!.isNotEmpty())
    }

    @Test
    fun aRefusedLoginStopsTheSyncAndAsksToSignInAgain() {
        songs(1)
        fake.rejectTokens = true

        val outcome = engine().songStage()

        assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.SIGN_IN_AGAIN, null), outcome)
        assertEquals("SIGN_IN_AGAIN", storedState().failureReason)
    }

    @Test
    fun aSignInRefusedAfterTheSyncWasStoppedIsAStopNotAFailure() {
        // Code review 2026-11-03: switching accounts mid-scan stops the sync, and the next request
        // (for the old account) is refused: that was saved as "Sign in again" on the old library,
        // and an interrupted first scan as failed instead of resumable
        val engine = engine(isStopped = { true }, stopIsByUser = { false })
        engine.save(engine.state().apply { kind = ScanKind.FULL; stage = "SONGS"; result = ScanResult.RUNNING })

        val outcome = engine.run { throw com.cappielloantonio.tempo.navidrome.NativeApiException.SignInAgain() }

        assertTrue(outcome.toString(), outcome is SyncOutcome.Retry)
        assertEquals(ScanResult.RUNNING, storedState().result)
        assertEquals(null, storedState().failureReason)
    }

    @Test
    fun aFullDiskStopsTheSync() {
        songs(2)

        val outcome = engine().songStage(write = { _, _ -> throw SQLiteFullException("database or disk is full") })

        assertEquals(SyncOutcome.Reason.DISK_FULL, (outcome as SyncOutcome.Failed).reason)
        assertEquals(ScanResult.FAILED, storedState().result)
    }

    @Test
    fun aMovedLastScanIsNoticedAndRemembered() {
        val engine = engine()
        val state = engine.state().apply { lastScanSeen = fake.lastScan }

        assertFalse(engine.lastScanMoved(state))
        assertFalse(state.scanMoved)

        fake.lastScan = "2026-10-12T08:00:00Z"
        assertTrue(engine.lastScanMoved(state))
        assertTrue(state.scanMoved)
        assertEquals("2026-10-12T08:00:00Z", storedState().lastScanSeen)
        assertTrue(storedState().scanMoved)
        assertFalse(engine.lastScanMoved(state)) // seen now
    }

    @Test
    fun aScanStillRunningCountsAsMoved() {
        val engine = engine()
        val state = engine.state().apply { lastScanSeen = fake.lastScan }
        fake.scanning = true

        assertTrue(engine.lastScanMoved(state))
    }

    @Test
    fun anUnexpectedExceptionIsNotRecordedAsAFailure() {
        songs(5)
        val bug = IllegalStateException("a bug, or a kill")

        try {
            engine(afterPage = { _, _ -> throw bug }).songStage()
            fail("expected the exception")
        } catch (e: IllegalStateException) {
            assertSame(bug, e)
        }

        assertEquals(ScanResult.RUNNING, storedState().result)
        assertEquals(2, storedState().nextOffset)
    }

    @Test
    fun anUnpagedStageIsRequestedOnce() {
        fake.genres += listOf(fake.genre("g1", "Rock"), fake.genre("g2", "Jazz"))
        val engine = engine()
        var written = 0

        engine.run {
            val state = engine.state()
            engine.onePage(Stage.GENRES, state, { api.genres() }) { page, _ -> written += page.items.size }
            assertEquals(2, state.stageReceived)
            assertEquals(2, state.stageFirstTotal)
            SyncOutcome.Done(emptySet())
        }

        assertEquals(1, fake.requests("/api/genre").size)
        assertEquals(2, written)
        assertEquals(listOf(SyncProgress(Stage.GENRES, 2, 2)), progress)
    }

    @Test
    fun aResumedStageStartsAtItsNextOffset() {
        songs(5)
        val engine = engine()
        engine.save(engine.state().apply { kind = ScanKind.FULL; stage = "SONGS"; nextOffset = 2; stageReceived = 2; stageFirstTotal = 5; stageLastTotal = 5; result = ScanResult.RUNNING })

        engine.run {
            engine.pageThrough(Stage.SONGS, engine.state(), 2, { start, end -> api.songs(start, end) }, storeSongs)
            SyncOutcome.Done(emptySet())
        }

        assertEquals(listOf(2, 4), starts())
        assertEquals(5, storedState().stageReceived)
    }

    // The listening check marks the row while a scan holds its own copy (code review of FOLLOWUPS 1.13, 2)
    @Test
    fun aScansOlderCopyOfTheStateKeepsTheListeningCheckedMark() {
        val engine = engine()
        val state = engine.state().apply { kind = ScanKind.QUICK }
        engine.save(state)

        db.syncDao().setListeningChecked()
        engine.save(state.apply { result = ScanResult.DONE })

        assertEquals(true, storedState().listeningChecked)
        assertEquals(ScanResult.DONE, storedState().result)
    }

    // LIB-5: the listening check moves the mark while a sync holds its older copy of the row
    @Test
    fun aScansOlderCopyOfTheStateKeepsTheListeningMark() {
        val engine = engine()
        val state = engine.state().apply { kind = ScanKind.QUICK; listeningMark = 100 }
        engine.save(state)

        db.syncDao().setListeningMark(500)
        engine.save(state.apply { result = ScanResult.DONE })

        assertEquals(500L, storedState().listeningMark)
        assertEquals(ScanResult.DONE, storedState().result)
    }

    @Test
    fun aNewerMarkFromTheSyncIsSaved() {
        val engine = engine()
        val state = engine.state().apply { listeningMark = 100 }
        engine.save(state)

        engine.save(state.apply { listeningMark = 900 })

        assertEquals(900L, storedState().listeningMark)
    }

    // LIB-3: an account switch closes the library under a run; nothing is written to it after
    @Test
    fun aLibraryClosedUnderARunEndsItWithoutAWrite() {
        val engine = engine()
        val state = engine.state()

        val outcome = engine.run {
            db.close()
            engine.save(state)
            SyncOutcome.UpToDate
        }

        assertTrue(outcome.toString(), outcome is SyncOutcome.Retry)
        assertFalse("not opened again", db.isOpen)
    }

    @Test
    fun aStopAfterTheLibraryClosedWritesNothingEither() {
        var stopped = false
        val engine = engine(isStopped = { stopped })
        val state = engine.state()

        val outcome = engine.run {
            db.close()
            stopped = true
            engine.checkStop(Stage.SONGS, state)
            SyncOutcome.UpToDate
        }

        // The user's stop would mark the state stopped: the library is closed, so it isn't
        assertTrue(outcome.toString(), outcome is SyncOutcome.Retry)
        assertFalse(db.isOpen)
    }
}

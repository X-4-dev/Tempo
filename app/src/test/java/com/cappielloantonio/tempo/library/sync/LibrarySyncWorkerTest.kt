package com.cappielloantonio.tempo.library.sync

import android.content.Context
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker.Result
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.TokenStore
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import androidx.room.Room
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode
import java.io.IOException
import java.util.UUID

/** The sync job: its notification, what each outcome tells WorkManager, and resuming. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LibrarySyncWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var app: MockedStatic<App>
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        FakePreferences.installOn(app)
        app.`when`<Context> { App.getContext() }.thenReturn(context)
        library = InMemoryLibrary(ready = emptySet())
    }

    @After
    fun tearDown() {
        library.close()
        app.close()
    }

    @Test
    fun theNotificationSaysWhereTheSyncIs() {
        assertEquals("Syncing library: songs 412,000 of 1,441,246", SyncNotification.text(context, SyncProgress(Stage.SONGS, 412_000, 1_441_246)))
        assertEquals("Syncing library: artists 2,000 of 35,187", SyncNotification.text(context, SyncProgress(Stage.ARTISTS, 2_000, 35_187)))
        assertEquals("Library sync", SyncNotification.text(context, null))
    }

    @Test
    fun theNotificationHasAStopAction() {
        val info = SyncNotification.foregroundInfo(context, UUID.randomUUID(), SyncProgress(Stage.ALBUMS, 2_000, 149_208))

        val actions = info.notification.actions
        assertEquals(1, actions.size)
        assertEquals("Stop", actions[0].title.toString())
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, info.foregroundServiceType)
        assertTrue("ongoing", info.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(SyncNotification.CHANNEL_ID, info.notification.channelId)
    }

    @Test
    fun outcomesMapToWorkResults() {
        assertEquals(Result.success(), LibrarySyncWorker.resultFor(SyncOutcome.Done(emptySet())))
        assertEquals(Result.success(), LibrarySyncWorker.resultFor(SyncOutcome.Done(setOf(Stage.SONGS))))
        assertEquals(Result.success(), LibrarySyncWorker.resultFor(SyncOutcome.UpToDate))
        assertEquals(Result.retry(), LibrarySyncWorker.resultFor(SyncOutcome.Retry(NativeApiException.Retryable(IOException("no network")))))
        assertEquals(Result.failure(), LibrarySyncWorker.resultFor(SyncOutcome.Failed(SyncOutcome.Reason.SIGN_IN_AGAIN, null)))
        assertEquals(Result.failure(), LibrarySyncWorker.resultFor(SyncOutcome.Stopped(Stage.SONGS, 2, 5)))
    }

    // A retried or system-stopped run is the same request with the same input: without this it
    // would start a new scan from genres and download everything again
    @Test
    fun aRetriedOrStoppedSyncResumes() {
        assertFalse(LibrarySyncWorker.resumeFor(false, 0))
        assertTrue(LibrarySyncWorker.resumeFor(false, 1))
        assertTrue(LibrarySyncWorker.resumeFor(true, 0))
    }

    @Test
    fun onlyTheUsersStopCountsAsStopped() {
        assertTrue(LibrarySyncWorker.isUserStop(WorkInfo.STOP_REASON_CANCELLED_BY_APP))
        assertFalse(LibrarySyncWorker.isUserStop(WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT))
        assertFalse(LibrarySyncWorker.isUserStop(WorkInfo.STOP_REASON_CONSTRAINT_CHARGING))
        assertFalse(LibrarySyncWorker.isUserStop(WorkInfo.STOP_REASON_SYSTEM_PROCESSING))
    }

    @Test
    fun aFinishedFullScanMarksTheLibrarySetUp() {
        assertFalse(LocalLibrary.get().isSetUp())

        LibrarySyncWorker.afterOutcome("full", SyncOutcome.Done(emptySet()))

        assertTrue(LocalLibrary.get().isSetUp())
    }

    @Test
    fun aFailedOrQuickScanDoesNotMarkTheLibrarySetUp() {
        LibrarySyncWorker.afterOutcome("full", SyncOutcome.Failed(SyncOutcome.Reason.RESPONSE_CHANGED, "0.58.0"))
        LibrarySyncWorker.afterOutcome("full", SyncOutcome.Stopped(Stage.SONGS, 2, 5))
        LibrarySyncWorker.afterOutcome("quick", SyncOutcome.Done(emptySet()))

        assertFalse(LocalLibrary.get().isSetUp())
    }

    @Test
    fun aFinishedScanRereadsTheSyncedLibraries() {
        library.seed { library(1, "Music") }
        library.db.syncDao().upsertAlbums(listOf(com.cappielloantonio.tempo.library.db.AlbumRow(id = "a1", name = "A", libraryId = 1)))
        assertEquals(emptySet<Int>(), LocalLibrary.get().syncedLibraryIds())

        LibrarySyncWorker.afterOutcome("quick", SyncOutcome.Done(emptySet()))

        assertEquals(setOf(1), LocalLibrary.get().syncedLibraryIds())
    }

    @Test
    fun progressTravelsThroughWorkData() {
        val data = LibrarySyncWorker.progressData(SyncProgress(Stage.SONGS, 412_000, 1_441_246))

        assertEquals(SyncProgress(Stage.SONGS, 412_000, 1_441_246), LibrarySyncWorker.progressFrom(data))
        assertNull(LibrarySyncWorker.progressFrom(workDataOf()))
        assertNull(LibrarySyncWorker.progressFrom(workDataOf("stage" to "NOT_A_STAGE", "done" to 1, "total" to 2)))
    }

    /** An engine on an empty library whose server can't be reached. */
    private fun unreachableEngine(db: LibraryDatabase) = SyncEngine(
        db = db,
        api = NativeApi(
            client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane()),
            baseUrl = { "http://127.0.0.1:9" },
            credentials = { Credentials("test", "test") },
            tokens = object : TokenStore {
                override fun get() = "token"
                override fun set(token: String?) {}
            },
            subsonicParams = { emptyMap() },
            serverVersion = { null },
        ),
        clock = { 0L }, progress = {}, isStopped = { false }, onReady = {},
    )

    @Test
    fun eachKindRunsItsScan() {
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).allowMainThreadQueries().build()
        try {
            unreachableEngine(db).use { engine ->
                // Quick Scan refuses an unsynced library before any request; Full Scan tries the server
                assertEquals(SyncOutcome.Failed(SyncOutcome.Reason.NEEDS_FULL_SCAN, null), LibrarySyncWorker.scanFor("quick", engine, resume = false))
                assertTrue(LibrarySyncWorker.scanFor("full", engine, resume = false) is SyncOutcome.Retry)
            }
        } finally {
            db.close()
        }
    }
}

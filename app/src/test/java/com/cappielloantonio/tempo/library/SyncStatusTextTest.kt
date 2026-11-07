package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.library.sync.LibrarySyncWorker
import com.cappielloantonio.tempo.library.sync.SyncOutcome
import com.cappielloantonio.tempo.library.sync.SyncProgress
import com.cappielloantonio.tempo.testing.RecordingWorkOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.text.DateFormat
import java.time.ZoneId
import java.util.Date
import java.util.TimeZone

/** The Local library status line in Settings: running, waiting, last sync, why it failed. */
@RunWith(AndroidJUnit4::class)
class SyncStatusTextTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Europe/London")
    // 2026-10-16T20:50:00Z, 21:50 in London (BST): date -u -d 2026-10-16T20:50:00Z +%s = 1792183800
    private val at = 1_792_183_800_000L
    private val idle = LiveStatus(syncing = false, progress = null, waitingSetting = null)

    private fun date(millis: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).apply { timeZone = TimeZone.getTimeZone(zone) }.format(Date(millis))

    private fun describe(state: SyncStateRow?, live: LiveStatus = idle, version: String? = null) =
        SyncStatusText.describe(context, state, live, zone, version)

    private fun done(result: ScanResult = ScanResult.DONE, kind: ScanKind = ScanKind.FULL) =
        SyncStateRow(kind = kind, result = result, lastSuccessKind = kind, lastSuccessAt = at, finishedAt = at, fullScanDone = true)

    @Test
    fun aRunningSyncShowsItsProgressLine() {
        val text = describe(done(), LiveStatus(syncing = true, progress = SyncProgress(com.cappielloantonio.tempo.library.Stage.SONGS, 412_000, 1_441_246), waitingSetting = null))

        assertEquals("Syncing songs: 412,000 of 1,441,246", text)
    }

    @Test
    fun aFinishedSyncIsOneLineOfWhenAndWhat() {
        // The counts moved behind Size (owner, 2026-10-30)
        assertEquals("Last sync: ${date(at)}, Full sync", describe(done()))
        assertEquals("Last sync: ${date(at)}, Quick sync", describe(done(kind = ScanKind.QUICK)))
    }

    @Test
    fun theDateIsInTheGivenZone() {
        assertTrue(date(at), date(at).contains("21:50") || date(at).contains("9:50"))
    }

    @Test
    fun aSweepSkippedSyncSaysToRunFullScanAgain() {
        val text = describe(done(result = ScanResult.DONE_PARTIAL))

        assertTrue(text, text.contains("Your library changed during the sync. Run a full sync to finish."))
        assertTrue(text.startsWith("Last sync: ${date(at)}, Full sync\n"))
    }

    @Test
    fun aFailedSyncSaysWhy() {
        fun failed(reason: SyncOutcome.Reason, error: String? = null) =
            describe(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.FAILED, failureReason = reason.name, error = error, finishedAt = at), version = "0.58.0")

        assertTrue(failed(SyncOutcome.Reason.RESPONSE_CHANGED).endsWith("Sync stopped: this server version (0.58.0) needs a newer Tempo."))
        assertTrue(failed(SyncOutcome.Reason.SIGN_IN_AGAIN).endsWith("Sign in again."))
        assertTrue(failed(SyncOutcome.Reason.TOO_MANY_CHANGES, "25000").endsWith("Too many changes for a quick sync (25000 albums). Run a full sync."))
        assertTrue(failed(SyncOutcome.Reason.DISK_FULL).endsWith("Not enough space on this phone."))
        assertTrue(failed(SyncOutcome.Reason.NEEDS_FULL_SCAN).endsWith("Run a full sync first."))
        assertTrue(failed(SyncOutcome.Reason.DISK_FULL).startsWith("Last sync: ${date(at)}, Full sync, failed"))
    }

    @Test
    fun explainsServerScanningWithoutCallingTheLastSyncFailed() {
        // Navidrome scans for hours after big imports (archive/handoff/OFFLINE_ARTIST_DATA.md 5.6): not an error
        val waited = done().apply { waitingForScan = true }

        assertEquals("Last sync: ${date(at)}, Full sync\nYour server is still updating. Sync again later.", describe(waited))
        val never = SyncStateRow(waitingForScan = true)
        assertEquals("Not synced yet\nYour server is still updating. Sync again later.", describe(never))
    }

    @Test
    fun aFailureStaysExplainedWhileTheSyncWaitsForAScan() {
        // Waiting for the scan mustn't hide what the user has to do about the failure
        val failed = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.FAILED, failureReason = SyncOutcome.Reason.SIGN_IN_AGAIN.name, finishedAt = at, waitingForScan = true)

        assertEquals("Last sync: ${date(at)}, Full sync, failed\nSign in again.\nYour server is still updating. Sync again later.", describe(failed))
    }

    @Test
    fun anUnknownServerVersionIsSaidSo() {
        val text = describe(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.FAILED, failureReason = "RESPONSE_CHANGED", finishedAt = at))

        assertTrue(text, text.endsWith("Sync stopped: this server version (unknown) needs a newer Tempo."))
    }

    @Test
    fun aStoppedSyncSaysWhereItStopped() {
        val state = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, stage = "SONGS", stageReceived = 412_000, stageFirstTotal = 1_441_246)

        assertEquals("Stopped at songs 412,000 of 1,441,246", describe(state))
    }

    @Test
    fun aSyncStoppedBeforeItsFirstPageSaysWhenItStarted() {
        // A stopped sync never finished: its finish time is 0, which read "1/1/70" (W6)
        val state = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, startedAt = at)

        val text = describe(state)

        assertTrue(text, text.contains(date(at)))
    }

    @Test
    fun anInterruptedSyncThatIsNotQueuedCountsAsStopped() {
        val state = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.RUNNING, stage = "ALBUMS", stageReceived = 2_000, stageFirstTotal = 149_208)

        assertEquals("Stopped at albums 2,000 of 149,208", describe(state))
    }

    @Test
    fun aWaitingSyncSaysWhatItWaitsFor() {
        val text = describe(null, LiveStatus(syncing = false, progress = null, waitingSetting = "wifi_charging"))

        assertEquals("Waiting for Wi-Fi and charging\nNot synced yet", text)
        assertTrue(describe(done(), LiveStatus(false, null, "wifi")).startsWith("Waiting for Wi-Fi\nLast sync: "))
    }

    @Test
    fun neverSyncedSaysSo() {
        assertEquals("Not synced yet", describe(null))
    }


    // ---- The job's state -----------------------------------------------------------------------

    @Test
    fun aRunningJobShowsTheProgressItReported() {
        val progress = SyncProgress(com.cappielloantonio.tempo.library.Stage.ALBUMS, 2_000, 149_208)
        val infos = listOf(RecordingWorkOps.info(WorkInfo.State.RUNNING, progress = LibrarySyncWorker.progressData(progress)))

        assertEquals(LiveStatus(syncing = true, progress = progress, waitingSetting = null), SyncStatusText.liveStatus(infos, null, "wifi"))
    }

    @Test
    fun aRetryInBackoffIsNotShownAsWaiting() {
        val state = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.RUNNING, stage = "SONGS", stageReceived = 10_000, stageFirstTotal = 1_441_246)
        val infos = listOf(RecordingWorkOps.info(WorkInfo.State.ENQUEUED, runAttemptCount = 1))

        val live = SyncStatusText.liveStatus(infos, state, "wifi_charging")

        assertNull(live.waitingSetting)
        assertTrue(live.syncing)
        assertEquals(SyncProgress(com.cappielloantonio.tempo.library.Stage.SONGS, 10_000, 1_441_246), live.progress)
    }

    @Test
    fun aQueuedJobThatHasNotRunWaitsForItsSetting() {
        val infos = listOf(RecordingWorkOps.info(WorkInfo.State.ENQUEUED, runAttemptCount = 0))

        assertEquals(LiveStatus(syncing = false, progress = null, waitingSetting = "wifi"), SyncStatusText.liveStatus(infos, null, "wifi"))
    }

    @Test
    fun aFinishedJobIsNeitherRunningNorWaiting() {
        val infos = listOf(RecordingWorkOps.info(WorkInfo.State.SUCCEEDED), RecordingWorkOps.info(WorkInfo.State.CANCELLED))

        val live = SyncStatusText.liveStatus(infos, null, "wifi")

        assertFalse(live.syncing)
        assertNull(live.waitingSetting)
        assertEquals(idle, SyncStatusText.liveStatus(null, null, "wifi"))
    }
}

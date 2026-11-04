package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import androidx.work.WorkInfo
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.library.sync.SyncProgress
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the first-start library setup page shows (plan deviation 21). */
class SetupStateTest {
    @Test
    fun aNewLibraryIsInvitedToSync() {
        assertEquals(SetupState.Invite, SetupStates.of(null, null, 0, null, null))
        assertEquals("a finished quick scan alone isn't a set-up library", SetupState.Invite, SetupStates.of(SyncStateRow(kind = ScanKind.QUICK, result = ScanResult.DONE), null, 0, null, null))
    }

    @Test
    fun aQueuedFirstSyncIsWaiting() {
        assertEquals(SetupState.Waiting("wifi_charging"), SetupStates.of(null, WorkInfo.State.ENQUEUED, 0, null, "wifi_charging"))
        assertEquals("the default setting when none was remembered", SetupState.Waiting("wifi_charging"), SetupStates.of(null, WorkInfo.State.ENQUEUED, 0, null, null))
    }

    @Test
    fun aRetryInBackoffIsStillRunning() {
        val progress = SyncProgress(Stage.SONGS, 10_000, 1_441_246)

        assertEquals(SetupState.Running(progress), SetupStates.of(null, WorkInfo.State.ENQUEUED, 2, progress, "wifi"))
        assertEquals(SetupState.Running(null), SetupStates.of(null, WorkInfo.State.RUNNING, 0, null, null))
    }

    @Test
    fun aStoppedFirstSyncIsInterrupted() {
        for (result in listOf(ScanResult.STOPPED, ScanResult.FAILED, ScanResult.RUNNING)) {
            val state = SyncStateRow(kind = ScanKind.FULL, result = result)
            assertEquals(result.name, SetupState.Interrupted(state), SetupStates.of(state, null, 0, null, null))
        }
        // A finished job whose state says it was interrupted
        val stopped = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED)
        assertEquals(SetupState.Interrupted(stopped), SetupStates.of(stopped, WorkInfo.State.CANCELLED, 0, null, null))
    }

    @Test
    fun aFinishedFullScanIsDone() {
        assertEquals(SetupState.Done, SetupStates.of(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.DONE, fullScanDone = true), null, 0, null, null))
        assertEquals("even while a later sync runs", SetupState.Done, SetupStates.of(SyncStateRow(fullScanDone = true), WorkInfo.State.RUNNING, 0, null, null))
    }
}

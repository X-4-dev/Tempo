package com.cappielloantonio.tempo.library

import androidx.work.WorkInfo
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.library.sync.SyncConstraints
import com.cappielloantonio.tempo.library.sync.SyncProgress

/** What the first-start library setup page shows (plan deviation 21). */
sealed class SetupState {
    /** Nothing synced yet: invite the user to sync. */
    object Invite : SetupState()

    /** The first sync is queued, waiting for its network (and charging). */
    data class Waiting(val waitingSetting: String) : SetupState()

    /** The first sync runs (or is retrying after a network drop). */
    data class Running(val progress: SyncProgress?) : SetupState()

    /** The first Full Scan stopped or failed; it may resume. */
    data class Interrupted(val state: SyncStateRow) : SetupState()

    /** The first Full Scan has finished: Home opens. */
    object Done : SetupState()
}

object SetupStates {
    @JvmStatic
    fun of(state: SyncStateRow?, work: WorkInfo.State?, runAttemptCount: Int, progress: SyncProgress?, waitingSetting: String?): SetupState = when {
        state?.fullScanDone == true -> SetupState.Done
        work == WorkInfo.State.RUNNING || (work == WorkInfo.State.ENQUEUED && runAttemptCount > 0) -> SetupState.Running(progress)
        work == WorkInfo.State.ENQUEUED -> SetupState.Waiting(waitingSetting ?: SyncConstraints.WIFI_CHARGING)
        state != null && state.kind == "full" && state.result in setOf("STOPPED", "FAILED", "RUNNING") -> SetupState.Interrupted(state)
        else -> SetupState.Invite
    }
}

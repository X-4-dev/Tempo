package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.library.db.SyncStateRow

/** What "Sync now" offers. */
data class SyncNowOptions(
    /** A stopped, failed or interrupted Full Scan can carry on: Navidrome hasn't scanned since it started. */
    val resume: Boolean,
    /** Quick Scan needs a finished Full Scan. */
    val quickEnabled: Boolean,
    /** Navidrome hasn't scanned since the last sync: a Quick Scan only asks again for missing artist photos. */
    val quickUpToDate: Boolean,
    /** The same: a Full Scan asks first. */
    val fullNeedsConfirm: Boolean,
)

/** Decides what "Sync now" offers (spec §6.3), from the sync state and Navidrome's last scan now. */
object SyncNowChoice {
    /** A null [lastScanNow] (the server couldn't be asked) never counts as unchanged. */
    @JvmStatic
    fun options(state: SyncStateRow?, lastScanNow: String?): SyncNowOptions {
        val unchanged = lastScanNow != null && lastScanNow == state?.lastSuccessLastScan
        val resumable = state != null && state.isInterruptedFullScan() &&
            lastScanNow != null && state.lastScanAtStart == lastScanNow
        return SyncNowOptions(
            resume = resumable,
            quickEnabled = state?.fullScanDone == true,
            quickUpToDate = unchanged,
            fullNeedsConfirm = unchanged,
        )
    }
}

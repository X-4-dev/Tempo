package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.ScanState

/** What "Sync now" offers. */
data class SyncNowOptions(
    /** A stopped, failed or interrupted Full Scan can carry on: Navidrome hasn't scanned since it started. */
    val resume: Boolean,
    /** Quick Scan needs a finished Full Scan. */
    val quickEnabled: Boolean,
    /** Navidrome hasn't scanned or imported since the last sync: a Quick Scan only asks again for missing artist photos. */
    val quickUpToDate: Boolean,
    /** The same: a Full Scan asks first. */
    val fullNeedsConfirm: Boolean,
)

/** Decides what "Sync now" offers (spec §6.3), from the sync state and Navidrome's scan status now. */
object SyncNowChoice {
    /**
     * A null [scanNow] (the server couldn't be asked, or is scanning or importing) never counts as
     * unchanged. Unchanged needs both the last scan and the last import as the last sync left them
     * (spec 2026-11-09 §5.1); resuming compares the last scan only, as an import never shifts the
     * listings a Full Scan pages through.
     */
    @JvmStatic
    fun options(state: SyncStateRow?, scanNow: ScanState?): SyncNowOptions {
        val lastScanNow = scanNow?.lastScan
        val unchanged = lastScanNow != null && lastScanNow == state?.lastSuccessLastScan &&
            scanNow?.lastImport == state?.lastSuccessLastImport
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

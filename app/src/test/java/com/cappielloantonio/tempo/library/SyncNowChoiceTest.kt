package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.ScanState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What "Sync now" offers (spec §6.3): Quick Scan after a Full Scan, Resume while Navidrome hasn't scanned. */
class SyncNowChoiceTest {
    private val lastScan = "2026-10-11T21:50:03Z"
    private val later = "2026-10-12T08:00:00Z"

    /** Navidrome's answer now: null when it couldn't be asked (or it's busy). */
    private fun now(lastScan: String?, lastImport: String? = null) = lastScan?.let { ScanState(it, scanning = false, lastImport = lastImport) }

    private fun finished() = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.DONE, fullScanDone = true, lastSuccessLastScan = lastScan, lastScanAtStart = lastScan)

    @Test
    fun quickScanWaitsForAFullScan() {
        assertFalse(SyncNowChoice.options(null, now(lastScan)).quickEnabled)
        assertFalse(SyncNowChoice.options(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED), now(lastScan)).quickEnabled)
        assertTrue(SyncNowChoice.options(finished(), now(later)).quickEnabled)
    }

    @Test
    fun quickScanIsUpToDateWhenNavidromeHasNotScanned() {
        assertTrue(SyncNowChoice.options(finished(), now(lastScan)).quickUpToDate)
        assertFalse(SyncNowChoice.options(finished(), now(later)).quickUpToDate)
    }

    @Test
    fun fullScanAsksFirstWhenNavidromeHasNotScanned() {
        assertTrue(SyncNowChoice.options(finished(), now(lastScan)).fullNeedsConfirm)
        assertFalse(SyncNowChoice.options(finished(), now(later)).fullNeedsConfirm)
        assertFalse("never synced: nothing to compare", SyncNowChoice.options(null, now(lastScan)).fullNeedsConfirm)
    }

    @Test
    fun aStoppedFullScanOffersResumeWhileLastScanHolds() {
        for (result in listOf(ScanResult.STOPPED, ScanResult.FAILED, ScanResult.RUNNING)) {
            val state = SyncStateRow(kind = ScanKind.FULL, result = result, lastScanAtStart = lastScan)
            assertTrue(result.name, SyncNowChoice.options(state, now(lastScan)).resume)
        }
    }

    @Test
    fun aStoppedFullScanOffersNoResumeOnceNavidromeScanned() {
        val state = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, lastScanAtStart = lastScan)

        assertFalse(SyncNowChoice.options(state, now(later)).resume)
    }

    @Test
    fun aFinishedOrQuickScanOffersNoResume() {
        assertFalse(SyncNowChoice.options(finished(), now(lastScan)).resume)
        assertFalse(SyncNowChoice.options(SyncStateRow(kind = ScanKind.QUICK, result = ScanResult.STOPPED, lastScanAtStart = lastScan), now(lastScan)).resume)
    }

    @Test
    fun anUnknownLastScanIsNeverUpToDate() {
        val options = SyncNowChoice.options(finished(), now(null))

        assertFalse(options.quickUpToDate)
        assertFalse(options.fullNeedsConfirm)
        assertFalse(SyncNowChoice.options(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, lastScanAtStart = null), now(null)).resume)
    }

    // ---- AudioMuse imports (spec 2026-11-09 §5.1) -----------------------------------------------

    private val anImport = "2026-11-09T10:00:00.123Z"

    @Test
    fun anImportSinceTheLastSyncIsNotUpToDate() {
        val options = SyncNowChoice.options(finished(), now(lastScan, lastImport = anImport))

        assertFalse(options.quickUpToDate)
        assertFalse(options.fullNeedsConfirm)
        // Once a sync has seen it, it's nothing new
        val seen = finished().apply { lastSuccessLastImport = anImport }
        assertTrue(SyncNowChoice.options(seen, now(lastScan, lastImport = anImport)).quickUpToDate)
    }

    @Test
    fun aServerWithoutImportsComparesLastScanOnly() {
        assertTrue(SyncNowChoice.options(finished(), now(lastScan, lastImport = null)).quickUpToDate)
        // Resume compares lastScan only: an import doesn't shift the listings a Full Scan pages through
        val stopped = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, lastScanAtStart = lastScan)
        assertTrue(SyncNowChoice.options(stopped, now(lastScan, lastImport = anImport)).resume)
    }

    @Test
    fun anImportRunningNowIsNeverUpToDateButKeepsResume() {
        // Navidrome holds lastImport while it imports: what it says isn't known yet
        val importing = ScanState(lastScan, scanning = false, importing = true, lastImport = anImport)
        val seen = finished().apply { lastSuccessLastImport = anImport }

        assertFalse(SyncNowChoice.options(seen, importing).quickUpToDate)
        assertFalse(SyncNowChoice.options(seen, importing).fullNeedsConfirm)
        val stopped = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, lastScanAtStart = lastScan)
        assertTrue(SyncNowChoice.options(stopped, importing).resume)
    }
}

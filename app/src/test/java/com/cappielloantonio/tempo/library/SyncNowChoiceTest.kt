package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import com.cappielloantonio.tempo.library.db.SyncStateRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What "Sync now" offers (spec §6.3): Quick Scan after a Full Scan, Resume while Navidrome hasn't scanned. */
class SyncNowChoiceTest {
    private val lastScan = "2026-10-11T21:50:03Z"
    private val later = "2026-10-12T08:00:00Z"

    private fun finished() = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.DONE, fullScanDone = true, lastSuccessLastScan = lastScan, lastScanAtStart = lastScan)

    @Test
    fun quickScanWaitsForAFullScan() {
        assertFalse(SyncNowChoice.options(null, lastScan).quickEnabled)
        assertFalse(SyncNowChoice.options(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED), lastScan).quickEnabled)
        assertTrue(SyncNowChoice.options(finished(), later).quickEnabled)
    }

    @Test
    fun quickScanIsUpToDateWhenNavidromeHasNotScanned() {
        assertTrue(SyncNowChoice.options(finished(), lastScan).quickUpToDate)
        assertFalse(SyncNowChoice.options(finished(), later).quickUpToDate)
    }

    @Test
    fun fullScanAsksFirstWhenNavidromeHasNotScanned() {
        assertTrue(SyncNowChoice.options(finished(), lastScan).fullNeedsConfirm)
        assertFalse(SyncNowChoice.options(finished(), later).fullNeedsConfirm)
        assertFalse("never synced: nothing to compare", SyncNowChoice.options(null, lastScan).fullNeedsConfirm)
    }

    @Test
    fun aStoppedFullScanOffersResumeWhileLastScanHolds() {
        for (result in listOf(ScanResult.STOPPED, ScanResult.FAILED, ScanResult.RUNNING)) {
            val state = SyncStateRow(kind = ScanKind.FULL, result = result, lastScanAtStart = lastScan)
            assertTrue(result.name, SyncNowChoice.options(state, lastScan).resume)
        }
    }

    @Test
    fun aStoppedFullScanOffersNoResumeOnceNavidromeScanned() {
        val state = SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, lastScanAtStart = lastScan)

        assertFalse(SyncNowChoice.options(state, later).resume)
    }

    @Test
    fun aFinishedOrQuickScanOffersNoResume() {
        assertFalse(SyncNowChoice.options(finished(), lastScan).resume)
        assertFalse(SyncNowChoice.options(SyncStateRow(kind = ScanKind.QUICK, result = ScanResult.STOPPED, lastScanAtStart = lastScan), lastScan).resume)
    }

    @Test
    fun anUnknownLastScanIsNeverUpToDate() {
        val options = SyncNowChoice.options(finished(), null)

        assertFalse(options.quickUpToDate)
        assertFalse(options.fullNeedsConfirm)
        assertFalse(SyncNowChoice.options(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, lastScanAtStart = null), null).resume)
    }
}

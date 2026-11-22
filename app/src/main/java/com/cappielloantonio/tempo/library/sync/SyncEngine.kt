package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.util.AppExecutors
import android.database.sqlite.SQLiteFullException
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryClosedException
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.NativeRules
import com.cappielloantonio.tempo.navidrome.ScanState
import com.cappielloantonio.tempo.util.Util
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * What every scan runs on: pages through a listing, writing each page and the `sync_state` that
 * records it in one transaction, so a killed sync resumes at the next page; reports progress;
 * stops between pages; and turns failures into a [SyncOutcome] ([run]).
 */
class SyncEngine(
    val db: LibraryDatabase,
    val api: NativeApi,
    val clock: () -> Long,
    val progress: (SyncProgress) -> Unit,
    val isStopped: () -> Boolean,
    val onReady: (Stage) -> Unit,
    val stopIsByUser: () -> Boolean = { true },
    /** Called after each committed page with the stage's next offset (a test throws here to stand for a kill). */
    val afterPage: (Stage, Int) -> Unit = { _, _ -> },
    val pageSizes: PageSizes = PageSizes(),
    /** Requests in flight at most; 1 fetches nothing ahead. */
    val inFlight: Int = 2,
    /** The library switched to AudioMuse's sound genres (spec 2026-11-22 §5.3). */
    val onSoundGenres: () -> Unit = {},
) : AutoCloseable {
    private val executor: ExecutorService? = if (inFlight > 1) AppExecutors.pool("library-sync", inFlight - 1, Thread.NORM_PRIORITY) else null

    private class StopRequested(val stage: Stage, val done: Int, val total: Int) : RuntimeException()

    /** The stored state, or a fresh one. */
    fun state(): SyncStateRow = db.syncDao().state() ?: SyncStateRow()

    fun save(state: SyncStateRow) {
        // The listening check marks the row beside a running scan: the scan's older copy mustn't clear it
        // and the mark it moved (review LIB-5): it only moves forward
        val stored = db.syncDao().state()
        if (!state.listeningChecked) state.listeningChecked = stored?.listeningChecked == true
        if (stored != null && stored.listeningMark > state.listeningMark) state.listeningMark = stored.listeningMark
        // Nor undo a switch to sound genres, or the tree's stamp, that a scan made (spec 2026-11-22 §5.3)
        if (stored != null && stored.genreSource > state.genreSource) state.genreSource = stored.genreSource
        if (stored?.genreTreeChangedAt != null && (state.genreTreeChangedAt ?: Long.MIN_VALUE) < stored.genreTreeChangedAt!!) {
            state.genreTreeChangedAt = stored.genreTreeChangedAt
        }
        db.syncDao().saveState(state)
    }

    /**
     * Whether Navidrome scanned since [state] last looked, or is scanning now; remembers what it saw,
     * and marks the scan as having moved. Scans only: this feeds [SyncStateRow.scanMoved] (the
     * sweeps, the watermark, the artist data mark) and Full Scan's stage restart, which an AudioMuse
     * import never shifts.
     */
    fun lastScanMoved(state: SyncStateRow): Boolean = record(state, api.scanStatus())

    /**
     * As [lastScanMoved], and also whether an AudioMuse import ran since [state] last looked, or is
     * running now (spec 2026-11-09 §5.1): Quick Scan's restart. An import never marks the scan as
     * moved: it changes none of the listings the sweeps and the watermark depend on.
     */
    fun serverMoved(state: SyncStateRow): Boolean {
        val scan = api.scanStatus()
        val imported = scan.importing || scan.lastImport != state.lastImportSeen
        return record(state, scan) || imported
    }

    /** Remembers what [scan] says (one request for both checks); answers whether a scan moved. */
    private fun record(state: SyncStateRow, scan: ScanState): Boolean {
        val moved = scan.lastScan != state.lastScanSeen || scan.scanning
        state.lastScanSeen = scan.lastScan
        state.lastImportSeen = scan.lastImport
        if (moved) state.scanMoved = true
        save(state)
        return moved
    }

    /**
     * Pages through a stage from `state.nextOffset`, writing each page with its state in one
     * transaction, until a page comes back empty or the offset reaches the total.
     */
    fun <T> pageThrough(
        stage: Stage, state: SyncStateRow, size: Int,
        fetch: (start: Int, end: Int) -> NativePage<T>,
        write: (NativePage<T>, SyncStateRow) -> Unit,
    ) {
        PagePrefetcher(executor, inFlight, size, fetch).use { pages ->
            var total: Int? = state.stageLastTotal.takeIf { it >= 0 }
            while (true) {
                checkStop(stage, state)
                val page = pages.take(state.nextOffset, total)
                commit(stage, state, page, write)
                total = page.total
                if (page.received == 0 || state.nextOffset >= page.total) break
            }
        }
    }

    /** A stage with a single request (genres): no paging and no prefetch, the same transaction rule. */
    fun <T> onePage(
        stage: Stage, state: SyncStateRow,
        fetch: () -> NativePage<T>,
        write: (NativePage<T>, SyncStateRow) -> Unit,
    ) {
        checkStop(stage, state)
        commit(stage, state, fetch(), write)
    }

    /** Ends the run as stopped (see [run]) when the job was asked to stop. */
    fun checkStop(stage: Stage, state: SyncStateRow) {
        if (isStopped()) throw StopRequested(stage, state.stageReceived, state.stageFirstTotal)
    }

    private fun <T> commit(stage: Stage, state: SyncStateRow, page: NativePage<T>, write: (NativePage<T>, SyncStateRow) -> Unit) {
        db.runInTransaction {
            write(page, state)
            state.stageReceived += page.received
            if (state.stageFirstTotal < 0) state.stageFirstTotal = page.total
            state.stageLastTotal = page.total
            state.nextOffset += page.received
            save(state)
        }
        afterPage(stage, state.nextOffset)
        progress(SyncProgress(stage, state.stageReceived, state.stageFirstTotal))
    }

    /**
     * Runs a scan: [block]'s outcome, or the failure mapped to one. A user's stop marks the sync
     * stopped; a system stop or a network failure leaves it running, to resume on the retry. Any
     * other exception (a bug) propagates, writing nothing.
     */
    fun run(block: () -> SyncOutcome): SyncOutcome {
        // Lists follow the writes every few seconds while any scan runs (LIB-P11)
        LocalLibrary.syncStarted()
        return try {
            outcomeOf(block)
        } catch (e: LibraryClosedException) {
            // An account switch closed this library under the run: nothing more is written to it,
            // and it resumes as interrupted when that login syncs again (v1 review LIB-3)
            SyncOutcome.Retry(e)
        } finally {
            LocalLibrary.syncEnded()
        }
    }

    private fun outcomeOf(block: () -> SyncOutcome): SyncOutcome {
        return try {
            block()
        } catch (e: StopRequested) {
            if (!stopIsByUser()) return SyncOutcome.Retry(e)
            save(state().apply { result = ScanResult.STOPPED })
            SyncOutcome.Stopped(e.stage, e.done, e.total)
        } catch (e: NativeApiException.Retryable) {
            SyncOutcome.Retry(e)
        } catch (e: NativeApiException.ResponseChanged) {
            fail(SyncOutcome.Reason.RESPONSE_CHANGED, e.serverVersion, e.message ?: e.toString())
        } catch (e: NativeApiException.SignInAgain) {
            // Refused after a stop (an account switch closes this library, and its next request is
            // the old account's): a stop, so a first scan stays resumable (code review 2026-11-03)
            if (isStopped()) {
                if (!stopIsByUser()) return SyncOutcome.Retry(e)
                val stage = state().currentStage() ?: Stage.GENRES
                save(state().apply { result = ScanResult.STOPPED })
                return SyncOutcome.Stopped(stage, state().stageReceived, state().stageFirstTotal)
            }
            fail(SyncOutcome.Reason.SIGN_IN_AGAIN, null, e.message ?: e.toString())
        } catch (e: SQLiteFullException) {
            fail(SyncOutcome.Reason.DISK_FULL, null, e.message ?: e.toString())
        }
    }

    /** Records the sync as failed for [reason], with [error] (credentials removed) for the status line. */
    fun fail(reason: SyncOutcome.Reason, detail: String?, error: String): SyncOutcome {
        save(state().apply {
            result = ScanResult.FAILED
            failureReason = reason.name
            this.error = Util.redactCredentials(error)
            finishedAt = clock()
        })
        return SyncOutcome.Failed(reason, detail)
    }

    /**
     * Navidrome is scanning (its artist data fill included) or importing from AudioMuse: the sync
     * doesn't start, so it never reads half-written data. Only the wait is recorded, for the status line: the last result and its
     * failure reason stay, so a finished scan isn't offered for resuming, an interrupted one still
     * resumes, and a failure stays explained.
     */
    fun waitForServer(): SyncOutcome {
        save(state().apply { waitingForScan = true })
        return SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null)
    }

    /**
     * Starts a new scan of [kind] in [state] (code health LIB-D3: Full and Quick Scan wrote this
     * each): a new scan id, Navidrome's lastScan and lastImport now, the first stage, nothing read of it yet, and
     * no failure or wait left from the last run. [pendingWatermark] is where the new watermark
     * starts: 0 for a Full Scan, the last one for a Quick Scan. Not saved: the caller saves.
     */
    fun beginScan(state: SyncStateRow, kind: ScanKind, scan: ScanState, pendingWatermark: Long) {
        state.apply {
            scanId += 1
            this.kind = kind
            lastScanAtStart = scan.lastScan
            lastScanSeen = scan.lastScan
            lastImportAtStart = scan.lastImport
            lastImportSeen = scan.lastImport
            listingsAnswered = ""
            result = ScanResult.RUNNING
            stage = Stage.GENRES.name
            nextOffset = 0
            stageReceived = 0
            stageFirstTotal = -1
            stageLastTotal = -1
            sweepOk = ""
            scanMoved = scan.scanning
            this.pendingWatermark = pendingWatermark
            failureReason = null
            error = null
            waitingForScan = false
            startedAt = clock()
            finishedAt = 0
        }
    }

    /**
     * Records a successful scan of [kind] ending with [result] (LIB-D3): the new watermark (no later
     * than a scan Navidrome ran meanwhile: an album it re-imported after we read it can sit below
     * newer ones read later, so the next Quick Scan starts from before that scan), the last success,
     * and the artist data mark from [newestArtistData]; a Quick Scan's unfinished artist data pass is
     * done with. Not saved: the caller saves.
     */
    fun finishScan(state: SyncStateRow, kind: ScanKind, result: ScanResult, newestArtistData: Long?) {
        val now = clock()
        state.apply {
            watermark = if (scanMoved) minOf(pendingWatermark, NativeRules.epochMillis(lastScanAtStart)) else pendingWatermark
            lastSuccessLastScan = lastScanAtStart
            lastSuccessLastImport = lastImportAtStart
            lastSuccessKind = kind
            lastSuccessAt = now
            finishedAt = now
            this.result = result
            artistDataMark = artistDataMark(this, newestArtistData)
            artistDataPass = null
            artistDataOffset = 0
        }
    }

    /**
     * The artist data mark a finished sync stores: the newest change it holds, but no later than a
     * scan Navidrome ran meanwhile, whose fill may have rewritten rows behind the pages already read
     * (changes older than the newest row read after them). Changes since that scan are read again.
     */
    fun artistDataMark(state: SyncStateRow, newest: Long?): Long? =
        if (newest != null && state.scanMoved) minOf(newest, NativeRules.epochMillis(state.lastScanAtStart)) else newest

    override fun close() {
        executor?.shutdownNow()
    }
}

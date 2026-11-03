package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.util.AppExecutors
import android.database.sqlite.SQLiteFullException
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.NativeRules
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
) : AutoCloseable {
    private val executor: ExecutorService? = if (inFlight > 1) AppExecutors.pool("library-sync", inFlight - 1, Thread.NORM_PRIORITY) else null

    private class StopRequested(val stage: Stage, val done: Int, val total: Int) : RuntimeException()

    /** The stored state, or a fresh one. */
    fun state(): SyncStateRow = db.syncDao().state() ?: SyncStateRow()

    fun save(state: SyncStateRow) {
        // The listening check marks the row beside a running scan: the scan's older copy mustn't clear it
        if (!state.listeningChecked) state.listeningChecked = db.syncDao().state()?.listeningChecked == true
        db.syncDao().saveState(state)
    }

    /**
     * Whether Navidrome scanned since [state] last looked, or is scanning now; remembers what it saw,
     * and marks the scan as having moved.
     */
    fun lastScanMoved(state: SyncStateRow): Boolean {
        val scan = api.scanStatus()
        val moved = scan.lastScan != state.lastScanSeen || scan.scanning
        state.lastScanSeen = scan.lastScan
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
            block()
        } catch (e: StopRequested) {
            if (!stopIsByUser()) return SyncOutcome.Retry(e)
            save(state().apply { result = "STOPPED" })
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
                val stage = state().stage?.let { runCatching { Stage.valueOf(it) }.getOrNull() } ?: Stage.GENRES
                save(state().apply { result = "STOPPED" })
                return SyncOutcome.Stopped(stage, state().stageReceived, state().stageFirstTotal)
            }
            fail(SyncOutcome.Reason.SIGN_IN_AGAIN, null, e.message ?: e.toString())
        } catch (e: SQLiteFullException) {
            fail(SyncOutcome.Reason.DISK_FULL, null, e.message ?: e.toString())
        } finally {
            LocalLibrary.syncEnded()
        }
    }

    /** Records the sync as failed for [reason], with [error] (credentials removed) for the status line. */
    fun fail(reason: SyncOutcome.Reason, detail: String?, error: String): SyncOutcome {
        save(state().apply {
            result = "FAILED"
            failureReason = reason.name
            this.error = Util.redactCredentials(error)
            finishedAt = clock()
        })
        return SyncOutcome.Failed(reason, detail)
    }

    /**
     * Navidrome is scanning (its artist data fill included): the sync doesn't start, so it never reads
     * half-written data. Only the wait is recorded, for the status line: the last result and its
     * failure reason stay, so a finished scan isn't offered for resuming, an interrupted one still
     * resumes, and a failure stays explained.
     */
    fun waitForServer(): SyncOutcome {
        save(state().apply { waitingForScan = true })
        return SyncOutcome.Failed(SyncOutcome.Reason.SERVER_SCANNING, null)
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

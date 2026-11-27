package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.ListingPassRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.navidrome.NativePage
import com.cappielloantonio.tempo.navidrome.NativeRules
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Quick Scan's pass over one AudioMuse listing (spec 2026-11-09 §5.2), the same for tags, "Sounds
 * like" artists and albums, and same-audio groups:
 * - runs only when Navidrome imported since the listing's mark, or a pass is under way ([isDue]);
 * - asks from just after the mark (`changedSince` = mark + 1 ms): every row of an import carries
 *   that import's `lastImport`, so "at or after" the mark would hand back the whole last import;
 * - writes each page with its offset and pass key in one transaction, so a killed pass resumes
 *   there, unless Navidrome scanned since (the key holds `lastScan`: a purging scan shifts offsets);
 * - finishes with the mark at the `lastImport` it started from, even when nothing was listed;
 * - a server without the listing (404) keeps the stored rows and the mark.
 */
class ListingPass<T>(
    private val engine: SyncEngine,
    val stage: Stage,
    private val fetch: (start: Int, end: Int, since: String?) -> NativePage<T>,
    private val write: (List<T>) -> Unit,
    /**
     * After the last page, before the mark moves: a stopped end runs again when the pass resumes.
     * [resumed]: this run started part way, so what an earlier run's pages left in memory is gone.
     */
    private val finish: (resumed: Boolean) -> Unit = {},
) {
    private val dao = engine.db.syncDao()

    /** Whether this listing's pass has to run in [state]'s sync. */
    fun isDue(state: SyncStateRow): Boolean = isDue(dao.listingPass(stage.name), NativeRules.epochMillis(state.lastImportAtStart))

    fun run(state: SyncStateRow) {
        val lastImport = NativeRules.epochMillis(state.lastImportAtStart)
        val row = dao.listingPass(stage.name) ?: ListingPassRow(stage.name)
        if (!isDue(row, lastImport)) return
        val mark = row.mark
        val since = mark?.let { NativeRules.rfc3339(it + 1) }
        val key = "${mark ?: ""}|${state.lastImportAtStart ?: ""}|${state.lastScanAtStart ?: ""}"
        var start = if (row.pass == key) row.offset else 0
        val resumed = start > 0
        // The next page is asked for while this one is written: a full tags re-read spent a third of
        // its time waiting on the server (device check 2026-11-22)
        val ahead = Executors.newSingleThreadExecutor { Thread(it, "listing-prefetch") }
        var pending: Future<NativePage<T>>? = null
        try {
            while (true) {
                engine.checkStop(stage, state)
                val asked = start
                val page = try {
                    (pending ?: ahead.submit(Callable { fetch(asked, asked + engine.pageSizes.artistData, since) })).let(::answer)
                } catch (e: NativeApiException.NotSupported) {
                    // Gone or never there: the rows and the mark stay. With a mark it isn't due again until a
                    // new import; without one (never read) it's asked again on each Quick Scan after an import,
                    // so a server that adds the listing later is read in full
                    dao.saveListingPass(row.copy(offset = 0, pass = null))
                    return
                }
                pending = null
                start += page.received
                val next = start
                val more = page.received != 0 && start < page.total
                if (more) pending = ahead.submit(Callable { fetch(next, next + engine.pageSizes.artistData, since) })
                engine.db.runInTransaction {
                    write(page.items)
                    dao.saveListingPass(row.copy(offset = next, pass = key))
                }
                engine.afterPage(stage, start)
                engine.progress(SyncProgress(stage, start, page.total))
                if (!more) break
            }
        } finally {
            pending?.cancel(true)
            ahead.shutdownNow()
        }
        finish(resumed)
        dao.saveListingPass(ListingPassRow(stage.name, mark = lastImport.takeIf { it > 0 } ?: mark, offset = 0, pass = null))
    }

    /** A fetch's page, or what it threw, as if it had been called here. */
    private fun answer(future: Future<NativePage<T>>): NativePage<T> = try {
        future.get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    companion object {
        /**
         * A pass is under way ([ListingPassRow.pass] set), or Navidrome has imported (a [lastImport]
         * in ms, 0 for none) after the listing's mark, or the listing has never been read.
         */
        @JvmStatic
        fun isDue(row: ListingPassRow?, lastImport: Long): Boolean {
            if (row?.pass != null) return true
            if (lastImport <= 0) return false
            val mark = row?.mark
            return mark == null || lastImport > mark
        }
    }
}

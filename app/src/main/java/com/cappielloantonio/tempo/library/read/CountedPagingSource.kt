package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.LocalLibrary

import androidx.paging.PagingSource
import com.cappielloantonio.tempo.library.db.LibraryClosedException
import androidx.paging.PagingState
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/**
 * Offset pages of a whole table with a count of its own. Room's paging source counts
 * `SELECT COUNT(*) FROM (its query)`, and SQLite keeps the query's ORDER BY there, so that count
 * reads every row in the sort's order: most of the album catalogue's 3–4.7 s first page on a cold
 * start (emulator pass 2026-10-17). `SELECT COUNT(*) FROM album` reads the smallest index instead.
 * Like Room's source, a write to [tables] (a sync) invalidates it; while a sync runs, at most once
 * every [SYNC_REFRESH_MS] (code health LIB-P11): every committed page re-ran each visible list's
 * count and page.
 */
class CountedPagingSource<T : Any>(
    db: RoomDatabase,
    tables: Array<String>,
    private val count: () -> Int,
    private val page: (limit: Int, offset: Int) -> List<T>,
) : PagingSource<Int, T>() {
    private val dispatcher = db.queryExecutor.asCoroutineDispatcher()

    @Volatile
    private var total = -1

    private val db = db

    init {
        open.add(this)
        registerInvalidatedCallback { open.remove(this) }
        val tracker = db.invalidationTracker
        val observer = Observer(tables, WeakReference(this), tracker)
        tracker.addObserver(observer)
        registerInvalidatedCallback { tracker.removeObserver(observer) }
    }

    // Holds its source weakly: a source the pager dropped without invalidating isn't kept, and its
    // observer goes at the next write
    private class Observer(tables: Array<String>, val source: WeakReference<PagingSource<*, *>>, val tracker: InvalidationTracker) : InvalidationTracker.Observer(tables) {
        private val scheduled = java.util.concurrent.atomic.AtomicBoolean(false)

        override fun onInvalidated(tables: Set<String>) {
            if (source.get() == null) {
                tracker.removeObserver(this)
                return
            }
            if (!LocalLibrary.syncing) {
                source.get()?.invalidate()
                return
            }
            // A sync's pages come one after another: one refresh for the writes of a few seconds,
            // the last of them included
            if (scheduled.compareAndSet(false, true)) {
                refreshes.postDelayed({ source.get()?.invalidate() }, SYNC_REFRESH_MS)
            }
        }
    }

    companion object {
        /** How often a list follows a running sync's writes. */
        const val SYNC_REFRESH_MS = 5_000L

        /** The sources not invalidated yet, held weakly. */
        private val open: MutableSet<CountedPagingSource<*>> = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap()))

        /**
         * Invalidates every source on [db], a library being closed (v1 review LIB-3): the pager makes
         * its next one on the library open then, or none, instead of paging on through the old one.
         */
        @JvmStatic
        fun invalidateAll(db: RoomDatabase) {
            val sources = synchronized(open) { open.filter { it.db === db } }
            sources.forEach { it.invalidate() }
        }

        private val refreshes by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> = try {
        loadPage(params)
    } catch (e: LibraryClosedException) {
        // Closed under the load (an account switch): the next source reads the library open now
        LoadResult.Invalid()
    }

    private suspend fun loadPage(params: LoadParams<Int>): LoadResult<Int, T> = withContext(dispatcher) {
        if (params is LoadParams.Refresh || total < 0) total = count()
        val key = params.key ?: 0
        val (offset, limit) = when (params) {
            is LoadParams.Prepend -> maxOf(0, key - params.loadSize) to minOf(key, params.loadSize)
            // A refresh after the list shrank starts at its last page
            is LoadParams.Refresh -> (if (key >= total) maxOf(0, total - params.loadSize) else key) to params.loadSize
            is LoadParams.Append -> key to params.loadSize
        }
        val rows = page(limit, offset)
        val end = offset + rows.size
        if (invalid) return@withContext LoadResult.Invalid()
        LoadResult.Page(
            data = rows,
            prevKey = if (offset <= 0) null else offset,
            nextKey = if (rows.isEmpty() || end >= total) null else end,
            itemsBefore = offset,
            itemsAfter = maxOf(0, total - end),
        )
    }

    /** Around the position last shown, as Room's source does. */
    override fun getRefreshKey(state: PagingState<Int, T>): Int? =
        state.anchorPosition?.let { maxOf(0, it - state.config.initialLoadSize / 2) }
}

package com.cappielloantonio.tempo.library.read

import androidx.paging.PagingSource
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
 * Like Room's source, a write to [tables] (a sync) invalidates it.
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

    init {
        val tracker = db.invalidationTracker
        val observer = Observer(tables, WeakReference(this), tracker)
        tracker.addObserver(observer)
        registerInvalidatedCallback { tracker.removeObserver(observer) }
    }

    // Holds its source weakly: a source the pager dropped without invalidating isn't kept, and its
    // observer goes at the next write
    private class Observer(tables: Array<String>, val source: WeakReference<PagingSource<*, *>>, val tracker: InvalidationTracker) : InvalidationTracker.Observer(tables) {
        override fun onInvalidated(tables: Set<String>) {
            source.get()?.invalidate() ?: tracker.removeObserver(this)
        }
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> = withContext(dispatcher) {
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

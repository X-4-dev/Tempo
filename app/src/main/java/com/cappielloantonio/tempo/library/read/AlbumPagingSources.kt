package com.cappielloantonio.tempo.library.read

import androidx.lifecycle.LiveData
import androidx.lifecycle.map
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.cachedIn
import androidx.paging.liveData
import androidx.paging.map
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.FavoriteRegistry
import kotlinx.coroutines.CoroutineScope

/**
 * The album catalogue's pages (plan Task 3.8): name, artist, year, random and recently added from
 * the local copy; recently and most played from the server's ranking ([RankedAlbumPagingSource]).
 */
object AlbumPagingSources {
    /** 60 a page, 180 first, at most 600 kept in memory on a long scroll. */
    private val config = PagingConfig(pageSize = 60, prefetchDistance = 30, enablePlaceholders = false, initialLoadSize = 180, maxSize = 600)

    /** The server's list for the ranked sorts; null for the local ones. */
    @JvmStatic
    fun rankedType(sort: String): String? = when (sort) {
        Constants.ALBUM_ORDER_BY_RECENTLY_PLAYED -> "recent"
        Constants.ALBUM_ORDER_BY_MOST_PLAYED -> "frequent"
        else -> null
    }

    /**
     * The local source for [sort]; null for a ranked sort. (Searching the catalogue is the unified
     * search's now, opened from its toolbar.)
     */
    @JvmStatic
    fun local(db: LibraryDatabase, sort: String, seed: Long, lib: Int?): PagingSource<Int, AlbumRow>? {
        if (rankedType(sort) != null) return null
        val dao = db.browseDao()
        // A stored order: counted without the sort (see CountedPagingSource)
        val page: (Int?, Int, Int) -> List<AlbumRow> = when (sort) {
            Constants.ALBUM_ORDER_BY_ARTIST -> dao::albumsByArtistPage
            Constants.ALBUM_ORDER_BY_YEAR -> dao::albumsByYearPage
            Constants.ALBUM_ORDER_BY_RECENTLY_ADDED -> dao::albumsNewestPage
            // The seeded order's rowids come from an index (LIB-P4/P5)
            Constants.ALBUM_ORDER_BY_RANDOM -> { l, limit, offset -> dao.albumsRandomPage(l, seed, limit, offset) }
            else -> dao::albumsByNamePage
        }
        return CountedPagingSource(db, arrayOf("album"), { dao.albumCount(lib) }) { limit, offset -> page(lib, limit, offset) }
    }

    /**
     * The source a pager starts from now: the ranking, the local copy, or nothing before the albums
     * are synced. (The local rows are mapped to albums by [albums].)
     */
    @JvmStatic
    fun sourceFor(sort: String, seed: Long): PagingSource<Int, *> {
        rankedType(sort)?.let { return RankedAlbumPagingSource(it) }
        val library = LocalLibrary.get()
        val db = library.database()
        if (db == null || !library.isReady(Stage.ALBUMS)) return EmptySource<AlbumRow>()
        return local(db, sort, seed, library.libraryFilter())!!
    }

    /** The catalogue's pages for [sort], kept for [scope]. */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun albums(sort: String, seed: Long, scope: CoroutineScope): LiveData<PagingData<AlbumID3>> {
        if (rankedType(sort) != null) {
            return Pager(config) { sourceFor(sort, seed) as PagingSource<Int, AlbumID3> }.liveData.cachedIn(scope)
        }
        return Pager(config) { sourceFor(sort, seed) as PagingSource<Int, AlbumRow> }.liveData
            .map { data -> data.map { row -> LocalStarred.apply(listOf(LocalMapping.album(row)), FavoriteRegistry.Kind.ALBUM)[0] } }
            .cachedIn(scope)
    }

    /** No rows: the library isn't synced yet (plan deviation 21). */
    private class EmptySource<T : Any> : PagingSource<Int, T>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> = LoadResult.Page(emptyList(), null, null)
        override fun getRefreshKey(state: PagingState<Int, T>): Int? = null
    }
}

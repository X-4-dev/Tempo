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
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.FavoriteRegistry
import kotlinx.coroutines.CoroutineScope

/** The artist catalogue's pages (plan Task 3.9): by name or a stable random order, from the local copy only. */
object ArtistPagingSources {
    private val config = PagingConfig(pageSize = 60, prefetchDistance = 30, enablePlaceholders = false, initialLoadSize = 180, maxSize = 600)

    /** The local source for [sort], searched by [query] when it has words. */
    @JvmStatic
    fun local(db: LibraryDatabase, sort: String, query: String?, seed: Long, lib: Int?): PagingSource<Int, ArtistRow> {
        val dao = db.browseDao()
        val match = query?.let { FtsQuery.matchText(it) }
        // All artists by name: counted by the table, not the query (see CountedPagingSource)
        if (match == null && lib == null && sort != Constants.ARTIST_ORDER_BY_RANDOM) {
            return CountedPagingSource(db, arrayOf("artist"), dao::artistCount, dao::artistsByNamePage)
        }
        return when (sort) {
            Constants.ARTIST_ORDER_BY_RANDOM -> if (match == null) dao.artistsRandom(lib, seed) else dao.artistsRandomMatching(match, lib, seed)
            else -> if (match == null) dao.artistsByName(lib) else dao.artistsByNameMatching(match, lib)
        }
    }

    /** The source a pager starts from now; nothing before the artists are synced. */
    @JvmStatic
    fun sourceFor(sort: String, query: String?, seed: Long): PagingSource<Int, ArtistRow> {
        val library = LocalLibrary.get()
        val db = library.database()
        if (db == null || !library.isReady(Stage.ARTISTS)) return EmptySource()
        return local(db, sort, query, seed, library.libraryFilter())
    }

    @JvmStatic
    fun artists(sort: String, query: String?, seed: Long, scope: CoroutineScope): LiveData<PagingData<ArtistID3>> =
        Pager(config) { sourceFor(sort, query, seed) }.liveData
            .map { data -> data.map { row -> LocalStarred.apply(listOf(LocalMapping.artist(row)), FavoriteRegistry.Kind.ARTIST)[0] } }
            .cachedIn(scope)

    private class EmptySource : PagingSource<Int, ArtistRow>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ArtistRow> = LoadResult.Page(emptyList(), null, null)
        override fun getRefreshKey(state: PagingState<Int, ArtistRow>): Int? = null
    }
}

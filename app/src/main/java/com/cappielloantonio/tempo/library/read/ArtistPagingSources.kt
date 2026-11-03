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

    /** The local source for [sort]. (Searching the catalogue is the unified search's now.) */
    @JvmStatic
    fun local(db: LibraryDatabase, sort: String, seed: Long, lib: Int?): PagingSource<Int, ArtistRow> {
        val dao = db.browseDao()
        // Counted without the sort (see CountedPagingSource); an album's artists change with it. The
        // random order's rowids come from an index (LIB-P4/P5)
        val random = sort == Constants.ARTIST_ORDER_BY_RANDOM
        return CountedPagingSource(db, arrayOf("artist", "album_artist", "album"), { dao.artistCount(lib) }) { limit, offset ->
            if (random) dao.artistsRandomPage(lib, seed, limit, offset) else dao.artistsByNamePage(lib, limit, offset)
        }
    }

    /** The source a pager starts from now; nothing before the artists are synced. */
    @JvmStatic
    fun sourceFor(sort: String, seed: Long): PagingSource<Int, ArtistRow> {
        val library = LocalLibrary.get()
        val db = library.database()
        if (db == null || !library.isReady(Stage.ARTISTS)) return EmptySource()
        return local(db, sort, seed, library.libraryFilter())
    }

    @JvmStatic
    fun artists(sort: String, seed: Long, scope: CoroutineScope): LiveData<PagingData<ArtistID3>> =
        Pager(config) { sourceFor(sort, seed) }.liveData
            .map { data -> data.map { row -> LocalStarred.apply(listOf(LocalMapping.artist(row)), FavoriteRegistry.Kind.ARTIST)[0] } }
            .cachedIn(scope)

    private class EmptySource : PagingSource<Int, ArtistRow>() {
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ArtistRow> = LoadResult.Page(emptyList(), null, null)
        override fun getRefreshKey(state: PagingState<Int, ArtistRow>): Int? = null
    }
}

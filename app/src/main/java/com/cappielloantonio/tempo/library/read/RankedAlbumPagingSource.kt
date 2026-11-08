package com.cappielloantonio.tempo.library.read

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.api.InFolder
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks
import com.cappielloantonio.tempo.util.FavoriteRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume

/**
 * The album catalogue's Recently played and Most played sorts (plan deviation 5): the server's
 * ranking (`getAlbumList2` "recent" / "frequent", play counts aren't synced), trimmed to the albums
 * the local copy has. A page the trim leaves empty fetches on until it has an album or the server's
 * list ends.
 */
class RankedAlbumPagingSource(val type: String) : PagingSource<Int, AlbumID3>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, AlbumID3> {
        val start = params.key ?: 0
        val size = params.loadSize.coerceIn(1, MAX_PAGE)
        var offset = start
        while (true) {
            val answer = fetch(offset, size) ?: return LoadResult.Error(IOException("getAlbumList2 $type failed"))
            // The lookup of what the local copy has goes to a database thread; the rest stays here
            val stored = try {
                withContext(Dispatchers.IO) { LocalFilter.albums(answer) }
            } catch (e: com.cappielloantonio.tempo.library.db.LibraryClosedException) {
                // Closed by an account switch: the next source reads the library open now (LIB-3)
                return LoadResult.Invalid()
            }
            val kept = LocalStarred.apply(stored, FavoriteRegistry.Kind.ALBUM)
            val ended = answer.size < size
            if (kept.isNotEmpty() || ended) {
                return LoadResult.Page(
                    data = kept,
                    prevKey = if (start == 0) null else maxOf(0, start - size),
                    nextKey = if (ended) null else offset + answer.size,
                )
            }
            offset += answer.size
        }
    }

    /** [size] albums of the ranking from [offset]; null when the request fails. Cancelled with the load. */
    private suspend fun fetch(offset: Int, size: Int): List<AlbumID3>? = suspendCancellableCoroutine { continuation ->
        val call = InFolder.getAlbumList2(App.getSubsonicClientInstance(false).albumSongListClient, type, size, offset, null, null)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(SubsonicCallbacks.onAnswer { response ->
            val albums = response?.albumList2?.let { it.albums ?: emptyList() }
            if (continuation.isActive) continuation.resume(albums)
        })
    }

    override fun getRefreshKey(state: PagingState<Int, AlbumID3>): Int? = null

    private companion object {
        const val MAX_PAGE = 500
    }
}

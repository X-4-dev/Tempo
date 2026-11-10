package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import java.util.function.Consumer

/**
 * Trims a list the server ranks (most played, starred, mixes…) to what the local copy has (plan
 * deviation 22): items in their order, those whose id is stored. Before the stage is synced, or
 * without an open library, none. Blocking: call it off the main thread.
 */
object LocalFilter {
    @JvmStatic
    fun <T : AlbumID3> albums(items: List<T>): List<T> = keep(items, Stage.ALBUMS, { it.id }) { dao, ids -> dao.storedAlbumIds(ids) }

    @JvmStatic
    fun <T : ArtistID3> artists(items: List<T>): List<T> = keep(items, Stage.ARTISTS, { it.id }) { dao, ids -> dao.storedArtistIds(ids) }

    @JvmStatic
    fun <T : Child> songs(items: List<T>): List<T> = keep(items, Stage.SONGS, { it.id }) { dao, ids -> dao.storedSongIds(ids) }

    /**
     * As [artists], for Home's Artist mixes: once the "Sounds like" listing has synced, only the
     * artists with a list, since AudioMuse's artist radio needs the artist's own profile (spec
     * 2026-11-09 T3). A server without the listing (no lists at all) keeps every artist.
     */
    @JvmStatic
    fun <T : ArtistID3> mixArtists(items: List<T>): List<T> {
        val synced = artists(items)
        val library = LocalLibrary.get()
        val dao = library.database()?.browseDao() ?: return synced
        if (synced.isEmpty() || !library.isReady(Stage.ARTIST_SOUNDS_LIKE) || !dao.anySoundsLike()) return synced
        val known = dao.artistsWithSoundsLike(synced.mapNotNull { it.id }.distinct()).toHashSet()
        return synced.filter { it.id in known }
    }

    @JvmStatic
    fun <T : ArtistID3> mixArtistsThen(items: List<T>?, onResult: Consumer<List<T>>) = later(items, ::mixArtists, onResult)

    /** As [albums], on the library's thread: answers a new list on the main thread, empty if the read fails. */
    @JvmStatic
    fun <T : AlbumID3> albumsThen(items: List<T>?, onResult: Consumer<List<T>>) = later(items, ::albums, onResult)

    @JvmStatic
    fun <T : ArtistID3> artistsThen(items: List<T>?, onResult: Consumer<List<T>>) = later(items, ::artists, onResult)

    @JvmStatic
    fun <T : Child> songsThen(items: List<T>?, onResult: Consumer<List<T>>) = later(items, ::songs, onResult)

    private fun <T> later(items: List<T>?, filter: (List<T>) -> List<T>, onResult: Consumer<List<T>>) {
        // A copy: the caller's list may be a shared answer
        val copy = ArrayList(items.orEmpty())
        LocalLibrary.get().read({ ArrayList(filter(copy)) }, { onResult.accept(it) }, { onResult.accept(ArrayList()) })
    }

    private fun <T> keep(
        items: List<T>, stage: Stage, id: (T) -> String?,
        stored: (com.cappielloantonio.tempo.library.db.BrowseDao, List<String>) -> List<String>,
    ): List<T> {
        val library = LocalLibrary.get()
        val db = library.database() ?: return emptyList()
        if (!library.isReady(stage) || items.isEmpty()) return emptyList()
        val have = stored(db.browseDao(), items.mapNotNull(id).distinct()).toHashSet()
        return items.filter { id(it) in have }
    }
}

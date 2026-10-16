package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child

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

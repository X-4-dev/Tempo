package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.read.FtsQuery
import java.util.concurrent.Callable
import java.util.function.Consumer

/**
 * Values offered while typing a chip, from the local copy of the library: Navidrome matches values
 * exactly, case included, so picking them avoids a playlist that silently matches nothing. Empty
 * before the local copy is ready; free text is always accepted.
 */
object SmartSuggestions {
    private const val LIMIT = 20

    @JvmStatic
    fun genres(onNames: Consumer<List<String>>) =
        read(onNames) { db -> db.browseDao().genres(null).mapNotNull { it.name }.distinct().sorted() }

    /** Album artists (the local copy keeps no track-only artists: those are typed). */
    @JvmStatic
    fun artists(text: String, onNames: Consumer<List<String>>) {
        val match = FtsQuery.matchText(text) ?: return onNames.accept(emptyList())
        read(onNames) { db -> db.browseDao().searchArtists(match, null, LIMIT).mapNotNull { it.name }.distinct() }
    }

    @JvmStatic
    fun albums(text: String, onNames: Consumer<List<String>>) {
        val match = FtsQuery.matchText(text) ?: return onNames.accept(emptyList())
        read(onNames) { db -> db.browseDao().searchAlbums(match, null, LIMIT).mapNotNull { it.name }.distinct() }
    }

    private fun read(onNames: Consumer<List<String>>, query: (com.cappielloantonio.tempo.library.db.LibraryDatabase) -> List<String>) {
        val db = LocalLibrary.get().database() ?: return onNames.accept(emptyList())
        LocalLibrary.get().read(Callable { query(db) }, onNames, Runnable { onNames.accept(emptyList()) })
    }
}

package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.repository.StarredLoader
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.util.FavoriteRegistry
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Stars for local lists (plan deviation 11): the last getStarred2 answer, kept for the session,
 * with the user's own stars and unstars still on their way to the server on top (FavoriteRegistry).
 * Before the first answer nothing is starred, and one load is asked for.
 */
object LocalStarred {
    private class Snapshot(val songs: Map<String, Date>, val albums: Map<String, Date>, val artists: Map<String, Date>)

    // One immutable snapshot: the paging map reads it on an executor
    @Volatile private var snapshot: Snapshot? = null
    private val asked = AtomicBoolean(false)

    // Another account's loves aren't this one's (code health NET-3)
    init {
        com.cappielloantonio.tempo.util.AccountScope.onSwitch { clear() }
    }

    @JvmStatic
    fun remember(starred: Starred2?) {
        if (starred == null) return
        fun <T> ids(items: List<T>?, id: (T) -> String?, date: (T) -> Date?): Map<String, Date> =
            items.orEmpty().mapNotNull { item -> id(item)?.let { it to (date(item) ?: Date(0)) } }.toMap()
        snapshot = Snapshot(
            ids(starred.songs, { it.id }, { it.starred }),
            ids(starred.albums, { it.id }, { it.starred }),
            ids(starred.artists, { it.id }, { it.starred }),
        )
    }

    /** Forgets the answer (logout, another server). */
    @JvmStatic
    fun clear() {
        snapshot = null
        asked.set(false)
    }

    /** Sets each item's `starred` from the remembered answer and the pending stars; answers [items]. */
    @JvmStatic
    fun <T> apply(items: List<T>, kind: FavoriteRegistry.Kind): List<T> {
        if (items.isEmpty()) return items
        val known = snapshot
        if (known == null && asked.compareAndSet(false, true)) StarredLoader.getInstance().load(::remember)
        val dates = when (kind) {
            FavoriteRegistry.Kind.SONG -> known?.songs
            FavoriteRegistry.Kind.ALBUM -> known?.albums
            FavoriteRegistry.Kind.ARTIST -> known?.artists
        }.orEmpty()
        for (item in items) {
            val id = idOf(item) ?: continue
            val serverDate = dates[id]
            val starred = FavoriteRegistry.resolve(kind, id, serverDate != null)
            setStarred(item, if (starred) serverDate ?: Date() else null)
        }
        return items
    }

    private fun idOf(item: Any?): String? = when (item) {
        is Child -> item.id
        is AlbumID3 -> item.id
        is ArtistID3 -> item.id
        else -> null
    }

    private fun setStarred(item: Any?, date: Date?) {
        when (item) {
            is Child -> item.starred = date
            is AlbumID3 -> item.starred = date
            is ArtistID3 -> item.starred = date
        }
    }
}

package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.subsonic.models.Child
import java.util.Collections
import java.util.IdentityHashMap

/**
 * A playlist as a page shows it: [songs], the synced ones of the server's list [all] in its order
 * (plan deviation 22), each with its index in [all] ([serverIndexes]). The server counts positions
 * in its full list, so a removal sends the server index, never the row's position. [serverSeconds]
 * is the playlist's length as the server gave it with these songs; null for songs kept from a last visit.
 */
class ShownPlaylist(val all: List<Child>, val songs: List<Child>, val serverIndexes: IntArray, val serverSeconds: Long? = null) {
    /** The indexes of [all] that aren't shown. */
    fun hiddenIndexes(): Set<Int> = all.indices.toSet() - serverIndexes.toSet()

    /** This playlist without the song at [serverIndex] of [all]: what the server holds after removing it. */
    fun without(serverIndex: Int): ShownPlaylist {
        val remaining = all.toMutableList().apply { removeAt(serverIndex) }
        return of(remaining, songs.filterIndexed { row, _ -> serverIndexes[row] != serverIndex })
    }

    companion object {
        /** [shown] is a subset of [all]'s very objects, in [all]'s order (as LocalFilter answers). */
        @JvmStatic
        @JvmOverloads
        fun of(all: List<Child>, shown: List<Child>, serverSeconds: Long? = null): ShownPlaylist {
            val kept = Collections.newSetFromMap(IdentityHashMap<Child, Boolean>()).apply { addAll(shown) }
            val indexes = all.indices.filter { all[it] in kept }.toIntArray()
            return ShownPlaylist(all, indexes.map { all[it] }, indexes, serverSeconds)
        }
    }
}

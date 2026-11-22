package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import com.cappielloantonio.tempo.subsonic.models.Genre
import java.util.Locale

/**
 * The "See all" genres page as a tree (owner 2026-11-22, board 4): the families in name order, and
 * under each open genre its subgenres in name order, only genres with songs. A row's name opens the
 * genre's page; its arrow opens or closes what's under it.
 */
object GenreTreeRows {
    /** [genre]: the library's genre (its page's); [key]: the lower-cased name; [depth]: 0 for a family. */
    data class Row(val genre: Genre, val key: String, val depth: Int, val hasChildren: Boolean, val open: Boolean)

    private fun key(name: String) = name.lowercase(Locale.ROOT)

    /** [genres]: the library's genres; [open]: the lower-cased names of the genres opened. */
    @JvmStatic
    fun rows(tree: List<GenreNodeRow>, genres: List<Genre>, open: Set<String>): List<Row> {
        val present = genres.filter { it.genre != null && it.songCount > 0 }.associateBy { key(it.genre!!) }
        val nodes = tree.filter { it.nameKey in present }
        val children = nodes.filter { it.parent != null }.groupBy { key(it.parent!!) }
        val rows = ArrayList<Row>()
        val seen = HashSet<String>()

        fun add(list: List<GenreNodeRow>, depth: Int) {
            for (node in list.sortedBy { key(present.getValue(it.nameKey).genre!!) }) {
                // A cycle in the tree stops the walk
                if (!seen.add(node.nameKey)) continue
                val kids = children[node.nameKey].orEmpty()
                val isOpen = node.nameKey in open && kids.isNotEmpty()
                rows.add(Row(present.getValue(node.nameKey), node.nameKey, depth, kids.isNotEmpty(), isOpen))
                if (isOpen) add(kids, depth + 1)
            }
        }
        add(nodes.filter { it.level == 1 }, 0)
        return rows
    }
}

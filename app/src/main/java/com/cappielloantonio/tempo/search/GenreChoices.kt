package com.cappielloantonio.tempo.search

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import java.util.Locale

/**
 * The filter sheet's Genre chips once the library has sound genres, layout A (owner 2026-11-22, spec
 * 2026-11-22 §5.6): the families (the tree's level-1 genres, Electronic included) in name order; one
 * family open at a time, showing an "All" chip and its subgenres, most songs first; under a subgenre that
 * is chosen (or holds a chosen genre) its specifics. Only genres the library has songs in are offered.
 * Names compare without case; chips carry the tree's spelling.
 */
object GenreChoices {
    /**
     * One chip: [on] chosen; [marked] (families) the family or a genre under it chosen; [hasChildren]
     * (families) whether it has subgenres here to open.
     */
    data class Chip(val name: String, val on: Boolean, val marked: Boolean = false, val hasChildren: Boolean = false)

    /** The open family: [name], [on] chosen as a whole, [subgenres] most songs first. */
    data class Open(val name: String, val on: Boolean, val subgenres: List<Chip>)

    /** The specifics under [parent], most songs first. */
    data class Within(val parent: String, val chips: List<Chip>)

    /**
     * [others]: chosen genres the sheet doesn't offer otherwise (an older search, a genre without songs
     * in this library), offered so they can be unchosen.
     */
    data class Layout(val families: List<Chip>, val open: Open?, val within: List<Within>, val others: List<Chip>)

    /** Whether the sheet shows the families: the library has switched to sound genres and holds the tree. */
    @JvmStatic
    fun usesTree(tree: List<GenreNodeRow>, sound: Boolean): Boolean = sound && tree.isNotEmpty()

    /** The chosen genres as the Genre title's line shows them: `Bebop · Techno`. */
    @JvmStatic
    fun summary(chosen: Set<String>): String = chosen.sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString(" · ")

    private fun key(name: String) = name.lowercase(Locale.ROOT)

    /** [present]: the library's genres by name with their song counts; [open]: the family opened, if any. */
    @JvmStatic
    fun layout(tree: List<GenreNodeRow>, present: Map<String, Int>, chosen: Set<String>, open: String?): Layout {
        val counts = present.entries.associate { key(it.key) to it.value }
        val picked = chosen.map(::key).toSet()
        val nodes = tree.filter { it.nameKey in counts }
        val children = nodes.filter { it.parent != null }.groupBy { key(it.parent!!) }
        // Only the genres offered: one in the tree but without songs here (another library's) is never a chip
        val inTree = nodes.map { it.nameKey }.toSet()

        fun bySongs(list: List<GenreNodeRow>) = list.sortedWith(compareByDescending<GenreNodeRow> { counts[it.nameKey] ?: 0 }.thenBy { it.nameKey })

        // Whether [node] or any genre under it is chosen; the walk stops at a cycle
        fun holdsChoice(node: GenreNodeRow, seen: MutableSet<String> = HashSet()): Boolean {
            if (!seen.add(node.nameKey)) return false
            if (node.nameKey in picked) return true
            return children[node.nameKey].orEmpty().any { holdsChoice(it, seen) }
        }

        val families = nodes.filter { it.level == 1 }.sortedBy { key(it.name) }
        val familyChips = families.map { Chip(it.name, it.nameKey in picked, holdsChoice(it), children[it.nameKey].orEmpty().isNotEmpty()) }

        val openNode = open?.let { name -> families.firstOrNull { it.nameKey == key(name) } }
        var openChips: Open? = null
        val within = ArrayList<Within>()
        if (openNode != null) {
            val subs = bySongs(children[openNode.nameKey].orEmpty())
            openChips = Open(openNode.name, openNode.nameKey in picked, subs.map { Chip(it.name, it.nameKey in picked) })
            // Depth first, so a subgenre's specifics come right after it and theirs after them
            val seen = HashSet<String>()
            fun walk(list: List<GenreNodeRow>) {
                for (node in list) {
                    if (!seen.add(node.nameKey)) continue
                    val kids = bySongs(children[node.nameKey].orEmpty())
                    if (kids.isEmpty() || !holdsChoice(node)) continue
                    within.add(Within(node.name, kids.map { Chip(it.name, it.nameKey in picked) }))
                    walk(kids)
                }
            }
            walk(subs)
        }

        val others = chosen.filter { key(it) !in inTree }.sortedWith(String.CASE_INSENSITIVE_ORDER).map { Chip(it, true) }
        return Layout(familyChips, openChips, within, others)
    }
}

package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import java.util.Locale

/**
 * A song's AudioMuse sound genres (every level, best first) as Track info's Genre song row shows them,
 * and its main genre (spec 2026-11-22 §5.4, §5.5). The tree is keyed by lower-cased name.
 */
object GenreTreeText {
    private const val PATH = " › "
    private const val BRANCHES = " · "

    @JvmStatic
    fun byKey(nodes: List<GenreNodeRow>): Map<String, GenreNodeRow> = nodes.associateBy { it.nameKey }

    private fun key(name: String) = name.lowercase(Locale.ROOT)

    /**
     * Ancestors dropped, each branch from its top down, a level-1 genre left out when the next one is
     * promoted: `Electronic, Techno, Minimal Techno` → `Techno › Minimal Techno`; branches joined with
     * ` · `. Without a tree, the genres joined with `, `; null for none.
     */
    @JvmStatic
    fun collapse(ranked: List<String>, tree: Map<String, GenreNodeRow>?): String? {
        if (ranked.isEmpty()) return null
        if (tree.isNullOrEmpty()) return ranked.joinToString(", ")
        return leaves(ranked, tree).joinToString(BRANCHES) { name -> path(name, tree).joinToString(PATH) }
    }

    /** The best-ranked genre that is no ancestor of another of the song's: its most specific (`Minimal Techno`). */
    @JvmStatic
    fun mainGenre(ranked: List<String>, tree: Map<String, GenreNodeRow>?): String? {
        if (ranked.isEmpty()) return null
        if (tree.isNullOrEmpty()) return ranked.first()
        return leaves(ranked, tree).firstOrNull()?.let { display(it, tree) }
    }

    /** The genres of [ranked] that are no ancestor of another of them, in its order, spelled as the tree does. */
    @JvmStatic
    fun mostSpecific(ranked: List<String>, tree: Map<String, GenreNodeRow>?): List<String> {
        if (tree.isNullOrEmpty()) return ranked.distinctBy(::key)
        return leaves(ranked, tree).map { display(it, tree) }
    }

    /** [ranked] without duplicates and without any genre that is an ancestor of another in it. */
    private fun leaves(ranked: List<String>, tree: Map<String, GenreNodeRow>): List<String> {
        val distinct = ranked.distinctBy(::key)
        val ancestors = distinct.flatMap { ancestorsOf(it, tree) }.toSet()
        return distinct.filter { key(it) !in ancestors }
    }

    /** The lower-cased names above [name], nearest first; a cycle in the tree stops the walk. */
    private fun ancestorsOf(name: String, tree: Map<String, GenreNodeRow>): List<String> {
        val seen = LinkedHashSet<String>()
        var parent = tree[key(name)]?.parent
        while (parent != null && seen.add(key(parent))) parent = tree[key(parent)]?.parent
        return seen.toList()
    }

    private fun display(name: String, tree: Map<String, GenreNodeRow>) = tree[key(name)]?.name ?: name

    /** From the top of the tree down to [name], a hidden level-1 genre left out above a promoted one. */
    private fun path(name: String, tree: Map<String, GenreNodeRow>): List<String> {
        val nodes = (ancestorsOf(name, tree).reversed() + key(name)).map { tree[it] }
        if (nodes.any { it == null }) return listOf(display(name, tree))
        val shown = if (nodes.size >= 2 && nodes[0]!!.level == 1 && nodes[1]!!.promoted) nodes.drop(1) else nodes
        return shown.map { it!!.name }
    }
}

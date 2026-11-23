package com.cappielloantonio.tempo.library.sync

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import com.cappielloantonio.tempo.library.read.GenreTreeText
import java.util.Locale

/**
 * An album's sound genres from its tracks' (spec 2026-11-22 §5.2): every genre at least a third of
 * its analysed tracks carry (all levels, so the album is found under its upper genres too), and
 * always the most common main genre of its tracks, which comes first (a tie: the first track's).
 * A compilation thus never lands under thirty genres.
 */
object AlbumGenres {
    private fun key(name: String) = name.lowercase(Locale.ROOT)

    /** [tracks]: each track's genres, best first, in disc and track order. Answers genre names. */
    @JvmStatic
    fun of(tracks: List<List<String>>, tree: Map<String, GenreNodeRow>?): List<String> {
        val analysed = tracks.filter { it.isNotEmpty() }
        if (analysed.isEmpty()) return emptyList()
        // Each genre's tracks, in first-seen order, with the spelling first seen
        val counts = LinkedHashMap<String, Int>()
        val names = HashMap<String, String>()
        for (track in analysed) {
            for (name in track.distinctBy(::key)) {
                counts.merge(key(name), 1, Int::plus)
                names.putIfAbsent(key(name), name)
            }
        }
        val mains = analysed.mapNotNull { GenreTreeText.mainGenre(it, tree)?.let(::key) }
        val mainCounts = mains.groupingBy { it }.eachCount()
        val most = mainCounts.values.maxOrNull()
        val main = mains.firstOrNull { mainCounts[it] == most }
        val shared = counts.entries
            .filter { it.value * 3 >= analysed.size && it.key != main }
            .sortedByDescending { it.value } // stable: first-seen order within a count
            .map { it.key }
        val display = { k: String -> tree?.get(k)?.name ?: names[k] ?: k }
        return (listOfNotNull(main) + shared).map(display)
    }
}

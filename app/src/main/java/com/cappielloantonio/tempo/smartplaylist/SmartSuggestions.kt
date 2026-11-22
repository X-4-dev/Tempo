package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.read.FtsQuery
import java.util.Locale
import java.util.concurrent.Callable
import java.util.function.Consumer

/**
 * Values offered while typing a chip, from the local copy of the library: Navidrome matches values
 * exactly, case included, so picking them avoids a playlist that silently matches nothing. Empty
 * before the local copy is ready; free text is always accepted.
 */
object SmartSuggestions {
    private const val LIMIT = 20

    /** Typed suggestions answer latest first: a broad read for the first letter must not replace a later one. */
    private const val LANE = "smart-suggestions"

    @JvmStatic
    fun genres(onNames: Consumer<List<String>>) {
        val db = LocalLibrary.get().database() ?: return onNames.accept(emptyList())
        LocalLibrary.get().read(Callable { db.browseDao().genres(null).mapNotNull { it.name }.distinct().sorted() }, onNames, Runnable { onNames.accept(emptyList()) })
    }

    /**
     * The moods in the local copy, capitalised for display ("Happy"), sorted: never a fixed list, as
     * AudioMuse's vocabulary changes while it's tuned (spec 2026-11-09 T2).
     */
    @JvmStatic
    fun moods(onNames: Consumer<List<String>>) {
        val db = LocalLibrary.get().database() ?: return onNames.accept(emptyList())
        LocalLibrary.get().read(
            Callable { db.browseDao().distinctValues(SongValueRow.KIND_MOOD).map(::capitalised).distinct().sorted() },
            onNames,
            Runnable { onNames.accept(emptyList()) },
        )
    }

    /**
     * The moods in the local copy as stored (lower-cased), most songs first, for the filter sheet's
     * top 12 and More moods (spec 2026-11-22 G4); in name order until a sync has counted them.
     */
    @JvmStatic
    fun moodsByCount(onValues: Consumer<List<String>>) {
        val db = LocalLibrary.get().database() ?: return onValues.accept(emptyList())
        LocalLibrary.get().read(
            Callable { db.browseDao().valuesByCount(SongValueRow.KIND_MOOD) },
            onValues,
            Runnable { onValues.accept(emptyList()) },
        )
    }

    /** The instruments' spellings last read, by stored value, for chips that show a stored value. */
    @Volatile
    private var instrumentLabels: Map<String, String> = emptyMap()

    /** The server's spelling of stored instrument [value], once [instruments] has read them; else null. */
    @JvmStatic
    fun instrumentLabel(value: String): String? = instrumentLabels[value]

    /** AudioMuse's instruments in the local copy as the server spells them, most songs first (spec 2026-11-22 G2). */
    @JvmStatic
    fun instruments(onNames: Consumer<List<String>>) {
        val db = LocalLibrary.get().database() ?: return onNames.accept(emptyList())
        LocalLibrary.get().read(
            Callable {
                val browse = db.browseDao()
                val labels = browse.labels(SongValueRow.KIND_INSTRUMENT).associate { it.value to it.label }
                if (labels.isNotEmpty()) instrumentLabels = labels
                browse.valuesByCount(SongValueRow.KIND_INSTRUMENT).map { labels[it] ?: it }
            },
            onNames,
            Runnable { onNames.accept(emptyList()) },
        )
    }

    private fun capitalised(value: String) = value.replaceFirstChar { it.titlecase(Locale.ROOT) }

    /** Album artists (the local copy keeps no track-only artists: those are typed). */
    @JvmStatic
    fun artists(text: String, onNames: Consumer<List<String>>) =
        typed(text, onNames) { db, match -> db.browseDao().searchArtists(match, null, LIMIT).mapNotNull { it.name }.distinct() }

    @JvmStatic
    fun albums(text: String, onNames: Consumer<List<String>>) =
        typed(text, onNames) { db, match -> db.browseDao().searchAlbums(match, null, LIMIT).mapNotNull { it.name }.distinct() }

    private fun typed(text: String, onNames: Consumer<List<String>>, query: (LibraryDatabase, String) -> List<String>) {
        val db = LocalLibrary.get().database()
        val match = FtsQuery.matchText(text)
        // Cleared text goes through the lane too, so an older read can't answer after it
        LocalLibrary.get().search(Callable { if (db == null || match == null) emptyList() else query(db, match) }, onNames, LANE, Runnable { onNames.accept(emptyList()) })
    }
}

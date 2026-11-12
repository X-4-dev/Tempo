package com.cappielloantonio.tempo.sonic

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.read.LocalMapping
import com.cappielloantonio.tempo.library.read.SameAudio
import com.cappielloantonio.tempo.library.read.LocalStarred
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.util.FavoriteRegistry

/** An AudioMuse answer as songs to play, and how many were left out for not being synced. */
class Resolved(val songs: List<Child>, val notInLibrary: Int)

/**
 * Turns AudioMuse's songs into the phone's own, in the server's order (spec 2026-11-09 §5.4): a
 * synced song carries its local tags, rating and star; one outside the current music folder is
 * dropped. A song not synced yet keeps Navidrome's entry (Navidrome has already applied the user's
 * library access), unless the caller can't check it ([keepUnsynced] false, T4's filters), when it
 * is dropped and counted. Last, when [dropRepeats], a song with the same audio as an earlier one,
 * or as one of [present] (a mix's seed), is dropped (T8): after the music folder, so a copy left
 * out there never hides one kept. Without the local copy ([db] null) nothing is dropped: Navidrome
 * has already dropped repeats (F4). Synchronous: call it off the main thread.
 */
object SonicResolve {
    @JvmStatic
    @JvmOverloads
    fun resolve(
        db: LibraryDatabase?,
        matches: List<SonicMatch>,
        lib: Int?,
        keepUnsynced: Boolean = true,
        dropRepeats: Boolean = true,
        present: Collection<String> = emptySet(),
    ): Resolved {
        // Gson leaves out what the answer lacks, the declared non-null id included
        @Suppress("SENSELESS_COMPARISON")
        val entries = matches.mapNotNull { it.entry }.filter { it.id != null }.distinctBy { it.id }
        if (entries.isEmpty()) return Resolved(emptyList(), 0)
        val ids = entries.map { it.id }
        val dao = db?.browseDao()
        val rows = dao?.songsByIds(ids).orEmpty().associateBy { it.id }
        val ratings = if (rows.isEmpty()) emptyMap() else dao!!.ratingsOfSongs(rows.keys.toList()).associate { it.id to it.number }
        var notInLibrary = 0
        val songs = entries.mapNotNull { entry ->
            val row = rows[entry.id]
            when {
                row != null -> if (lib != null && row.libraryId != lib) null else LocalMapping.song(row).apply { ratings[row.id]?.let { userRating = it } }
                keepUnsynced -> entry
                else -> { notInLibrary++; null }
            }
        }
        val kept = if (dropRepeats && db != null) SameAudio.dropRepeats(db.browseDao(), songs, present) else songs
        return Resolved(LocalStarred.apply(kept, FavoriteRegistry.Kind.SONG), notInLibrary)
    }
}

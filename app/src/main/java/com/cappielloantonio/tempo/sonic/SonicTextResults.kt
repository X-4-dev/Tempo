package com.cappielloantonio.tempo.sonic

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.read.SameAudio
import com.cappielloantonio.tempo.search.LocalSearch
import com.cappielloantonio.tempo.search.SearchFilters
import com.cappielloantonio.tempo.search.SearchScope
import com.cappielloantonio.tempo.search.SearchSpec
import com.cappielloantonio.tempo.search.SearchType
import com.cappielloantonio.tempo.subsonic.models.SonicMatch

/**
 * Search by sound's answer as the list shows it (spec 2026-11-09 T4, plan 3): AudioMuse's songs,
 * resolved against the local copy in AudioMuse's order, then narrowed by the Search filters. The
 * filters run on the phone, over the answer kept from the one call, so changing them never asks
 * AudioMuse again. With a filter on, a song not synced yet can't be checked: it is dropped and
 * counted (§5.4). A recording's repeats are dropped last, after the filters, so a copy they
 * leave out never hides one they keep (T8). Synchronous: call it off the main thread.
 */
object SonicTextResults {
    @JvmStatic
    fun shown(db: LibraryDatabase?, matches: List<SonicMatch>, filters: SearchFilters, lib: Int?, downloaded: Collection<String>?): Resolved {
        if (filters.isEmpty()) return SonicResolve.resolve(db, matches, lib, keepUnsynced = true)
        val resolved = SonicResolve.resolve(db, matches, lib, keepUnsynced = false, dropRepeats = false)
        if (db == null || resolved.songs.isEmpty()) return resolved
        val ids = resolved.songs.map { it.id }
        val spec = SearchSpec(type = SearchType.SONGS, filters = filters.applied(), scope = SearchScope.songs("", ids))
        val matching = LocalSearch.songs(db, spec, lib, downloaded, ids.size, 0).mapTo(HashSet()) { it.id }
        return Resolved(SameAudio.dropRepeats(db.browseDao(), resolved.songs.filter { it.id in matching }), resolved.notInLibrary)
    }
}

package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.BrowseDao
import com.cappielloantonio.tempo.subsonic.models.Child

/**
 * One copy of each recording (spec 2026-11-09 T8): the synced `song_same_audio` groups say which
 * tracks have the same audio. A link counts both ways, and only direct links count. Before the
 * groups have synced the table is empty and nothing is dropped. Synchronous: call it off the main
 * thread.
 */
object SameAudio {
    /**
     * [songs] in their order, without each song that has the same audio as an earlier kept song or
     * as one of [present] (ids already playing, such as a mix's seed). The kept songs are the same
     * objects.
     */
    @JvmStatic
    @JvmOverloads
    fun dropRepeats(dao: BrowseDao, songs: List<Child>, present: Collection<String> = emptySet()): List<Child> {
        if (songs.isEmpty()) return songs
        val ids = LinkedHashSet<String>(songs.size + present.size)
        songs.mapTo(ids) { it.id }
        ids += present
        val links = HashMap<String, MutableSet<String>>()
        for (row in dao.sameAudioOf(ids.toList())) {
            links.getOrPut(row.songId) { HashSet() } += row.otherId
            links.getOrPut(row.otherId) { HashSet() } += row.songId
        }
        if (links.isEmpty()) return songs
        val taken = HashSet<String>(present)
        return songs.filter { song ->
            val linked = links[song.id].orEmpty()
            if (song.id in taken || linked.any { it in taken }) false else taken.add(song.id)
        }
    }
}

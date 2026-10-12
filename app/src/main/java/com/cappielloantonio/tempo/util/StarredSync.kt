package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import java.util.function.Predicate

/**
 * Offline sync of starred tracks, albums and artists (B20, Tempus f854f496, ee738bc4, 47380a79):
 * deciding what is still to download. Fetching is in `StarredSyncRepository`.
 */
object StarredSync {
    enum class Kind { TRACKS, ALBUMS, ARTISTS }

    /** One starred item (a track, an album or an artist) and its songs. */
    class Group(@JvmField val name: String?, @JvmField val songs: List<Child>)

    /** The songs of [groups] not yet downloaded, each once (an album and an artist can share songs), in order. */
    @JvmStatic
    fun missing(groups: List<Group>, isDownloaded: Predicate<String>): List<Child> {
        val seen = HashSet<String>()
        return groups.flatMap { it.songs }.filter { song ->
            val id = idOf(song)
            id != null && !isDownloaded.test(id) && seen.add(id)
        }
    }

    /** The names of the groups with at least one song still to download, in order. */
    @JvmStatic
    fun namesNeedingSync(groups: List<Group>, isDownloaded: Predicate<String>): List<String> =
        groups.filter { group -> group.songs.any { song -> idOf(song)?.let { !isDownloaded.test(it) } ?: false } }
            .map { it.name.orEmpty() }

    /** Up to [max] names joined by ", ", ending in "…" when there are more. */
    @JvmStatic
    fun sample(names: List<String>, max: Int): String =
        names.take(max).joinToString(", ") + if (names.size > max) "…" else ""

    // Gson can leave the id null although the model declares it non-null
    private fun idOf(song: Child): String? = (song.id as String?)?.takeIf { it.isNotEmpty() }
}

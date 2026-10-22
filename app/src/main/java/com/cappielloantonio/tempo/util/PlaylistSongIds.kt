package com.cappielloantonio.tempo.util

import android.os.Bundle
import com.cappielloantonio.tempo.subsonic.models.Child

/** Song-id handling for playlist writes (B9, B10). */
object PlaylistSongIds {
    /**
     * Puts [songs] in a playlist dialog's arguments as ids: arguments are kept in the saved state, and
     * a whole queue (up to 5,000 songs) as songs is too big for it (TransactionTooLargeException).
     */
    @JvmStatic
    fun put(arguments: Bundle, songs: List<Child>) {
        arguments.putStringArrayList(Constants.TRACK_IDS, songs.mapTo(ArrayList()) { it.id })
    }

    /** The songs of [put] (only their ids are known), or whole songs under [Constants.TRACKS_OBJECT]; null for neither. */
    @JvmStatic
    fun songs(arguments: Bundle): ArrayList<Child>? {
        arguments.getStringArrayList(Constants.TRACK_IDS)?.let { ids -> return ids.mapTo(ArrayList()) { Child(it) } }
        @Suppress("DEPRECATION")
        return arguments.getParcelableArrayList(Constants.TRACKS_OBJECT)
    }

    /** Ids per request: each one goes in the URL, so a whole artist in one request is too long. */
    const val PER_REQUEST = 100

    @JvmStatic
    fun batches(ids: List<String>): List<List<String>> = ids.chunked(PER_REQUEST)

    /**
     * The ids of [toAdd] not already in [existing], in order and each once: what "skip duplicates"
     * adds to a playlist (Tempus e1d63a9e, 1c2f1aa0).
     */
    @JvmStatic
    fun withoutDuplicates(toAdd: List<String>, existing: Collection<String>): List<String> {
        val seen = HashSet(existing)
        return toAdd.filter { seen.add(it) }
    }
}

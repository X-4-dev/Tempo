package com.cappielloantonio.tempo.util

/** Song-id handling for playlist writes (B9, B10). */
object PlaylistSongIds {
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

package com.cappielloantonio.tempo.library

/**
 * The synced kinds of rows, in the order a scan fetches them; artist data after the songs it names,
 * then the AudioMuse listings (spec 2026-11-09 §5.2). A Full Scan reads [TAGS] with the songs, never
 * as a stage of its own; Quick Scan's listing passes read all four.
 */
enum class Stage {
    GENRES, ARTISTS, ALBUMS, SONGS, ARTIST_DATA, TAGS, ARTIST_SOUNDS_LIKE, ALBUM_SOUNDS_LIKE, SAME_AUDIO;

    companion object {
        /** The AudioMuse listings, each with its own mark and pass ([com.cappielloantonio.tempo.library.db.ListingPassRow]). */
        @JvmField
        val LISTINGS = listOf(TAGS, ARTIST_SOUNDS_LIKE, ALBUM_SOUNDS_LIKE, SAME_AUDIO)

        /**
         * The stages a Full Scan sweeps (rows it didn't see deleted): the listings' rows go by
         * tombstones and with their items instead, so they never make a scan partial.
         */
        @JvmField
        val SWEPT = listOf(GENRES, ARTISTS, ALBUMS, SONGS, ARTIST_DATA)
    }
}

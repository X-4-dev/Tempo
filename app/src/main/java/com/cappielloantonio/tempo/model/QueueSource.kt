package com.cappielloantonio.tempo.model

/**
 * What a play queue was started from. Starting the same source again (same type and id) reuses its
 * queue; a null id never matches another source.
 */
data class QueueSource(val type: Type, val id: String?, val name: String) {
    enum class Type {
        ALBUM, PLAYLIST, ARTIST, ARTIST_TOP, ARTIST_SHUFFLE, GENRE, SONG_LIST,
        MIX_SONG, MIX_ALBUM, MIX_ARTIST, MIX_GENRE, SEARCH_SONG, DOWNLOADS, SERVER, MANUAL,

        /** A smart playlist generator: id = the generator's id, name = its name. */
        GENERATOR,
    }
}

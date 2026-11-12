package com.cappielloantonio.tempo.model

import com.cappielloantonio.tempo.subsonic.models.Child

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

        /** A server share (a share link, or Home's Shares): id = the share's id. */
        SHARE,

        /** AudioMuse's journey between two songs: id = "start>end". */
        SONIC_PATH,

        /** Plan 3's CLAP Describe (id = name = the words); no longer created (queues store the type as a string). */
        SONIC_TEXT,

        /** AudioMuse's Song Alchemy: id = one per Make (each Make its own queue), name = the blend's titles. */
        ALCHEMY,

        /** AudioMuse's LLM, from Describe or Ask: id = one per answer, name = the sentence or its name. */
        PROMPT,
    }

    companion object {
        /** A tap on one song of a list that doesn't name itself (Home's song rows, search results). */
        @JvmStatic
        fun tappedSong(song: Child): QueueSource = QueueSource(Type.SEARCH_SONG, song.id, song.title.orEmpty())
    }
}

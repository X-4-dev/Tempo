package com.cappielloantonio.tempo.library

/** The synced kinds of rows, in the order a scan fetches them; artist data after the songs it names. */
enum class Stage { GENRES, ARTISTS, ALBUMS, SONGS, ARTIST_DATA }

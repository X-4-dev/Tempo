package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.AlbumID3

/**
 * An album's year and genres on one line ("1959 • Jazz, Blues, Funk"), on the album page and the
 * player: up to five genres (the most the owner's tags carry), the album's own genre first, the
 * rest by name. Either part shows alone when the other is missing; nothing known is empty.
 */
object AlbumYearGenresLine {
    private const val GENRES_SHOWN = 5

    @JvmStatic
    fun text(album: AlbumID3): String {
        val parts = mutableListOf<String>()
        if (album.year != 0) parts += album.year.toString()
        val genres = genresOf(album)
        if (genres.isNotEmpty()) parts += genres
        return parts.joinToString(" • ")
    }

    private fun genresOf(album: AlbumID3): String {
        val names = mutableListOf<String>()
        album.genre?.takeIf { it.isNotEmpty() }?.let { names += it }
        album.genres?.forEach { genre ->
            val name = genre.name
            if (name.isNullOrEmpty() || names.any { it.equals(name, ignoreCase = true) }) return@forEach
            names += name
        }
        return names.take(GENRES_SHOWN).joinToString(", ")
    }
}

package com.cappielloantonio.tempo.util

/**
 * The line under the title on the phone's own player (notification shade, lock screen): the artist
 * alone, or the album when there is no artist. Left to the phone, some joined artist and album with
 * no space between them (owner, 2026-10-22); the album was dropped for a line that reads at a glance
 * (owner, 2026-10-30).
 */
object MediaSubtitle {
    @JvmStatic
    fun of(artist: CharSequence?, album: CharSequence?): String? =
        listOfNotNull(artist, album).map { it.toString().trim() }.firstOrNull { it.isNotEmpty() }
}

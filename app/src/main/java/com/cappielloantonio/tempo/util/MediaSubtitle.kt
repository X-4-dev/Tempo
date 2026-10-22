package com.cappielloantonio.tempo.util

/**
 * The line under the title on the phone's own player (notification shade, lock screen): "Artist • Album".
 * Left to the phone, some joined the two with no space between them (owner, 2026-10-22).
 */
object MediaSubtitle {
    @JvmStatic
    fun of(artist: CharSequence?, album: CharSequence?): String? =
        listOfNotNull(artist, album).map { it.toString().trim() }.filter { it.isNotEmpty() }
            .joinToString(" • ").ifEmpty { null }
}

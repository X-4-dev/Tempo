package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The line under the title on the phone's own player (notification shade, lock screen): some phones
 * joined the artist and album with no space between them (owner, 2026-10-22), so the app gives the
 * line itself.
 */
class MediaSubtitleTest {
    @Test
    fun artistAndAlbumAreSeparated() = assertEquals("Collective Soul • Disciplined Breakdown", MediaSubtitle.of("Collective Soul", "Disciplined Breakdown"))

    @Test
    fun aMissingAlbumLeavesTheArtist() = assertEquals("Collective Soul", MediaSubtitle.of("Collective Soul", null))

    @Test
    fun aBlankArtistLeavesTheAlbum() = assertEquals("Disciplined Breakdown", MediaSubtitle.of(" ", "Disciplined Breakdown"))

    @Test
    fun nothingKnownIsNoLine() = assertNull(MediaSubtitle.of(null, ""))
}

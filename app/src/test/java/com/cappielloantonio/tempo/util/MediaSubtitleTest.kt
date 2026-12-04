package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The line under the title on the phone's own player (notification shade, lock screen): some phones
 * joined the artist and album with no space between them, so the app gives the
 * line itself: the artist alone.
 */
class MediaSubtitleTest {
    @Test
    fun theArtistAloneWithoutTheAlbum() = assertEquals("Collective Soul", MediaSubtitle.of("Collective Soul", "Disciplined Breakdown"))

    @Test
    fun theArtistIsTrimmed() = assertEquals("Collective Soul", MediaSubtitle.of(" Collective Soul ", "Disciplined Breakdown"))

    @Test
    fun aMissingAlbumLeavesTheArtist() = assertEquals("Collective Soul", MediaSubtitle.of("Collective Soul", null))

    @Test
    fun aBlankArtistLeavesTheAlbum() = assertEquals("Disciplined Breakdown", MediaSubtitle.of(" ", "Disciplined Breakdown"))

    @Test
    fun nothingKnownIsNoLine() = assertNull(MediaSubtitle.of(null, ""))
}

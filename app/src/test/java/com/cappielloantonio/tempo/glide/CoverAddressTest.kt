package com.cappielloantonio.tempo.glide

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The server precaches its list covers square, so album, song and playlist art asks for a square
 * cover; never without a size (the server's square resize of an original-size request is empty)
 * and never for artist photos (padded with transparent bars where the round avatars crop).
 */
@RunWith(AndroidJUnit4::class)
class CoverAddressTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    @Test
    fun aSizedSquareCoverAsksSquare() {
        val address = Uri.parse(CustomGlideRequest.createUrl("al-1", 600, true))

        assertEquals("600", address.getQueryParameter("size"))
        assertEquals("true", address.getQueryParameter("square"))
        assertEquals("al-1", address.getQueryParameter("id"))
    }

    @Test
    fun anOriginalSizeCoverDoesNotAskSquare() {
        assertNull(Uri.parse(CustomGlideRequest.createUrl("al-1", -1, true)).getQueryParameter("square"))
    }

    @Test
    fun theTwoArgumentAddressDoesNotAskSquare() {
        assertNull(Uri.parse(CustomGlideRequest.createUrl("al-1", 600)).getQueryParameter("square"))
    }

    @Test
    fun aCoverIsMarkedSquareOnTheRequestNotInItsPlainAddress() {
        // The plain address stays the one loaded before, for the fallback; the size and square
        // are added for the view (CoverArtSize.forRequest)
        val album = CustomGlideRequest.Builder.from(screens.context, "al-1", CustomGlideRequest.ResourceType.Album).build()
        val artist = CustomGlideRequest.Builder.from(screens.context, "ar-1", CustomGlideRequest.ResourceType.Artist).build()

        assertEquals(true, album.options.get(CoverArtSize.SQUARE))
        assertEquals(false, artist.options.get(CoverArtSize.SQUARE))
    }

    @Test
    fun albumSongPlaylistAndPodcastArtIsSquareArtistPhotosAndFoldersAreNot() {
        for (type in listOf(CustomGlideRequest.ResourceType.Album, CustomGlideRequest.ResourceType.Song, CustomGlideRequest.ResourceType.Playlist, CustomGlideRequest.ResourceType.Podcast)) {
            assertTrue("$type", CustomGlideRequest.isSquare(type))
        }
        for (type in listOf(CustomGlideRequest.ResourceType.Artist, CustomGlideRequest.ResourceType.Folder, CustomGlideRequest.ResourceType.Directory, CustomGlideRequest.ResourceType.Radio, CustomGlideRequest.ResourceType.Unknown)) {
            assertFalse("$type", CustomGlideRequest.isSquare(type))
        }
    }
}

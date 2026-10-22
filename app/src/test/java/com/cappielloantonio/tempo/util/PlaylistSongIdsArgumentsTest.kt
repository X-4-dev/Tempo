package com.cappielloantonio.tempo.util

import android.os.Bundle
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Songs handed to the playlist dialogs as ids, so a whole queue fits in their saved state. */
@RunWith(AndroidJUnit4::class)
class PlaylistSongIdsArgumentsTest {
    @Test
    fun songsPutAsIdsComeBackInOrder() {
        val arguments = Bundle()

        PlaylistSongIds.put(arguments, listOf(Child("a", title = "A"), Child("b"), Child("a")))

        assertEquals(listOf("a", "b", "a"), PlaylistSongIds.songs(arguments)!!.map { it.id })
    }

    @Test
    fun wholeSongsAreStillRead() {
        val arguments = Bundle()
        arguments.putParcelableArrayList(Constants.TRACKS_OBJECT, arrayListOf(Child("a", title = "A")))

        assertEquals("A", PlaylistSongIds.songs(arguments)!!.single().title)
    }

    @Test
    fun noSongsIsNull() {
        assertNull(PlaylistSongIds.songs(Bundle()))
    }

    @Test
    fun aFullGeneratorQueueStaysWellUnderTheBinderLimit() {
        val songs = (1..5_000).map { Child("0123456789abcdef0123456789$it", title = "A song title", album = "An album", artist = "An artist") }
        val arguments = Bundle()

        PlaylistSongIds.put(arguments, songs)

        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(arguments)
            assertTrue("${parcel.dataSize()} bytes", parcel.dataSize() < 512 * 1024)
        } finally {
            parcel.recycle()
        }
    }
}

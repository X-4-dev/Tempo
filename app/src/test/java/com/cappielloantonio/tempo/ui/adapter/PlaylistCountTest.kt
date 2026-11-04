package com.cappielloantonio.tempo.ui.adapter

import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A playlist row's count: "1 songs" read wrong. */
@RunWith(AndroidJUnit4::class)
class PlaylistCountTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun subtitle(songs: Int): String {
        val adapter = PlaylistHorizontalAdapter(object : ClickCallback {})
        adapter.setItems(listOf(Playlist("p").apply { name = "Mix"; songCount = songs; duration = 244 }))
        val row = screens.list(adapter).findViewHolderForAdapterPosition(0)!!.itemView
        return row.findViewById<TextView>(R.id.playlist_subtitle_text_view).text.toString()
    }

    @Test
    fun oneSongReadsInTheSingular() {
        assertEquals("1 song · 4:04", subtitle(1))
    }

    @Test
    fun severalSongsReadInThePlural() {
        assertEquals("9 songs · 4:04", subtitle(9))
    }
}

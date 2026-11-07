package com.cappielloantonio.tempo.ui.adapter

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Home's Artist mixes and Best of show the same starred artists, but a tap does different things
 * (a mix, the top songs), so an Artist mixes tile carries the Mix button's icon (2026-11-07).
 */
@RunWith(AndroidJUnit4::class)
class ArtistMixBadgeTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun badge(mix: Boolean, bestOf: Boolean): Int {
        val adapter = ArtistAdapter(object : ClickCallback {}, mix, bestOf)
        adapter.setItems(listOf(ArtistID3().apply { id = "a"; name = "Astor Piazzolla" }))
        val tile = screens.list(adapter).findViewHolderForAdapterPosition(0)!!.itemView
        return tile.findViewById<View>(R.id.artist_mix_badge).visibility
    }

    @Test
    fun anArtistMixTileShowsTheMixIcon() {
        assertEquals(View.VISIBLE, badge(mix = true, bestOf = false))
    }

    @Test
    fun bestOfAndLibraryTilesDont() {
        assertEquals(View.GONE, badge(mix = false, bestOf = true))
        assertEquals(View.GONE, badge(mix = false, bestOf = false))
    }
}

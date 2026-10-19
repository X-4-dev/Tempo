package com.cappielloantonio.tempo.ui.fragment

import android.view.LayoutInflater
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The player shows the album under the artist (owner's request 2026-10-19), above the progress
 * bar and without overlapping either, in both orientations.
 */
@RunWith(AndroidJUnit4::class)
class PlayerAlbumLineTest {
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
    fun theAlbumSitsBetweenTheArtistAndTheProgressBar() = assertOrder(411)

    @Test
    @Config(qualifiers = "land")
    fun inLandscapeToo() = assertOrder(891)

    private fun assertOrder(widthDp: Int) {
        val player = LayoutInflater.from(screens.context).inflate(R.layout.inner_fragment_player_controller_layout, null)
        val width = (widthDp * screens.context.resources.displayMetrics.density).toInt()
        player.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        player.layout(0, 0, width, 2000)

        val artist = player.findViewById<View>(R.id.player_artist_name_label)
        val album = player.findViewById<View>(R.id.player_album_name_label)
        val progress = player.findViewById<View>(R.id.exo_progress)

        assertTrue("the album has a line", album.height > 0)
        assertTrue("under the artist: artist ends ${artist.bottom}, album starts ${album.top}", album.top >= artist.bottom)
        assertTrue("above the progress bar: album ends ${album.bottom}, bar starts ${progress.top}", album.bottom <= progress.top)
        assertTrue("lined up with the artist", album.left == artist.left)
    }
}

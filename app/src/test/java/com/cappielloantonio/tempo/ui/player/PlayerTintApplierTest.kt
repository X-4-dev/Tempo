package com.cappielloantonio.tempo.ui.player

import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.ui.adapter.PlayerSongQueueAdapter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The whole player takes the cover's colours as one surface (UI refresh §4). */
@RunWith(AndroidJUnit4::class)
class PlayerTintApplierTest {
    private lateinit var screens: Screens

    // Distinct values, so a test can tell which one a view took
    private val colors = PlayerColors(
        top = 0xFF111111.toInt(), bottom = 0xFF222222.toInt(), ink = 0xFF333333.toInt(), inkSecondary = 0xFF444444.toInt(),
        track = 0xFF555555.toInt(), button = 0xFF666666.toInt(), onButton = 0xFF777777.toInt(),
    )

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun inflate(layout: Int): View = LayoutInflater.from(screens.activity().get()).inflate(layout, null)

    private fun gradient(view: View) = (view.background as GradientDrawable).colors!!.toList()

    @Test
    fun theControllerTakesTheColours() {
        val root = inflate(R.layout.inner_fragment_player_controller_layout)

        PlayerTintApplier.controller(root, colors)

        assertEquals(listOf(colors.top, colors.bottom), gradient(root))
        assertEquals(colors.ink, root.findViewById<TextView>(R.id.player_media_title_label).currentTextColor)
        assertEquals(colors.inkSecondary, root.findViewById<TextView>(R.id.player_artist_name_label).currentTextColor)
        assertEquals(colors.inkSecondary, root.findViewById<TextView>(R.id.player_media_info_line).currentTextColor)
        assertEquals(colors.inkSecondary, root.findViewById<TextView>(R.id.player_queue_label).currentTextColor)
        assertEquals(colors.ink, root.findViewById<ImageButton>(R.id.exo_next).imageTintList!!.defaultColor)
        assertEquals(colors.ink, root.findViewById<ImageButton>(R.id.player_open_queue_button).imageTintList!!.defaultColor)
        assertEquals(colors.ink, root.findViewById<View>(R.id.button_favorite).backgroundTintList!!.defaultColor)
        // Media3's play/pause icon is a filled disc with the symbol cut out: the disc takes the
        // button colour and the wash shows through the symbol. A disc of our own under it drew a
        // ring around a white disc (emulator, 2026-10-20).
        val play = root.findViewById<ImageButton>(R.id.exo_play_pause)
        assertEquals(colors.button, play.imageTintList!!.defaultColor)
        assertFalse(play.background is GradientDrawable)
    }

    @Test
    fun theQueueTakesTheColours() {
        val adapter = PlayerSongQueueAdapter(object : com.cappielloantonio.tempo.interfaces.ClickCallback {})
        adapter.setItems(listOf(Child("s1").apply { title = "So What"; artist = "Miles Davis"; duration = 545 }))
        val list = with(screens) { list(adapter) }

        PlayerTintApplier.queue(list, colors)
        val row = with(screens) { list.layOut(); list.row<PlayerSongQueueAdapter.ViewHolder>(0) }.itemView

        assertEquals(colors.ink, row.findViewById<TextView>(R.id.queue_song_title_text_view).currentTextColor)
        assertEquals(colors.inkSecondary, row.findViewById<TextView>(R.id.queue_song_subtitle_text_view).currentTextColor)
        assertEquals(colors.inkSecondary, (row.findViewById<android.widget.ImageView>(R.id.queue_song_holder_image)).imageTintList!!.defaultColor)
    }

    @Test
    fun theQueuePageIsWashedToo() {
        val root = inflate(R.layout.inner_fragment_player_queue)

        PlayerTintApplier.background(root, colors)

        assertEquals(listOf(colors.top, colors.bottom), gradient(root))
    }

    // The queue page's mini player sits at the wash's bottom end, so it takes that end and the ink
    @Test
    fun theQueuePagesMiniPlayerTakesTheColours() {
        val bar = inflate(R.layout.player_header_bottom_sheet)

        PlayerTintApplier.miniPlayer(bar, colors)

        assertEquals(colors.bottom, (bar.background as ColorDrawable).color)
        assertEquals(colors.ink, bar.findViewById<TextView>(R.id.player_header_media_title_label).currentTextColor)
        assertEquals(colors.inkSecondary, bar.findViewById<TextView>(R.id.player_header_media_artist_label).currentTextColor)
        assertEquals(colors.ink, bar.findViewById<View>(R.id.player_header_button).backgroundTintList!!.defaultColor)
        assertEquals(colors.ink, bar.findViewById<View>(R.id.player_header_next_media_button).backgroundTintList!!.defaultColor)
        val seek = bar.findViewById<android.widget.SeekBar>(R.id.player_header_seek_bar)
        assertEquals(colors.ink, seek.progressTintList!!.defaultColor)
        assertEquals(colors.track, seek.progressBackgroundTintList!!.defaultColor)
        assertEquals(colors.bottom, (seek.background as ColorDrawable).color)
    }

    // The lyrics sit in the controller's pager, over its wash: a wash of their own would show a seam
    @Test
    fun theLyricsTakeTheColours() {
        val root = inflate(R.layout.inner_fragment_player_lyrics)

        PlayerTintApplier.lyrics(root, colors)

        assertEquals(colors.ink, root.findViewById<TextView>(R.id.now_playing_song_lyrics_text_view).currentTextColor)
        assertTrue(root.background == null || (root.background as? ColorDrawable)?.alpha == 0)
    }

    @Test
    fun theBarsFollowThePlayer() {
        val window = screens.activity().get().window

        PlayerTintApplier.systemBars(window, colors, false)

        assertEquals(colors.top, window.statusBarColor)
        assertEquals(colors.bottom, window.navigationBarColor)
        assertTrue(WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars)
        // The window behind takes the wash too: in landscape the camera cutout shows it beside the
        // player, a white strip otherwise (emulator, 2026-10-20)
        assertEquals(listOf(colors.top, colors.bottom), gradient(window.decorView))

        PlayerTintApplier.systemBars(window, colors, true)

        assertFalse(WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars)
    }

    @Test
    fun theTintCrossfades() {
        val seen = mutableListOf<PlayerColors>()
        val other = colors.copy(top = 0xFF000000.toInt())

        val animator = PlayerTintApplier.animate(other, colors) { seen += it }
        animator.end()

        assertEquals(300L, animator.duration)
        assertEquals(colors, seen.last())
    }
}

package com.cappielloantonio.tempo.ui.fragment

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The player's layout after the refresh (UI refresh §4), portrait and landscape: format and speed
 * in one quiet line under the seek bar, a labelled bottom row, and every control kept.
 */
@RunWith(AndroidJUnit4::class)
class PlayerLayoutTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun player(widthDp: Int): View {
        val player = LayoutInflater.from(screens.activity().get()).inflate(R.layout.inner_fragment_player_controller_layout, null)
        val width = (widthDp * screens.context.resources.displayMetrics.density).toInt()
        player.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        player.layout(0, 0, width, 2000)
        return player
    }

    private fun texts(view: View): List<String> =
        if (view is ViewGroup) (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else listOfNotNull((view as? TextView)?.text?.toString())

    /** The view's top in the player, summed up its parents (a detached view has no window position). */
    private fun top(view: View): Int {
        var top = 0
        var current: View? = view
        while (current != null) {
            top += current.top
            current = current.parent as? View
        }
        return top
    }

    private fun bottom(view: View): Int = top(view) + view.height

    private fun checkAll(widthDp: Int) {
        val player = player(widthDp)

        // The quality sector at the top, with its speed button, is gone
        for (name in listOf("player_media_quality_sector", "player_playback_speed_button")) {
            val id = screens.context.resources.getIdentifier(name, "id", screens.context.packageName)
            assertTrue(name, id == 0 || player.findViewById<View>(id) == null)
        }

        // The meta line sits under the seek bar
        val line = player.findViewById<View>(R.id.player_media_info_line)
        assertNotNull(line)
        val seekBar = player.findViewById<View>(R.id.exo_progress)
        assertTrue("line at ${top(line)}, seek bar ends at ${bottom(seekBar)}", top(line) >= bottom(seekBar))
        // The only way to Track info and Playback speed: a full tap target, named, and never an
        // empty invisible strip when nothing is known of the format (final review M-1)
        val density = screens.context.resources.displayMetrics.density
        assertTrue("line ${line.height}px high", line.height >= 48 * density)
        assertNotNull(line.contentDescription)
        assertEquals(screens.context.getString(R.string.player_menu_track_info), (line as TextView).hint.toString())

        // The bottom row is labelled
        val labels = texts(player.findViewById(R.id.player_quick_action_view))
        for (label in listOf(R.string.player_label_timer, R.string.player_label_lyrics, R.string.player_label_queue)) {
            assertTrue("$labels", screens.context.getString(label) in labels)
        }

        // Every control stays
        for (id in listOf(R.id.exo_rew, R.id.exo_ffwd, R.id.player_skip_silence_toggle_button, R.id.exo_shuffle, R.id.exo_repeat_toggle)) {
            assertNotNull(player.findViewById<View>(id))
        }
    }

    @Test
    fun portrait() = checkAll(411)

    @Test
    @Config(qualifiers = "land")
    fun landscape() = checkAll(891)
}

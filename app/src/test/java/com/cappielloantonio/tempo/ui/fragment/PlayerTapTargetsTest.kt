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
 * The player's small controls are at least 48dp to the finger (Material's minimum touch target),
 * whatever size their icons are drawn at. Favourite was 26dp, shuffle and repeat 32dp, skip silence 24dp.
 */
@RunWith(AndroidJUnit4::class)
class PlayerTapTargetsTest {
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
    fun theSmallPlayerControlsAreAtLeast48dp() = assertTargets(411)

    @Test
    @Config(qualifiers = "land")
    fun inLandscapeToo() = assertTargets(891)

    private fun assertTargets(widthDp: Int) {
        val player = LayoutInflater.from(screens.context).inflate(R.layout.inner_fragment_player_controller_layout, null)
        val width = widthDp * screens.context.resources.displayMetrics.density
        player.measure(View.MeasureSpec.makeMeasureSpec(width.toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        player.layout(0, 0, width.toInt(), 2000)
        val min = 48 * screens.context.resources.displayMetrics.density

        val small = mapOf(
            "favourite" to R.id.button_favorite,
            "shuffle" to R.id.exo_shuffle,
            "repeat" to R.id.exo_repeat_toggle,
            "skip silence" to R.id.player_skip_silence_toggle_button,
        ).mapValues { player.findViewById<View>(it.value) }
            .filter { (_, v) -> v.width < min || v.height < min }
            .map { (name, v) -> "$name ${v.width}x${v.height}px" }

        assertTrue("under 48dp: $small", small.isEmpty())
    }
}

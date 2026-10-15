package com.cappielloantonio.tempo.ui.dialog

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The song menu (Robolectric, the layout alone): every action carries an icon, and the actions
 * come in three groups (play, library, go to), with a divider between groups.
 */
@RunWith(AndroidJUnit4::class)
class SongBottomSheetLayoutTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun options(): ViewGroup = LayoutInflater.from(screens.activity().get())
        .inflate(R.layout.bottom_sheet_song_dialog, null)
        .findViewById(R.id.option_linear_layout)

    @Test
    fun everyActionHasAnIcon() {
        val options = options()
        val bare = (0 until options.childCount).map { options.getChildAt(it) }
            .filterIsInstance<TextView>()
            .filter { it.compoundDrawablesRelative[0] == null && it.compoundDrawables[0] == null }
            .map { it.text.toString() }

        assertEquals(emptyList<String>(), bare)
    }

    @Test
    fun theActionsComeInThreeGroups() {
        val options = options()
        val dividers = (0 until options.childCount).map { options.getChildAt(it) }.count { it !is TextView }

        assertEquals(2, dividers)
    }
}

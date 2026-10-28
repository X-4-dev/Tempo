package com.cappielloantonio.tempo.ui.dialog

import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import com.google.android.material.color.MaterialColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import android.os.Looper

/**
 * What a ⋮ opens (Robolectric): a menu's visible items as rows with their icons, a divider between
 * groups, Delete in the error colour, and a row that closes the sheet and runs its action.
 */
@RunWith(AndroidJUnit4::class)
class ActionSheetTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private val chosen = mutableListOf<Int>()

    private fun open(pinned: Boolean = false) = screens.activity().get().let { activity ->
        val menu = ActionSheet.menu(activity, R.menu.playlist_row_menu)
        menu.findItem(R.id.playlist_pin).isVisible = !pinned
        menu.findItem(R.id.playlist_unpin).isVisible = pinned
        ActionSheet.show(activity, "Road trip", "12 tracks", null, menu) { chosen += it.itemId; true }
    }

    private fun rows(sheet: com.google.android.material.bottomsheet.BottomSheetDialog): List<android.view.View> {
        val items = sheet.findViewById<ViewGroup>(R.id.action_sheet_items)!!
        return (0 until items.childCount).map { items.getChildAt(it) }
    }

    @Test
    fun theHeaderNamesThePlaylist() {
        val sheet = open()

        assertEquals("Road trip", sheet.findViewById<TextView>(R.id.action_sheet_title)!!.text.toString())
        assertEquals("12 tracks", sheet.findViewById<TextView>(R.id.action_sheet_subtitle)!!.text.toString())
    }

    @Test
    fun onlyVisibleItemsShowEachWithItsIcon() {
        val labels = rows(open(pinned = true)).filterIsInstance<TextView>()

        assertEquals(listOf("Play", "Shuffle", "Add to queue", "Download", "Remove from home screen", "Rename or make public", "Delete playlist"),
            labels.map { it.text.toString() })
        assertEquals(emptyList<String>(), labels.filter { it.compoundDrawablesRelative[0] == null }.map { it.text.toString() })
    }

    @Test
    fun aDividerSeparatesEachGroup() {
        val dividers = rows(open()).count { it !is TextView }

        assertEquals(3, dividers)
    }

    @Test
    fun deleteIsDrawnInTheErrorColour() {
        val sheet = open()
        val labels = rows(sheet).filterIsInstance<TextView>()
        val error = MaterialColors.getColor(labels.first(), androidx.appcompat.R.attr.colorError)

        assertEquals(error, labels.single { it.text.toString() == "Delete playlist" }.currentTextColor)
        assertNotEquals(error, labels.single { it.text.toString() == "Play" }.currentTextColor)
    }

    @Test
    fun aRowClosesTheSheetAndRunsItsAction() {
        val sheet = open()

        rows(sheet).filterIsInstance<TextView>().single { it.text.toString() == "Shuffle" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(R.id.playlist_shuffle), chosen)
        assertFalse(sheet.isShowing)
    }
}

package com.cappielloantonio.tempo.ui.dialog

import androidx.appcompat.app.AlertDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowDialog

/**
 * The question asked before the queue is cleared (Robolectric). Clearing stops playback and
 * deletes the stored queue, and it used to happen on a tap of a line that looked like a heading.
 */
@RunWith(AndroidJUnit4::class)
class ClearQueueDialogTest {
    private lateinit var screens: Screens
    private var cleared = 0

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun open(): AlertDialog {
        ClearQueueDialog.show(screens.activity().get()) { cleared++ }
        screens.idle()
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    @Test
    fun itAsksBeforeClearingAndClearsNothingYet() {
        val dialog = open()

        assertTrue(dialog.isShowing)
        assertEquals(0, cleared)
        assertEquals(screens.context.getString(R.string.clear_queue_dialog_positive_button), dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
    }

    @Test
    fun clearClearsTheQueueOnce() {
        val dialog = open()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screens.idle()

        assertEquals(1, cleared)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun cancelLeavesTheQueueAlone() {
        val dialog = open()

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        screens.idle()

        assertEquals(0, cleared)
        assertFalse(dialog.isShowing)
    }
}

package com.cappielloantonio.tempo.ui.dialog

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.testing.ThemedActivity
import com.cappielloantonio.tempo.util.SleepTimerManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowDialog

/** The sleep timer dialog (Robolectric): what each choice sets. */
@RunWith(AndroidJUnit4::class)
class SleepTimerDialogTest {
    private lateinit var screens: Screens
    private lateinit var activity: ThemedActivity

    @Before
    fun setUp() {
        screens = Screens()
        activity = screens.activity().get()
        SleepTimerManager.getInstance().cancelTimer()
    }

    @After
    fun tearDown() {
        SleepTimerManager.getInstance().cancelTimer()
        screens.close()
    }

    // ---- Sleep timer ---------------------------------------------------------------------------

    private fun openSleepTimer(): AlertDialog {
        val dialog = SleepTimerDialog()
        dialog.show(activity.supportFragmentManager, "timer")
        screens.idle()
        return dialog.requireDialog() as AlertDialog
    }

    private fun AlertDialog.choose(position: Int) {
        listView.performItemClick(listView.adapter.getView(position, null, listView), position, position.toLong())
        screens.idle()
    }

    private fun AlertDialog.choices(): List<String> = (0 until listView.adapter.count).map { listView.adapter.getItem(it).toString() }

    @Test
    fun theTimerOffersMinutesEndOfTrackAndCustom() {
        val choices = openSleepTimer().choices()

        assertEquals(9, choices.size)
        assertEquals("15 minutes", choices[2])
        assertEquals(screens.context.getString(R.string.sleep_timer_end_of_track_label), choices[7])
        assertEquals(screens.context.getString(R.string.sleep_timer_custom), choices[8])
    }

    @Test
    fun choosingMinutesStartsThatCountdown() {
        openSleepTimer().choose(2)

        assertTrue(SleepTimerManager.getInstance().isActive)
        assertEquals("15:00", SleepTimerManager.getInstance().remainingFormatted)
    }

    @Test
    fun choosingEndOfTrackArmsIt() {
        openSleepTimer().choose(7)

        assertTrue(SleepTimerManager.getInstance().isEndOfTrack)
    }

    @Test
    fun withATimerRunningTheDialogOffersToCancelIt() {
        SleepTimerManager.getInstance().startTimer(10)
        val dialog = openSleepTimer()

        assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString().contains("10:00"))
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        screens.idle()

        assertFalse(SleepTimerManager.getInstance().isActive)
    }

    private fun customMinutes(text: String) {
        openSleepTimer().choose(8)
        val custom = ShadowDialog.getLatestDialog() as AlertDialog
        custom.findEditText().setText(text)
        custom.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screens.idle()
    }

    private fun View.findEditText(): EditText =
        this as? EditText ?: (this as ViewGroup).let { group -> (0 until group.childCount).firstNotNullOf { runCatching { group.getChildAt(it).findEditText() }.getOrNull() } }

    private fun AlertDialog.findEditText(): EditText = window!!.decorView.findEditText()

    @Test
    fun aCustomNumberOfMinutesStartsThatCountdown() {
        customMinutes(" 25 ")

        assertEquals("25:00", SleepTimerManager.getInstance().remainingFormatted)
    }

    @Test
    fun aCustomZeroOrNothingSetsNoTimer() {
        customMinutes("0")
        assertFalse(SleepTimerManager.getInstance().isActive)

        customMinutes("")
        assertFalse(SleepTimerManager.getInstance().isActive)

        customMinutes("99999999999")
        assertFalse("too long to be a number", SleepTimerManager.getInstance().isActive)
    }
}

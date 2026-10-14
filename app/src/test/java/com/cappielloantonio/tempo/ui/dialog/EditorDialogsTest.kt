package com.cappielloantonio.tempo.ui.dialog

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.repository.RadioRepository
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.testing.ThemedActivity
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.SleepTimerManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedConstruction
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.shadows.ShadowDialog

/**
 * The radio station editor and the sleep timer dialog (Robolectric): what they require, which
 * station an edit goes to, and what each sleep timer choice sets.
 */
@RunWith(AndroidJUnit4::class)
class EditorDialogsTest {
    private lateinit var screens: Screens
    private lateinit var radios: MockedConstruction<RadioRepository>
    private lateinit var activity: ThemedActivity

    @Before
    fun setUp() {
        screens = Screens()
        radios = mockConstruction(RadioRepository::class.java)
        activity = screens.activity().get()
        SleepTimerManager.getInstance().cancelTimer()
    }

    @After
    fun tearDown() {
        SleepTimerManager.getInstance().cancelTimer()
        radios.close()
        screens.close()
    }

    private fun radio() = radios.constructed().single()

    // ---- Radio station editor ------------------------------------------------------------------

    private fun station(id: String, name: String) =
        InternetRadioStation().apply { this.id = id; this.name = name; streamUrl = "https://radio.example/$id"; homePageUrl = "https://$id.example" }

    private fun openRadioEditor(editing: InternetRadioStation? = null): RadioEditorDialog {
        val dialog = RadioEditorDialog().apply {
            if (editing != null) arguments = Bundle().apply { putParcelable(Constants.INTERNET_RADIO_STATION_OBJECT, editing) }
        }
        dialog.show(activity.supportFragmentManager, "radio")
        screens.idle()
        return dialog
    }

    private fun RadioEditorDialog.field(id: Int): EditText = requireDialog().findViewById(id)

    private fun RadioEditorDialog.press(button: Int) {
        (requireDialog() as AlertDialog).getButton(button).performClick()
        screens.idle()
    }

    @Test
    fun aNewStationIsCreatedWithoutAnEmptyHomepage() {
        val dialog = openRadioEditor()
        dialog.field(R.id.internet_radio_station_name_text_view).setText(" Jazz FM ")
        dialog.field(R.id.internet_radio_station_stream_url_text_view).setText(" https://radio.example/jazz ")
        dialog.press(AlertDialog.BUTTON_POSITIVE)

        verify(radio()).createInternetRadioStation("Jazz FM", "https://radio.example/jazz", null)
    }

    @Test
    fun editingAStationFillsItInAndSavesToIt() {
        val dialog = openRadioEditor(editing = station("rs-1", "Jazz FM"))
        assertEquals("Jazz FM", dialog.field(R.id.internet_radio_station_name_text_view).text.toString())
        assertEquals("https://radio.example/rs-1", dialog.field(R.id.internet_radio_station_stream_url_text_view).text.toString())

        dialog.field(R.id.internet_radio_station_name_text_view).setText("Jazz FM 2")
        dialog.press(AlertDialog.BUTTON_POSITIVE)

        verify(radio()).updateInternetRadioStation("rs-1", "Jazz FM 2", "https://radio.example/rs-1", "https://rs-1.example")
    }

    @Test
    fun deletingAStationDeletesTheOneOpen() {
        openRadioEditor(editing = station("rs-1", "Jazz FM")).press(AlertDialog.BUTTON_NEUTRAL)

        verify(radio()).deleteInternetRadioStation("rs-1")
    }

    @Test
    fun addingAStationAfterEditingOneCreatesANewOne() {
        // The editor's view model lives as long as the activity; "Add" used to update the station
        // edited before
        openRadioEditor(editing = station("rs-1", "Jazz FM")).press(AlertDialog.BUTTON_NEGATIVE)

        val dialog = openRadioEditor()
        assertEquals("", dialog.field(R.id.internet_radio_station_name_text_view).text.toString())
        dialog.field(R.id.internet_radio_station_name_text_view).setText("Soul FM")
        dialog.field(R.id.internet_radio_station_stream_url_text_view).setText("https://radio.example/soul")
        dialog.press(AlertDialog.BUTTON_POSITIVE)

        verify(radio()).createInternetRadioStation("Soul FM", "https://radio.example/soul", null)
        verify(radio(), never()).updateInternetRadioStation(anyString(), anyString(), anyString(), any())
    }

    @Test
    fun aStationWithoutANameOrAddressStaysOpenWithTheError() {
        // The dialog's own button handling closed it after the error, dropping what was typed
        val dialog = openRadioEditor()
        dialog.field(R.id.internet_radio_station_stream_url_text_view).setText("https://radio.example/jazz")
        dialog.press(AlertDialog.BUTTON_POSITIVE)

        assertEquals("Required", dialog.field(R.id.internet_radio_station_name_text_view).error.toString())
        assertTrue(dialog.requireDialog().isShowing)
        assertEquals("https://radio.example/jazz", dialog.field(R.id.internet_radio_station_stream_url_text_view).text.toString())
        verify(radio(), never()).createInternetRadioStation(anyString(), anyString(), any())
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

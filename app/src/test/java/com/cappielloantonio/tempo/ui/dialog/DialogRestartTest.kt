package com.cappielloantonio.tempo.ui.dialog

import android.os.Bundle
import android.widget.EditText
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.testing.ThemedActivity
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.PlaylistSongIds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.android.controller.ActivityController

/**
 * Dialogs left open while the app goes to the background and comes back (code health UI-C2): their
 * one-time set-up ran in onStart, so every return ran it again. The playlist editor put the saved
 * name back over what was typed and attached another swipe handler (one swipe then removed two
 * songs); the chooser built a new list; the rating dialog asked the server for the song again and
 * added another observer.
 */
@RunWith(AndroidJUnit4::class)
class DialogRestartTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screens: Screens
    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var host: ActivityController<ThemedActivity>

    @Before
    fun setUp() {
        screens = Screens()
        server = FakeSubsonic(screens.app)
        database = FakeDatabase()
        host = screens.activity()
    }

    @After
    fun tearDown() {
        database.close()
        server.close()
        screens.close()
    }

    private fun show(dialog: androidx.fragment.app.DialogFragment) {
        dialog.show(host.get().supportFragmentManager, "dialog")
        screens.idle()
    }

    /** The app goes to the background and comes back, the dialog still open. */
    private fun backgroundAndBack() {
        host.pause().stop()
        screens.idle()
        // restart(), as the system does: a second stop and start() left the fragments stopped,
        // so their onStart never ran again and a missing once-per-view guard went unseen
        host.restart().resume()
        screens.idle()
    }

    // Y12: every way in said "Edit playlist", also for a playlist yet to be made
    @Test
    fun thePlaylistEditorIsTitledByWhatItDoes() {
        val making = PlaylistEditorDialog().apply {
            arguments = Bundle().also { com.cappielloantonio.tempo.util.PlaylistSongIds.put(it, arrayListOf(com.cappielloantonio.tempo.subsonic.models.Child(id = "s"))) }
        }
        show(making)
        val title = making.requireDialog().findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)
        assertEquals(making.getString(R.string.playlist_chooser_dialog_new), title.text.toString())
        making.dismiss()
        screens.idle()

        val editing = PlaylistEditorDialog().apply {
            arguments = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p").apply { name = "Road trip" }) }
        }
        show(editing)
        val editTitle = editing.requireDialog().findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)
        assertEquals(editing.getString(R.string.playlist_editor_dialog_title), editTitle.text.toString())
    }

    @Test
    fun thePlaylistEditorKeepsWhatWasTypedAndOneSwipeHandler() {
        val dialog = PlaylistEditorDialog().apply {
            arguments = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p").apply { name = "Road trip" }) }
        }
        show(dialog)
        val name = dialog.requireDialog().findViewById<EditText>(R.id.playlist_name_text_view)
        val songs = dialog.requireDialog().findViewById<RecyclerView>(R.id.playlist_song_recycler_view)
        assertEquals("Road trip", name.text.toString())
        name.setText("Road trip 2")

        backgroundAndBack()

        assertEquals("Road trip 2", name.text.toString())
        // ItemTouchHelper attaches itself as an item decoration
        assertEquals(1, songs.itemDecorationCount)
    }

    // COMP-2: after a rotation the dialog is a new fragment, so the once-per-view guard ran the
    // fill again and the playlist's name went back over the one typed
    @Test
    fun thePlaylistEditorKeepsTheTypedNameAndSwitchAfterARotation() {
        val dialog = PlaylistEditorDialog().apply {
            arguments = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p").apply { name = "Road trip" }) }
        }
        show(dialog)
        dialog.requireDialog().findViewById<EditText>(R.id.playlist_name_text_view).setText("Road trip 2")
        dialog.requireDialog().findViewById<android.widget.CompoundButton>(R.id.playlist_public_switch).isChecked = true

        host.recreate()
        screens.idle()

        val again = host.get().supportFragmentManager.findFragmentByTag("dialog") as PlaylistEditorDialog
        assertEquals("Road trip 2", again.requireDialog().findViewById<EditText>(R.id.playlist_name_text_view).text.toString())
        assertEquals(true, again.requireDialog().findViewById<android.widget.CompoundButton>(R.id.playlist_public_switch).isChecked)
    }

    // VM-2 / COMP-3: the restored editor set the playlist again, which replaced the edited songs
    // with a fresh load from the server
    @Test
    fun thePlaylistEditorKeepsItsEditedSongsAfterARotation() {
        val dialog = PlaylistEditorDialog().apply {
            arguments = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p").apply { name = "Road trip" }) }
        }
        show(dialog)
        val viewModel = androidx.lifecycle.ViewModelProvider(host.get())[com.cappielloantonio.tempo.viewmodel.PlaylistEditorViewModel::class.java]
        val edited = viewModel.playlistSongLiveList

        host.recreate()
        screens.idle()

        val again = androidx.lifecycle.ViewModelProvider(host.get())[com.cappielloantonio.tempo.viewmodel.PlaylistEditorViewModel::class.java]
        assertSame(viewModel, again)
        assertSame(edited, again.playlistSongLiveList)
    }

    @Test
    fun aNewPlaylistsClearedNameStaysClearedAfterARotation() {
        // The queue's suggested name came back when the user had emptied the field
        val dialog = PlaylistEditorDialog().apply {
            arguments = Bundle().also {
                PlaylistSongIds.put(it, arrayListOf(Child(id = "s")))
                it.putString(Constants.PLAYLIST_NAME_SUGGESTION, "Manual queue")
            }
        }
        show(dialog)
        val name = dialog.requireDialog().findViewById<EditText>(R.id.playlist_name_text_view)
        assertEquals("Manual queue", name.text.toString())
        name.setText("")

        host.recreate()
        screens.idle()

        val again = host.get().supportFragmentManager.findFragmentByTag("dialog") as PlaylistEditorDialog
        assertEquals("", again.requireDialog().findViewById<EditText>(R.id.playlist_name_text_view).text.toString())
    }

    // COMP-4: both Reorganize dialogs built their list again in every onStart, so a return to the
    // app left two drag handlers on it
    @Test
    fun theReorganizeDialogsKeepOneDragHandler() {
        for (dialog in listOf(HomeRearrangementDialog(), LibraryRearrangementDialog())) {
            show(dialog)
            val list = dialog.requireDialog().findViewById<RecyclerView>(R.id.home_sector_item_recycler_view)
            val adapter = list.adapter

            backgroundAndBack()

            assertEquals(1, list.itemDecorationCount)
            assertSame(adapter, list.adapter)
            dialog.dismiss()
            screens.idle()
        }
    }

    // COMP-4: Home's dialog dropped its unsaved changes on a rotation (Library's kept them)
    @Test
    fun homeReorganizeKeepsItsChangesAfterARotation() {
        show(HomeRearrangementDialog())
        val viewModel = androidx.lifecycle.ViewModelProvider(host.get())[com.cappielloantonio.tempo.viewmodel.HomeRearrangementViewModel::class.java]
        val sectors = viewModel.homeSectorList
        sectors[0].isVisible = false
        viewModel.orderSectorLiveListAfterSwap(sectors.toMutableList().apply { reverse() })
        val order = viewModel.homeSectorList.map { it.id }

        host.recreate()
        screens.idle()

        val again = host.get().supportFragmentManager.findFragmentByTag("dialog") as HomeRearrangementDialog
        @Suppress("UNCHECKED_CAST")
        val shown = (again.requireDialog().findViewById<RecyclerView>(R.id.home_sector_item_recycler_view).adapter
                as com.cappielloantonio.tempo.ui.adapter.HomeSectorHorizontalAdapter).items
        assertEquals(order, shown.map { it.id })
        assertEquals(false, shown.last().isVisible)
    }

    @Test
    fun thePlaylistChooserKeepsItsList() {
        val dialog = PlaylistChooserDialog().apply {
            arguments = Bundle().also { PlaylistSongIds.put(it, listOf(Child(id = "s1"))) }
        }
        show(dialog)
        val list = dialog.requireView().findViewById<RecyclerView>(R.id.playlist_dialog_recycler_view)
        val adapter = list.adapter

        backgroundAndBack()

        assertSame(adapter, list.adapter)
    }

    @Test
    fun theRatingDialogAsksForTheSongOnce() {
        val dialog = RatingDialog().apply {
            arguments = Bundle().apply { putParcelable(Constants.TRACK_OBJECT, Child(id = "s1")) }
        }
        show(dialog)
        assertEquals(1, server.count("getSong"))

        backgroundAndBack()

        assertEquals(1, server.count("getSong"))
    }
}

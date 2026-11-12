package com.cappielloantonio.tempo.ui.dialog

import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.testing.ThemedActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.android.controller.ActivityController

/**
 * The chooser's *New playlist* with a description (plan 5, board 8): Describe's words and Ask's name
 * become the suggested name, with a note under *Public* saying so.
 */
@RunWith(AndroidJUnit4::class)
class PlaylistChooserDialogTest {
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

    private val songs = listOf("s1", "s2", "s3").map { Child(id = it).apply { title = it } }

    /** Taps *New playlist* on the open chooser; the editor it opens. */
    private fun newPlaylist(): PlaylistEditorDialog {
        screens.idle()
        val manager = host.get().supportFragmentManager
        val chooser = manager.fragments.filterIsInstance<PlaylistChooserDialog>().single()
        chooser.requireView().findViewById<View>(R.id.playlist_chooser_dialog_create_button).performClick()
        screens.idle()
        return manager.fragments.filterIsInstance<PlaylistEditorDialog>().single()
    }

    @Test
    fun newPlaylistCarriesTheDescription() {
        PlaylistChooserDialog.open(host.get().supportFragmentManager, songs, null, "Drive")
        val editor = newPlaylist()
        val dialog = editor.requireDialog()
        assertEquals("Drive", dialog.findViewById<EditText>(R.id.playlist_name_text_view).text.toString())
        val note = dialog.findViewById<TextView>(R.id.playlist_from_description_note)
        assertEquals(View.VISIBLE, note.visibility)
        assertEquals("3 songs. The name is your description; change it if you like.", note.text.toString())
    }

    @Test
    fun theOldOverloadsSuggestNothing() {
        PlaylistChooserDialog.open(host.get().supportFragmentManager, songs)
        val editor = newPlaylist()
        val dialog = editor.requireDialog()
        assertEquals("", dialog.findViewById<EditText>(R.id.playlist_name_text_view).text.toString())
        assertEquals(View.GONE, dialog.findViewById<TextView>(R.id.playlist_from_description_note).visibility)
    }
}

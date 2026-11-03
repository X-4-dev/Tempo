package com.cappielloantonio.tempo.ui.dialog

import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.MainScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A playlist row's Delete asks first (owner's rule), and the question is a dialog fragment: as a
 * plain dialog a rotation took it away, and the answer with it.
 */
@RunWith(AndroidJUnit4::class)
class DeletePlaylistDialogTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun ask() {
        DeletePlaylistDialog.show(screen.activity.supportFragmentManager, Playlist("pl-1").apply { name = "Road trip" })
        screen.idle()
    }

    private fun asking(): AlertDialog =
        screen.activity.supportFragmentManager.fragments.filterIsInstance<DeletePlaylistDialog>().single().requireDialog() as AlertDialog

    @Test
    fun itNamesThePlaylistAndDeletesNothingUntilAnswered() {
        ask()

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(context.getString(R.string.playlist_delete_confirm, "Road trip"),
            asking().findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString())
        assertEquals(0, screen.server.count("deletePlaylist"))
    }

    @Test
    fun deleteDeletesIt() {
        ask()

        asking().getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        screen.idle()

        assertEquals("pl-1", screen.server.only("deletePlaylist").arg<String>(0))
    }

    @Test
    fun cancelKeepsIt() {
        ask()

        asking().getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        screen.idle()

        assertEquals(0, screen.server.count("deletePlaylist"))
    }

    @Test
    fun theQuestionIsStillThereAfterARotation() {
        ask()

        screen.recreate()

        assertTrue(asking().isShowing)
        asking().getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        screen.idle()
        assertEquals("pl-1", screen.server.only("deletePlaylist").arg<String>(0))
    }
}

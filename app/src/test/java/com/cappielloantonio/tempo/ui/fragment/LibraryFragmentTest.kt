package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The Library tab's way into the artist browser (UI refresh §3a), where Music folders was. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LibraryFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    /** Three album artists with five albums between them. */
    private fun synced() = library.seed {
        listOf("Kenny Dorham" to 3, "Miles Davis" to 1, "Art Blakey" to 1).forEach { (name, albums) ->
            val id = name.lowercase().replace(' ', '-')
            artist(ArtistRow(id = id, name = name, sortName = name.lowercase(), albumCount = albums))
            (1..albums).forEach { album(AlbumRow(id = "$id-$it", name = "$name $it", albumArtistId = id)) }
        }
    }

    private fun open() {
        screen.launch()
        screen.open(R.id.libraryFragment)
        library.idle()
        screen.idle()
    }

    private fun view(id: Int): View = screen.page.requireView().findViewById(id)

    private fun arguments() = screen.activity.navController.currentBackStackEntry!!.arguments!!

    @Test
    fun theCardCountsTheLibrary() {
        synced()
        open()

        assertEquals(View.VISIBLE, view(R.id.library_music_folder_sector).visibility)
        assertEquals("3 artists · 5 albums", (view(R.id.library_artists_caption) as TextView).text.toString())
    }

    @Test
    fun theCardOpensTheArtists() {
        synced()
        open()

        view(R.id.library_artists_card).performClick()
        screen.idle()

        assertEquals(R.id.artistIndexFragment, screen.destination)
    }

    @Test
    fun aLetterOpensTheArtistsAtIt() {
        synced()
        open()
        val letters = view(R.id.library_letters_row) as ViewGroup

        (0 until letters.childCount).map { letters.getChildAt(it) as TextView }.single { it.text == "K" }.performClick()
        screen.idle()

        assertEquals(R.id.artistIndexFragment, screen.destination)
        assertEquals("K", arguments().getString(Constants.ARTIST_INDEX_LETTER))
    }

    @Test
    fun everyLetterIsOffered() {
        synced()
        open()
        val letters = view(R.id.library_letters_row) as ViewGroup

        assertEquals(listOf("#") + ('A'..'W').map { "$it" } + "X-Z", (0 until letters.childCount).map { (letters.getChildAt(it) as TextView).text.toString() })
    }

    @Test
    fun theFilterOpensTheArtistsReadyToType() {
        synced()
        open()

        view(R.id.library_filter_button).performClick()
        screen.idle()

        assertEquals(R.id.artistIndexFragment, screen.destination)
        assertTrue(arguments().getBoolean(Constants.ARTIST_INDEX_FOCUS_FILTER))
    }

    @Test
    fun theHiddenSectionStaysHidden() {
        synced()
        screen.store.edit().putBoolean("music_directory_section_visibility", false).apply()
        open()

        assertEquals(View.GONE, view(R.id.library_music_folder_sector).visibility)
    }

    @Test
    fun anEmptyLibraryHasNoCard() {
        open()

        assertEquals(View.GONE, view(R.id.library_music_folder_sector).visibility)
    }
}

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
 * The album, artist and downloaded menus (Robolectric, the layouts alone), as the song menu
 * already is (SongBottomSheetLayoutTest): every action has an icon, and dividers split the groups.
 */
@RunWith(AndroidJUnit4::class)
class MenuSheetsLayoutTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun options(layout: Int): ViewGroup = LayoutInflater.from(screens.activity().get())
        .inflate(layout, null)
        .findViewById(R.id.option_linear_layout)

    private fun bare(layout: Int): List<String> {
        val options = options(layout)
        return (0 until options.childCount).map { options.getChildAt(it) }
            .filterIsInstance<TextView>()
            .filter { it.compoundDrawablesRelative[0] == null && it.compoundDrawables[0] == null }
            .map { it.text.toString() }
    }

    private fun dividers(layout: Int): Int {
        val options = options(layout)
        return (0 until options.childCount).map { options.getChildAt(it) }.count { it !is TextView }
    }

    @Test
    fun everyAlbumActionHasAnIcon() = assertEquals(emptyList<String>(), bare(R.layout.bottom_sheet_album_dialog))

    @Test
    fun everyArtistActionHasAnIcon() = assertEquals(emptyList<String>(), bare(R.layout.bottom_sheet_artist_dialog))

    @Test
    fun everyDownloadedActionHasAnIcon() = assertEquals(emptyList<String>(), bare(R.layout.bottom_sheet_downloaded_dialog))

    // play / library (download all, add to playlist, remove all, share) / go to artist
    @Test
    fun theAlbumActionsComeInThreeGroups() = assertEquals(2, dividers(R.layout.bottom_sheet_album_dialog))

    // play / add to playlist
    @Test
    fun theArtistActionsComeInTwoGroups() = assertEquals(1, dividers(R.layout.bottom_sheet_artist_dialog))

    // play / remove all
    @Test
    fun theDownloadedActionsComeInTwoGroups() = assertEquals(1, dividers(R.layout.bottom_sheet_downloaded_dialog))

    @Test
    fun shareSitsWithTheLibraryActionsBeforeGoToArtist() {
        val options = options(R.layout.bottom_sheet_album_dialog)
        val ids = (0 until options.childCount).map { options.getChildAt(it).id }

        assertEquals(ids.indexOf(R.id.go_to_artist_text_view) - 2, ids.indexOf(R.id.share_text_view))
    }
}

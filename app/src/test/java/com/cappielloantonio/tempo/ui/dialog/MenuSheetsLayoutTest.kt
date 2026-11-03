package com.cappielloantonio.tempo.ui.dialog

import android.view.Menu
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.Screens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The song, album, artist and downloaded sheets' menus (their rows since UI-B3): every action has an
 * icon, the groups (a divider between each) are the ones the sheets had, and Delete-like rows are in
 * the danger group. They checked the sheets' layouts before the rows moved to menu resources.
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

    private fun menu(res: Int): Menu = ActionSheet.menu(screens.activity().get(), res)

    private fun items(res: Int) = menu(res).let { menu -> (0 until menu.size()).map { menu.getItem(it) } }

    private fun bare(res: Int) = items(res).filter { it.icon == null }.map { it.title.toString() }

    private fun groups(res: Int) = items(res).map { it.groupId }.distinct().size

    @Test
    fun everySongActionHasAnIcon() = assertEquals(emptyList<String>(), bare(R.menu.sheet_song))

    @Test
    fun everyAlbumActionHasAnIcon() = assertEquals(emptyList<String>(), bare(R.menu.sheet_album))

    @Test
    fun everyArtistActionHasAnIcon() = assertEquals(emptyList<String>(), bare(R.menu.sheet_artist))

    @Test
    fun everyDownloadedActionHasAnIcon() = assertEquals(emptyList<String>(), bare(R.menu.sheet_downloaded))

    // play / keep (rate, download, remove, add to playlist, remove from playlist, share) / go to album, artist
    @Test
    fun theSongActionsComeInThreeGroups() = assertEquals(3, groups(R.menu.sheet_song))

    // play / library (download all, add to playlist, remove all, share) / go to artist
    @Test
    fun theAlbumActionsComeInThreeGroups() = assertEquals(3, groups(R.menu.sheet_album))

    // play / add to playlist
    @Test
    fun theArtistActionsComeInTwoGroups() = assertEquals(2, groups(R.menu.sheet_artist))

    // play / remove all
    @Test
    fun theDownloadedActionsComeInTwoGroups() = assertEquals(2, groups(R.menu.sheet_downloaded))

    @Test
    fun shareSitsWithTheLibraryActionsBeforeGoToArtist() {
        val ids = items(R.menu.sheet_album).map { it.itemId }

        assertEquals(ids.indexOf(R.id.sheet_go_to_artist) - 1, ids.indexOf(R.id.sheet_share))
    }

    @Test
    fun theDownloadsSheetsRemoveAndTheShareSheetsDeleteAreInTheDangerGroup() {
        assertEquals(R.id.sheet_group_danger, menu(R.menu.sheet_downloaded).findItem(R.id.sheet_remove_download).groupId)
        assertEquals(R.id.sheet_group_danger, menu(R.menu.sheet_share).findItem(R.id.sheet_delete_share).groupId)
    }
}

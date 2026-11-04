package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import androidx.appcompat.widget.Toolbar
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.dialog.PlaylistEditorDialog
import com.cappielloantonio.tempo.util.Constants
import com.google.gson.JsonParser
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executor

/** Smart playlists' rules open from the places a playlist can be held or opened (spec §2). */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalOkHttpApi::class)
class SmartPlaylistEntryPointsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private val fake = FakeNavidrome()
    private val tango = JsonParser.parseString("""{"all":[{"is":{"genre":"Tango"}}]}""").asJsonObject

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        val api = fake.nativeApi()
        val direct = Executor { it.run() }
        SmartPlaylistRepository.install(SmartPlaylistRepository({ api }, direct, direct, { 0L }))
        fake.playlists += fake.playlist("s1", "Tango", rules = tango)
        fake.playlists += fake.playlist("s2", "Jazz", rules = tango, owner = "admin", public = true)
        fake.playlists += fake.playlist("o1", "Road trip", rules = null)
    }

    @After
    fun tearDown() {
        fake.close()
        screen.close()
    }

    /** A playlist as Home's pinned row has it: from the database, so without readonly or validUntil. */
    private fun held(id: String) = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist(id).apply { name = id }) }

    private fun musicTab() = screen.page<HomeFragment>().childFragmentManager.fragments.filterIsInstance<HomeTabMusicFragment>().single()

    private fun editorShown() = screen.activity.supportFragmentManager.fragments.any { it is PlaylistEditorDialog }

    /** The ⋮ sheet an ordinary playlist opens (ActionSheet), headed by its name. */
    private fun actionSheetFor(name: String): Boolean {
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as? com.google.android.material.bottomsheet.BottomSheetDialog ?: return false
        return dialog.isShowing && dialog.findViewById<android.widget.TextView>(R.id.action_sheet_title)?.text?.toString() == name
    }

    private fun rulesItem(): android.view.MenuItem? {
        val toolbar = screen.page.requireView().findViewById<Toolbar>(R.id.anim_toolbar)
        return toolbar.menu.findItem(R.id.action_smart_rules)
    }

    private fun openPage(id: String) {
        screen.launch()
        screen.open(R.id.playlistPageFragment, held(id))
        screen.idle()
    }

    @Test
    fun longPressOnASmartPlaylistOnHomeOpensItsBuilder() {
        screen.launch()

        musicTab().clicks().onPlaylistLongClick(held("s1"))
        screen.idle()

        assertFalse(editorShown())
        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertEquals("s1", screen.activity.navController.currentBackStackEntry!!.arguments!!.getString(Constants.SMART_PLAYLIST_ID))
    }

    @Test
    fun longPressOnAnOrdinaryPlaylistOpensItsActionSheet() {
        screen.launch()

        musicTab().clicks().onPlaylistLongClick(held("o1"))
        screen.idle()

        assertFalse(editorShown())
        assertTrue(actionSheetFor("o1"))
        assertEquals(R.id.homeFragment, screen.destination)
    }

    @Test
    fun longPressOnLibraryAndTheCatalogueRoutesTheSameWay() {
        screen.launch()
        screen.open(R.id.libraryFragment)
        screen.idle()
        screen.page<LibraryFragment>().onPlaylistLongClick(held("s1"))
        screen.idle()
        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)

        screen.open(R.id.playlistCatalogueFragment, Bundle().apply { putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL) })
        screen.idle()
        screen.page<PlaylistCatalogueFragment>().onPlaylistLongClick(held("o1"))
        screen.idle()
        assertTrue(actionSheetFor("o1"))
    }

    @Test
    fun thePlaylistPageOfAnOwnSmartPlaylistOffersOnlyItsRulesViewOnly() {
        openPage("s1")

        val item = rulesItem()!!
        assertTrue(item.isVisible)
        assertEquals("View rules", item.title.toString())
    }

    @Test
    fun thePlaylistPageOfAnotherUsersSmartPlaylistOffersViewRules() {
        openPage("s2")

        assertEquals("View rules", rulesItem()!!.title.toString())
    }

    @Test
    fun anOrdinaryPlaylistPageHasNoRulesItem() {
        openPage("o1")

        assertFalse(rulesItem()!!.isVisible)
    }
}

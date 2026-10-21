package com.cappielloantonio.tempo.ui.fragment

import android.app.Application
import android.view.View
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiTest
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.viewmodel.LibraryRearrangementViewModel
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowPopupMenu
import java.util.concurrent.Executor

/** The Smart playlists section on Library, the full list, and their ⋮ menu (spec §1–2; mockup builder.html panels 1–2). */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalOkHttpApi::class)
class SmartPlaylistsSectionTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private val fake = FakeNavidrome()

    private fun rules(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    private val tango = rules(
        """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}},{"is":{"genre":"Milonga"}}]},
        {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random"}"""
    )

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        val api = NativeApi(
            client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane()),
            baseUrl = { fake.baseUrl },
            credentials = { Credentials("test", "test") },
            tokens = NativeApiTest.MemoryTokens(),
            subsonicParams = { emptyMap() },
            serverVersion = { "dev" },
        )
        val direct = Executor { it.run() }
        SmartPlaylistRepository.install(SmartPlaylistRepository({ api }, direct, direct, { 0L }, { }))
    }

    @After
    fun tearDown() {
        fake.close()
        screen.close()
    }

    private fun openLibrary() {
        screen.launch()
        screen.open(R.id.libraryFragment)
        screen.idle()
    }

    private fun <V : View> view(id: Int): V = screen.page.requireView().findViewById(id)

    private fun rows(list: Int = R.id.smart_playlist_recycler_view) = view<RecyclerView>(list)

    private fun row(index: Int, list: Int = R.id.smart_playlist_recycler_view): View {
        val recycler = rows(list)
        recycler.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST))
        recycler.layout(0, 0, 1080, 4000)
        return recycler.findViewHolderForAdapterPosition(index)!!.itemView
    }

    private fun text(row: View, id: Int) = row.findViewById<TextView>(id).text.toString()

    private fun menuOf(index: Int): PopupMenu {
        row(index).findViewById<View>(R.id.smart_playlist_more).performClick()
        screen.idle()
        return ShadowPopupMenu.getLatestPopupMenu()
    }

    private fun shownItems(menu: PopupMenu) = (0 until menu.menu.size()).map { menu.menu.getItem(it) }.filter { it.isVisible }.map { it.title.toString() }

    private fun pick(menu: PopupMenu, id: Int) {
        shadowOf(menu).onMenuItemClickListener.onMenuItemClick(menu.menu.findItem(id))
        screen.idle()
    }

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    @Test
    fun theSectionListsSmartPlaylistsWithTheirSummaries() {
        fake.playlists += fake.playlist("p1", "Tango 1941–1973", rules = tango)
        openLibrary()

        val first = row(0)
        assertEquals("Tango 1941–1973", text(first, R.id.smart_playlist_name))
        assertEquals("Genre · Year · 2 exclusions", text(first, R.id.smart_playlist_summary))
    }

    @Test
    fun anotherUsersPlaylistSaysWhose() {
        fake.playlists += fake.playlist("p1", "Jazz 50s", rules = rules("""{"all":[{"is":{"genre":"Jazz"}}]}"""), owner = "admin", public = true)
        openLibrary()

        assertEquals("Genre · by admin · view only", text(row(0), R.id.smart_playlist_summary))
    }

    @Test
    fun plusOpensAnEmptyBuilder() {
        openLibrary()

        view<View>(R.id.smart_playlist_add).performClick()
        screen.idle()

        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertNull(screen.activity.navController.currentBackStackEntry!!.arguments?.getString(Constants.SMART_PLAYLIST_ID))
    }

    @Test
    fun seeAllOpensTheFullListWithTheNewButton() {
        fake.playlists += fake.playlist("p1", "Tango", rules = tango)
        fake.playlists += fake.playlist("p2", "Loved", rules = rules("""{"all":[{"is":{"loved":true}}]}"""))
        openLibrary()

        view<View>(R.id.smart_playlist_see_all).performClick()
        screen.idle()

        assertEquals(R.id.smartPlaylistsFragment, screen.destination)
        assertEquals(2, rows(R.id.smart_playlists_recycler_view).adapter!!.itemCount)
        view<View>(R.id.smart_playlists_new).performClick()
        screen.idle()
        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
    }

    @Test
    fun theMenuOffersWhatTheAccessAllows() {
        fake.playlists += fake.playlist("p1", "A mine", rules = tango)
        fake.playlists += fake.playlist("p2", "B mine, odd rules", rules = rules("""{"any":[{"is":{"genre":"Tango"}}]}"""))
        fake.playlists += fake.playlist("p3", "C theirs", rules = tango, owner = "admin", public = true)
        openLibrary()

        assertEquals(listOf("Play", "Shuffle", "Edit rules", "Rename", "Delete"), shownItems(menuOf(0)))
        assertEquals(listOf("Play", "Shuffle", "View rules", "Rename", "Delete"), shownItems(menuOf(1)))
        assertEquals(listOf("Play", "Shuffle", "View rules"), shownItems(menuOf(2)))
    }

    @Test
    fun deleteAsksFirstThenDeletes() {
        fake.playlists += fake.playlist("p1", "Tango", rules = tango)
        openLibrary()

        pick(menuOf(0), R.id.smart_delete)
        assertEquals(0, fake.requests("/api/playlist/p1").size)

        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()
        assertEquals("DELETE", fake.requests("/api/playlist/p1").single().method)
    }

    @Test
    fun renameSendsOnlyTheName() {
        fake.playlists += fake.playlist("p1", "Tango", rules = tango)
        openLibrary()

        pick(menuOf(0), R.id.smart_rename)
        dialog().findViewById<EditText>(R.id.chip_input)!!.setText("New")
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        val put = fake.requests("/api/playlist/p1").single { it.method == "PUT" }
        assertEquals(rules("""{"name":"New"}"""), JsonParser.parseString(put.body.clone().readUtf8()))
    }

    @Test
    fun aFailedLoadSaysSoAndThePageStillWorks() {
        fake.rejectTokens = true
        openLibrary()

        assertEquals("Couldn't load smart playlists", view<TextView>(R.id.smart_playlist_message).text.toString())
        assertEquals(View.VISIBLE, view<View>(R.id.smart_playlist_message).visibility)
        // The rest of Library is still there, Playlists included
        assertTrue(view<View>(R.id.library_playlist_sector).parent != null)
    }

    @Test
    fun aFreshInstallPutsTheSectionAbovePlaylists() {
        val ids = LibraryRearrangementViewModel.arrangement(ApplicationProvider.getApplicationContext<Application>()).map { it.id }

        assertEquals(ids.indexOf(Constants.LIBRARY_SECTOR_PLAYLISTS) - 1, ids.indexOf(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS))
    }

    @Test
    fun aSavedArrangementGetsTheSectionAtTheEnd() {
        Preferences.setLibrarySectorList(saved(smartShown = null))

        val ids = LibraryRearrangementViewModel.arrangement(ApplicationProvider.getApplicationContext<Application>()).map { it.id }

        assertEquals(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS, ids.last())
    }

    @Test
    fun aHiddenSectionAsksTheServerNothing() {
        // Playlists hidden too: it asks for the smart ids, to leave smart playlists out of its own list
        Preferences.setLibrarySectorList(saved(smartShown = false, playlistsShown = false))
        openLibrary()

        assertEquals(0, fake.requests("/api/playlist").size)
    }

    /** The five sections saved before smart playlists existed, plus the smart one when [smartShown] isn't null. */
    private fun saved(smartShown: Boolean?, playlistsShown: Boolean = true): List<HomeSector> {
        val sectors = mutableListOf(
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", true, 2),
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS, "Artists", true, 3),
            HomeSector(Constants.LIBRARY_SECTOR_GENRES, "Genres", true, 4),
            HomeSector(Constants.LIBRARY_SECTOR_PLAYLISTS, "Playlists", playlistsShown, 5),
        )
        if (smartShown != null) sectors += HomeSector(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS, "Smart playlists", smartShown, 6)
        return sectors
    }
}

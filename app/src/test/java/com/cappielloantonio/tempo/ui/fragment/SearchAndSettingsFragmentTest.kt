package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.RecentSearch
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SearchResult3
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Preferences
import com.google.android.material.search.SearchView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.ShadowDialog
import androidx.appcompat.app.AlertDialog
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import com.google.android.material.appbar.MaterialToolbar
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary

/**
 * The search page and Settings' Log out in the running app (Robolectric, MainActivity).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE) // the Local library section opens the library
class SearchAndSettingsFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
    }

    @After
    fun tearDown() {
        searchLibrary?.close()
        screen.close()
    }

    private fun view(id: Int): View = screen.activity.findViewById(id)

    private fun text(id: Int) = (view(id) as TextView).text.toString()

    // ---- Search --------------------------------------------------------------------------------

    private var searchLibrary: InMemoryLibrary? = null

    /** The search page over a synced library: Kind of Blue (with Blue in Green) and Nina Simone. */
    private fun openSearch() {
        screen.launch()
        searchLibrary = InMemoryLibrary().also { library ->
            library.seed {
                artist(com.cappielloantonio.tempo.library.db.ArtistRow(id = "ar-1", name = "Nina Simone", sortName = "nina simone"))
                album(AlbumRow(id = "al-1", name = "Kind of Blue", sortName = "kind of blue"))
                song(com.cappielloantonio.tempo.library.db.SongRow(id = "s1", albumId = "al-1", title = "Blue in Green", sortTitle = "blue in green", duration = 300))
            }
        }
        screen.open(R.id.searchFragment)
    }

    private fun searchFor(query: String) {
        val field = (view(R.id.search_view) as SearchView).editText
        field.setText(query)
        field.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        screen.idle()
    }

    @Test
    fun aSearchShowsTheLocalResults() {
        openSearch()
        searchFor("blue")

        assertEquals(View.GONE, view(R.id.search_status_text_view).visibility)
        assertEquals(View.GONE, view(R.id.search_artist_sector).visibility)
        assertEquals(View.VISIBLE, view(R.id.search_album_sector).visibility)
        assertEquals(View.VISIBLE, view(R.id.search_song_sector).visibility)
        assertEquals(0, screen.server.count("search3"))
    }

    @Test
    fun aSearchWithoutResultsSaysSo() {
        openSearch()
        searchFor("zzzz")

        assertEquals("No results for “zzzz”", text(R.id.search_status_text_view))
        assertEquals(View.GONE, view(R.id.search_song_sector).visibility)
    }

    @Test
    fun aFailedSearchSaysSo() {
        openSearch()
        searchLibrary!!.db.openHelper.writableDatabase.execSQL("DROP TABLE artist_fts")
        searchFor("blue")

        assertEquals(screen.activity.getString(R.string.search_status_failed), text(R.id.search_status_text_view))
    }

    @Test
    fun aQueryTooShortIsntSearchedAndSaysWhy() {
        openSearch()
        searchFor("ab")

        assertEquals(View.GONE, view(R.id.search_album_sector).visibility)
        assertEquals(screen.activity.getString(R.string.search_info_minimum_characters), ShadowToast.getTextOfLatestToast())
    }

    private fun suggestions(): List<String> {
        val container = view(R.id.search_view_suggestion_container) as ViewGroup
        return (0 until container.childCount).map { container.getChildAt(it).findViewById<TextView>(R.id.search_suggestion_title).text.toString() }
    }

    @Test
    fun recentSearchesAreSuggestedNewestFirst() {
        screen.database.db.recentSearchDao().insert(RecentSearch("bach", 1_000))
        screen.database.db.recentSearchDao().insert(RecentSearch("zappa", 2_000))
        openSearch()

        assertEquals(listOf("zappa", "bach"), suggestions())
    }

    @Test
    fun aSearchIsRememberedAndTappingASuggestionSearchesAgain() {
        openSearch()
        searchFor("nina simone")
        com.cappielloantonio.tempo.database.DatabaseWorker.read({ null }, null)
        assertEquals(listOf("nina simone"), screen.database.db.recentSearchDao().recent)
        assertEquals(View.VISIBLE, view(R.id.search_artist_sector).visibility)

        // Gone from the library: the second search finds nothing, which shows it ran
        searchLibrary!!.db.openHelper.writableDatabase.execSQL("DELETE FROM artist")
        (view(R.id.search_view) as SearchView).editText.setText("")
        screen.idle()
        (view(R.id.search_view_suggestion_container) as ViewGroup).getChildAt(0).performClick()
        screen.idle()

        assertEquals("No results for “nina simone”", text(R.id.search_status_text_view))
    }

    // ---- Settings: reaching it -----------------------------------------------------------------

    @Test
    fun settingsIsAToolbarButtonThatOpensSettings() {
        screen.launch()
        screen.idle()

        // An overflow item has no view of its own; only an action button does
        val button = screen.activity.findViewById<View>(R.id.action_settings)
        assertTrue("settings is a visible toolbar button", button != null && button.isShown)

        button.performClick()
        screen.idle()

        assertEquals(R.id.settingsFragment, screen.destination)
    }

    // ---- Settings: topics ----------------------------------------------------------------------

    private fun toolbarTitle(page: PreferenceFragmentCompat) =
        page.requireView().findViewById<MaterialToolbar>(R.id.settings_toolbar).title.toString()

    @Test
    fun settingsOpensOnAListOfTopics() {
        screen.launch()
        screen.open(R.id.settingsFragment)
        val settings = screen.page<PreferenceFragmentCompat>()

        val root = settings.preferenceScreen
        val topics = (0 until root.preferenceCount).map { root.getPreference(it) }
        assertEquals(
            listOf("settings_server", "settings_library", "settings_appearance", "settings_playback",
                "settings_streaming", "settings_downloads", "settings_storage", "settings_about"),
            topics.map { it.key }
        )
        assertTrue("every topic opens a screen", topics.all { it is PreferenceScreen })
        assertEquals("Settings", toolbarTitle(settings))
        assertEquals("test on music.example", topics[0].summary.toString())
    }

    @Test
    fun aTopicOpensOnItsOwnPageAndBackReturnsToTheList() {
        screen.launch()
        screen.open(R.id.settingsFragment)
        val list = screen.page<PreferenceFragmentCompat>()

        list.findPreference<PreferenceScreen>("settings_playback")!!.performClick()
        screen.idle()

        val playback = screen.page<PreferenceFragmentCompat>()
        assertTrue(playback !== list)
        assertEquals(R.id.settingsFragment, screen.destination)
        assertEquals("settings_playback", playback.preferenceScreen.key)
        assertEquals("Playback", toolbarTitle(playback))
        assertTrue(playback.findPreference<Preference>("replay_gain_mode") != null)
        assertNull("Tempo has no equalizer row", playback.findPreference<Preference>("equalizer"))
        assertNull("rows of other topics aren't on it", playback.findPreference<Preference>("logout"))

        screen.activity.navController.navigateUp()
        screen.idle()
        assertEquals("settings_root", screen.page<PreferenceFragmentCompat>().preferenceScreen.key)
    }

    @Test
    fun theQueueCapIsOnThePlaybackPage() {
        screen.launch()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor("settings_playback"))
        val cap = screen.page<PreferenceFragmentCompat>().findPreference<ListPreference>("queue_cap")

        assertTrue(cap != null)
        assertEquals("10", cap!!.value)
        assertEquals(listOf("2", "3", "5", "10", "15", "20", "30"), cap.entryValues.map { it.toString() })
        assertEquals(listOf("2", "3", "5", "10", "15", "20", "30"), cap.entries.map { it.toString() })
    }

    @Test
    fun coverCornersSetsRoundingAndSizeTogether() {
        screen.launch()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor("settings_appearance"))
        val corners = screen.page<PreferenceFragmentCompat>().findPreference<ListPreference>("cover_corners")!!

        assertTrue(corners.callChangeListener("18"))
        corners.value = "18"
        assertTrue(Preferences.isCornerRoundingEnabled())
        assertEquals(18, Preferences.getRoundedCornerSize())
        assertEquals("Large. Applies after a restart.", corners.summary.toString())

        assertTrue(corners.callChangeListener("off"))
        corners.value = "off"
        assertTrue(!Preferences.isCornerRoundingEnabled())
        assertEquals("Square. Applies after a restart.", corners.summary.toString())
    }

    @Test
    fun rowsShowTheirCurrentValue() {
        screen.launch()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor("settings_playback"))
        val playback = screen.page<PreferenceFragmentCompat>()

        assertTrue(playback.findPreference<ListPreference>("precache_tracks_count")!!.summary.toString().startsWith("Disabled. "))
        assertTrue(playback.findPreference<ListPreference>("buffering_strategy")!!.summary.toString().startsWith("Moderate. "))
        assertTrue(playback.findPreference<ListPreference>("replay_gain_mode")!!.summary.toString().startsWith("Disabled. "))
        assertTrue(playback.findPreference<Preference>("min_star_rating")!!.summary.toString().startsWith("Off. "))

        screen.activity.navController.navigateUp()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor(SettingsFragment.SCREEN_SERVER))
        val timeout = screen.page<PreferenceFragmentCompat>().findPreference<Preference>("network_ping_timeout_base")!!
        assertTrue(timeout.summary.toString().startsWith("2 s "))
    }

    // ---- Settings: Log out ---------------------------------------------------------------------

    @Test
    fun loggingOutReturnsToLoginAndForgetsTheSession() {
        screen.launch()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor(SettingsFragment.SCREEN_SERVER))

        val settings = screen.page<PreferenceFragmentCompat>()
        val logout = settings.findPreference<Preference>("logout")!!
        logout.onPreferenceClickListener!!.onPreferenceClick(logout)
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertNull(Preferences.getServerId())
        assertNull(Preferences.getPassword())
        assertNull(Preferences.getUser())
        screen.media.verify { MediaManager.reset(any()) }
        assertTrue(View.GONE == screen.activity.bind.bottomNavigation.visibility)
    }

    // ---- Settings › Local library --------------------------------------------------------------

    private fun openSettingsWith(library: InMemoryLibrary): PreferenceFragmentCompat {
        screen.launch()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor(SettingsFragment.SCREEN_LIBRARY))
        library.idle()
        screen.idle()
        return screen.page()
    }

    @Test
    fun settingsHaveALocalLibrarySection() {
        InMemoryLibrary().use { library ->
            val settings = openSettingsWith(library)

            for (key in listOf("local_library_status", "local_library_sync_now", "library_sync_network", "local_library_size", "local_library_delete")) {
                assertTrue(key, settings.findPreference<Preference>(key) != null)
            }
            val network = settings.findPreference<ListPreference>("library_sync_network")!!
            assertEquals("wifi_charging", network.value)
            assertEquals("Wi-Fi and charging", network.entry.toString())
            assertEquals("Not synced yet", settings.findPreference<Preference>("local_library_status")!!.summary.toString())
        }
    }

    @Test
    fun theLibraryPickerOffersOnlySyncedLibraries() {
        InMemoryLibrary().use { library ->
            library.seed {
                library(1, "Music")
                album(AlbumRow(id = "a1", name = "A", libraryId = 1))
            }
            library.db.syncDao().replaceLibraries(listOf(
                com.cappielloantonio.tempo.library.db.LibraryRow(1, "Music"),
                com.cappielloantonio.tempo.library.db.LibraryRow(2, "Empty"),
            ))
            LocalLibrary.get().reloadLibraries()

            screen.launch()
            // Home's Library prefetch still asks (a later task reads it locally); Settings must not
            val before = screen.server.count("getMusicFolders")
            screen.open(R.id.settingsFragment, SettingsFragment.argsFor(SettingsFragment.SCREEN_LIBRARY))
            library.idle()
            screen.idle()
            val settings = screen.page<PreferenceFragmentCompat>()

            val picker = settings.findPreference<ListPreference>("active_music_folder_id")!!
            assertEquals(listOf("All libraries", "Music"), picker.entries.map { it.toString() })
            assertEquals(listOf("default", "1"), picker.entryValues.map { it.toString() })
            assertEquals("Settings doesn't ask the server", before, screen.server.count("getMusicFolders"))
        }
    }

    @Test
    fun deletingTheLocalLibraryAsksFirst() {
        InMemoryLibrary().use { library ->
            LocalLibrary.get().openerForTesting(InMemoryLibrary.fileOpener)
            Preferences.setNativeToken("srv-1", "test", "jwt")
            val settings = openSettingsWith(library)
            val delete = settings.findPreference<Preference>("local_library_delete")!!

            delete.onPreferenceClickListener!!.onPreferenceClick(delete)
            screen.idle()
            val confirm = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(
                "Delete the local library? Your library won't be available until it is synced again.",
                confirm.findViewById<TextView>(android.R.id.message)!!.text.toString()
            )
            assertEquals("jwt", Preferences.getNativeToken("srv-1", "test"))

            confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            screen.idle()

            assertNull(Preferences.getNativeToken("srv-1", "test"))
            assertTrue(library.work.cancelled.contains("library-sync-srv-1-test"))
        }
    }
}

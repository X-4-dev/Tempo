package com.cappielloantonio.tempo.ui.fragment

import com.cappielloantonio.tempo.testing.TestLibrary
import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Preferences
import com.google.android.material.appbar.MaterialToolbar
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
import org.robolectric.shadows.ShadowDialog
import androidx.appcompat.app.AlertDialog
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary

/**
 * Settings and its Log out in the running app (Robolectric, MainActivity).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE) // the Local library section opens the library
class SettingsFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun view(id: Int): View = screen.activity.findViewById(id)

    private fun text(id: Int) = (view(id) as TextView).text.toString()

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

    // The page title sits beside Back, on the bar's panel
    private fun pageTitle(page: PreferenceFragmentCompat) =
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
                "settings_streaming", "settings_downloads", "settings_storage", "local_library_size", "settings_about"),
            topics.map { it.key }
        )
        assertTrue("every topic opens a screen", topics.filter { it.key != "local_library_size" }.all { it is PreferenceScreen })
        assertEquals("Settings", pageTitle(settings))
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
        assertEquals("Playback", pageTitle(playback))
        assertTrue(playback.findPreference<Preference>("queue_cap") != null)
        assertNull("no volume leveling", playback.findPreference<Preference>("replay_gain_mode"))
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
        assertTrue(playback.findPreference<ListPreference>("buffering_strategy")!!.summary.toString().startsWith("Normal. "))
        assertTrue(playback.findPreference<Preference>("min_star_rating")!!.summary.toString() == "Off")

        screen.activity.navController.navigateUp()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor(SettingsFragment.SCREEN_SERVER))
        val timeout = screen.page<PreferenceFragmentCompat>().findPreference<Preference>("network_ping_timeout_base")!!
        assertTrue(timeout.summary.toString().startsWith("Wait 2 s "))
    }

    // ---- Settings: storage dialogs -------------------------------------------------------------

    // The streaming cache's row read the download location, so it went back to it on the next visit (W1)
    @Test
    fun theStreamingCacheRowShowsItsOwnLocation() {
        Preferences.setDownloadStoragePreference(0)
        Preferences.setStreamingCacheStoragePreference(1)
        assertEquals(R.string.streaming_cache_storage_external_dialog_positive_button, SettingsFragment.cacheStorageSummary())

        Preferences.setDownloadStoragePreference(1)
        Preferences.setStreamingCacheStoragePreference(0)
        assertEquals(R.string.streaming_cache_storage_internal_dialog_negative_button, SettingsFragment.cacheStorageSummary())
    }

    // Code health ARCH-4: the storage dialogs answered through a constructor callback, which a
    // dialog re-created after a rotation (no-argument constructor) no longer had, so the row kept
    // its old summary. The choice now comes back as a fragment result.
    @Test
    fun aStorageDialogMadeAgainStillUpdatesTheRow() {
        screen.launch()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor("settings_storage"))
        val storage = screen.page<PreferenceFragmentCompat>()
        val row = storage.findPreference<Preference>("streaming_cache_storage")!!

        row.performClick()
        screen.idle()
        assertTrue("the row opens its dialog on the page",
            storage.childFragmentManager.fragments.any { it is com.cappielloantonio.tempo.ui.dialog.StreamingCacheStorageDialog })

        // What the fragment manager does after a rotation: the dialog again, with no arguments
        storage.childFragmentManager.fragments.forEach { (it as? androidx.fragment.app.DialogFragment)?.dismissNow() }
        com.cappielloantonio.tempo.ui.dialog.StreamingCacheStorageDialog().showNow(storage.childFragmentManager, null)
        screen.idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        assertEquals(1, Preferences.getStreamingCacheStoragePreference())
        assertEquals(storage.getString(R.string.streaming_cache_storage_external_dialog_positive_button), row.summary.toString())
    }

    // LIB-X1: the debug build's measuring run is added by DebugTools (src/debug), under the version
    @Test
    fun aDebugBuildShowsTheMeasuringRunUnderTheVersion() {
        screen.launch()
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor("settings_about"))
        val about = screen.page<PreferenceFragmentCompat>().preferenceScreen

        val rows = (0 until about.preferenceCount).map { about.getPreference(it) }.sortedBy { it.order }
        val version = rows.indexOfFirst { it.key == "version" }
        assertEquals("library_debug_full_scan", rows[version + 1].key)
        assertTrue(rows[version + 1].isVisible)
        assertEquals(1, rows.count { it.key == "library_debug_full_scan" })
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

            for (key in listOf("local_library_status", "local_library_sync_now", "library_sync_network", "local_library_delete")) {
                assertTrue(key, settings.findPreference<Preference>(key) != null)
            }
            // Library statistics is on the topic list, above About (owner, 2026-10-31)
            assertNull(settings.findPreference<Preference>("local_library_size"))
            val network = settings.findPreference<ListPreference>("library_sync_network")!!
            assertEquals("wifi_charging", network.value)
            assertEquals("Wi-Fi and charging", network.entry.toString())
            assertEquals("Not synced yet", settings.findPreference<Preference>("local_library_status")!!.summary.toString())
        }
    }

    // The topic list, where Library statistics is
    private fun openTopicListWith(library: InMemoryLibrary): PreferenceFragmentCompat {
        screen.launch()
        screen.open(R.id.settingsFragment)
        library.idle()
        screen.idle()
        return screen.page()
    }

    private fun details(dialog: AlertDialog): List<Pair<String, String>> {
        val rows = dialog.findViewById<ViewGroup>(R.id.library_details_rows)!!
        return (0 until rows.childCount).map { rows.getChildAt(it) }.map {
            it.findViewById<TextView>(R.id.library_detail_label).text.toString() to it.findViewById<TextView>(R.id.library_detail_value).text.toString()
        }
    }

    @Test
    fun theStatusIsOneLine() {
        InMemoryLibrary().use { library ->
            library.db.syncDao().saveState(com.cappielloantonio.tempo.library.db.SyncStateRow(
                kind = ScanKind.FULL, result = ScanResult.DONE, lastSuccessKind = ScanKind.FULL, lastSuccessAt = 1_792_183_800_000L, fullScanDone = true))
            val settings = openSettingsWith(library)

            val status = settings.findPreference<Preference>("local_library_status")!!.summary.toString()
            assertTrue(status, status.startsWith("Last sync: ") && status.endsWith(", Full sync") && !status.contains("\n"))
        }
    }

    @Test
    fun libraryStatisticsOnTheTopicListShowsTheCounts() {
        InMemoryLibrary().use { library ->
            library.seed { album(AlbumRow(id = "a1", name = "A")) }
            library.db.syncDao().saveState(com.cappielloantonio.tempo.library.db.SyncStateRow(
                kind = ScanKind.FULL, result = ScanResult.DONE, lastSuccessKind = ScanKind.FULL, lastSuccessAt = 1_792_183_800_000L, fullScanDone = true))
            // Library statistics is on the topic list, above About (owner, 2026-10-31)
            val list = openTopicListWith(library)
            assertEquals("settings_root", list.preferenceScreen.key)
            val size = list.findPreference<Preference>("local_library_size")!!
            size.onPreferenceClickListener!!.onPreferenceClick(size)
            screen.idle()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog

            assertEquals(listOf("Artists", "Albums", "Songs", "Size"), details(dialog).map { it.first })
            assertEquals("1", details(dialog)[1].second)
        }
    }

    @Test
    fun beforeAFullSyncSizeShowsOnlyTheSize() {
        InMemoryLibrary().use { library ->
            val settings = openTopicListWith(library)
            val size = settings.findPreference<Preference>("local_library_size")!!
            // The entry is "Library statistics", so the size under it says what it is
            assertTrue(size.summary.toString(), size.summary.toString().startsWith("Size: "))

            size.onPreferenceClickListener!!.onPreferenceClick(size)
            screen.idle()

            assertEquals(listOf("Size"), details(ShadowDialog.getLatestDialog() as AlertDialog).map { it.first })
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
            TestLibrary.opener(InMemoryLibrary.fileOpener)
            Preferences.setNativeToken("srv-1", "test", "jwt")
            val settings = openSettingsWith(library)
            val delete = settings.findPreference<Preference>("local_library_delete")!!

            delete.onPreferenceClickListener!!.onPreferenceClick(delete)
            screen.idle()
            val confirm = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(
                "Delete the local library? You'll need to sync again to browse.",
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

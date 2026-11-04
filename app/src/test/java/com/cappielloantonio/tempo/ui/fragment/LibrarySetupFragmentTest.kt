package com.cappielloantonio.tempo.ui.fragment

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.library.sync.LibrarySyncWorker
import com.cappielloantonio.tempo.library.sync.SyncProgress
import com.cappielloantonio.tempo.repository.LastScan
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.RecordingWorkOps
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.Executor

/** First start: until the first Full Scan has finished, a setup page stands in for Home and Library (plan deviation 21). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LibrarySetupFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private var library: InMemoryLibrary? = null
    private var navidrome: FakeNavidrome? = null

    @Before
    fun setUp() {
        screen = MainScreen()
    }

    @After
    fun tearDown() {
        library?.close()
        navidrome?.close()
        screen.close()
    }

    private val syncName = "library-sync-srv-1-test"

    /** Signed in with a library that hasn't finished a Full Scan; launched. */
    private fun firstStart(state: SyncStateRow? = null): InMemoryLibrary {
        screen.signedIn(setUp = false)
        val library = InMemoryLibrary(ready = emptySet()).also { this.library = it }
        state?.let { library.db.syncDao().saveState(it) }
        screen.launch()
        library.idle()
        screen.idle()
        return library
    }

    /** Navidrome answers [lastScan] as its last finished scan. */
    private fun navidromeLastScanned(lastScan: String) {
        val fake = FakeNavidrome().also { navidrome = it }
        fake.lastScan = lastScan
        val direct = Executor { it.run() }
        LastScan.install(LastScan({ fake.nativeApi() }, direct, direct))
    }

    private fun text(id: Int) = screen.activity.findViewById<TextView>(id).text.toString()

    private fun tap(id: Int) {
        screen.activity.findViewById<View>(id).performClick()
        screen.idle()
    }

    private fun bottomBar() = screen.activity.findViewById<BottomNavigationView>(R.id.bottom_navigation)

    @Test
    fun aFirstStartOpensTheLibrarySetup() {
        firstStart()

        assertEquals(R.id.librarySetupFragment, screen.destination)
        assertEquals("Sync your library", text(R.id.library_setup_title_text_view))
        assertEquals("Syncs on: Wi-Fi and charging", text(R.id.library_setup_sync_on_text_view))
        assertEquals("Sync now", text(R.id.library_setup_button))
        assertEquals(View.VISIBLE, bottomBar().visibility)
    }

    @Test
    fun syncNowStartsTheFirstFullScan() {
        val library = firstStart()

        tap(R.id.library_setup_button)

        val sent = library.work.enqueued.single { it.name == syncName }
        assertEquals(syncName, sent.name)
        assertEquals(ExistingWorkPolicy.KEEP, sent.policy)
        assertEquals("full", sent.request.workSpec.input.getString("kind"))
        assertFalse(sent.request.workSpec.input.getBoolean("resume", true))
    }

    @Test
    fun aWaitingFirstSyncSaysWhatItWaitsFor() {
        val library = firstStart()

        library.work.infos(syncName).value = listOf(RecordingWorkOps.info(WorkInfo.State.ENQUEUED))
        library.idle()

        assertEquals("Waiting for Wi-Fi and charging", text(R.id.library_setup_status_text_view))
        assertEquals("Sync now anyway", text(R.id.library_setup_button))
    }

    @Test
    fun theSetupShowsTheSyncsProgress() {
        val library = firstStart()

        library.work.infos(syncName).value = listOf(
            RecordingWorkOps.info(WorkInfo.State.RUNNING, progress = LibrarySyncWorker.progressData(SyncProgress(Stage.ALBUMS, 2_000, 149_208)))
        )
        library.idle()

        assertEquals("Syncing albums: 2,000 of 149,208", text(R.id.library_setup_status_text_view))
        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.library_setup_progress).visibility)
        assertEquals(View.GONE, screen.activity.findViewById<View>(R.id.library_setup_button).visibility)
    }

    @Test
    fun aStoppedFirstSyncOffersResume() {
        navidromeLastScanned("2026-10-11T21:50:03Z")
        val library = firstStart(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, stage = "SONGS", stageReceived = 2, stageFirstTotal = 5, lastScanAtStart = "2026-10-11T21:50:03Z"))

        assertEquals("Stopped at songs 2 of 5", text(R.id.library_setup_status_text_view))
        assertEquals("Resume", text(R.id.library_setup_button))
        tap(R.id.library_setup_button)
        assertTrue(library.work.enqueued.single { it.name == syncName }.request.workSpec.input.getBoolean("resume", false))
    }

    @Test
    fun aStoppedFirstSyncAfterANavidromeScanStartsAgain() {
        navidromeLastScanned("2026-10-12T08:00:00Z")
        val library = firstStart(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, stage = "SONGS", stageReceived = 2, stageFirstTotal = 5, lastScanAtStart = "2026-10-11T21:50:03Z"))

        assertEquals("Sync now", text(R.id.library_setup_button))
        tap(R.id.library_setup_button)
        assertFalse(library.work.enqueued.single { it.name == syncName }.request.workSpec.input.getBoolean("resume", true))
    }

    @Test
    fun whenTheFirstSyncFinishesHomeOpens() {
        val library = firstStart()

        LocalLibrary.get().markSetUp()
        library.idle()
        screen.idle()

        assertEquals(R.id.homeFragment, screen.destination)
    }

    // Emulator pass 2026-10-17, finding 7: with a chosen music folder that wasn't synced, Home's own
    // reads dropped the choice (it counts as all) while Home was being drawn; its music folder check
    // then saw a change and asked again for most played and last played
    @Test
    fun theFirstHomeAfterTheSyncAsksOnceForEachList() {
        val library = firstStart()
        com.cappielloantonio.tempo.util.Preferences.setActiveMusicFolderId("7")
        library.seed { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "a1", name = "Album", libraryId = 1)) }
        library.db.syncDao().replaceLibraries(listOf(com.cappielloantonio.tempo.library.db.LibraryRow(1, "Music")))
        LocalLibrary.get().reloadLibraries()
        val before = screen.server.methods().size

        Stage.values().forEach { LocalLibrary.get().markReady(it) }
        LocalLibrary.get().markSetUp()
        library.idle()
        screen.idle()

        assertEquals(R.id.homeFragment, screen.destination)
        val sent = screen.server.methods().drop(before)
        assertEquals(sent.toString(), 2, sent.count { it == "getAlbumList2" }) // most played, last played
        assertEquals(sent.toString(), 1, sent.count { it == "getPlaylists" })
    }

    // Library's samples were prefetched while the first sync ran, read an empty library and were kept:
    // after the sync Library showed no albums, artists or genres until the app restarted
    @Test
    fun afterTheFirstSyncLibraryShowsWhatWasSynced() {
        // Robolectric's network has no internet capability, and the prefetch skips itself offline
        org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.util.NetworkUtil::class.java, org.mockito.Mockito.CALLS_REAL_METHODS).use { network ->
            network.`when`<Boolean> { com.cappielloantonio.tempo.util.NetworkUtil.isOffline() }.thenReturn(false)
            val library = firstStart()
            library.seed {
                (1..12).forEach { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "a$it", name = "Album $it")) }
            }

            Stage.values().forEach { LocalLibrary.get().markReady(it) }
            LocalLibrary.get().markSetUp()
            library.idle()
            screen.idle()
            tap(R.id.libraryFragment)
            library.idle()
            screen.idle()
        }

        assertEquals(R.id.libraryFragment, screen.destination)
        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.library_album_sector).visibility)
    }

    @Test
    fun aSyncedLibraryOpensHomeDirectly() {
        screen.signedIn().launch()

        assertEquals(R.id.homeFragment, screen.destination)
    }

    @Test
    fun startUpWaitsForTheLibraryState() {
        screen.signedIn(setUp = false).launch()

        assertEquals("neither Home nor the setup page yet", R.id.landingFragment, screen.destination)

        LocalLibrary.get().pretendSetUpForTesting()
        screen.idle()

        assertEquals(R.id.homeFragment, screen.destination)
    }

    @Test
    fun homeAndLibraryTabsLeadToTheSetupUntilSynced() {
        firstStart()

        bottomBar().selectedItemId = R.id.downloadFragment
        screen.idle()
        assertEquals(R.id.downloadFragment, screen.destination)
        bottomBar().selectedItemId = R.id.homeFragment
        screen.idle()
        assertEquals(R.id.librarySetupFragment, screen.destination)
        bottomBar().selectedItemId = R.id.downloadFragment
        screen.idle()
        bottomBar().selectedItemId = R.id.libraryFragment
        screen.idle()
        assertEquals(R.id.librarySetupFragment, screen.destination)
    }

    @Test
    fun downloadsAndSettingsStayReachable() {
        firstStart()

        tap(R.id.library_setup_change_text_view)

        assertEquals(R.id.settingsFragment, screen.destination)
        assertEquals("the Sync on setting is on Library", "settings_library", screen.page<PreferenceFragmentCompat>().preferenceScreen.key)
    }

    @Test
    fun afterDeletingTheLibraryTheSetupComesBack() {
        screen.signedIn()
        library = InMemoryLibrary()
        LocalLibrary.get().executorsForTesting(Executor { it.run() }, Executor { it.run() })
        LocalLibrary.get().openerForTesting(InMemoryLibrary.fileOpener)
        screen.launch()
        assertEquals(R.id.homeFragment, screen.destination)
        screen.open(R.id.settingsFragment, SettingsFragment.argsFor(SettingsFragment.SCREEN_LIBRARY))
        val settings = screen.page<PreferenceFragmentCompat>()
        val delete = settings.findPreference<Preference>("local_library_delete")!!

        delete.onPreferenceClickListener!!.onPreferenceClick(delete)
        screen.idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        assertEquals(R.id.librarySetupFragment, screen.destination)
    }
}

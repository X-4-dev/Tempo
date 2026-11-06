package com.cappielloantonio.tempo.ui.dialog

import com.cappielloantonio.tempo.library.db.ScanKind
import com.cappielloantonio.tempo.library.db.ScanResult
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.repository.LastScan
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.RecordingWorkOps
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.testing.ThemedActivity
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
import org.robolectric.shadows.ShadowToast

/** "Sync now": the last sync, the choice of syncs, and what Sync starts for each. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LibrarySyncDialogTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screens: Screens
    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private lateinit var activity: ThemedActivity

    @Before
    fun setUp() {
        screens = Screens()
        server = FakeSubsonic(screens.app)
        screens.store.edit().putString("server_id", "srv-1").putString("user", "anna").apply()
        library = InMemoryLibrary(ready = emptySet())
        activity = screens.activity().get()
    }

    @After
    fun tearDown() {
        library.close()
        screens.close()
    }

    private val work get() = library.work

    private fun show(lastSync: String? = "Last sync: today", resume: Boolean = false, quickEnabled: Boolean = true, quickUpToDate: Boolean = false, fullNeedsConfirm: Boolean = false): AlertDialog {
        LibrarySyncDialog.newInstance(lastSync, resume, quickEnabled, quickUpToDate, fullNeedsConfirm).show(activity.supportFragmentManager, "sync")
        screens.idle()
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    private fun rows(dialog: AlertDialog): List<View> {
        val choices = dialog.findViewById<ViewGroup>(R.id.library_sync_choices)!!
        return (0 until choices.childCount).map { choices.getChildAt(it) }
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun titles(dialog: AlertDialog) = rows(dialog).map { it.text(R.id.library_sync_choice_title) }
    private fun summaries(dialog: AlertDialog) = rows(dialog).map { it.text(R.id.library_sync_choice_summary) }
    private fun checked(dialog: AlertDialog) = titles(dialog).filterIndexed { i, _ -> rows(dialog)[i].findViewById<RadioButton>(R.id.library_sync_choice_radio).isChecked }

    private fun row(dialog: AlertDialog, title: String) = rows(dialog)[titles(dialog).indexOf(title)]

    /** Taps the row (when it can be chosen), then Sync. */
    private fun choose(dialog: AlertDialog, title: String) {
        row(dialog, title).performClick()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screens.idle()
    }

    @Test
    fun theDialogNamesBothSyncsWithWhatTheyDoQuickFirst() {
        val dialog = show()

        assertEquals("Sync", dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals(listOf("Quick sync", "Full sync"), titles(dialog))
        assertEquals(listOf("Only what's new or changed", "Reload everything"), summaries(dialog))
    }

    @Test
    fun theLastSyncShowsAtTheTopAndGoesWhenUnknown() {
        assertEquals("Last sync: today", show().findViewById<TextView>(R.id.library_sync_last)!!.text.toString())
        assertEquals(View.GONE, show(lastSync = null).findViewById<TextView>(R.id.library_sync_last)!!.visibility)
    }

    @Test
    fun quickSyncIsChosenToBeginWithSoSyncStartsIt() {
        val dialog = show()
        assertEquals(listOf("Quick sync"), checked(dialog))

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screens.idle()

        assertEquals("quick", work.enqueued.single().request.workSpec.input.getString("kind"))
    }

    @Test
    fun tappingARowOnlyChoosesIt() {
        val dialog = show()

        row(dialog, "Full sync").performClick()

        assertEquals(listOf("Full sync"), checked(dialog))
        assertTrue(dialog.isShowing)
        assertTrue(work.enqueued.isEmpty())
    }

    @Test
    fun quickSyncWaitsForAFullSync() {
        val dialog = show(quickEnabled = false)

        assertEquals("Available after a full sync", summaries(dialog)[0])
        assertFalse(row(dialog, "Quick sync").isEnabled)
        assertEquals("full sync chosen instead", listOf("Full sync"), checked(dialog))

        row(dialog, "Quick sync").performClick()
        assertEquals(listOf("Full sync"), checked(dialog))
    }

    @Test
    fun anUpToDateQuickSyncSaysSoAndStillRunsForArtistsWithoutPhotos() {
        val dialog = show(quickUpToDate = true)

        choose(dialog, "Quick sync")

        assertEquals("Library up to date, checking artist photos", ShadowToast.getTextOfLatestToast())
        assertEquals("quick", work.enqueued.single().request.workSpec.input.getString("kind"))
    }

    @Test
    fun choosingFullSyncStartsIt() {
        choose(show(), "Full sync")

        val sent = work.enqueued.single()
        assertEquals("full", sent.request.workSpec.input.getString("kind"))
        assertFalse(sent.request.workSpec.input.getBoolean("resume", true))
        assertEquals("library-sync-srv-1-anna", sent.name)
    }

    @Test
    fun aFullSyncNavidromeDoesNotNeedAsksFirst() {
        choose(show(fullNeedsConfirm = true), "Full sync")
        assertTrue(work.enqueued.isEmpty())
        val confirm = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(confirm.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString().contains("Sync anyway?"))

        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screens.idle()

        assertEquals("full", work.enqueued.single().request.workSpec.input.getString("kind"))
    }

    @Test
    fun resumeComesFirstChosenAndResumes() {
        val dialog = show(resume = true)

        assertEquals("Resume", titles(dialog)[0])
        assertEquals("Continue where it stopped", summaries(dialog)[0])
        assertEquals(listOf("Resume"), checked(dialog))
        choose(dialog, "Resume")

        val input = work.enqueued.single().request.workSpec.input
        assertEquals("full", input.getString("kind"))
        assertTrue(input.getBoolean("resume", false))
    }

    @Test
    fun syncNowWhileASyncRunsShowsThatOne() {
        work.infos("library-sync-srv-1-anna").value = listOf(RecordingWorkOps.info(WorkInfo.State.RUNNING))
        var shown = 0

        LibrarySyncDialog.start(activity) { shown++ }
        screens.idle()

        assertEquals(1, shown)
        assertTrue(activity.supportFragmentManager.fragments.none { it is LibrarySyncDialog })
        assertTrue(work.enqueued.isEmpty())
    }

    @Test
    fun syncNowWithNothingRunningAsksNavidromeAndOffersTheChoice() {
        // The in-memory library is installed as server "test", user "test"
        screens.store.edit().putString("server_id", "test").putString("user", "test").apply()
        library.db.syncDao().saveState(SyncStateRow(kind = ScanKind.FULL, result = ScanResult.STOPPED, lastScanAtStart = "2026-10-11T21:50:03Z"))
        var shown = 0
        val navidrome = FakeNavidrome().apply { lastScan = "2026-10-11T21:50:03Z" }
        val direct = java.util.concurrent.Executor { it.run() }
        LastScan.install(LastScan({ navidrome.nativeApi() }, direct, direct))

        LibrarySyncDialog.start(activity) { shown++ }
        screens.idle()
        navidrome.close()

        assertEquals(0, shown)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals(listOf("Resume", "Quick sync", "Full sync"), titles(dialog))
        assertFalse("no full sync yet", row(dialog, "Quick sync").isEnabled)
        assertTrue(dialog.findViewById<TextView>(R.id.library_sync_last)!!.text.toString().endsWith(", Full sync, stopped"))
    }
}

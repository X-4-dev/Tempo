package com.cappielloantonio.tempo.ui.dialog

import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.subsonic.models.ScanStatus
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

/** "Sync now": the choice of scans, and what each choice starts. */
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

    private fun show(resume: Boolean = false, quickEnabled: Boolean = true, quickUpToDate: Boolean = false, fullNeedsConfirm: Boolean = false): AlertDialog {
        LibrarySyncDialog.newInstance(resume, quickEnabled, quickUpToDate, fullNeedsConfirm).show(activity.supportFragmentManager, "sync")
        screens.idle()
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    private fun items(dialog: AlertDialog): List<LibrarySyncDialog.Item> =
        (0 until dialog.listView.adapter.count).map { dialog.listView.adapter.getItem(it) as LibrarySyncDialog.Item }

    private fun choose(dialog: AlertDialog, title: String) {
        val position = items(dialog).indexOfFirst { it.title == title }
        dialog.listView.performItemClick(dialog.listView.adapter.getView(position, null, dialog.listView), position, position.toLong())
        screens.idle()
    }

    @Test
    fun theDialogNamesBothScansWithWhatTheyDo() {
        val dialog = show()

        assertEquals(listOf("Full Scan", "Quick Scan"), items(dialog).map { it.title })
        assertEquals("Resync everything; removes what the server no longer has", items(dialog)[0].summary)
        assertEquals("Only what changed since the last sync; doesn't remove albums purged from the server", items(dialog)[1].summary)
    }

    @Test
    fun quickScanWaitsForAFullScan() {
        val dialog = show(quickEnabled = false)

        assertEquals("Available after a Full Scan", items(dialog)[1].summary)
        assertFalse(dialog.listView.adapter.isEnabled(1))
        assertTrue(dialog.listView.adapter.isEnabled(0))
    }

    @Test
    fun anUpToDateQuickScanSaysSoAndStartsNothing() {
        val dialog = show(quickUpToDate = true)

        choose(dialog, "Quick Scan")

        assertEquals("Up to date: Navidrome hasn't scanned since the last sync", ShadowToast.getTextOfLatestToast())
        assertTrue(work.enqueued.isEmpty())
    }

    @Test
    fun choosingFullScanStartsIt() {
        choose(show(), "Full Scan")

        val sent = work.enqueued.single()
        assertEquals("full", sent.request.workSpec.input.getString("kind"))
        assertFalse(sent.request.workSpec.input.getBoolean("resume", true))
        assertEquals("library-sync-srv-1-anna", sent.name)
    }

    @Test
    fun aFullScanNavidromeDoesNotNeedAsksFirst() {
        choose(show(fullNeedsConfirm = true), "Full Scan")
        assertTrue(work.enqueued.isEmpty())
        val confirm = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(confirm.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString().contains("Sync anyway?"))

        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screens.idle()

        assertEquals("full", work.enqueued.single().request.workSpec.input.getString("kind"))
    }

    @Test
    fun resumeComesFirstAndResumes() {
        val dialog = show(resume = true)

        assertEquals("Resume", items(dialog)[0].title)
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
        library.db.syncDao().saveState(SyncStateRow(kind = "full", result = "STOPPED", lastScanAtStart = "2026-10-11T21:50:03Z"))
        var shown = 0

        LibrarySyncDialog.start(activity) { shown++ }
        screens.idle()
        server.only("getScanStatus").reply { it.scanStatus = ScanStatus().apply { lastScan = "2026-10-11T21:50:03Z" } }
        screens.idle()

        assertEquals(0, shown)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals(listOf("Resume", "Full Scan", "Quick Scan"), items(dialog).map { it.title })
        assertFalse("no Full Scan yet", dialog.listView.adapter.isEnabled(2))
    }
}

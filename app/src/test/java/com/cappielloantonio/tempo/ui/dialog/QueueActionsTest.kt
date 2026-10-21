package com.cappielloantonio.tempo.ui.dialog

import android.content.DialogInterface
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.media3.session.MediaBrowser
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSummary
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.testing.Screens
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowPopupMenu

@RunWith(AndroidJUnit4::class)
class QueueActionsTest {
    private val screens = Screens()
    private val media = mockStatic(MediaManager::class.java)
    private val activity = screens.activity().get()
    private val browser: ListenableFuture<MediaBrowser> = Futures.immediateFuture(mock(MediaBrowser::class.java))

    @After
    fun tearDown() {
        media.close()
        screens.close()
    }

    private fun summary(id: String, songs: Int, pinned: Boolean = false) = QueueSummary().apply {
        info = QueueInfo(id).apply { name = "Queue $id"; this.pinned = pinned }
        songCount = songs
    }

    @Test
    fun aLongQueueAsksBeforeItIsDeleted() {
        QueueActions.confirmDelete(activity, browser, summary("Q", 21)) {}
        screens.idle()

        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        media.verify({ MediaManager.deleteQueue(any(), eq("Q"), any()) }, never())

        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        screens.idle()

        media.verify { MediaManager.deleteQueue(any(), eq("Q"), any()) }
    }

    @Test
    fun aShortQueueIsDeletedAtOnce() {
        QueueActions.confirmDelete(activity, browser, summary("Q", 3)) {}
        screens.idle()

        assertNull(ShadowDialog.getLatestDialog())
        media.verify { MediaManager.deleteQueue(any(), eq("Q"), any()) }
    }

    @Test
    fun theMenuOffersUnpinForAPinnedQueue() {
        val anchor = View(activity).also { activity.setContentView(it) }

        QueueActions.show(anchor, activity, browser, summary("Q", 3, pinned = true), true) {}

        val menu = ShadowPopupMenu.getLatestPopupMenu().menu
        assertNotNull(menu.findItem(R.id.queue_action_unpin))
        assertFalse(menu.findItem(R.id.queue_action_pin).isVisible)
        assertTrue(menu.findItem(R.id.queue_action_unpin).isVisible)
    }

    @Test
    fun pinningFromTheMenuPinsTheQueue() {
        val anchor = View(activity).also { activity.setContentView(it) }

        QueueActions.show(anchor, activity, browser, summary("Q", 3), false) {}
        val popup = ShadowPopupMenu.getLatestPopupMenu()
        org.robolectric.Shadows.shadowOf(popup).onMenuItemClickListener.onMenuItemClick(popup.menu.findItem(R.id.queue_action_pin))

        media.verify { MediaManager.pinQueue("Q", true) }
    }

    private fun generatorQueue(songs: Int = 3) = summary("G", songs).apply { info.sourceType = "GENERATOR"; info.sourceId = "7"; info.name = "Tango" }

    @Test
    fun aGeneratorChipOffersRegenerateAndEditRules() {
        val anchor = View(activity).also { activity.setContentView(it) }

        QueueActions.show(anchor, activity, browser, generatorQueue(), false) {}
        val generatorMenu = ShadowPopupMenu.getLatestPopupMenu().menu
        assertTrue(generatorMenu.findItem(R.id.queue_action_regenerate).isVisible)
        assertTrue(generatorMenu.findItem(R.id.queue_action_edit_rules).isVisible)

        QueueActions.show(anchor, activity, browser, summary("Q", 3), false) {}
        val otherMenu = ShadowPopupMenu.getLatestPopupMenu().menu
        assertFalse(otherMenu.findItem(R.id.queue_action_regenerate).isVisible)
        assertFalse(otherMenu.findItem(R.id.queue_action_edit_rules).isVisible)
    }

    @Test
    fun savingAGeneratorSuggestsItsNameAndToday() {
        val day = java.time.LocalDate.of(2026, 10, 21).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + 12 * 3_600_000L

        assertEquals("Tango 10/21/26", com.cappielloantonio.tempo.smartplaylist.SmartLabels.savedPlaylistName("Tango", day, java.util.Locale.US))
        assertEquals("Tango 21.10.26", com.cappielloantonio.tempo.smartplaylist.SmartLabels.savedPlaylistName("Tango", day, java.util.Locale.GERMANY))
    }

    @Test
    fun saveFromAGeneratorChipPassesTheDatedName() {
        val clock = QueueActions.clock
        val saves = mockStatic(SaveQueueAsPlaylistDialog::class.java)
        try {
            val day = java.time.LocalDate.of(2026, 10, 21).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() + 12 * 3_600_000L
            QueueActions.clock = java.util.function.LongSupplier { day }
            val anchor = View(activity).also { activity.setContentView(it) }
            val queue = generatorQueue()

            QueueActions.show(anchor, activity, browser, queue, false) {}
            val popup = ShadowPopupMenu.getLatestPopupMenu()
            org.robolectric.Shadows.shadowOf(popup).onMenuItemClickListener.onMenuItemClick(popup.menu.findItem(R.id.queue_action_save))

            val expected = com.cappielloantonio.tempo.smartplaylist.SmartLabels.savedPlaylistName("Tango", day)
            saves.verify { SaveQueueAsPlaylistDialog.show(any(), eq(queue), eq(false), any(), eq(expected)) }
        } finally {
            QueueActions.clock = clock
            saves.close()
        }
    }

    @Test
    fun anOrdinaryQueueSavesUnderItsOwnName() {
        val saves = mockStatic(SaveQueueAsPlaylistDialog::class.java)
        try {
            val anchor = View(activity).also { activity.setContentView(it) }
            val queue = summary("Q", 3)

            QueueActions.show(anchor, activity, browser, queue, true) {}
            val popup = ShadowPopupMenu.getLatestPopupMenu()
            org.robolectric.Shadows.shadowOf(popup).onMenuItemClickListener.onMenuItemClick(popup.menu.findItem(R.id.queue_action_save))

            saves.verify { SaveQueueAsPlaylistDialog.show(any(), eq(queue), eq(true), any(), org.mockito.ArgumentMatchers.isNull()) }
        } finally {
            saves.close()
        }
    }
}

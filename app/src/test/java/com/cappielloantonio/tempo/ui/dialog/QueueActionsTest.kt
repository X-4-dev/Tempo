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
}

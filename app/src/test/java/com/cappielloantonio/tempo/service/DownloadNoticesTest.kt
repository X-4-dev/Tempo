package com.cappielloantonio.tempo.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.util.DownloadUtil
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * The finished-download notices (v1 review PB-6, BUILD-6): one for the songs downloaded and one for
 * those that failed, on fixed ids, instead of one per song on ever-growing ids.
 */
@RunWith(AndroidJUnit4::class)
class DownloadNoticesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        manager.createNotificationChannel(NotificationChannel(DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW))
    }

    private fun posted() = shadowOf(manager).allNotifications

    private fun notice(id: Int): Notification = shadowOf(manager).getNotification(id)

    private fun title(id: Int) = notice(id).extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun aLargeBatchPostsOneNoticeWithACountAndNeverReachesOtherNoticesIds() {
        val notices = DownloadNotices(context)

        // The ids went up by one per song: 92 is the library sync's, 126 the resume notice's, 1001 the player's
        repeat(1100) { notices.completed("Song $it") }

        assertEquals(1, posted().size)
        assertEquals("1100 songs downloaded", title(DownloadNotices.DOWNLOADED_ID))
        assertEquals("Song 1099", notice(DownloadNotices.DOWNLOADED_ID).extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        val lines = notice(DownloadNotices.DOWNLOADED_ID).extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() }
        assertEquals(listOf("Song 1099", "Song 1098", "Song 1097", "Song 1096", "Song 1095"), lines)
    }

    @Test
    fun failuresHaveTheirOwnNotice() {
        val notices = DownloadNotices(context)

        notices.completed("A")
        notices.failed("B")
        notices.failed(null)

        assertEquals(2, posted().size)
        assertEquals("1 song downloaded", title(DownloadNotices.DOWNLOADED_ID))
        assertEquals("2 downloads failed", title(DownloadNotices.FAILED_ID))
    }

    @Test
    fun theNextBatchCountsFromZeroAndReplacesTheNotice() {
        val notices = DownloadNotices(context)
        notices.completed("A")
        notices.completed("B")
        notices.idle(downloadsLeft = 0)

        notices.completed("C")

        assertEquals(1, posted().size)
        assertEquals("1 song downloaded", title(DownloadNotices.DOWNLOADED_ID))
    }

    // Review of fix/v1-mediums: downloads paused for Wi-Fi leave the manager idle too, and the count
    // started again from one when they went on
    @Test
    fun aPauseWithDownloadsStillQueuedKeepsCounting() {
        val notices = DownloadNotices(context)
        notices.completed("A")
        notices.completed("B")
        notices.idle(downloadsLeft = 3)

        notices.completed("C")

        assertEquals("3 songs downloaded", title(DownloadNotices.DOWNLOADED_ID))
    }

    @Test
    fun theTitlesAreGreekOnAGreekPhone() {
        RuntimeEnvironment.setQualifiers("el")
        val notices = DownloadNotices(ApplicationProvider.getApplicationContext())

        notices.completed("A")
        notices.completed("B")
        notices.failed("C")

        assertEquals("Λήφθηκαν 2 τραγούδια", title(DownloadNotices.DOWNLOADED_ID))
        assertEquals("Απέτυχε 1 λήψη", title(DownloadNotices.FAILED_ID))
    }
}

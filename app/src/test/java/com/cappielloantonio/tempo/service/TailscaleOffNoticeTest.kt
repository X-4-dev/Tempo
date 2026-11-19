package com.cappielloantonio.tempo.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Observer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.TailscaleFakes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The notification and in-app flag for playback stopped by Tailscale being off (Tailscale-off alert spec). */
@RunWith(AndroidJUnit4::class)
class TailscaleOffNoticeTest {
    @get:Rule
    val app = AppRule()

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val raised = mutableListOf<Boolean>()
    private val observer = Observer<Boolean> { raised += it }

    @Before
    fun setUp() {
        TailscaleFakes.installed()
        TailscaleOffNotice.playbackStopped.observeForever(observer)
        raised.clear()
    }

    @After
    fun tearDown() {
        TailscaleOffNotice.playbackStopped.removeObserver(observer)
        TailscaleOffNotice.clear(context)
        TailscaleOffNotice.reset()
    }

    private fun posted(): List<Notification> = shadowOf(manager).allNotifications

    private fun text(notification: Notification) = notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    @Test
    fun showPostsOneNotificationWithOpenTailscale() {
        TailscaleOffNotice.show(context, gaveUp = false)

        val notification = posted().single()
        assertEquals(context.getString(R.string.tailscale_off_title), notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(context.getString(R.string.tailscale_off_notification_text), text(notification))
        assertEquals(context.getString(R.string.tailscale_off_open), notification.actions.single().title.toString())
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, manager.getNotificationChannel(TailscaleOffNotice.CHANNEL_ID).importance)
        assertEquals(true, TailscaleOffNotice.playbackStopped.value)
    }

    @Test
    fun showingAgainUpdatesTheSameNotification() {
        TailscaleOffNotice.show(context, gaveUp = false)
        TailscaleOffNotice.show(context, gaveUp = false)

        val notification = posted().single()
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(TailscaleOffNotice.NOTIFICATION_ID, shadowOf(manager).activeNotifications.single().id)
    }

    @Test
    fun gaveUpChangesTheText() {
        TailscaleOffNotice.show(context, gaveUp = false)
        TailscaleOffNotice.show(context, gaveUp = true)

        assertEquals(context.getString(R.string.tailscale_off_notification_text_gave_up), text(posted().single()))
    }

    @Test
    fun clearRemovesItAndTheFlag() {
        TailscaleOffNotice.show(context, gaveUp = false)

        TailscaleOffNotice.clear(context)

        assertTrue(posted().isEmpty())
        assertEquals(false, TailscaleOffNotice.playbackStopped.value)
    }

    @Test
    fun acknowledgeKeepsTheNotification() {
        TailscaleOffNotice.show(context, gaveUp = false)

        TailscaleOffNotice.acknowledge()

        assertEquals(1, posted().size)
        assertEquals(false, TailscaleOffNotice.playbackStopped.value)
    }

    @Test
    fun anAcknowledgedOutageDoesntRaiseTheFlagAgain() {
        TailscaleOffNotice.show(context, gaveUp = false)
        TailscaleOffNotice.acknowledge()
        raised.clear()

        TailscaleOffNotice.show(context, gaveUp = false)
        TailscaleOffNotice.show(context, gaveUp = true)
        assertFalse("no new question in this outage", raised.contains(true))

        TailscaleOffNotice.clear(context)
        TailscaleOffNotice.show(context, gaveUp = false)
        assertEquals(true, TailscaleOffNotice.playbackStopped.value)
    }

    @Test
    fun tappingTheNotificationOpensTempo() {
        TailscaleOffNotice.show(context, gaveUp = false)

        val opened = shadowOf(posted().single().contentIntent).savedIntent
        assertEquals(context.packageName, opened.component?.packageName ?: opened.`package`)
    }

    @Test
    fun withoutTailscaleTheNotificationHasNoAction() {
        TailscaleFakes.uninstalled()

        TailscaleOffNotice.show(context, gaveUp = false)

        assertNull(posted().single().actions)
    }

    @Test
    fun withNotificationsOffShowDoesntThrowAndStillSetsTheFlag() {
        shadowOf(manager).setNotificationsEnabled(false)

        TailscaleOffNotice.show(context, gaveUp = false)

        assertTrue(posted().isEmpty())
        assertEquals(true, TailscaleOffNotice.playbackStopped.value)
    }

    @Test
    fun aRetryDoesntBringBackANotificationSwipedAway() {
        TailscaleOffNotice.show(context, gaveUp = false)
        manager.cancel(TailscaleOffNotice.NOTIFICATION_ID)

        TailscaleOffNotice.show(context, gaveUp = false)
        assertTrue(shadowOf(manager).activeNotifications.isEmpty())

        TailscaleOffNotice.show(context, gaveUp = true)
        assertEquals(1, shadowOf(manager).activeNotifications.size)
    }
}

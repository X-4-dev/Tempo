package com.cappielloantonio.tempo.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.util.TailscaleStatus

/**
 * Playback stopped because Tailscale is off (docs/superpowers/specs/2026-11-19-tailscale-off-alert-design.md):
 * a notification with Open Tailscale, and [playbackStopped] for the open app to ask the same
 * question (ServerReachability). One outage runs from the first [show] to [clear]: later shows
 * (each retry, the give-up) only update the notification's text, silently, and an answered
 * question ([acknowledge]) doesn't come back within it. Main thread.
 */
@MainThread
object TailscaleOffNotice {
    private const val TAG = "TailscaleOffNotice"

    const val CHANNEL_ID = "connection_problems"
    const val NOTIFICATION_ID = 0x7a

    private val stopped = MutableLiveData(false)
    private var outage = false
    // The text this outage's notification was last posted with: retries don't post it again, so
    // one swiped away or tapped stays gone until the text changes (the give-up)
    private var postedGaveUp: Boolean? = null

    /** True while playback is stopped by Tailscale being off and the app hasn't been told yet. */
    @JvmStatic
    val playbackStopped: LiveData<Boolean> get() = stopped

    /** Posts or updates the notification; raises [playbackStopped] on an outage's first show only. */
    @JvmStatic
    fun show(context: Context, gaveUp: Boolean) {
        if (postedGaveUp != gaveUp && post(context.applicationContext, gaveUp)) postedGaveUp = gaveUp
        if (!outage) {
            outage = true
            stopped.value = true
        }
    }

    /** Ends the outage: the notification goes, and so does the question. */
    @JvmStatic
    fun clear(context: Context) {
        outage = false
        postedGaveUp = null
        if (stopped.value != false) stopped.value = false
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /** The in-app question was answered (or not asked): it stays down, the notification stays. */
    @JvmStatic
    fun acknowledge() {
        if (stopped.value != false) stopped.value = false
    }

    @VisibleForTesting
    @JvmStatic
    fun reset() {
        outage = false
        postedGaveUp = null
        stopped.value = false
    }

    // True once posted
    private fun post(context: Context, gaveUp: Boolean): Boolean {
        val notifications = NotificationManagerCompat.from(context)
        // Not allowed (Android 13+ permission, or turned off): the in-app question still comes
        if (!notifications.areNotificationsEnabled()) return false
        createChannel(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(context.getString(R.string.tailscale_off_title))
            .setContentText(context.getString(if (gaveUp) R.string.tailscale_off_notification_text_gave_up else R.string.tailscale_off_notification_text))
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        TailscaleStatus.openIntent(context)?.let {
            builder.addAction(0, context.getString(R.string.tailscale_off_open), PendingIntent.getActivity(context, 1, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        try {
            notifications.notify(NOTIFICATION_ID, builder.build())
            return true
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification not posted: $e")
            return false
        }
    }

    private fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        // Default importance: it has to be noticed, unlike the silent sync and resume channels
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, context.getString(R.string.tailscale_off_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }
}

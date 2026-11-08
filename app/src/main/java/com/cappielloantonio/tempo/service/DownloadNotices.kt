package com.cappielloantonio.tempo.service

import android.app.Notification
import android.content.Context
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.NotificationUtil
import androidx.media3.common.util.UnstableApi
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.util.DownloadUtil

/**
 * The notices of finished downloads: one for the songs downloaded and one for those that failed,
 * each on a fixed id and updated with a count and the last titles. Every song had a notice of its
 * own on an id that went up by one, so a large batch filled the shade (Android keeps about 50) and
 * the ids grew into the library sync's (92), the resume notice's (126) and the player's (1001),
 * replacing them; the group titles were English only (v1 review PB-6, BUILD-6).
 *
 * A batch ends when the download manager goes idle with nothing left to download: the next one
 * counts from zero again, and its notice replaces the last. Downloads paused (waiting for Wi-Fi)
 * leave it idle too, with them still queued: the batch goes on. On the main thread, where the
 * download manager's listeners run.
 */
@OptIn(UnstableApi::class)
class DownloadNotices(context: Context) {
    private val context = context.applicationContext
    private val downloaded = Batch(DOWNLOADED_ID, R.drawable.ic_check_circle, R.plurals.downloads_completed_notice)
    private val failed = Batch(FAILED_ID, R.drawable.ic_error, R.plurals.downloads_failed_notice)

    fun completed(title: String?) = downloaded.add(title)

    fun failed(title: String?) = failed.add(title)

    /**
     * The download manager is idle, with [downloadsLeft] not yet finished (queued, paused). With none,
     * the batch is over: the notices stay as they are, and the next download starts a new count.
     */
    fun idle(downloadsLeft: Int) {
        if (downloadsLeft > 0) return
        downloaded.clear()
        failed.clear()
    }

    private inner class Batch(val id: Int, val icon: Int, val titleCount: Int) {
        private var count = 0
        // The last few titles, newest first
        private val titles = ArrayDeque<String>()

        fun add(title: String?) {
            count++
            if (!title.isNullOrBlank()) {
                titles.addFirst(title)
                while (titles.size > SHOWN_TITLES) titles.removeLast()
            }
            NotificationUtil.setNotification(context, id, build())
        }

        fun clear() {
            count = 0
            titles.clear()
        }

        private fun build(): Notification {
            val heading = context.resources.getQuantityString(titleCount, count, count)
            val style = NotificationCompat.InboxStyle().setBigContentTitle(heading)
            titles.forEach { style.addLine(it) }
            return NotificationCompat.Builder(context, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(icon)
                .setContentTitle(heading)
                .setContentText(titles.firstOrNull())
                .setStyle(style)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .build()
        }
    }

    companion object {
        // Next to the download service's foreground notice (1); clear of the library sync (0x5c),
        // the resume notice (0x7e) and Media3's player notice (1001)
        const val DOWNLOADED_ID = 2
        const val FAILED_ID = 3
        private const val SHOWN_TITLES = 5
    }
}

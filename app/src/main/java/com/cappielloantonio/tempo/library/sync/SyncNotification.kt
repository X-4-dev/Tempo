package com.cappielloantonio.tempo.library.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.Stage
import java.text.NumberFormat
import java.util.UUID

/** The library sync's ongoing notification: where it is, with a Stop action (spec §6.5). */
object SyncNotification {
    const val CHANNEL_ID = "library_sync"
    private const val NOTIFICATION_ID = 0x5c

    @JvmStatic
    fun foregroundInfo(context: Context, workId: UUID, progress: SyncProgress?): ForegroundInfo {
        createChannel(context)
        val text = text(context, progress)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(context.getString(R.string.library_notification_channel))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, context.getString(R.string.library_stop), SyncScheduler.work.cancelIntent(workId))
        if (progress != null && progress.total > 0) builder.setProgress(progress.total, progress.done.coerceAtMost(progress.total), false)
        return ForegroundInfo(NOTIFICATION_ID, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    /** "Syncing songs: 412,000 of 1,441,246"; the channel's name before the first page. */
    @JvmStatic
    fun text(context: Context, progress: SyncProgress?): String {
        if (progress == null) return context.getString(R.string.library_notification_channel)
        val numbers = NumberFormat.getIntegerInstance()
        return context.getString(R.string.library_progress, stageName(context, progress.stage), numbers.format(progress.done), numbers.format(progress.total))
    }

    @JvmStatic
    fun stageName(context: Context, stage: Stage): String = context.getString(
        when (stage) {
            Stage.GENRES -> R.string.library_stage_genres
            Stage.ARTISTS -> R.string.library_stage_artists
            Stage.ALBUMS -> R.string.library_stage_albums
            Stage.SONGS -> R.string.library_stage_songs
            Stage.ARTIST_DATA -> R.string.library_stage_artist_data
            Stage.TAGS -> R.string.library_stage_tags
            Stage.ARTIST_SOUNDS_LIKE -> R.string.library_stage_artist_sounds_like
            Stage.ALBUM_SOUNDS_LIKE -> R.string.library_stage_album_sounds_like
            Stage.SAME_AUDIO -> R.string.library_stage_same_audio
        }
    )

    private fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, context.getString(R.string.library_notification_channel), NotificationManager.IMPORTANCE_LOW))
    }
}

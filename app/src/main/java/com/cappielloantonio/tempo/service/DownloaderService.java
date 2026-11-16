package com.cappielloantonio.tempo.service;

import android.app.Notification;
import android.content.Context;
import android.content.res.Resources;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.offline.Download;
import androidx.media3.exoplayer.offline.DownloadManager;
import androidx.media3.exoplayer.scheduler.PlatformScheduler;
import androidx.media3.exoplayer.scheduler.Requirements;
import androidx.media3.exoplayer.scheduler.Scheduler;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.util.AppLocale;
import com.cappielloantonio.tempo.util.DownloadUtil;

import java.util.List;

@UnstableApi
public class DownloaderService extends androidx.media3.exoplayer.offline.DownloadService {

    private static final String TAG = "DownloaderService";
    private static final int JOB_ID = 1;
    private static final int FOREGROUND_NOTIFICATION_ID = 1;

    public DownloaderService() {
        super(FOREGROUND_NOTIFICATION_ID, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, DownloadUtil.DOWNLOAD_NOTIFICATION_CHANNEL_ID, R.string.exo_download_notification_channel_name, 0);
    }

    private final AppLocale.Holder locale = new AppLocale.Holder();

    // Its notifications in the in-app language on Android 11 and 12 too (v1 review UTIL-3)
    @Override
    public Resources getResources() {
        return locale.resources(getBaseContext(), super.getResources());
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // Media3 resumed the manager just now, the first time in this process (v1 review UTIL-2, PB-7)
        DownloadUtil.keepHolds(DownloadUtil.getDownloadManager(this));
    }

    @NonNull
    @Override
    protected DownloadManager getDownloadManager() {
        DownloadManager downloadManager = DownloadUtil.getDownloadManager(this);
        downloadManager.addListener(new TerminalStateListener(this));
        return downloadManager;
    }

    @NonNull
    @Override
    protected Scheduler getScheduler() {
        return new PlatformScheduler(this, JOB_ID);
    }

    /**
     * Android 15's daily limit for data-sync foreground services is used up (6 hours, shared with the
     * library sync): stop within seconds or the app is killed (v1 review PB-7, BUILD-1). The downloads
     * are held until the app is opened again (BaseActivity).
     */
    @Override
    public void onTimeout(int startId, int fgsType) {
        Log.w(TAG, "Foreground time used up: downloads held until the app is opened again");
        DownloadUtil.holdForTimeout(DownloadUtil.getDownloadManager(this));
        stopForeground(STOP_FOREGROUND_DETACH);
        stopSelf();
    }

    @NonNull
    @Override
    protected Notification getForegroundNotification(@NonNull List<Download> downloads, @Requirements.RequirementFlags int notMetRequirements) {
        return DownloadUtil.getDownloadNotificationHelper(this).buildProgressNotification(this, R.drawable.ic_download, null, null, downloads, notMetRequirements);
    }

    /** Keeps the tracker and the download rows up to date, and posts the finished-download notices (PB-6). */
    private static final class TerminalStateListener implements DownloadManager.Listener {
        private final DownloadNotices notices;

        TerminalStateListener(Context context) {
            notices = new DownloadNotices(context);
        }

        @Override
        public void onDownloadChanged(@NonNull DownloadManager downloadManager, Download download, @Nullable Exception finalException) {
            if (download.state == Download.STATE_COMPLETED) {
                notices.completed(DownloaderManager.getDownloadNotificationMessage(download.request.id));
                DownloaderManager.updateRequestDownload(download);
            } else {
                DownloaderManager.noteState(download);
                if (download.state == Download.STATE_FAILED) {
                    notices.failed(DownloaderManager.getDownloadNotificationMessage(download.request.id));
                }
            }
        }

        @Override
        public void onDownloadRemoved(@NonNull DownloadManager downloadManager, Download download) {
            DownloaderManager.removeRequestDownload(download);
        }

        @Override
        public void onIdle(@NonNull DownloadManager downloadManager) {
            // Terminal downloads aren't current: what is left is queued or paused (waiting for Wi-Fi)
            notices.idle(downloadManager.getCurrentDownloads().size());
        }
    }
}

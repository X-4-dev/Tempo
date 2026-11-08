package com.cappielloantonio.tempo.ui.activity.base;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.util.Log;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.offline.DownloadService;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.service.DownloaderService;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.ui.dialog.BatteryOptimizationDialog;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.elevation.SurfaceColors;
import com.google.common.util.concurrent.ListenableFuture;

@UnstableApi
public class BaseActivity extends AppCompatActivity {
    private static final String TAG = "BaseActivity";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // After the first frame (code health PERF-3): the download service (DownloadManager, its cache
        // and a cursor over the downloads, ST-2) and the playback service (ST-3) were made before it
        afterFirstFrame(() -> {
            // Built off the main thread, and the service started only for downloads still to do (ST-2)
            android.content.Context app = getApplicationContext();
            DownloadUtil.startServiceIfPending(app, () -> initializeDownloader(app));
            MediaManager.firstFrameDrawn();
        });
        // Once per start of the app, not again on every rotation: a dialog left open is restored
        // by the fragment manager, and "Not now" or a denied permission was asked again (v1 review FRAG-3)
        if (savedInstanceState == null) {
            checkBatteryOptimization();
            checkPermission();
        }
        checkAlwaysOnDisplay();
    }

    @Override
    protected void onStart() {
        super.onStart();
        setNavigationBarColor();
        // The one browser for this activity and its screens: connected while it is started (UI-4)
        PlayerConnection.of(this).browser();
        // Downloads held when Android 15's daily foreground time ran out run again (v1 review PB-7)
        android.content.Context app = getApplicationContext();
        DownloadUtil.resumeAfterTimeout(() -> initializeDownloader(app));
    }

    /** Runs {@code task} on the main thread once this activity's first frame has been drawn. */
    private void afterFirstFrame(Runnable task) {
        android.view.View decor = getWindow().getDecorView();
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        boolean[] done = {false};
        decor.getViewTreeObserver().addOnDrawListener(new android.view.ViewTreeObserver.OnDrawListener() {
            @Override
            public void onDraw() {
                if (done[0]) return;
                done[0] = true;
                // Posted: the frame is still being drawn, and a listener can't remove itself here
                main.post(() -> {
                    if (decor.getViewTreeObserver().isAlive()) decor.getViewTreeObserver().removeOnDrawListener(this);
                    task.run();
                });
            }
        });
    }

    private void checkBatteryOptimization() {
        if (detectBatteryOptimization() && Preferences.askForOptimization()) {
            showBatteryOptimizationDialog();
        }
    }

    private void checkPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
    }

    private void checkAlwaysOnDisplay() {
        if (Preferences.isDisplayAlwaysOn()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private boolean detectBatteryOptimization() {
        String packageName = getPackageName();
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        return !powerManager.isIgnoringBatteryOptimizations(packageName);
    }

    private void showBatteryOptimizationDialog() {
        showOnce(new BatteryOptimizationDialog(), BatteryOptimizationDialog.TAG);
    }

    /** Shows {@code dialog} unless one with {@code tag} is already showing (FRAG-3). */
    protected void showOnce(androidx.fragment.app.DialogFragment dialog, String tag) {
        androidx.fragment.app.FragmentManager fragments = getSupportFragmentManager();
        if (fragments.isStateSaved() || fragments.findFragmentByTag(tag) != null) return;
        dialog.show(fragments, tag);
    }

    /** This activity's browser ({@link PlayerConnection}); the activity releases it when it stops. */
    public ListenableFuture<MediaBrowser> getMediaBrowserListenableFuture() {
        return PlayerConnection.of(this).browser();
    }

    // Possibly after this activity has gone (it waits for the downloads to be read): the application's
    // context, and static so the wait doesn't hold the activity
    private static void initializeDownloader(android.content.Context app) {
        try {
            DownloadService.start(app, DownloaderService.class);
        } catch (IllegalStateException e) {
            try {
                DownloadService.startForeground(app, DownloaderService.class);
            } catch (RuntimeException notAllowed) {
                // Android 12+ refuses a foreground service started from the background
                // (ForegroundServiceStartNotAllowedException); downloads resume with the next start
                Log.w("BaseActivity", "Download service not started", notAllowed);
            }
        }
    }

    private void setNavigationBarColor() {
        getWindow().setNavigationBarColor(SurfaceColors.getColorForElevation(this, 8));
        getWindow().setStatusBarColor(SurfaceColors.getColorForElevation(this, 0));
    }
}

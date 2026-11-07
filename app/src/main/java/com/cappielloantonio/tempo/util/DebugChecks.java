package com.cappielloantonio.tempo.util;

import android.os.StrictMode;

/**
 * Debug builds only (App.onCreate): StrictMode logs every disk read or write and every network
 * call made on the main thread, and every leaked closeable, cursor, registration or activity, with
 * its stack trace, under the log tag "StrictMode". Nothing else changes: the app neither crashes nor
 * flashes the screen. archive/handoff/CODE_HEALTH_ROADMAP.md T-8; Phase 3's aim is no main-thread disk
 * reads at all, counted with
 *
 * <pre>adb logcat -d -s StrictMode | grep -c "policy violation"</pre>
 */
public final class DebugChecks {
    private DebugChecks() {
    }

    public static void install() {
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build());
        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build());
    }
}

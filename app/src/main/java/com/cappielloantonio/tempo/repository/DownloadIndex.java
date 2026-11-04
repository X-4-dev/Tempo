package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.model.Download;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The download table in memory, by song id: read once, off the main thread, and kept current by
 * DownloadRepository's writes (code health DATA-8). Mapping a queue looked each downloaded song's
 * file up in the table, twice, through a one-second memo, and from the main thread too (track info,
 * the Downloads page's Remove).
 *
 * Changes apply as each write is asked for, so a lookup right after a write sees it, as a read
 * behind it did; the first read skips the ids changed since it began. The table is read at start-up
 * (App), and a lookup made before that read is done waits for it, briefly. Stars and ratings written
 * to the table elsewhere aren't mirrored: this answers the file, the title and the state.
 */
public final class DownloadIndex {
    private static final String TAG = "DownloadIndex";
    // A first lookup waits at most this long for the table to be read (it is read at start-up)
    private static final long FIRST_READ_WAIT_MS = 2_000;

    private DownloadIndex() {}

    private static final Map<String, Download> rows = new ConcurrentHashMap<>();
    // Ids changed before the first read finished: the read must not put back what they replaced
    private static final Set<String> touched = ConcurrentHashMap.newKeySet();
    // Ids whose download finished before the first read finished: the read has their old state
    private static final Set<String> finishedBeforeRead = ConcurrentHashMap.newKeySet();
    private static volatile boolean clearedBeforeRead;
    private static volatile CountDownLatch read;
    // A lookup already waited the full time for the first read: the next ones don't wait again
    private static volatile boolean gaveUpWaiting;

    /** Reads the table, once; called at start-up so the first lookup doesn't wait. */
    public static void load() {
        CountDownLatch started;
        synchronized (DownloadIndex.class) {
            if (read != null) return;
            started = read = new CountDownLatch(1);
        }
        DatabaseWorker.write(() -> {
            try {
                List<Download> stored = clearedBeforeRead ? null : AppDatabase.getInstance().downloadDao().getEvery();
                // Applied in one go, under the lock the changes take, so none lands between a check and a put
                synchronized (DownloadIndex.class) {
                    if (stored != null && !clearedBeforeRead) {
                        for (Download row : stored) {
                            if (row.getId() == null || touched.contains(row.getId())) continue;
                            if (finishedBeforeRead.contains(row.getId())) row.setDownloadState(1);
                            rows.putIfAbsent(row.getId(), row);
                        }
                    }
                    finishedBeforeRead.clear();
                }
            } finally {
                started.countDown();
            }
        });
    }

    private static void ensureLoaded() {
        load();
        CountDownLatch done = read;
        if (done.getCount() == 0 || gaveUpWaiting) return;
        try {
            if (!done.await(FIRST_READ_WAIT_MS, TimeUnit.MILLISECONDS)) {
                // Once: each lookup waiting its own two seconds would hold a whole queue's mapping up
                gaveUpWaiting = true;
                Log.w(TAG, "The downloads weren't read in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The song's row, or null. */
    @Nullable
    public static Download row(@Nullable String id) {
        if (id == null) return null;
        ensureLoaded();
        return rows.get(id);
    }

    /** The song's file, or null when it has none recorded. */
    @Nullable
    public static String uri(@Nullable String id) {
        Download row = row(id);
        String uri = row != null ? row.getDownloadUri() : null;
        return uri != null && !uri.isEmpty() ? uri : null;
    }

    /** The ids of the songs whose download has finished. */
    @NonNull
    public static List<String> finishedIds() {
        ensureLoaded();
        List<String> ids = new ArrayList<>();
        for (Download row : rows.values()) if (row.getDownloadState() == 1) ids.add(row.getId());
        return ids;
    }

    // ---- Kept current by DownloadRepository, as each write is asked for --------------------------

    static synchronized void put(Download row) {
        if (row.getId() == null) return;
        touched.add(row.getId());
        rows.put(row.getId(), row);
    }

    static void putAll(Collection<Download> added) {
        for (Download row : added) put(row);
    }

    static synchronized void finished(String id) {
        Download row = rows.get(id);
        if (row != null) row.setDownloadState(1);
        // Not read yet: the first read must not bring back its unfinished state
        if (read == null || read.getCount() > 0) finishedBeforeRead.add(id);
    }

    static synchronized void remove(String id) {
        touched.add(id);
        rows.remove(id);
    }

    static synchronized void clear() {
        clearedBeforeRead = true;
        rows.clear();
    }

    /** Forgets everything, so the next lookup reads the table again (a test's fresh database). */
    @VisibleForTesting
    public static void resetForTesting() {
        synchronized (DownloadIndex.class) {
            rows.clear();
            touched.clear();
            finishedBeforeRead.clear();
            clearedBeforeRead = false;
            gaveUpWaiting = false;
            read = null;
        }
    }
}

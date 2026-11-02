package com.cappielloantonio.tempo.util;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The app's background threads, in one place (code health ARCH-1). Every thread is a named daemon,
 * and one that dies of an uncaught exception says which lane it was before the app's default handler
 * runs. Before, about fifteen classes made their own, some never shut down and one unbounded.
 *
 * <ul>
 *   <li>{@link #io()}: short blocking work (files, a server request), at most {@value #IO_THREADS} at once.</li>
 *   <li>{@link #serial(String)}: one thread per name, tasks in the order given: the queue, the
 *   database, generators. Each lane has a thread of its own, not a turn on {@code io}: lanes block on
 *   each other (a read waits behind the database lane's writes), which a bounded shared pool could
 *   starve or deadlock.</li>
 *   <li>{@link #lowPriority()}: one low-priority thread for work nobody waits on (pre-caching, deleting).</li>
 *   <li>{@link #downloads()}: the DownloadManager's threads, one per parallel download.</li>
 *   <li>{@link #main()}: the main thread.</li>
 * </ul>
 *
 * Tests swap in direct executors where each class lets them, as before.
 */
public final class AppExecutors {
    private static final String TAG = "AppExecutors";

    static final int IO_THREADS = 4;
    /** Media3's DownloadManager runs 3 downloads at once by default; a thread each. */
    static final int DOWNLOAD_THREADS = 3;

    private AppExecutors() {}

    private static volatile ExecutorService io;
    private static volatile ExecutorService lowPriority;
    private static volatile ExecutorService downloads;
    private static final Map<String, ExecutorService> serial = new HashMap<>();

    /** Short blocking work, at most {@value #IO_THREADS} at once; idle threads end after a while. */
    public static ExecutorService io() {
        if (io == null) {
            synchronized (AppExecutors.class) {
                if (io == null) io = pool("tempo-io", IO_THREADS, Thread.NORM_PRIORITY);
            }
        }
        return io;
    }

    /** The lane called {@code name}: one thread, tasks in order. The same name is the same lane. */
    public static ExecutorService serial(@NonNull String name) {
        return serial(name, null);
    }

    /** As {@link #serial(String)}; {@code onThread} is told of the lane's thread when it starts. */
    public static synchronized ExecutorService serial(@NonNull String name, @Nullable Consumer<Thread> onThread) {
        ExecutorService lane = serial.get(name);
        // A lane is shared by name, so one user shutting it down mustn't leave it dead for the rest
        // of the process (EP-3): the next caller gets a new one
        if (lane == null || lane.isShutdown()) {
            lane = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(),
                    threads(name, Thread.NORM_PRIORITY, onThread));
            serial.put(name, lane);
        }
        return lane;
    }

    /** One low-priority thread, for work nobody waits on. */
    public static ExecutorService lowPriority() {
        if (lowPriority == null) {
            synchronized (AppExecutors.class) {
                if (lowPriority == null) lowPriority = pool("tempo-low", 1, Thread.MIN_PRIORITY);
            }
        }
        return lowPriority;
    }

    /** The DownloadManager's threads. */
    public static ExecutorService downloads() {
        if (downloads == null) {
            synchronized (AppExecutors.class) {
                if (downloads == null) downloads = pool("tempo-download", DOWNLOAD_THREADS, Thread.NORM_PRIORITY);
            }
        }
        return downloads;
    }

    /** Posts to the main thread. The handler follows the main looper (tests get a new one each). */
    public static Executor main() {
        return MAIN;
    }

    private static volatile Handler mainHandler;

    private static final Executor MAIN = task -> {
        Handler handler = mainHandler;
        Looper looper = Looper.getMainLooper();
        if (handler == null || handler.getLooper() != looper) mainHandler = handler = new Handler(looper);
        handler.post(task);
    };

    /**
     * A pool of its own for work that must be shut down with its owner (a library sync's prefetch,
     * which stops the requests in flight), still named and logged as the others.
     */
    public static ExecutorService pool(@NonNull String name, int threads, int priority) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), threads(name, priority, null));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private static ThreadFactory threads(String name, int priority, @Nullable Consumer<Thread> onThread) {
        AtomicInteger count = new AtomicInteger();
        return task -> {
            int n = count.incrementAndGet();
            Thread thread = new Thread(task, n == 1 ? name : name + "-" + n);
            thread.setDaemon(true);
            thread.setPriority(priority);
            thread.setUncaughtExceptionHandler((dead, e) -> {
                Log.e(TAG, "Uncaught on " + dead.getName(), e);
                Thread.UncaughtExceptionHandler fallback = Thread.getDefaultUncaughtExceptionHandler();
                if (fallback != null) fallback.uncaughtException(dead, e);
            });
            if (onThread != null) onThread.accept(thread);
            return thread;
        };
    }
}

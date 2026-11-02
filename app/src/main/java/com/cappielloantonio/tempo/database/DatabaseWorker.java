package com.cappielloantonio.tempo.database;

import android.database.SQLException;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.cappielloantonio.tempo.BuildConfig;
import com.cappielloantonio.tempo.util.AppExecutors;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Where the repositories run their Room calls: one thread, so writes land in the order they were
 * asked for and a read sees every write asked for before it. Each call used to start a thread of
 * its own (and join it, for a read), so two quick writes, such as clearing the queue and then
 * storing the next one, could land in either order.
 */
public final class DatabaseWorker {
    private static final String TAG = "DatabaseWorker";

    private DatabaseWorker() {}

    // Debug builds report a blocking read on the main thread (logcat tag MainThreadDbRead, with the
    // caller's stack). Off under Robolectric, where tests read from their own thread, which is the
    // main one, on purpose
    private static volatile boolean failOnMainThread = BuildConfig.DEBUG && !"robolectric".equals(android.os.Build.FINGERPRINT);

    /**
     * Whether a reported read also throws. True since the emulator check G1 came back clean
     * (2026-11-02: no read reported over cold start, Home, Library, a playlist, the player, queue,
     * lyrics, Downloads, Track info and Settings, rotated on each), so a new one can't slip in.
     */
    private static final boolean THROW_ON_MAIN_THREAD = true;
    private static final String MAIN_THREAD_TAG = "MainThreadDbRead";

    private static boolean onMainThread() {
        Looper main = Looper.getMainLooper();
        return main != null && main.isCurrentThread();
    }

    @VisibleForTesting
    public static boolean failOnMainThreadForTesting(boolean fail) {
        boolean was = failOnMainThread;
        failOnMainThread = fail;
        return was;
    }

    /**
     * One database thread and the calls that run on it, in the order asked for. The app database's
     * default lane is {@link DatabaseWorker}'s static methods; the play queues have a lane of their
     * own ({@link #queue()}), so a tap's queue work doesn't wait behind library and sync writes
     * (code health PB-1). Room serialises the writes of both lanes on the file itself.
     */
    public static final class Lane {
        private final ExecutorService own;
        private volatile ExecutorService executor;
        private volatile Thread worker;

        private Lane(String name) {
            own = AppExecutors.serial(name, thread -> worker = thread);
            executor = own;
        }

        /** Runs {@code write} on this lane after the work already asked for; a failure is logged. */
        public void write(Runnable write) {
            executor.execute(() -> {
                try {
                    write.run();
                } catch (RuntimeException e) {
                    Log.e(TAG, "Database write failed", e);
                }
            });
        }

        /** As {@link DatabaseWorker#read(Callable, Object, Consumer)}, on this lane. */
        public <T> void read(Callable<T> read, T fallback, Consumer<T> onAnswer) {
            executor.execute(() -> {
                T answer;
                try {
                    answer = read.call();
                } catch (Exception e) {
                    RuntimeException bug;
                    try {
                        answer = failed(e, fallback);
                        bug = null;
                    } catch (RuntimeException thrown) {
                        answer = fallback;
                        bug = thrown;
                    }
                    if (bug != null) {
                        // A bug, not a database failure: thrown where the caller would see it
                        RuntimeException toThrow = bug;
                        mainThread.execute(() -> {
                            throw toThrow;
                        });
                        return;
                    }
                }
                T result = answer;
                mainThread.execute(() -> onAnswer.accept(result));
            });
        }

        /** As {@link DatabaseWorker#read(Callable, Object)}, on this lane. */
        public <T> T read(Callable<T> read, T fallback) {
            if (failOnMainThread && onMainThread()) {
                IllegalStateException where = new IllegalStateException("A blocking database read on the main thread: use DatabaseWorker.read(read, fallback, onAnswer)");
                if (THROW_ON_MAIN_THREAD) throw where;
                Log.e(MAIN_THREAD_TAG, "!!! " + where.getMessage() + " !!!", where);
            }
            try {
                if (Thread.currentThread() == worker) return read.call();
                return executor.submit(read).get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return fallback;
            } catch (ExecutionException e) {
                return failed(e.getCause(), fallback);
            } catch (Exception e) {
                return failed(e, fallback);
            }
        }
    }

    private static final Lane APP = new Lane("tempo-database");
    private static final Lane QUEUE = new Lane("tempo-queue-db");

    /** The play queues' lane: the queue and queue_list tables, nothing else. */
    public static Lane queue() {
        return QUEUE;
    }

    /**
     * Runs every lane's database work on {@code replacement} from now on, such as a direct executor
     * service so that a test's work runs inside the call. Returns the executor it replaces, to put
     * back; putting that back gives each lane its own thread again.
     */
    @VisibleForTesting
    public static ExecutorService replaceExecutorForTesting(ExecutorService replacement) {
        ExecutorService replaced = APP.executor;
        boolean restoring = replacement == APP.own;
        APP.executor = replacement;
        QUEUE.executor = restoring ? QUEUE.own : replacement;
        return replaced;
    }

    /**
     * Runs {@code write} on the database thread, after the work already asked for. A write that
     * fails (a full disk, a constraint) is logged: thrown on the database thread, it ended the app.
     */
    public static void write(Runnable write) {
        APP.write(write);
    }

    // Where read answers; replaced by tests that run everything in place
    private static volatile Executor mainThread = AppExecutors.main();

    @VisibleForTesting
    public static Executor replaceMainThreadForTesting(Executor replacement) {
        Executor replaced = mainThread;
        mainThread = replacement;
        return replaced;
    }

    /**
     * Runs {@code read} on the database thread after the work already asked for, and hands its
     * answer to {@code onAnswer} on the main thread; {@code fallback} when SQLite fails (a full disk,
     * a corrupt or locked file). The form for the main thread (code health DATA-2).
     */
    public static <T> void read(Callable<T> read, T fallback, Consumer<T> onAnswer) {
        APP.read(read, fallback, onAnswer);
    }

    /**
     * Runs {@code read} on the database thread after the work already asked for, and waits for its
     * answer; {@code fallback} if the wait is interrupted. On the database thread itself it runs at
     * once, since waiting there would wait for itself. Not on the main thread: debug builds report it
     * there (use {@link #read(Callable, Object, Consumer)}), since the wait is behind every write
     * queued before it.
     */
    public static <T> T read(Callable<T> read, T fallback) {
        return APP.read(read, fallback);
    }

    // SQLite's own failures (a full disk, a corrupt or locked file) answer the fallback, as for an
    // interrupted read: thrown, they ended the app wherever the read was made, often the main
    // thread. Anything else is a bug and is thrown on the caller's thread.
    private static <T> T failed(Throwable cause, T fallback) {
        if (cause instanceof SQLException) {
            Log.e(TAG, "Database read failed", cause);
            return fallback;
        }
        throw rethrown(cause);
    }

    private static RuntimeException rethrown(Throwable cause) {
        if (cause instanceof RuntimeException) return (RuntimeException) cause;
        if (cause instanceof Error) throw (Error) cause;
        return new RuntimeException(cause);
    }
}

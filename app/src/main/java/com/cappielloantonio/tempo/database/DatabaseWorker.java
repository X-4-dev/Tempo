package com.cappielloantonio.tempo.database;

import android.database.SQLException;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where the repositories run their Room calls: one thread, so writes land in the order they were
 * asked for and a read sees every write asked for before it. Each call used to start a thread of
 * its own (and join it, for a read), so two quick writes, such as clearing the queue and then
 * storing the next one, could land in either order.
 */
public final class DatabaseWorker {
    private static final String TAG = "DatabaseWorker";

    private DatabaseWorker() {}

    private static volatile Thread worker;

    private static volatile ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "tempo-database");
        worker = thread;
        return thread;
    });

    /**
     * Runs the database work on {@code replacement} from now on, such as a direct executor service
     * so that a test's work runs inside the call. Returns the executor it replaces, to put back.
     */
    @VisibleForTesting
    public static ExecutorService replaceExecutorForTesting(ExecutorService replacement) {
        ExecutorService replaced = executor;
        executor = replacement;
        return replaced;
    }

    /**
     * Runs {@code write} on the database thread, after the work already asked for. A write that
     * fails (a full disk, a constraint) is logged: thrown on the database thread, it ended the app.
     */
    public static void write(Runnable write) {
        executor.execute(() -> {
            try {
                write.run();
            } catch (RuntimeException e) {
                Log.e(TAG, "Database write failed", e);
            }
        });
    }

    /**
     * Runs {@code read} on the database thread after the work already asked for, and waits for its
     * answer; {@code fallback} if the wait is interrupted. On the database thread itself it runs at
     * once, since waiting there would wait for itself.
     */
    public static <T> T read(Callable<T> read, T fallback) {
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

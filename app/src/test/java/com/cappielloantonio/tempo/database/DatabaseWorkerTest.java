package com.cappielloantonio.tempo.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.database.sqlite.SQLiteDiskIOException;
import android.database.sqlite.SQLiteFullException;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Runs on the real database thread: the order of writes and reads is what is under test. */
public class DatabaseWorkerTest {
    @Test
    public void writesLandInTheOrderTheyWereAskedFor() throws InterruptedException {
        List<Integer> landed = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < 50; i++) {
            int write = i;
            DatabaseWorker.write(() -> landed.add(write));
        }
        CountDownLatch done = new CountDownLatch(1);
        DatabaseWorker.write(done::countDown);

        assertTrue(done.await(5, TimeUnit.SECONDS));
        for (int i = 0; i < 50; i++) assertEquals(i, (int) landed.get(i));
    }

    @Test
    public void aReadSeesEveryWriteAskedForBeforeIt() {
        List<String> table = new ArrayList<>();
        DatabaseWorker.write(() -> {
            sleep();
            table.add("cleared");
        });
        DatabaseWorker.write(() -> table.add("stored"));

        List<String> read = DatabaseWorker.read(() -> new ArrayList<>(table), null);

        assertEquals(Arrays.asList("cleared", "stored"), read);
    }

    @Test
    public void theQueueLaneDoesNotWaitBehindTheAppLane() throws InterruptedException {
        // Code health PB-1: a tap's queue work isn't held up by library and sync writes
        CountDownLatch release = new CountDownLatch(1);
        DatabaseWorker.write(() -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertEquals("queue", DatabaseWorker.queue().read(() -> "queue", "fallback"));
            // And it can read inside its own writes, as the app lane can
            CountDownLatch done = new CountDownLatch(1);
            String[] nested = new String[1];
            DatabaseWorker.queue().write(() -> {
                nested[0] = DatabaseWorker.queue().read(() -> "nested", "fallback");
                done.countDown();
            });
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals("nested", nested[0]);
        } finally {
            release.countDown();
        }
    }

    @Test
    public void aReadInsideAWriteRunsAtOnce() throws InterruptedException {
        String[] answer = new String[1];
        CountDownLatch done = new CountDownLatch(1);

        DatabaseWorker.write(() -> {
            // Waiting for the database thread from the database thread would never end
            answer[0] = DatabaseWorker.read(() -> "nested", "fallback");
            done.countDown();
        });

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("nested", answer[0]);
    }

    @Test
    public void aFailingReadThrowsOnTheCallersThread() {
        IllegalStateException failure = new IllegalStateException("corrupt");

        try {
            DatabaseWorker.read(() -> {
                throw failure;
            }, null);
            fail("the read's exception was swallowed");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
    }

    @Test
    public void aDatabaseFailureInAReadAnswersTheFallback() {
        assertEquals("fallback", DatabaseWorker.read(() -> {
            throw new SQLiteDiskIOException("disk I/O error");
        }, "fallback"));
    }

    @Test
    public void aFailingWriteDoesNotStopTheWritesAfterIt() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);

        DatabaseWorker.write(() -> {
            throw new SQLiteFullException("database or disk is full");
        });
        DatabaseWorker.write(() -> {
            throw new IllegalStateException("a bug");
        });
        DatabaseWorker.write(done::countDown);

        // Thrown on the database thread, the first one ended the app
        assertTrue(done.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void anInterruptedReadAnswersTheFallback() {
        CountDownLatch release = new CountDownLatch(1);
        DatabaseWorker.write(() -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });

        Thread.currentThread().interrupt();
        String answer = DatabaseWorker.read(() -> "late", "fallback");
        release.countDown();

        assertEquals("fallback", answer);
        // The interrupt is kept for the caller, and cleared here for the next test
        assertTrue(Thread.interrupted());
    }

    @Test
    public void aNullAnswerIsAnAnswer() {
        assertNull(DatabaseWorker.read(() -> null, "fallback"));
    }

    private static void sleep() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException ignored) {
        }
    }

    // ---- The read for the main thread: answers there, never blocks (code health DATA-2) ----------

    @Test
    public void anAsyncReadSeesEveryWriteBeforeItAndAnswersThroughTheMainThread() throws InterruptedException {
        List<String> table = Collections.synchronizedList(new ArrayList<>());
        List<Runnable> posted = Collections.synchronizedList(new ArrayList<>());
        java.util.concurrent.Executor main = DatabaseWorker.replaceMainThreadForTesting(posted::add);
        try {
            DatabaseWorker.write(() -> {
                sleep();
                table.add("stored");
            });
            List<List<String>> answers = new ArrayList<>();
            DatabaseWorker.read(() -> new ArrayList<>(table), null, answers::add);

            CountDownLatch done = new CountDownLatch(1);
            DatabaseWorker.write(done::countDown);
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertTrue("answered only on the main thread", answers.isEmpty());

            posted.forEach(Runnable::run);
            assertEquals(Collections.singletonList(Collections.singletonList("stored")), answers);
        } finally {
            DatabaseWorker.replaceMainThreadForTesting(main);
        }
    }

    @Test
    public void anAsyncReadThatSQLiteFailsAnswersTheFallback() throws InterruptedException {
        java.util.concurrent.Executor main = DatabaseWorker.replaceMainThreadForTesting(Runnable::run);
        try {
            List<String> answers = Collections.synchronizedList(new ArrayList<>());
            CountDownLatch answered = new CountDownLatch(1);
            DatabaseWorker.read(() -> {
                throw new android.database.SQLException("disk full");
            }, "fallback", answer -> {
                answers.add(answer);
                answered.countDown();
            });

            assertTrue(answered.await(5, TimeUnit.SECONDS));
            assertEquals(Collections.singletonList("fallback"), answers);
        } finally {
            DatabaseWorker.replaceMainThreadForTesting(main);
        }
    }
}

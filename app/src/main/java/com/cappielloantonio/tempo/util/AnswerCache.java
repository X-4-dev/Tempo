package com.cappielloantonio.tempo.util;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * One request's answer, shared by every caller that asks while it is on its way or for a while
 * after it answered (code health DATA-9: the one cache policy). Several screens asking for the same
 * list at about the same time send one request.
 *
 * <ul>
 *   <li>A failed request (a null answer) is handed to those waiting and not kept, so the next caller
 *       asks again: every read answers (DATA-1).</li>
 *   <li>{@link #invalidate} drops the kept answer and any answer to a request sent before it; callers
 *       still waiting are asked for again. Something that changes the data calls it.</li>
 *   <li>{@link #clearedOnAccountSwitch} makes a switch of account invalidate it (NET-2, NET-3).</li>
 * </ul>
 *
 * Thread-safe. A kept answer is handed out through {@code handOut}; a fresh one on the thread the
 * request answered on.
 */
public final class AnswerCache<T> {
    /** Sends the request, and hands its answer, or null for none, to {@code onAnswer}. */
    public interface Request<T> {
        void send(Consumer<T> onAnswer);
    }

    private final long keepMs;
    private final LongSupplier clock;
    private final Executor handOut;
    private final Request<T> request;
    @Nullable
    private final Consumer<T> onKept;

    private final List<Consumer<T>> waiting = new ArrayList<>();
    private boolean sent;
    // Moves on with every invalidate, so an answer to a request sent before then is dropped
    private int generation;
    private T kept;
    private long keptAt;

    /**
     * @param handOut runs the hand-out of a kept answer (the main thread's post, or {@code Runnable::run})
     * @param onKept  told of each answer kept, before the callers get it
     */
    public AnswerCache(long keepMs, LongSupplier clock, Executor handOut, Request<T> request, @Nullable Consumer<T> onKept) {
        this.keepMs = keepMs;
        this.clock = clock;
        this.handOut = handOut;
        this.request = request;
        this.onKept = onKept;
    }

    public AnswerCache(long keepMs, LongSupplier clock, Executor handOut, Request<T> request) {
        this(keepMs, clock, handOut, request, null);
    }

    /** Clears this cache whenever the account changes; returns it. */
    public AnswerCache<T> clearedOnAccountSwitch() {
        AccountScope.onSwitch(this::invalidate);
        return this;
    }

    /** Hands {@code onAnswer} the kept answer if it is recent enough, or the answer to the request on its way, or to a new one. */
    public void get(Consumer<T> onAnswer) {
        T shared;
        boolean send = false;
        synchronized (this) {
            shared = kept != null && clock.getAsLong() - keptAt < keepMs ? kept : null;
            if (shared == null) {
                kept = null;
                waiting.add(onAnswer);
                if (!sent) send = sent = true;
            }
        }

        if (shared != null) handOut.execute(() -> onAnswer.accept(shared));
        else if (send) send();
    }

    /** Drops the kept answer and any answer still on its way; those waiting are asked for again. */
    public void invalidate() {
        boolean resend;
        synchronized (this) {
            generation++;
            kept = null;
            resend = !waiting.isEmpty();
            sent = resend;
        }

        if (resend) send();
    }

    /** Forgets everything, those waiting too: for a test, whose requests may never answer. */
    @VisibleForTesting
    public void reset() {
        synchronized (this) {
            generation++;
            kept = null;
            sent = false;
            waiting.clear();
        }
    }

    private void send() {
        int sentGeneration;
        synchronized (this) {
            sentGeneration = generation;
        }

        request.send(answer -> finish(sentGeneration, answer));
    }

    private void finish(int sentGeneration, T answer) {
        List<Consumer<T>> answered;
        synchronized (this) {
            if (sentGeneration != generation) return;

            sent = false;
            answered = new ArrayList<>(waiting);
            waiting.clear();
            if (answer != null) {
                kept = answer;
                keptAt = clock.getAsLong();
                if (onKept != null) onKept.accept(answer);
            }
        }

        for (Consumer<T> caller : answered) caller.accept(answer);
    }
}

package com.cappielloantonio.tempo.util;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * One request's answer shared by every caller that asks while it is on its way, or for a while
 * after it answered. Several screens asked the server for the same list on their own (Home's
 * pinned playlists, Library's sample and the catalogue; Library's genre sample, the genre page and
 * the genre filter), and Home and Library again each time they were shown again.
 *
 * Answers are kept per key (the Subsonic client, which is replaced when the server or account
 * changes), so another server's answer is never handed out. A failed request answers null to those
 * waiting for it and is not kept, so the next caller asks again. Main thread only: requests are
 * sent and answered there.
 */
public final class SharedAnswer<T> {
    /** Sends the request, and hands its answer, or null for none, to {@code onAnswer}. */
    public interface Request<T> {
        void send(Consumer<T> onAnswer);
    }

    private final long keepMs;
    private final LongSupplier clock;

    private Object keptKey;
    private T kept;
    private long keptAt;

    private Object waitingKey;
    private List<Consumer<T>> waiting;

    public SharedAnswer(long keepMs, LongSupplier clock) {
        this.keepMs = keepMs;
        this.clock = clock;
    }

    /**
     * Hands {@code onAnswer} the kept answer for {@code key} if it is recent enough, or joins the
     * request for it already on its way, or else sends {@code request}.
     */
    public void get(Object key, Request<T> request, Consumer<T> onAnswer) {
        if (kept != null && key == keptKey && clock.getAsLong() - keptAt < keepMs) {
            onAnswer.accept(kept);
            return;
        }

        if (waiting != null && key == waitingKey) {
            waiting.add(onAnswer);
            return;
        }

        List<Consumer<T>> callers = new ArrayList<>();
        callers.add(onAnswer);
        waiting = callers;
        waitingKey = key;

        request.send(answer -> {
            if (waiting == callers) waiting = null;
            if (answer != null) {
                kept = answer;
                keptKey = key;
                keptAt = clock.getAsLong();
            }
            for (Consumer<T> caller : callers) caller.accept(answer);
        });
    }

    /** The next {@link #get} asks the server again, such as after a change made in the app. */
    public void forget() {
        kept = null;
        keptKey = null;
    }
}

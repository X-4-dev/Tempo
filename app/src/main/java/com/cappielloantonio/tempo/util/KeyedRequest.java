package com.cappielloantonio.tempo.util;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One request kept for one key, such as the album or artist a page shows, so that redrawing the
 * page or coming back to it doesn't ask the server again. The request is sent again for a new key,
 * when it hasn't answered within {@link RequestGate#IN_FLIGHT_TIMEOUT_MS} (most repositories post
 * nothing on failure), or when its answer is one not worth keeping, such as the empty list some
 * repositories answer a failure with.
 *
 * A repository LiveData may start out holding a placeholder (an empty list); until that is
 * replaced the request counts as unanswered. Answers are always new objects.
 */
public final class KeyedRequest<T> {
    private final LongSupplier clock;
    private final Predicate<T> keep;

    private Object key;
    private LiveData<T> request;
    private T placeholder;
    private long sentAt;

    public KeyedRequest(LongSupplier clock) {
        this(clock, answer -> true);
    }

    /** @param keep whether an answer is kept; one that isn't is asked for again on the next read */
    public KeyedRequest(LongSupplier clock, Predicate<T> keep) {
        this.clock = clock;
        this.keep = keep;
    }

    /** The request for {@code key}: the one kept, or a new one from {@code send}. */
    public LiveData<T> get(Object key, Supplier<LiveData<T>> send) {
        long now = clock.getAsLong();

        if (request == null || !Objects.equals(this.key, key) || needsResend(now)) {
            this.key = key;
            request = send.get();
            placeholder = request.getValue();
            sentAt = now;
        }

        return request;
    }

    /** The answer kept for {@code key}, or null while there is none. */
    @Nullable
    public T answer(Object key) {
        if (request == null || !Objects.equals(this.key, key)) return null;

        T value = request.getValue();
        return value != placeholder ? value : null;
    }

    private boolean needsResend(long now) {
        T value = request.getValue();
        if (value == placeholder) return now - sentAt >= RequestGate.IN_FLIGHT_TIMEOUT_MS;
        return !keep.test(value);
    }
}

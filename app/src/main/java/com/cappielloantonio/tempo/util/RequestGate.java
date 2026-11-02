package com.cappielloantonio.tempo.util;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Keeps a view model from sending a request again while an earlier one is on its way: in flight
 * until it is answered or forgotten. Every read answers, null when it fails (code health DATA-1), so
 * a request is never in flight for good; there is no timeout to wait out.
 */
public final class RequestGate {
    private final LongSupplier clock;
    private final Map<Object, Long> sentAt = new HashMap<>();

    public RequestGate(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * Records a request for {@code key} as sent now and returns when, or returns null while an
     * earlier one is still in flight.
     */
    @Nullable
    public Long trySend(Object key) {
        long now = clock.getAsLong();
        if (sentAt.containsKey(key)) return null;

        sentAt.put(key, now);
        return now;
    }

    /** The request for {@code key} sent at {@code sent} has answered, unless a later one replaced it. */
    public void answered(Object key, long sent) {
        sentAt.remove(key, sent);
    }

    /** Forgets the request for {@code key}, so the next {@link #trySend} sends at once. */
    public void forget(Object key) {
        sentAt.remove(key);
    }
}

package com.cappielloantonio.tempo.util;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Keeps a view model from sending a request again while an earlier one is on its way. Most
 * repository requests post nothing when they fail, so a request counts as in flight until it is
 * answered or {@link #IN_FLIGHT_TIMEOUT_MS} has passed; after that the next read sends it again,
 * instead of a failed request leaving the screen empty for the rest of the session.
 */
public final class RequestGate {
    public static final long IN_FLIGHT_TIMEOUT_MS = 30_000;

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
        Long sent = sentAt.get(key);
        if (sent != null && now - sent < IN_FLIGHT_TIMEOUT_MS) return null;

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

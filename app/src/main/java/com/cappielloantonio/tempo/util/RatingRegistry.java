package com.cappielloantonio.tempo.util;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The ratings the server accepted in this session, on top of what a song held when it was read. A
 * page keeps the songs it loaded, so a song rated from its sheet and then queued, played or
 * downloaded from that page would save the rating it had before.
 */
public final class RatingRegistry {
    private static final Map<String, Integer> ratings = new ConcurrentHashMap<>();

    private RatingRegistry() {
    }

    /** @param rating as sent to the server: 0 clears it */
    public static void set(String id, int rating) {
        ratings.put(id, rating);
    }

    /** The song's rating: the accepted one if there is one, else {@code read}. Null when it has none. */
    @Nullable
    public static Integer resolve(@Nullable String id, @Nullable Integer read) {
        Integer accepted = id != null ? ratings.get(id) : null;
        if (accepted == null) return read;
        return accepted > 0 ? accepted : null;
    }

    /** Logging out: the next account has its own ratings. */
    public static void clear() {
        ratings.clear();
    }
}

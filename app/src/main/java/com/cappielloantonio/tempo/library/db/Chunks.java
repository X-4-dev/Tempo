package com.cappielloantonio.tempo.library.db;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits lists bound into SQL so that no statement binds more than {@link #MAX} values: Android 11
 * ships SQLite 3.28, which allows 999 (Robolectric's newer SQLite allows far more, so tests don't
 * catch a breach).
 */
public final class Chunks {
    public static final int MAX = 900;

    private Chunks() {
    }

    /** Consecutive sublists of at most {@code size} items; none for an empty list. */
    public static <T> List<List<T>> of(List<T> list, int size) {
        List<List<T>> chunks = new ArrayList<>();
        for (int start = 0; start < list.size(); start += size) {
            chunks.add(list.subList(start, Math.min(list.size(), start + size)));
        }
        return chunks;
    }
}

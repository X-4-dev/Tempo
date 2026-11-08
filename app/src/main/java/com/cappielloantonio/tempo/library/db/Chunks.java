package com.cappielloantonio.tempo.library.db;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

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
        // A size of 0 looped for ever (LIB-7)
        if (size <= 0) throw new IllegalArgumentException("chunk size " + size);
        List<List<T>> chunks = new ArrayList<>();
        for (int start = 0; start < list.size(); start += size) {
            chunks.add(list.subList(start, Math.min(list.size(), start + size)));
        }
        return chunks;
    }

    /** {@code read} of each chunk of at most {@code size} items, the answers in order (code health LIB-D6). */
    public static <T, R> List<R> collect(List<T> items, int size, Function<List<T>, List<R>> read) {
        List<R> all = new ArrayList<>();
        for (List<T> chunk : of(items, size)) all.addAll(read.apply(chunk));
        return all;
    }

    /** {@code write} for each chunk of at most {@code size} items. */
    public static <T> void each(List<T> items, int size, Consumer<List<T>> write) {
        for (List<T> chunk : of(items, size)) write.accept(chunk);
    }
}

package com.cappielloantonio.tempo.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Listeners held weakly: a list's adapter isn't told when its fragment's view goes, so it can't be
 * relied on to stop listening; one nobody else holds is let go. Keep a listener in a field of what
 * listens. Safe from any thread.
 */
final class WeakListeners<L> {
    private final Set<L> listeners = Collections.newSetFromMap(new WeakHashMap<>());

    void add(L listener) {
        synchronized (listeners) {
            listeners.add(listener);
        }
    }

    void remove(L listener) {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    /** Runs {@code call} for each listener, outside the lock: it may add or remove one. */
    void tell(Consumer<L> call) {
        List<L> told;
        synchronized (listeners) {
            told = new ArrayList<>(listeners);
        }
        told.forEach(call);
    }
}

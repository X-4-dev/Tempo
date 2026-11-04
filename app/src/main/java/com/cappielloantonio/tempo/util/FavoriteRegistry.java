package com.cappielloantonio.tempo.util;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;

/**
 * The user's own stars and unstars, on top of what the server last said (see {@link #resolve}).
 * Lists showing an item {@link #listen} for its star changing, so a shown row follows a star set
 * elsewhere, such as from the row's sheet (code health LIB-D1, J8).
 */
public final class FavoriteRegistry {
    public enum Kind {SONG, ALBUM, ARTIST}

    /** Told that the item's resolved star may have changed. On the thread that changed it: post to the main one. */
    public interface Listener {
        void changed(Kind kind, String id);
    }

    // Held weakly: a list's adapter isn't told when its fragment's view goes, so it can't be relied on
    // to stop listening; one nobody else holds is let go
    private static final Set<Listener> listeners = Collections.newSetFromMap(new WeakHashMap<>());

    // One request's decision and the one before it. A refusal strikes its own record and, skipping
    // records already struck, the unaccepted records beneath it that carry the same decision, since
    // those are earlier attempts at the same decision. Any other failed request is withdrawn alone
    // unless the retry queue takes over its decision, and a decision handed to that queue strikes the
    // pending records above the newest accepted one that say the opposite. Resolve reads past struck
    // records. A record the server accepted is never struck, and accepting one lifts a strike it
    // took while its request was still open.
    public static final class Record {
        private final Kind kind;
        private final String id;
        private final String key;
        private final boolean starred;
        private final Record previous;
        private boolean accepted;
        private boolean struck;

        private Record(Kind kind, String id, boolean starred, Record previous) {
            this.kind = kind;
            this.id = id;
            this.key = key(kind, id);
            this.starred = starred;
            this.previous = previous;
        }
    }

    private static final Map<String, Record> records = new HashMap<>();

    private FavoriteRegistry() {
    }

    public static synchronized Record set(Kind kind, String id, boolean isStarred) {
        if (id == null) return null;
        String key = key(kind, id);
        Record record = new Record(kind, id, isStarred, records.get(key));
        records.put(key, record);
        changed(kind, id);
        return record;
    }

    public static synchronized boolean resolve(Kind kind, String id, boolean serverSaysStarred) {
        Record live = id != null ? surviving(records.get(key(kind, id))) : null;
        return live != null ? live.starred : serverSaysStarred;
    }

    public static synchronized boolean isCurrent(Record record) {
        return record != null && surviving(records.get(record.key)) == record;
    }

    public static synchronized void accept(Record record) {
        if (record == null) return;
        record.accepted = true;
        record.struck = false;
        changed(record.kind, record.id);
    }

    public static synchronized void strike(Record record) {
        if (record == null) return;
        for (Record r = record; r != null; r = r.previous) {
            if (r.struck) continue;
            if (r.accepted || r.starred != record.starred) break;
            r.struck = true;
        }
        changed(record.kind, record.id);
    }

    public static synchronized void withdraw(Record record) {
        if (record == null || record.accepted) return;
        record.struck = true;
        changed(record.kind, record.id);
    }

    public static synchronized void supersede(Kind kind, String id, boolean isStarred) {
        if (id == null) return;
        for (Record r = records.get(key(kind, id)); r != null && !r.accepted; r = r.previous) {
            if (r.starred != isStarred) r.struck = true;
        }
        changed(kind, id);
    }

    public static synchronized void clear() {
        records.clear();
    }

    /**
     * Tells {@code listener} of every change from now on, until {@link #unlisten} or until nothing
     * else holds it (it is held weakly: keep it in a field of what listens).
     */
    public static void listen(Listener listener) {
        synchronized (listeners) {
            listeners.add(listener);
        }
    }

    public static void unlisten(Listener listener) {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    // Listeners only post to the main thread, so telling them under the lock is fine
    private static void changed(Kind kind, String id) {
        List<Listener> told;
        synchronized (listeners) {
            told = new ArrayList<>(listeners);
        }
        for (Listener listener : told) listener.changed(kind, id);
    }

    private static Record surviving(Record record) {
        while (record != null && record.struck) record = record.previous;
        return record;
    }

    private static String key(Kind kind, String id) {
        return kind.name() + ":" + id;
    }
}

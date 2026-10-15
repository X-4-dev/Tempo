package com.cappielloantonio.tempo.glide;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Priority;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Which lists' covers Glide loads first. Home lays out every section at once, so the covers of
 * sections far below the screen were asked for together with the ones on it. Glide runs the
 * queued loads by priority, so a list marked here (Home's first sections) is served first.
 * Main thread only; a list nobody marked has Glide's usual priority.
 */
public final class CoverPriority {
    private static final Map<RecyclerView.Adapter<?>, Priority> priorities = new WeakHashMap<>();

    private CoverPriority() {
    }

    public static void set(RecyclerView.Adapter<?> adapter, Priority priority) {
        priorities.put(adapter, priority);
    }

    public static Priority of(@Nullable RecyclerView.Adapter<?> adapter) {
        Priority priority = adapter != null ? priorities.get(adapter) : null;
        return priority != null ? priority : Priority.NORMAL;
    }
}

package com.cappielloantonio.tempo.util;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A long-press on one of Home's ranked sections (Most played, Last played, Recently added, New
 * releases, Your top songs) shows its next 20, in the same order, and the first 20 again after
 * the last (owner, 2026-10-28). Refetching gave the same 20, so the press looked like it did
 * nothing; shuffling would have broken the ranking. Each section asks for one page more than it
 * shows, up to {@link #PAGES} pages.
 */
public final class SamplePages {
    public static final int PAGE = 20;
    public static final int PAGES = 5;

    private final Map<String, Integer> shown = new HashMap<>();

    /** The page a long-press moves the section to: the next one, or the first after the last. */
    public int next(String section) {
        int page = (current(section) + 1) % PAGES;
        shown.put(section, page);
        return page;
    }

    /** Back to the first page: the section was loaded afresh. */
    public void reset(String section) {
        shown.remove(section);
    }

    public int current(String section) {
        Integer page = shown.get(section);
        return page != null ? page : 0;
    }

    /** How many to ask for to show {@code page}: every page up to it. */
    public static int size(int page) {
        return PAGE * (page + 1);
    }

    /**
     * Page {@code page} of the list as it came; the first page when the list doesn't reach that
     * far (the section has no more), and the section starts over from there.
     */
    @Nullable
    public <T> List<T> page(String section, int page, @Nullable List<T> all) {
        if (all == null) return null;
        int from = PAGE * page;
        if (from >= all.size()) {
            shown.put(section, 0);
            from = 0;
        }
        return new ArrayList<>(all.subList(from, Math.min(all.size(), from + PAGE)));
    }
}

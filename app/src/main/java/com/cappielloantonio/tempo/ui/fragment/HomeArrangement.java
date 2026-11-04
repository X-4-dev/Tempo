package com.cappielloantonio.tempo.ui.fragment;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Priority;
import com.cappielloantonio.tempo.glide.CoverPriority;
import com.cappielloantonio.tempo.model.HomeSector;
import com.cappielloantonio.tempo.util.Constants;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Home's sections in the order the user arranged them (code health UI-D, out of HomeTabMusicFragment):
 * set up in that order (the first on screen asks first), laid out in it, and the first screen's covers
 * loaded first. The arrangement is the view model's {@code getHomeSectorList()}; null until the user
 * has arranged Home, when the layout's own order holds.
 */
final class HomeArrangement {
    // Enough to fill a phone's first screen of Home
    static final int FIRST_SCREEN_SECTIONS = 2;

    private final Supplier<List<HomeSector>> arranged;
    private List<HomeSection> sections = Collections.emptyList();

    HomeArrangement(@NonNull Supplier<List<HomeSector>> arranged) {
        this.arranged = arranged;
    }

    @Nullable
    HomeSection section(String id) {
        for (HomeSection section : sections) if (section.id.equals(id)) return section;
        return null;
    }

    /**
     * Takes Home's sections and sets up those not hidden (by {@code hidden}), in the arranged order;
     * those the arrangement doesn't name (not arranged yet, or new since) after, in the table's order.
     */
    void setUp(@NonNull List<HomeSection> table, @NonNull Predicate<String> hidden) {
        sections = table;
        List<HomeSection> waiting = new ArrayList<>(sections);
        List<HomeSector> order = arranged.get();
        if (order != null) {
            for (HomeSector sector : order) {
                HomeSection section = section(sector.getId());
                if (section != null && waiting.remove(section) && !hidden.test(section.id)) section.setUp();
            }
        }
        for (HomeSection section : waiting) if (!hidden.test(section.id)) section.setUp();
    }

    /** Lets go of the sections (they hold the view's panels and adapters). */
    void clear() {
        sections = Collections.emptyList();
    }

    /**
     * Lays the shown sections out in {@code container} in the arranged order, between {@code above}
     * (the starred-sync cards, which show and hide themselves) and {@code below} (the rearrange
     * button); then marks the first screen's covers. With no arrangement the layout stays as it is.
     */
    void layOut(@NonNull ViewGroup container, @NonNull List<View> above, @NonNull View below) {
        List<HomeSector> order = arranged.get();
        if (order != null) {
            container.removeAllViews();
            // The starred-sync cards are not sectors but live in the same container: put them back
            // on top. They used to vanish once Home was rearranged.
            for (View view : above) container.addView(view);
            for (HomeSector sector : order) {
                if (!sector.isVisible()) continue;
                HomeSection section = section(sector.getId());
                if (section != null) container.addView(section.panel);
            }
            container.addView(below);
        }
        markFirstScreenCovers();
    }

    /** The covers of the first sections on screen load before those further down (CoverPriority). */
    private void markFirstScreenCovers() {
        List<String> shown = new ArrayList<>();
        List<HomeSector> order = arranged.get();
        if (order != null) {
            for (HomeSector sector : order) {
                if (sector.isVisible()) shown.add(sector.getId());
            }
        } else {
            // The layout's own order
            shown.add(Constants.HOME_SECTOR_DISCOVERY);
            shown.add(Constants.HOME_SECTOR_MADE_FOR_YOU);
        }

        for (int i = 0; i < shown.size(); i++) {
            Priority priority = i < FIRST_SCREEN_SECTIONS ? Priority.HIGH : Priority.NORMAL;
            // Flashback's decades have no covers
            if (Constants.HOME_SECTOR_FLASHBACK.equals(shown.get(i))) continue;
            HomeSection section = section(shown.get(i));
            RecyclerView.Adapter<?> adapter = section != null ? section.adapter() : null;
            if (adapter != null) CoverPriority.set(adapter, priority);
        }
    }
}

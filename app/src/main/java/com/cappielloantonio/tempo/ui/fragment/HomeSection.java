package com.cappielloantonio.tempo.ui.fragment;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import java.util.function.Supplier;

/**
 * One of Home's sections (code health UI-B6): its id (Constants.HOME_SECTOR_…), its panel, and how it
 * is set up. Setting up asks for its content and gives the adapter showing it. HomeTabMusicFragment keeps them in one table, in place of
 * three switches over the ids (set up, arrange, which adapter) and fourteen init methods.
 */
final class HomeSection {
    final String id;
    final View panel;
    private final Supplier<RecyclerView.Adapter<?>> setUp;
    @Nullable
    private RecyclerView.Adapter<?> adapter;
    private boolean setUpDone;

    HomeSection(@NonNull String id, @NonNull View panel, @NonNull Supplier<RecyclerView.Adapter<?>> setUp) {
        this.id = id;
        this.panel = panel;
        this.setUp = setUp;
    }

    /** Sets the section up (it asks for its content now); once only. */
    void setUp() {
        if (setUpDone) return;
        setUpDone = true;
        adapter = setUp.get();
    }

    /** The adapter showing the section's items, once set up; null before. */
    @Nullable
    RecyclerView.Adapter<?> adapter() {
        return adapter;
    }
}

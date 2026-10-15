package com.cappielloantonio.tempo.ui.fragment.pager;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Home's tabs. Each has a stable id, so a tab added or removed later (see {@link #setPages}) leaves
 * the others' fragments as they are: rebuilding the pager to hide the Radio tab recreated the Music
 * tab, its sections set up again and every cover reloaded.
 */
@OptIn(markerClass = UnstableApi.class)
public class HomePager extends FragmentStateAdapter {
    private static final String TAG = "HomePager";

    public static final class Page {
        final long id;
        final Supplier<Fragment> fragment;
        final String title;
        final int icon;

        public Page(long id, Supplier<Fragment> fragment, String title, int icon) {
            this.id = id;
            this.fragment = fragment;
            this.title = title;
            this.icon = icon;
        }
    }

    private final List<Page> pages = new ArrayList<>();

    public HomePager(@NonNull Fragment fragment) {
        super(fragment);
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        return pages.get(position).fragment.get();
    }

    @Override
    public int getItemCount() {
        return pages.size();
    }

    @Override
    public long getItemId(int position) {
        return pages.get(position).id;
    }

    @Override
    public boolean containsItem(long itemId) {
        for (Page page : pages) {
            if (page.id == itemId) return true;
        }
        return false;
    }

    @SuppressWarnings("NotifyDataSetChanged")
    public void setPages(List<Page> pages) {
        this.pages.clear();
        this.pages.addAll(pages);
        notifyDataSetChanged();
    }

    public String getPageTitle(int position) {
        return pages.get(position).title;
    }

    public Integer getPageIcon(int position) {
        return pages.get(position).icon;
    }
}

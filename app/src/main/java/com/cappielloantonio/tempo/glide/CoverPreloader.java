package com.cappielloantonio.tempo.glide;

import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.ListPreloader;
import com.bumptech.glide.RequestBuilder;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.Collections;
import java.util.List;

/**
 * Starts the covers a few rows past what a list shows, in the direction it scrolls, so a row
 * scrolled into view finds its cover loaded or on its way. The rows' text comes from the local
 * library at once; the covers were what kept a long list grey. Asking early also queues a cover
 * the server hasn't resolved yet, so it is usually ready by the time its row is drawn.
 *
 * A preload is the request the row itself makes (the same address, size, options and priority),
 * so it fills the caches the row reads, and a row that catches up with its preload joins it at
 * its own priority. Preloads run on the page's Glide, so they stop with the page.
 * Glide's own RecyclerViewPreloader does the same in a library of its own; this is its scroll
 * listener over Glide's ListPreloader.
 */
public final class CoverPreloader extends RecyclerView.OnScrollListener {
    /** Covers started ahead of the visible ones: four rows of a two-column grid. */
    static final int AHEAD = 8;

    /** The cover at a list position. */
    public interface Covers {
        /** Its cover id, or null for none or a row not loaded yet; must not make the list load more. */
        @Nullable
        String at(int position);
    }

    private final ListPreloader<String> preloader;
    @IdRes
    private final int coverView;
    private int lastFirst = -1;
    private int lastCount = -1;
    private int lastTotal = -1;

    private CoverPreloader(ListPreloader<String> preloader, @IdRes int coverView) {
        this.preloader = preloader;
        this.coverView = coverView;
    }

    /**
     * Preloads the covers of a list whose rows load theirs with
     * {@code CustomGlideRequest.Builder.from(context or holder, cover, type).build()} into the
     * view {@code coverView}. Its layout manager must be a LinearLayoutManager (grids are too).
     */
    public static void attach(RecyclerView list, @IdRes int coverView, CustomGlideRequest.ResourceType type, Covers covers) {
        attach(list, coverView, type, covers, false);
    }

    /**
     * As {@link #attach(RecyclerView, int, CustomGlideRequest.ResourceType, Covers)}, for rows that
     * draw their photo round with {@link CustomGlideRequest#circle} when {@code round}: the preload
     * crops the same way, or the row would find nothing of it in the memory cache.
     */
    public static void attach(RecyclerView list, @IdRes int coverView, CustomGlideRequest.ResourceType type, Covers covers, boolean round) {
        // Data saving loads no covers
        if (Preferences.isDataSavingMode()) return;

        ListPreloader.PreloadModelProvider<String> models = new ListPreloader.PreloadModelProvider<String>() {
            @NonNull
            @Override
            public List<String> getPreloadItems(int position) {
                String cover = covers.at(position);
                return cover != null ? Collections.singletonList(cover) : Collections.emptyList();
            }

            @Nullable
            @Override
            public RequestBuilder<?> getPreloadRequestBuilder(@NonNull String cover) {
                RequestBuilder<Drawable> request = CustomGlideRequest.Builder.from(list, cover, type).build();
                return round ? CustomGlideRequest.circle(list.getContext(), request) : request;
            }
        };
        // Every row's cover is the size of the one laid out: a preload asks for the row's size
        ListPreloader.PreloadSizeProvider<String> sizes = (cover, adapterPosition, perItemPosition) -> coverSize(list, coverView);

        list.addOnScrollListener(new CoverPreloader(new ListPreloader<>(Glide.with(list), models, sizes, AHEAD), coverView));
    }

    @Override
    public void onScrolled(@NonNull RecyclerView list, int dx, int dy) {
        RecyclerView.LayoutManager layout = list.getLayoutManager();
        RecyclerView.Adapter<?> adapter = list.getAdapter();
        if (!(layout instanceof LinearLayoutManager) || adapter == null) return;

        int first = ((LinearLayoutManager) layout).findFirstVisibleItemPosition();
        if (first == RecyclerView.NO_POSITION) return;
        // ListPreloader skips a row it has no size for, yet counts it as done: wait for a laid-out
        // cover (a grid's square covers get their height only as they are first drawn)
        if (coverSize(list, coverView) == null) return;
        int count = Math.abs(first - ((LinearLayoutManager) layout).findLastVisibleItemPosition());
        int total = adapter.getItemCount();

        // As Glide's RecyclerToListViewScrollListener: only a change of what is shown preloads
        if (first == lastFirst && count == lastCount && total == lastTotal) return;
        lastFirst = first;
        lastCount = count;
        lastTotal = total;
        preloader.onScroll(null, first, count, total);
    }

    /** The size a row's cover is loaded at (as Glide's ViewTarget measures it), or null before one is laid out. */
    @Nullable
    static int[] coverSize(RecyclerView list, @IdRes int coverView) {
        for (int i = 0; i < list.getChildCount(); i++) {
            View cover = list.getChildAt(i).findViewById(coverView);
            if (cover == null) continue;
            int width = cover.getWidth() - cover.getPaddingLeft() - cover.getPaddingRight();
            int height = cover.getHeight() - cover.getPaddingTop() - cover.getPaddingBottom();
            if (width > 0 && height > 0) return new int[]{width, height};
        }
        return null;
    }
}

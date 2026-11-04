package com.cappielloantonio.tempo.util;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;

/**
 * Keeps the end of every page {@code spacing_lg} above what covers the screen's foot: the bottom
 * navigation, and the mini-player while there is one. Pages reserved a fixed 164dp, a gap under
 * their last item that grew when the player was closed (owner, 2026-10-22). A view marks itself in
 * its layout: {@code android:tag="end_above_bottom_bars"} takes the space as bottom padding (a list
 * or a page's scrolling column), {@code "clear_bottom_bars"} as a bottom margin (a fast scrollbar
 * beside a list). The player coming pushes the end of a page up, and it going takes the space away.
 */
public final class BottomBars {
    public static final String PADDING = "end_above_bottom_bars";
    public static final String MARGIN = "clear_bottom_bars";

    private BottomBars() {
    }

    /** Applies the space to the marked views of every fragment the activity shows, nested ones too. */
    public static void install(FragmentActivity activity, LiveData<Integer> cover) {
        install(activity, () -> cover);
    }

    /** As {@link #install(FragmentActivity, LiveData)}, each new view following the space {@code cover} gives then. */
    public static void install(FragmentActivity activity, java.util.function.Supplier<LiveData<Integer>> cover) {
        activity.getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewCreated(@NonNull FragmentManager manager, @NonNull Fragment fragment, @NonNull View view, @Nullable Bundle savedInstanceState) {
                follow(fragment.getViewLifecycleOwner(), cover.get(), view, fragment);
            }
        }, true);
    }

    /** Applies the space to the marked views under {@code root} while {@code owner} lives. */
    public static void follow(LifecycleOwner owner, LiveData<Integer> cover, View root) {
        follow(owner, cover, root, null);
    }

    // Only {@code page}'s own views, when given. A nested fragment's view can already be inside its
    // parent's (every page in the NavHostFragment after a rotation), and it follows its own views: the
    // parent's longer lifecycle kept the page's list, and so the page, after it had gone
    private static void follow(LifecycleOwner owner, LiveData<Integer> cover, View root, @Nullable Fragment page) {
        boolean marked = PADDING.equals(root.getTag()) || MARGIN.equals(root.getTag());
        if (marked && (page == null || FragmentManager.findFragment(root) == page)) {
            keepClear(owner, cover, root, MARGIN.equals(root.getTag()));
        }

        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) follow(owner, cover, group.getChildAt(i), page);
        }
    }

    private static void keepClear(LifecycleOwner owner, LiveData<Integer> cover, View view, boolean asMargin) {
        int gap = view.getResources().getDimensionPixelSize(R.dimen.spacing_lg);
        cover.observe(owner, pixels -> {
            if (pixels == null) return;
            int bottom = pixels + gap;

            if (asMargin) {
                ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
                if (params.bottomMargin == bottom) return;
                params.bottomMargin = bottom;
                view.setLayoutParams(params);
                return;
            }

            int change = bottom - view.getPaddingBottom();
            if (change == 0) return;

            View scroller = scrollerOf(view);
            // Within the gap counts as at the end: six rows on Downloads were all in sight with 8 px left
            // to scroll, and the player then covered the last one
            int left = scroller == null ? 0 : Math.max(0, distanceToEnd(scroller));
            boolean atEnd = scroller != null && left <= gap;
            view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), bottom);
            // A page at its end stays there, its last item above the player. Only if the end is no further
            // than this space, though: a page still loading has nothing to scroll either, and Home
            // opened scrolled by the player's height once its sections came
            if (atEnd && change > 0) scroller.post(() -> {
                if (distanceToEnd(scroller) <= change + left) scrollBy(scroller, change + left);
            });
        });
    }

    @Nullable
    private static View scrollerOf(View view) {
        View current = view;
        while (current != null) {
            if (current instanceof RecyclerView || current instanceof NestedScrollView || current instanceof ScrollView) return current;
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private static int distanceToEnd(View scroller) {
        if (scroller instanceof RecyclerView) {
            RecyclerView list = (RecyclerView) scroller;
            return list.computeVerticalScrollRange() - list.computeVerticalScrollOffset() - list.computeVerticalScrollExtent();
        }
        ViewGroup page = (ViewGroup) scroller;
        return page.getChildAt(0).getHeight() - page.getHeight() - page.getScrollY();
    }

    private static void scrollBy(View scroller, int pixels) {
        if (scroller instanceof RecyclerView) ((RecyclerView) scroller).smoothScrollBy(0, pixels);
        else if (scroller instanceof NestedScrollView) ((NestedScrollView) scroller).smoothScrollBy(0, pixels);
        else if (scroller instanceof ScrollView) ((ScrollView) scroller).smoothScrollBy(0, pixels);
    }
}

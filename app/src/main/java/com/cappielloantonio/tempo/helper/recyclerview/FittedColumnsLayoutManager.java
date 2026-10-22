package com.cappielloantonio.tempo.helper.recyclerview;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import androidx.recyclerview.widget.OrientationHelper;
import androidx.recyclerview.widget.RecyclerView;

/**
 * A sideways grid of tiles (genres, decades) whose columns are sized so that exactly
 * {@code columns} of them fill the list, with the list's padding on both sides. On a section
 * panel the fixed-width tiles used to run past the panel's right edge (owner, 2026-10-22).
 * Each tile's root sets its own gap with its end padding.
 */
public class FittedColumnsLayoutManager extends GridLayoutManager {
    private final int columns;

    public FittedColumnsLayoutManager(Context context, int rows, int columns) {
        super(context, rows, HORIZONTAL, false);
        this.columns = columns;
    }

    /**
     * A column's width in a list {@code listWidth} wide with this padding. Rounded up: rounded down,
     * the next column started a pixel inside the list and showed as a sliver at its edge.
     */
    public int columnWidth(int listWidth, int paddingStart, int paddingEnd) {
        return Math.max(0, (listWidth - paddingStart - paddingEnd + columns - 1) / columns);
    }

    @Override
    public boolean checkLayoutParams(RecyclerView.LayoutParams params) {
        int width = columnWidth(getWidth(), getPaddingStart(), getPaddingEnd());
        if (width > 0) params.width = width;
        return super.checkLayoutParams(params);
    }

    /** Snaps a column to the list's start, so a fling ends with whole columns showing. */
    public static class StartSnapHelper extends LinearSnapHelper {
        @Nullable
        private OrientationHelper helper;

        @Override
        public int[] calculateDistanceToFinalSnap(@NonNull RecyclerView.LayoutManager layoutManager, @NonNull View target) {
            OrientationHelper horizontal = helper(layoutManager);
            return new int[]{horizontal.getDecoratedStart(target) - horizontal.getStartAfterPadding(), 0};
        }

        @Nullable
        @Override
        public View findSnapView(RecyclerView.LayoutManager layoutManager) {
            if (!(layoutManager instanceof GridLayoutManager)) return null;
            GridLayoutManager grid = (GridLayoutManager) layoutManager;
            // At the end the last columns can't reach the start: leave them where they are
            if (grid.findLastCompletelyVisibleItemPosition() == grid.getItemCount() - 1) return null;

            OrientationHelper horizontal = helper(layoutManager);
            int start = horizontal.getStartAfterPadding();
            View closest = null;
            int best = Integer.MAX_VALUE;
            for (int i = 0; i < layoutManager.getChildCount(); i++) {
                View child = layoutManager.getChildAt(i);
                int distance = Math.abs(horizontal.getDecoratedStart(child) - start);
                if (distance < best) {
                    best = distance;
                    closest = child;
                }
            }
            return closest;
        }

        private OrientationHelper helper(RecyclerView.LayoutManager layoutManager) {
            if (helper == null || helper.getLayoutManager() != layoutManager) {
                helper = OrientationHelper.createHorizontalHelper(layoutManager);
            }
            return helper;
        }
    }
}

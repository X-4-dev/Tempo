package com.cappielloantonio.tempo.helper.recyclerview;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.google.android.material.color.MaterialColors;

/**
 * A whole list, or a whole grid, on one rounded panel, as Home and Library's sections: the "See all"
 * pages and catalogues (panel consistency, 2026-10-29). The panel sits 16dp further in than the list
 * did and the rows move in with it, so a row lines up as it does in a section on Home. A list that
 * scrolls past the screen's edge runs its panel off that edge, so the rounded ends show only at the
 * list's real top and bottom. Lists split into groups use {@link PanelDecoration} instead.
 */
public final class ListPanelDecoration extends RecyclerView.ItemDecoration {
    private final int margin;
    private final int inner;
    private final float radius;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private ListPanelDecoration(RecyclerView list, int inner) {
        this.margin = list.getResources().getDimensionPixelSize(R.dimen.spacing_lg);
        this.inner = inner;
        this.radius = 12 * list.getResources().getDisplayMetrics().density;
    }

    /**
     * Puts {@code list} on a panel; {@code inner} is the panel's padding above the first row and below
     * the last. Call once per view: it widens the list's side padding by the panel's margin.
     */
    public static void apply(@NonNull RecyclerView list, int inner) {
        list.setPaddingRelative(list.getPaddingStart() + list.getResources().getDimensionPixelSize(R.dimen.spacing_lg),
                list.getPaddingTop(),
                list.getPaddingEnd() + list.getResources().getDimensionPixelSize(R.dimen.spacing_lg),
                list.getPaddingBottom());
        list.addItemDecoration(new ListPanelDecoration(list, inner));
    }

    /** The row of the grid {@code position} is on; a plain list's rows are its items. */
    private static int row(RecyclerView parent, int position) {
        if (parent.getLayoutManager() instanceof GridLayoutManager) {
            GridLayoutManager grid = (GridLayoutManager) parent.getLayoutManager();
            return grid.getSpanSizeLookup().getSpanGroupIndex(position, grid.getSpanCount());
        }
        return position;
    }

    private static int lastRow(RecyclerView parent) {
        RecyclerView.Adapter<?> adapter = parent.getAdapter();
        int count = adapter != null ? adapter.getItemCount() : 0;
        return count == 0 ? -1 : row(parent, count - 1);
    }

    // RecyclerView keeps a row's offsets until told otherwise, so a page of rows appended to a
    // catalogue would leave the old last row's bottom padding as a gap mid-list
    private RecyclerView.Adapter<?> observed;
    private RecyclerView observedList;
    private final RecyclerView.AdapterDataObserver ends = new RecyclerView.AdapterDataObserver() {
        @Override
        public void onItemRangeInserted(int positionStart, int itemCount) {
            refresh();
        }

        @Override
        public void onItemRangeRemoved(int positionStart, int itemCount) {
            refresh();
        }

        @Override
        public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
            refresh();
        }

        private void refresh() {
            RecyclerView list = observedList;
            if (list != null) list.post(list::invalidateItemDecorations);
        }
    };

    private void observe(RecyclerView parent) {
        RecyclerView.Adapter<?> adapter = parent.getAdapter();
        if (adapter == observed) return;
        if (observed != null) observed.unregisterAdapterDataObserver(ends);
        if (adapter != null) adapter.registerAdapterDataObserver(ends);
        observed = adapter;
        observedList = parent;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        observe(parent);
        int position = parent.getChildAdapterPosition(view);
        if (position == RecyclerView.NO_POSITION) return;
        int row = row(parent, position);
        if (row == 0) outRect.top = inner;
        if (row == lastRow(parent)) outRect.bottom = inner;
    }

    @Override
    public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        RecyclerView.LayoutManager layout = parent.getLayoutManager();
        if (layout == null || parent.getChildCount() == 0) return;

        int last = lastRow(parent);
        float top = Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        boolean firstShown = false;
        boolean lastShown = false;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int position = parent.getChildAdapterPosition(child);
            if (position == RecyclerView.NO_POSITION) continue;
            int row = row(parent, position);
            firstShown |= row == 0;
            lastShown |= row == last;
            top = Math.min(top, layout.getDecoratedTop(child) + child.getTranslationY());
            bottom = Math.max(bottom, layout.getDecoratedBottom(child) + child.getTranslationY());
        }
        if (top > bottom) return;
        // Past the edge, so the corners there stay out of sight
        if (!firstShown) top = -radius;
        if (!lastShown) bottom = parent.getHeight() + radius;

        paint.setColor(MaterialColors.getColor(parent, com.google.android.material.R.attr.colorSurfaceContainer));
        // 16dp from the screen's edges, as every panel: a grid's tiles sit 16dp further in (its own
        // padding plus the margin apply() added), a list's rows by their own 16dp padding
        canvas.drawRoundRect(new RectF(margin, top, parent.getWidth() - margin, bottom), radius, radius, paint);
    }
}

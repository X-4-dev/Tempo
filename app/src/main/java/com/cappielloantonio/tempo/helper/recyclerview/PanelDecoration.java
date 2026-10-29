package com.cappielloantonio.tempo.helper.recyclerview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.google.android.material.color.MaterialColors;

/**
 * Rows on rounded panels, as Home and Library's sections (UI polish, 2026-10-28): a list says which
 * panel each row is on ({@link #panels}), and each run of rows gets one panel, 16dp from the screen
 * edges, {@code gap} from the panel above. Rows outside any panel (-1, e.g. Settings' group titles)
 * are drawn as they are. Settings, Downloads, the album page, Artists A-Z and Search use it; Search's
 * grids too, a grid row's tiles sharing the row's place in the panel (panel consistency, 2026-10-29).
 * A list that is one panel throughout uses {@link ListPanelDecoration}.
 */
public abstract class PanelDecoration extends RecyclerView.ItemDecoration {
    private final int margin;
    private final int innerTop;
    private final int innerBottom;
    private final int gap;
    private final float radius;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * @param innerTop    the panel's padding above its first row
     * @param innerBottom and below its last (rows that space themselves from the row above need more here)
     * @param gap   between two panels with nothing between them
     */
    protected PanelDecoration(Context context, int innerTop, int innerBottom, int gap) {
        this.margin = context.getResources().getDimensionPixelSize(R.dimen.spacing_lg);
        this.innerTop = innerTop;
        this.innerBottom = innerBottom;
        this.gap = gap;
        this.radius = 12 * context.getResources().getDisplayMetrics().density;
    }

    /** Each row's panel by adapter position, numbered from 0; -1 for a row on no panel. */
    protected abstract int[] panels(@NonNull RecyclerView parent);

    // panels() walks the whole list; it is asked once per change of the adapter's data rather than
    // for every row laid out and every frame drawn (Downloads can hold thousands of rows)
    @Nullable
    private int[] cached;
    @Nullable
    private RecyclerView.Adapter<?> observed;
    private final RecyclerView.AdapterDataObserver invalidate = new RecyclerView.AdapterDataObserver() {
        @Override
        public void onChanged() {
            cached = null;
        }

        @Override
        public void onItemRangeChanged(int positionStart, int itemCount) {
            cached = null;
        }

        @Override
        public void onItemRangeInserted(int positionStart, int itemCount) {
            cached = null;
        }

        @Override
        public void onItemRangeRemoved(int positionStart, int itemCount) {
            cached = null;
        }

        @Override
        public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
            cached = null;
        }
    };

    private int[] cachedPanels(@NonNull RecyclerView parent) {
        RecyclerView.Adapter<?> adapter = parent.getAdapter();
        if (adapter != observed) {
            if (observed != null) observed.unregisterAdapterDataObserver(invalidate);
            if (adapter != null) adapter.registerAdapterDataObserver(invalidate);
            observed = adapter;
            cached = null;
        }
        if (cached == null) {
            cached = panels(parent);
            // Each position's panel's first and last item, for a grid's rows
            cachedStarts = new int[cached.length];
            cachedEnds = new int[cached.length];
            for (int i = 0; i < cached.length; i++) cachedStarts[i] = i > 0 && cached[i - 1] == cached[i] ? cachedStarts[i - 1] : i;
            for (int i = cached.length - 1; i >= 0; i--) cachedEnds[i] = i < cached.length - 1 && cached[i + 1] == cached[i] ? cachedEnds[i + 1] : i;
        }
        return cached;
    }

    private int[] cachedStarts = new int[0];
    private int[] cachedEnds = new int[0];

    /** The grid row a position is on (Search's album and genre grids); a plain list's rows are its items. */
    private static int row(RecyclerView parent, int position) {
        if (parent.getLayoutManager() instanceof GridLayoutManager) {
            GridLayoutManager grid = (GridLayoutManager) parent.getLayoutManager();
            return grid.getSpanSizeLookup().getSpanGroupIndex(position, grid.getSpanCount());
        }
        return position;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        int position = parent.getChildAdapterPosition(view);
        int[] panels = cachedPanels(parent);
        if (position < 0 || position >= panels.length) return;
        int panel = panels[position];
        if (panel < 0) return;

        // A grid row's cells share its first and last: every cell of the panel's top row gets the
        // panel's padding, or the row's cells would sit at different heights
        int start = cachedStarts[position];
        int end = cachedEnds[position];
        int row = row(parent, position);
        boolean first = row == row(parent, start);
        boolean last = row == row(parent, end);
        outRect.left = margin;
        outRect.right = margin;
        // A panel right after another keeps the gap; the first one starts a little down
        if (first) outRect.top = padTop(parent, position) + (start == 0 ? margin / 2 : panels[start - 1] >= 0 ? gap : 0);
        if (last) outRect.bottom = padBottom(parent, position);

        // A grid's cells: the panel's padding at its sides, half a gap either side of the columns'
        // gap, and a gap between rows. Rows that fill the width have padding of their own.
        if (parent.getLayoutManager() instanceof GridLayoutManager) {
            GridLayoutManager grid = (GridLayoutManager) parent.getLayoutManager();
            int spans = grid.getSpanCount();
            int size = grid.getSpanSizeLookup().getSpanSize(position);
            if (size < spans) {
                int column = grid.getSpanSizeLookup().getSpanIndex(position, spans);
                outRect.left = column == 0 ? 2 * margin : margin / 2;
                outRect.right = column + size >= spans ? 2 * margin : margin / 2;
                if (!last) outRect.bottom = margin;
            }
        }
    }

    @Override
    public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        int[] panels = cachedPanels(parent);
        paint.setColor(MaterialColors.getColor(parent, com.google.android.material.R.attr.colorSurfaceContainer));

        int drawing = -1;
        float top = 0;
        float bottom = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int position = parent.getChildAdapterPosition(child);
            if (position < 0 || position >= panels.length) continue;
            int panel = panels[position];
            if (panel != drawing) {
                if (drawing >= 0) draw(canvas, parent, top, bottom);
                drawing = panel;
                top = child.getTop() + child.getTranslationY() - (position == 0 || panels[position - 1] != panel ? padTop(parent, position) : 0);
            }
            bottom = child.getBottom() + child.getTranslationY() + (position == panels.length - 1 || panels[position + 1] != panel ? padBottom(parent, position) : 0);
        }
        if (drawing >= 0) draw(canvas, parent, top, bottom);
    }

    /** A grid's tile, not a row that fills the width. */
    private static boolean isCell(RecyclerView parent, int position) {
        if (!(parent.getLayoutManager() instanceof GridLayoutManager)) return false;
        GridLayoutManager grid = (GridLayoutManager) parent.getLayoutManager();
        return grid.getSpanSizeLookup().getSpanSize(position) < grid.getSpanCount();
    }

    // Tiles have no padding of their own, so the panel's is as wide above and below as at the sides
    private int padTop(RecyclerView parent, int position) {
        return isCell(parent, position) ? Math.max(innerTop, margin) : innerTop;
    }

    private int padBottom(RecyclerView parent, int position) {
        return isCell(parent, position) ? Math.max(innerBottom, margin) : innerBottom;
    }

    private void draw(Canvas canvas, RecyclerView parent, float top, float bottom) {
        canvas.drawRoundRect(new RectF(margin, top, parent.getWidth() - margin, bottom), radius, radius, paint);
    }
}

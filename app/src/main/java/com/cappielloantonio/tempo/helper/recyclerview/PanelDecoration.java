package com.cappielloantonio.tempo.helper.recyclerview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.google.android.material.color.MaterialColors;

/**
 * Rows on rounded panels, as Home and Library's sections (UI polish, 2026-10-28): a list says which
 * panel each row is on ({@link #panels}), and each run of rows gets one panel, 16dp from the screen
 * edges, {@code gap} from the panel above. Rows outside any panel (-1, e.g. Settings' group titles)
 * are drawn as they are. Settings and Downloads use it.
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
        if (cached == null) cached = panels(parent);
        return cached;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        int position = parent.getChildAdapterPosition(view);
        int[] panels = cachedPanels(parent);
        if (position < 0 || position >= panels.length) return;
        int panel = panels[position];
        if (panel < 0) return;

        boolean first = position == 0 || panels[position - 1] != panel;
        boolean last = position == panels.length - 1 || panels[position + 1] != panel;
        outRect.left = margin;
        outRect.right = margin;
        // A panel right after another keeps the gap; the first one starts a little down
        if (first) outRect.top = innerTop + (position == 0 ? margin / 2 : panels[position - 1] >= 0 ? gap : 0);
        if (last) outRect.bottom = innerBottom;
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
                top = child.getTop() + child.getTranslationY() - (position == 0 || panels[position - 1] != panel ? innerTop : 0);
            }
            bottom = child.getBottom() + child.getTranslationY() + (position == panels.length - 1 || panels[position + 1] != panel ? innerBottom : 0);
        }
        if (drawing >= 0) draw(canvas, parent, top, bottom);
    }

    private void draw(Canvas canvas, RecyclerView parent, float top, float bottom) {
        canvas.drawRoundRect(new RectF(margin, top, parent.getWidth() - margin, bottom), radius, radius, paint);
    }
}

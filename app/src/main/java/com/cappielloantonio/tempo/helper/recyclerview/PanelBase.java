package com.cappielloantonio.tempo.helper.recyclerview;

import android.content.res.Resources;
import android.graphics.Paint;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;

/**
 * What {@link PanelDecoration} and {@link ListPanelDecoration} share (code health UI-B8): the panel's
 * margin, corners and paint, the grid row of a position, and following the list's adapter.
 */
abstract class PanelBase extends RecyclerView.ItemDecoration {
    protected final int margin;
    protected final float radius;
    protected final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Nullable
    private RecyclerView.Adapter<?> observed;
    private final RecyclerView.AdapterDataObserver changes = new RecyclerView.AdapterDataObserver() {
        @Override
        public void onChanged() {
            rowsRedrawn();
        }

        @Override
        public void onItemRangeChanged(int positionStart, int itemCount) {
            rowsRedrawn();
        }

        @Override
        public void onItemRangeInserted(int positionStart, int itemCount) {
            rowsMoved();
        }

        @Override
        public void onItemRangeRemoved(int positionStart, int itemCount) {
            rowsMoved();
        }

        @Override
        public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
            rowsMoved();
        }
    };

    PanelBase(Resources resources) {
        this.margin = resources.getDimensionPixelSize(R.dimen.spacing_lg);
        this.radius = 12 * resources.getDisplayMetrics().density;
    }

    /** The list was redrawn, or rows changed where they are. */
    protected void rowsRedrawn() {
    }

    /** Rows were added, removed or moved. */
    protected void rowsMoved() {
    }

    /** Follows {@code adapter}, the list's now; true when that's a different one from the last. */
    protected final boolean follow(@Nullable RecyclerView.Adapter<?> adapter) {
        if (adapter == observed) return false;
        if (observed != null) observed.unregisterAdapterDataObserver(changes);
        if (adapter != null) adapter.registerAdapterDataObserver(changes);
        observed = adapter;
        return true;
    }

    /** The row of the grid {@code position} is on; a plain list's rows are its items. */
    protected static int row(RecyclerView parent, int position) {
        if (parent.getLayoutManager() instanceof GridLayoutManager) {
            GridLayoutManager grid = (GridLayoutManager) parent.getLayoutManager();
            return grid.getSpanSizeLookup().getSpanGroupIndex(position, grid.getSpanCount());
        }
        return position;
    }
}

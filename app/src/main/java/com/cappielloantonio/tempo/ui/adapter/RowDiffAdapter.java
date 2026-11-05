package com.cappielloantonio.tempo.ui.adapter;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * An adapter whose new lists go through {@link RowDiff}. A diff only inserts and removes rows, and a
 * list of a fixed size isn't measured again for those: one that wraps its rows (Downloads, Home's
 * grids) kept its height, the new row cut off or a gap under a shorter list.
 */
public abstract class RowDiffAdapter<VH extends RecyclerView.ViewHolder> extends RecyclerView.Adapter<VH> {
    private final List<RecyclerView> lists = new ArrayList<>();

    /** Call with the adapter already showing {@code after}. */
    @MainThread
    protected final <T> void showRows(@NonNull List<T> before, @NonNull List<T> after,
                                      @NonNull Function<T, Object> idOf, @NonNull BiPredicate<T, T> sameRow) {
        int rowsBefore = before.size();
        RowDiff.show(this, before, after, idOf, sameRow);
        if (rowsBefore != after.size()) for (RecyclerView list : lists) list.requestLayout();
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        lists.add(recyclerView);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        lists.remove(recyclerView);
    }
}

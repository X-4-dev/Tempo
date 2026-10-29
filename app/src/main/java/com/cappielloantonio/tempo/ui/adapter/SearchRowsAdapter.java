package com.cappielloantonio.tempo.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The search page's own rows (headers, the top result, the summary, recents, browse, hints), each a
 * layout and what fills it; the result lists themselves are the app's usual adapters, joined to
 * these in a ConcatAdapter.
 */
public class SearchRowsAdapter extends RecyclerView.Adapter<SearchRowsAdapter.Holder> {
    /** A row: its layout, and how to fill an inflated one. */
    public static final class Row {
        @LayoutRes
        final int layout;
        final Consumer<View> bind;

        public Row(@LayoutRes int layout, Consumer<View> bind) {
            this.layout = layout;
            this.bind = bind;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        Holder(View view) {
            super(view);
        }
    }

    private final List<Row> rows = new ArrayList<>();

    public SearchRowsAdapter(List<Row> rows) {
        this.rows.addAll(rows);
    }

    public static SearchRowsAdapter of(Row... rows) {
        return new SearchRowsAdapter(List.of(rows));
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).layout;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(viewType, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        rows.get(position).bind.accept(holder.itemView);
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }
}

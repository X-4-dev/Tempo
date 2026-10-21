package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.widget.ArrayAdapter;
import android.widget.Filter;

import androidx.annotation.NonNull;

import java.util.List;

/**
 * An exposed dropdown's entries that are picked, never searched: its filter always offers every
 * entry. An ArrayAdapter filters by the field's text, and a rotation restores that text, which cut
 * the menu to the one entry shown, so a tap picked by position chose the menu's first entry.
 */
public class PickOnlyAdapter<T> extends ArrayAdapter<T> {
    private final List<T> items;

    public PickOnlyAdapter(@NonNull Context context, int resource, @NonNull List<T> items) {
        super(context, resource, items);
        this.items = items;
    }

    @NonNull
    @Override
    public Filter getFilter() {
        return new Filter() {
            @Override
            protected FilterResults performFiltering(CharSequence constraint) {
                FilterResults results = new FilterResults();
                results.values = items;
                results.count = items.size();
                return results;
            }

            @Override
            protected void publishResults(CharSequence constraint, FilterResults results) {
                notifyDataSetChanged();
            }

            @Override
            public CharSequence convertResultToString(Object resultValue) {
                return String.valueOf(resultValue);
            }
        };
    }
}

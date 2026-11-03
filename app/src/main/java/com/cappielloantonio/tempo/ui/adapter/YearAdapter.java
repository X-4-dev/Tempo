package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHomeYearBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Pastels;

/** Decade tiles on Home. */
public class YearAdapter extends BindingListAdapter<Integer, ItemHomeYearBinding> {
    private final ClickCallback click;

    public YearAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemHomeYearBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHomeYearBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHomeYearBinding> holder) {
        onTap(holder, holder.itemView, year -> {
            Bundle bundle = new Bundle();
            bundle.putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR);
            bundle.putInt("year_object", year);
            click.onYearClick(bundle);
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemHomeYearBinding> holder, @NonNull Integer year) {
        Context context = holder.itemView.getContext();
        // The decade, "1980s", as the decade page's title; the bar's colour stays keyed on the year
        holder.item.yearLabel.setText(context.getString(R.string.song_list_page_decade, year));
        holder.item.cardView.setCardBackgroundColor(Pastels.tile(context));
        holder.item.accentBar.setBackgroundColor(Pastels.accent(context, Integer.toString(year)));
    }

    @Override
    protected Object idOf(@NonNull Integer year) {
        return year;
    }

    // A year shows only itself
    @Override
    protected boolean sameContents(@NonNull Integer before, @NonNull Integer after) {
        return before.equals(after);
    }
}

package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHomeYearBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Pastels;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class YearAdapter extends RecyclerView.Adapter<YearAdapter.ViewHolder> {
    private final ClickCallback click;

    private List<Integer> years;

    public YearAdapter(ClickCallback click) {
        this.click = click;
        this.years = Collections.emptyList();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemHomeYearBinding view = ItemHomeYearBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        int year = years.get(position);

        Context context = holder.itemView.getContext();
        // The decade, "1980s", as the decade page's title; the bar's colour stays keyed on the year
        holder.item.yearLabel.setText(context.getString(R.string.song_list_page_decade, year));
        holder.item.cardView.setCardBackgroundColor(Pastels.tile(context));
        holder.item.accentBar.setBackgroundColor(Pastels.accent(context, Integer.toString(year)));
    }

    @Override
    public int getItemCount() {
        return years.size();
    }

    public Integer getItem(int position) {
        return years.get(position);
    }

    public void setItems(List<Integer> years) {
        // A failed request answers null, which getItemCount() then threw on during layout
        if (years == null) years = new ArrayList<>();
        this.years = years;
        notifyDataSetChanged();
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        ItemHomeYearBinding item;

        ViewHolder(ItemHomeYearBinding item) {
            super(item.getRoot());

            this.item = item;

            itemView.setOnClickListener(v -> onClick());
        }

        public void onClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;

            Bundle bundle = new Bundle();
            bundle.putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR);
            bundle.putInt("year_object", years.get(position));

            click.onYearClick(bundle);
        }
    }
}

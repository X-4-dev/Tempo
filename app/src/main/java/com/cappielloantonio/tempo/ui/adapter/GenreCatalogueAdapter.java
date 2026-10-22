package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.Filter;
import android.widget.Filterable;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueGenreBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Pastels;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public class GenreCatalogueAdapter extends RecyclerView.Adapter<GenreCatalogueAdapter.ViewHolder> implements Filterable {
    private final ClickCallback click;

    private final Filter filtering = new Filter() {
        @Override
        protected FilterResults performFiltering(CharSequence constraint) {
            List<Genre> filteredList = new ArrayList<>();

            if (constraint == null || constraint.length() == 0) {
                filteredList.addAll(genresFull);
            } else {
                String filterPattern = constraint.toString().toLowerCase().trim();

                for (Genre item : genresFull) {
                    if (item.getGenre().toLowerCase().contains(filterPattern)) {
                        filteredList.add(item);
                    }
                }
            }

            FilterResults results = new FilterResults();
            results.values = filteredList;

            return results;
        }

        @Override
        protected void publishResults(CharSequence constraint, FilterResults results) {
            genres = ((ArrayList<Genre>) results.values);
            notifyDataSetChanged();
        }
    };

    private List<Genre> genres;
    private List<Genre> genresFull;

    public GenreCatalogueAdapter(ClickCallback click) {
        this.click = click;
        this.genres = Collections.emptyList();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemLibraryCatalogueGenreBinding view = ItemLibraryCatalogueGenreBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        Genre genre = genres.get(position);

        holder.item.genreLabel.setText(genre.getGenre());

        Context context = holder.itemView.getContext();
        holder.item.cardView.setCardBackgroundColor(Pastels.tile(context));
        holder.item.accentBar.setBackgroundColor(Pastels.accent(context, genre.getGenre()));
    }

    @Override
    public int getItemCount() {
        return genres.size();
    }

    public Genre getItem(int position) {
        return genres.get(position);
    }

    public void setItems(List<Genre> genres) {
        // A failed request answers null, which getItemCount() then threw on during layout
        if (genres == null) genres = new ArrayList<>();
        // Copied: sort and filter change this list, and the caller's is the view model's LiveData value
        this.genres = new ArrayList<>(genres);
        this.genresFull = new ArrayList<>(genres);
        notifyDataSetChanged();
    }

    @Override
    public Filter getFilter() {
        return filtering;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        ItemLibraryCatalogueGenreBinding item;

        ViewHolder(ItemLibraryCatalogueGenreBinding item) {
            super(item.getRoot());

            this.item = item;

            itemView.setOnClickListener(v -> {
                // Tapped as the list changed (an item removed, a refresh): the row has no
                // position then, and the list lookup below threw
                int position = getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return;

                Bundle bundle = new Bundle();
                bundle.putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE);
                bundle.putParcelable(Constants.GENRE_OBJECT, genres.get(position));

                click.onGenreClick(bundle);
            });

            itemView.setOnLongClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return false;

                Bundle bundle = new Bundle();
                bundle.putParcelable(Constants.GENRE_OBJECT, genres.get(position));

                click.onGenreLongClick(bundle);
                return true;
            });
        }
    }

    // Orders the full list and lets the shown (possibly searched) one follow it, so the order
    // holds when the search changes; sorting only the shown list lost it on the next search
    public void sort(String order) {
        switch (order) {
            case Constants.GENRE_ORDER_BY_NAME:
                genresFull.sort(Comparator.comparing(Genre::getGenre));
                break;
            case Constants.GENRE_ORDER_BY_RANDOM:
                Collections.shuffle(genresFull);
                break;
        }

        Map<Genre, Integer> position = new IdentityHashMap<>();
        for (int i = 0; i < genresFull.size(); i++) position.put(genresFull.get(i), i);
        genres.sort(Comparator.comparingInt(genre -> position.getOrDefault(genre, Integer.MAX_VALUE)));

        notifyDataSetChanged();
    }
}

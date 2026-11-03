package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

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
import java.util.List;

public class GenreCatalogueAdapter extends RecyclerView.Adapter<GenreCatalogueAdapter.ViewHolder> {
    private final ClickCallback click;

    private List<Genre> genres;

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
        // Copied: sort changes this list, and the caller's is the view model's LiveData value
        this.genres = new ArrayList<>(genres);
        notifyDataSetChanged();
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

    public void sort(String order) {
        switch (order) {
            case Constants.GENRE_ORDER_BY_NAME:
                // A genre without a name goes last: it threw before (UI-A7)
                genres.sort(Comparator.comparing(Genre::getGenre, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.GENRE_ORDER_BY_RANDOM:
                Collections.shuffle(genres);
                break;
        }

        notifyDataSetChanged();
    }
}

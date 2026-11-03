package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueGenreBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Pastels;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** The Genres catalogue's tiles, sortable by name or shuffled. */
public class GenreCatalogueAdapter extends BindingListAdapter<Genre, ItemLibraryCatalogueGenreBinding> {
    private final ClickCallback click;

    public GenreCatalogueAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemLibraryCatalogueGenreBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLibraryCatalogueGenreBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLibraryCatalogueGenreBinding> holder) {
        onTap(holder, holder.itemView, genre -> {
            Bundle bundle = new Bundle();
            bundle.putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE);
            bundle.putParcelable(Constants.GENRE_OBJECT, genre);
            click.onGenreClick(bundle);
        });
        onLongPress(holder, holder.itemView, genre -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.GENRE_OBJECT, genre);
            click.onGenreLongClick(bundle);
            return true;
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemLibraryCatalogueGenreBinding> holder, @NonNull Genre genre) {
        holder.item.genreLabel.setText(genre.getGenre());
        Context context = holder.itemView.getContext();
        holder.item.cardView.setCardBackgroundColor(Pastels.tile(context));
        holder.item.accentBar.setBackgroundColor(Pastels.accent(context, genre.getGenre()));
    }

    @Override
    protected Object idOf(@NonNull Genre genre) {
        return genre.getGenre();
    }

    public void sort(String order) {
        // A copy: the shown list isn't changed in place (the view model's LiveData value stays as it came)
        List<Genre> sorted = new ArrayList<>(getItems());
        switch (order) {
            case Constants.GENRE_ORDER_BY_NAME:
                // A genre without a name goes last: it threw before (UI-A7)
                sorted.sort(Comparator.comparing(Genre::getGenre, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.GENRE_ORDER_BY_RANDOM:
                Collections.shuffle(sorted);
                break;
        }
        showReordered(sorted);
    }
}

package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemLibraryGenreBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Pastels;

/** Genre tiles (Home and Library): one shared colour, each with its genre's bar. */
public class GenreAdapter extends BindingListAdapter<Genre, ItemLibraryGenreBinding> {
    private final ClickCallback click;

    public GenreAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemLibraryGenreBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLibraryGenreBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLibraryGenreBinding> holder) {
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
    protected void bind(@NonNull Holder<ItemLibraryGenreBinding> holder, @NonNull Genre genre) {
        holder.item.genreLabel.setText(genre.getGenre());
        Context context = holder.itemView.getContext();
        holder.item.cardView.setCardBackgroundColor(Pastels.tile(context));
        holder.item.accentBar.setBackgroundColor(Pastels.accent(context, genre.getGenre()));
    }

    @Override
    protected Object idOf(@NonNull Genre genre) {
        return genre.getGenre();
    }
}

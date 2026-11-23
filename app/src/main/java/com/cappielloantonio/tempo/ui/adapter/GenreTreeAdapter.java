package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.content.res.Resources;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemGenreTreeRowBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.library.read.GenreTreeRows;
import com.cappielloantonio.tempo.util.Constants;

import java.util.function.Consumer;

/**
 * The "See all" genres page as a tree (owner 2026-11-22, board 4): a row's name opens the genre's
 * page, as a tile did; its arrow opens or closes the genres under it.
 */
public class GenreTreeAdapter extends BindingListAdapter<GenreTreeRows.Row, ItemGenreTreeRowBinding> {
    private final ClickCallback click;
    private final Consumer<String> toggle;

    /** {@code toggle} gets the lower-cased name of the genre whose arrow was tapped. */
    public GenreTreeAdapter(ClickCallback click, Consumer<String> toggle) {
        this.click = click;
        this.toggle = toggle;
    }

    @NonNull
    @Override
    protected ItemGenreTreeRowBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemGenreTreeRowBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemGenreTreeRowBinding> holder) {
        onTap(holder, holder.item.genreTreeName, row -> {
            Bundle bundle = new Bundle();
            bundle.putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE);
            bundle.putParcelable(Constants.GENRE_OBJECT, row.getGenre());
            click.onGenreClick(bundle);
        });
        onLongPress(holder, holder.item.genreTreeName, row -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.GENRE_OBJECT, row.getGenre());
            click.onGenreLongClick(bundle);
            return true;
        });
        onTap(holder, holder.item.genreTreeArrow, row -> toggle.accept(row.getKey()));
    }

    @Override
    protected void bind(@NonNull Holder<ItemGenreTreeRowBinding> holder, @NonNull GenreTreeRows.Row row) {
        Context context = holder.itemView.getContext();
        Resources res = context.getResources();
        String name = row.getGenre().getGenre();
        holder.item.genreTreeLabel.setText(name);
        holder.item.genreTreeCount.setText(counts(context, row.getGenre().getSongCount(), row.getGenre().getAlbumCount()));
        int step = res.getDimensionPixelSize(R.dimen.spacing_xl);
        holder.item.genreTreeRow.setPaddingRelative(res.getDimensionPixelSize(R.dimen.spacing_md) + step * row.getDepth(), 0, 0, 0);
        holder.item.genreTreeArrow.setVisibility(row.getHasChildren() ? View.VISIBLE : View.INVISIBLE);
        holder.item.genreTreeArrow.setImageResource(row.getOpen() ? R.drawable.ic_expand_less_small : R.drawable.ic_expand_more_small);
        holder.item.genreTreeArrow.setContentDescription(context.getString(row.getOpen()
                ? R.string.search_filter_genre_family_close : R.string.search_filter_genre_family_open, name));
    }

    /** "12,345 songs · 1,234 albums": thousands grouped in both. */
    public static String counts(Context context, int songs, int albums) {
        Resources res = context.getResources();
        return context.getString(R.string.genre_tree_counts,
                res.getQuantityString(R.plurals.genre_tree_songs, songs, songs),
                res.getQuantityString(R.plurals.album_count, albums, albums));
    }

    @Override
    protected Object idOf(@NonNull GenreTreeRows.Row row) {
        return row.getKey();
    }

    @Override
    protected boolean sameContents(@NonNull GenreTreeRows.Row before, @NonNull GenreTreeRows.Row after) {
        return before.equals(after);
    }
}

package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueAlbumBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.util.Constants;

/** An artist's albums as a cover grid, each with its title and year (the artist browser, UI refresh §3d). */
public class ArtistAlbumsAdapter extends BindingListAdapter<AlbumRow, ItemLibraryCatalogueAlbumBinding> {
    private final ClickCallback click;

    public ArtistAlbumsAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemLibraryCatalogueAlbumBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLibraryCatalogueAlbumBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLibraryCatalogueAlbumBinding> holder) {
        onTap(holder, holder.itemView, album -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ALBUM_OBJECT, LocalMapping.album(album));
            click.onAlbumClick(bundle);
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemLibraryCatalogueAlbumBinding> holder, @NonNull AlbumRow album) {
        holder.item.albumNameLabel.setText(album.getName());
        holder.item.artistNameLabel.setText(album.getMaxYear() > 0 ? Integer.toString(album.getMaxYear()) : "");
        holder.item.artistNameLabel.setVisibility(album.getMaxYear() > 0 ? View.VISIBLE : View.INVISIBLE);
        // At the list's priority (CoverPriority): it used the activity's Glide and missed it (UI-B1)
        cover(holder, album.getCoverArt(), CustomGlideRequest.ResourceType.Album, holder.item.albumCatalogueCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull AlbumRow album) {
        return album.getId();
    }

    // A row from the local copy is a data class: equal rows show the same
    @Override
    protected boolean sameContents(@NonNull AlbumRow before, @NonNull AlbumRow after) {
        return before.equals(after);
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemLibraryCatalogueAlbumBinding> holder) {
        return new ImageView[]{holder.item.albumCatalogueCoverImageView};
    }

    /** The cover at a position, for CoverPreloader. */
    @Nullable
    public String coverAt(int position) {
        return position >= 0 && position < getItemCount() ? getItem(position).getCoverArt() : null;
    }
}

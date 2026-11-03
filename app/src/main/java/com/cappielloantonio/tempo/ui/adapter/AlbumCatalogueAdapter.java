package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueAlbumBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.util.Constants;

/**
 * A grid of albums from a list (the artist page). The album catalogue pages through
 * {@link AlbumCataloguePagingAdapter} instead, with its sort and search in the view model.
 */
public class AlbumCatalogueAdapter extends BindingListAdapter<AlbumID3, ItemLibraryCatalogueAlbumBinding> {
    private final ClickCallback click;
    private final boolean showArtist;

    public AlbumCatalogueAdapter(ClickCallback click, boolean showArtist) {
        this.click = click;
        this.showArtist = showArtist;
    }

    @NonNull
    @Override
    protected ItemLibraryCatalogueAlbumBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLibraryCatalogueAlbumBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLibraryCatalogueAlbumBinding> holder) {
        holder.item.albumNameLabel.setSelected(true);
        holder.item.artistNameLabel.setSelected(true);
        onTap(holder, holder.itemView, album -> click.onAlbumClick(bundle(album)));
        onLongPress(holder, holder.itemView, album -> {
            click.onAlbumLongClick(bundle(album));
            return true;
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemLibraryCatalogueAlbumBinding> holder, @NonNull AlbumID3 album) {
        holder.item.albumNameLabel.setText(album.getName());
        holder.item.artistNameLabel.setText(album.getArtist());
        holder.item.artistNameLabel.setVisibility(showArtist ? View.VISIBLE : View.GONE);
        // At the list's priority (CoverPriority): it used the activity's Glide and missed it (UI-B1)
        cover(holder, album.getCoverArtId(), CustomGlideRequest.ResourceType.Album, holder.item.albumCatalogueCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull AlbumID3 album) {
        return album.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemLibraryCatalogueAlbumBinding> holder) {
        return new ImageView[]{holder.item.albumCatalogueCoverImageView};
    }

    private static Bundle bundle(AlbumID3 album) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.ALBUM_OBJECT, album);
        return bundle;
    }
}

package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueArtistBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;

/**
 * A grid of artists from a list (the artist page's similar artists). The artist catalogue pages
 * through {@link ArtistCataloguePagingAdapter} instead, with its sort and search in the view model.
 */
public class ArtistCatalogueAdapter extends BindingListAdapter<ArtistID3, ItemLibraryCatalogueArtistBinding> {
    private final ClickCallback click;

    public ArtistCatalogueAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemLibraryCatalogueArtistBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLibraryCatalogueArtistBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLibraryCatalogueArtistBinding> holder) {
        holder.item.artistNameLabel.setSelected(true);
        onTap(holder, holder.itemView, artist -> click.onArtistClick(bundle(artist)));
        onLongPress(holder, holder.itemView, artist -> {
            click.onArtistLongClick(bundle(artist));
            return true;
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemLibraryCatalogueArtistBinding> holder, @NonNull ArtistID3 artist) {
        holder.item.artistNameLabel.setText(artist.getName());
        // At the list's priority (CoverPriority): it used the activity's Glide and missed it (UI-B1)
        cover(holder, artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist, holder.item.artistCatalogueCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull ArtistID3 artist) {
        return artist.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemLibraryCatalogueArtistBinding> holder) {
        return new ImageView[]{holder.item.artistCatalogueCoverImageView};
    }

    private static Bundle bundle(ArtistID3 artist) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
        return bundle;
    }
}

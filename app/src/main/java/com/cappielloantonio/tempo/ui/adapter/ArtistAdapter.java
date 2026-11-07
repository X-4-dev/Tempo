package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.databinding.ItemLibraryArtistBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;

/**
 * Artist portraits in a row (Home and Library carousels); a tap can start the artist's mix (with
 * the Mix icon on the portrait) or play its best of.
 */
@UnstableApi
public class ArtistAdapter extends BindingListAdapter<ArtistID3, ItemLibraryArtistBinding> {
    private final ClickCallback click;
    private final boolean mix;
    private final boolean bestOf;

    public ArtistAdapter(ClickCallback click, Boolean mix, Boolean bestOf) {
        this.click = click;
        this.mix = mix;
        this.bestOf = bestOf;
    }

    @NonNull
    @Override
    protected ItemLibraryArtistBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLibraryArtistBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLibraryArtistBinding> holder) {
        holder.item.artistNameLabel.setSelected(true);
        // A tap that starts a mix (Home's Artist mixes) shows the Mix icon on the portrait
        holder.item.artistMixBadge.setVisibility(mix ? View.VISIBLE : View.GONE);
        onTap(holder, holder.itemView, artist -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
            bundle.putBoolean(Constants.MEDIA_MIX, mix);
            bundle.putBoolean(Constants.MEDIA_BEST_OF, bestOf);
            click.onArtistClick(bundle);
        });
        onLongPress(holder, holder.itemView, artist -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
            click.onArtistLongClick(bundle);
            return true;
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemLibraryArtistBinding> holder, @NonNull ArtistID3 artist) {
        holder.item.artistNameLabel.setText(artist.getName());
        cover(holder, artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist, holder.item.artistCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull ArtistID3 artist) {
        return artist.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemLibraryArtistBinding> holder) {
        return new ImageView[]{holder.item.artistCoverImageView};
    }
}

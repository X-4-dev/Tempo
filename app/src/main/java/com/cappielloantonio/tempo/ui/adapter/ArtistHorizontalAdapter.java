package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHorizontalArtistBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Artist rows (an artist list page), each with its album count; sortable by name or by when starred. */
public class ArtistHorizontalAdapter extends BindingListAdapter<ArtistID3, ItemHorizontalArtistBinding> {
    private final ClickCallback click;
    // The list as it was set, before any sort
    private List<ArtistID3> asSet = Collections.emptyList();

    public ArtistHorizontalAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemHorizontalArtistBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHorizontalArtistBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHorizontalArtistBinding> holder) {
        holder.item.artistNameTextView.setSelected(true);
        onTap(holder, holder.itemView, artist -> click.onArtistClick(bundle(artist)));
        onLongPress(holder, holder.itemView, this::openMenu);
        onTap(holder, holder.item.artistMoreButton, this::openMenu);
    }

    private boolean openMenu(ArtistID3 artist) {
        click.onArtistLongClick(bundle(artist));
        return true;
    }

    @Override
    protected void bind(@NonNull Holder<ItemHorizontalArtistBinding> holder, @NonNull ArtistID3 artist) {
        holder.item.artistNameTextView.setText(artist.getName());
        if (artist.getAlbumCount() > 0) {
            holder.item.artistInfoTextView.setText(holder.itemView.getResources().getQuantityString(R.plurals.album_count, artist.getAlbumCount(), artist.getAlbumCount()));
            holder.item.artistInfoTextView.setVisibility(View.VISIBLE);
        } else {
            holder.item.artistInfoTextView.setVisibility(View.GONE);
        }
        cover(holder, artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist, holder.item.artistCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull ArtistID3 artist) {
        return artist.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemHorizontalArtistBinding> holder) {
        return new ImageView[]{holder.item.artistCoverImageView};
    }

    @Override
    public void setItems(@Nullable List<ArtistID3> artists) {
        asSet = artists != null ? artists : Collections.emptyList();
        super.setItems(artists);
    }

    /** Every artist set, in the order it came (a page opens the search with them). */
    @NonNull
    @Override
    public List<ArtistID3> getItems() {
        return asSet;
    }

    /** The photo at a position, for CoverPreloader. */
    @Nullable
    public String coverAt(int position) {
        return position >= 0 && position < getItemCount() ? getItem(position).getCoverArtId() : null;
    }

    public void sort(String order) {
        List<ArtistID3> sorted = new ArrayList<>(super.getItems());
        switch (order) {
            case Constants.ARTIST_ORDER_BY_NAME:
                sorted.sort(Comparator.comparing(ArtistID3::getName, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.ARTIST_ORDER_BY_MOST_RECENTLY_STARRED:
                sorted.sort(Comparator.comparing(ArtistID3::getStarred, Comparator.nullsLast(Comparator.reverseOrder())));
                break;
            case Constants.ARTIST_ORDER_BY_LEAST_RECENTLY_STARRED:
                sorted.sort(Comparator.comparing(ArtistID3::getStarred, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
        }
        showReordered(sorted);
    }

    private static Bundle bundle(ArtistID3 artist) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
        return bundle;
    }
}

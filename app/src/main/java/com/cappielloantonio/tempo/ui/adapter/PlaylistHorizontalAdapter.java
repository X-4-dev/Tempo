package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHorizontalPlaylistBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.MediaText;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Playlist rows (the Playlists catalogue), sortable by name or shuffled. */
public class PlaylistHorizontalAdapter extends BindingListAdapter<Playlist, ItemHorizontalPlaylistBinding> {
    private final ClickCallback click;

    public PlaylistHorizontalAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemHorizontalPlaylistBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHorizontalPlaylistBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHorizontalPlaylistBinding> holder) {
        holder.item.playlistTitleTextView.setSelected(true);
        onTap(holder, holder.itemView, playlist -> click.onPlaylistClick(bundle(playlist)));
        onLongPress(holder, holder.itemView, this::openMenu);
        onTap(holder, holder.item.playlistMoreButton, this::openMenu);
    }

    private boolean openMenu(Playlist playlist) {
        click.onPlaylistLongClick(bundle(playlist));
        return true;
    }

    @Override
    protected void bind(@NonNull Holder<ItemHorizontalPlaylistBinding> holder, @NonNull Playlist playlist) {
        holder.item.playlistTitleTextView.setText(playlist.getName());
        holder.item.playlistSubtitleTextView.setText(holder.itemView.getContext().getResources().getQuantityString(R.plurals.playlist_counted_tracks,
                playlist.getSongCount(), playlist.getSongCount(), MediaText.getReadableDurationString(playlist.getDuration(), false)));
        cover(holder, playlist.getCoverArtId(), CustomGlideRequest.ResourceType.Playlist, holder.item.playlistCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull Playlist playlist) {
        return playlist.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemHorizontalPlaylistBinding> holder) {
        return new ImageView[]{holder.item.playlistCoverImageView};
    }

    public void sort(String order) {
        List<Playlist> sorted = new ArrayList<>(getItems());
        switch (order) {
            case Constants.PLAYLIST_ORDER_BY_NAME:
                sorted.sort(Comparator.comparing(Playlist::getName, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.PLAYLIST_ORDER_BY_RANDOM:
                Collections.shuffle(sorted);
                break;
        }
        showReordered(sorted);
    }

    private static Bundle bundle(Playlist playlist) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.PLAYLIST_OBJECT, playlist);
        return bundle;
    }
}

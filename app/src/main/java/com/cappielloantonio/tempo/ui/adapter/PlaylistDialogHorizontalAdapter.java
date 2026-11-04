package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHorizontalPlaylistDialogBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.MusicUtil;

/** The playlists to add songs to (the playlist chooser). */
public class PlaylistDialogHorizontalAdapter extends BindingListAdapter<Playlist, ItemHorizontalPlaylistDialogBinding> {
    private final ClickCallback click;

    public PlaylistDialogHorizontalAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemHorizontalPlaylistDialogBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHorizontalPlaylistDialogBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHorizontalPlaylistDialogBinding> holder) {
        holder.item.playlistDialogTitleTextView.setSelected(true);
        onTap(holder, holder.itemView, playlist -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.PLAYLIST_OBJECT, playlist);
            click.onPlaylistClick(bundle);
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemHorizontalPlaylistDialogBinding> holder, @NonNull Playlist playlist) {
        holder.item.playlistDialogTitleTextView.setText(playlist.getName());
        holder.item.playlistDialogCountTextView.setText(holder.itemView.getContext().getResources().getQuantityString(R.plurals.playlist_counted_tracks,
                playlist.getSongCount(), playlist.getSongCount(), MusicUtil.getReadableDurationString(playlist.getDuration(), false)));
        cover(holder, playlist.getCoverArtId(), CustomGlideRequest.ResourceType.Playlist, holder.item.playlistDialogCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull Playlist playlist) {
        return playlist.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemHorizontalPlaylistDialogBinding> holder) {
        return new ImageView[]{holder.item.playlistDialogCoverImageView};
    }
}

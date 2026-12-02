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
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.util.Preferences;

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
        android.content.Context context = holder.itemView.getContext();
        String count = context.getResources().getQuantityString(R.plurals.playlist_counted_tracks,
                playlist.getSongCount(), playlist.getSongCount(), MediaText.getReadableDurationString(playlist.getDuration(), false));
        // Another user's (an admin may add to it): whose, as two users' playlists may share a name
        String owner = playlist.getOwner();
        boolean theirs = owner != null && !owner.isEmpty() && !owner.equalsIgnoreCase(Preferences.getUser());
        holder.item.playlistDialogCountTextView.setText(theirs ? count + " · " + context.getString(R.string.playlist_chooser_row_by, owner) : count);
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

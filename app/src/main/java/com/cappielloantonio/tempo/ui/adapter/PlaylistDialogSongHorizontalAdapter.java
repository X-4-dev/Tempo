package com.cappielloantonio.tempo.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.media3.common.util.UnstableApi;
import androidx.annotation.OptIn;
import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemHorizontalPlaylistDialogTrackBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.MediaText;

/** The songs in the playlist editor, dragged to reorder (code health UI-B1). */
@OptIn(markerClass = UnstableApi.class)
public class PlaylistDialogSongHorizontalAdapter extends BindingListAdapter<Child, ItemHorizontalPlaylistDialogTrackBinding> {
    @NonNull
    @Override
    protected ItemHorizontalPlaylistDialogTrackBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHorizontalPlaylistDialogTrackBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHorizontalPlaylistDialogTrackBinding> holder) {
        holder.item.playlistDialogSongTitleTextView.setSelected(true);
    }

    @Override
    protected void bind(@NonNull Holder<ItemHorizontalPlaylistDialogTrackBinding> holder, @NonNull Child song) {
        holder.item.playlistDialogSongTitleTextView.setText(song.getTitle());
        holder.item.playlistDialogAlbumArtistTextView.setText(song.getArtist());
        holder.item.playlistDialogSongDurationTextView.setText(MediaText.getReadableDurationString(song.getDuration(), false));

        cover(holder, song.getCoverArtId(), CustomGlideRequest.ResourceType.Song, holder.item.playlistDialogSongCoverImageView);
    }

    @NonNull
    @Override
    protected Object idOf(@NonNull Child song) {
        return song.getId();
    }

    @Override
    protected boolean sameContents(@NonNull Child before, @NonNull Child after) {
        return SongHorizontalAdapter.sameRow(before, after);
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemHorizontalPlaylistDialogTrackBinding> holder) {
        return new ImageView[]{holder.item.playlistDialogSongCoverImageView};
    }
}

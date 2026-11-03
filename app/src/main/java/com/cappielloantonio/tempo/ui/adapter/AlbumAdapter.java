package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemLibraryAlbumBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.util.Constants;

/** Album covers in a row (Home and Library carousels). */
public class AlbumAdapter extends BindingListAdapter<AlbumID3, ItemLibraryAlbumBinding> {
    private final ClickCallback click;

    public AlbumAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemLibraryAlbumBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLibraryAlbumBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLibraryAlbumBinding> holder) {
        holder.item.albumNameLabel.setSelected(true);
        holder.item.artistNameLabel.setSelected(true);
        onTap(holder, holder.itemView, album -> click.onAlbumClick(bundle(album)));
        onLongPress(holder, holder.itemView, album -> {
            click.onAlbumLongClick(bundle(album));
            return true;
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemLibraryAlbumBinding> holder, @NonNull AlbumID3 album) {
        holder.item.albumNameLabel.setText(album.getName());
        holder.item.artistNameLabel.setText(album.getArtist());
        cover(holder, album.getCoverArtId(), CustomGlideRequest.ResourceType.Album, holder.item.albumCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull AlbumID3 album) {
        return album.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemLibraryAlbumBinding> holder) {
        return new ImageView[]{holder.item.albumCoverImageView};
    }

    private static Bundle bundle(AlbumID3 album) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.ALBUM_OBJECT, album);
        return bundle;
    }
}

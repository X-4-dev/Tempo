package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemHomeDiscoverSongBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;

/** Home's Discover pager: a song's cover, slowly zooming, a tap plays its mix. */
public class DiscoverSongAdapter extends BindingListAdapter<Child, ItemHomeDiscoverSongBinding> {
    private final ClickCallback click;

    public DiscoverSongAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemHomeDiscoverSongBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHomeDiscoverSongBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHomeDiscoverSongBinding> holder) {
        onTap(holder, holder.itemView, song -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.TRACK_OBJECT, song);
            bundle.putBoolean(Constants.MEDIA_MIX, true);
            click.onMediaClick(bundle);
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemHomeDiscoverSongBinding> holder, @NonNull Child song) {
        holder.item.titleDiscoverSongLabel.setText(song.getTitle());
        holder.item.albumDiscoverSongLabel.setText(song.getAlbum());
        cover(holder, song.getCoverArtId(), CustomGlideRequest.ResourceType.Song, holder.item.discoverSongCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull Child song) {
        return song.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemHomeDiscoverSongBinding> holder) {
        return new ImageView[]{holder.item.discoverSongCoverImageView};
    }

    @Override
    public void onViewAttachedToWindow(@NonNull Holder<ItemHomeDiscoverSongBinding> holder) {
        super.onViewAttachedToWindow(holder);
        holder.item.discoverSongCoverImageView.animate()
                .setDuration(20000)
                .setStartDelay(10)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .scaleX(1.4f)
                .scaleY(1.4f)
                .start();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull Holder<ItemHomeDiscoverSongBinding> holder) {
        super.onViewDetachedFromWindow(holder);
        holder.item.discoverSongCoverImageView.animate().cancel();
        // ViewPager2 reuses this page: its zoom starts again from the start (v1 review COMP-12)
        holder.item.discoverSongCoverImageView.setScaleX(1f);
        holder.item.discoverSongCoverImageView.setScaleY(1f);
    }
}

package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemHomeSimilarTrackBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;

/** Home's similar tracks: a tap plays the song's mix, a long press opens its menu. */
public class SimilarTrackAdapter extends BindingListAdapter<Child, ItemHomeSimilarTrackBinding> {
    private final ClickCallback click;

    public SimilarTrackAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemHomeSimilarTrackBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHomeSimilarTrackBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHomeSimilarTrackBinding> holder) {
        onTap(holder, holder.itemView, song -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.TRACK_OBJECT, song);
            bundle.putBoolean(Constants.MEDIA_MIX, true);
            click.onMediaClick(bundle);
        });
        onLongPress(holder, holder.itemView, song -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.TRACK_OBJECT, song);
            click.onMediaLongClick(bundle);
            return true;
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemHomeSimilarTrackBinding> holder, @NonNull Child song) {
        holder.item.titleTrackLabel.setText(song.getTitle());
        cover(holder, song.getCoverArtId(), CustomGlideRequest.ResourceType.Song, holder.item.trackCoverImageView);
    }

    @Override
    protected Object idOf(@NonNull Child song) {
        return song.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemHomeSimilarTrackBinding> holder) {
        return new ImageView[]{holder.item.trackCoverImageView};
    }
}

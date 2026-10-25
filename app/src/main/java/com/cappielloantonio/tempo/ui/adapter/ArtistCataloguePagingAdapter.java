package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.paging.PagingDataAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueArtistBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;

import java.util.Objects;

/** The artist catalogue's list, page by page (plan Task 3.9); rows as ArtistCatalogueAdapter's. */
public class ArtistCataloguePagingAdapter extends PagingDataAdapter<ArtistID3, ArtistCataloguePagingAdapter.ViewHolder> {
    private static final DiffUtil.ItemCallback<ArtistID3> DIFF = new DiffUtil.ItemCallback<ArtistID3>() {
        @Override
        public boolean areItemsTheSame(@NonNull ArtistID3 oldItem, @NonNull ArtistID3 newItem) {
            return Objects.equals(oldItem.getId(), newItem.getId());
        }

        @Override
        public boolean areContentsTheSame(@NonNull ArtistID3 oldItem, @NonNull ArtistID3 newItem) {
            return Objects.equals(oldItem.getName(), newItem.getName()) && Objects.equals(oldItem.getCoverArtId(), newItem.getCoverArtId());
        }
    };

    private final ClickCallback click;

    public ArtistCataloguePagingAdapter(ClickCallback click) {
        super(DIFF);
        this.click = click;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemLibraryCatalogueArtistBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ArtistID3 artist = getItem(position);
        if (artist == null) return;

        holder.item.artistNameLabel.setText(artist.getName());

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist)
                .build()
                .into(holder.item.artistCatalogueCoverImageView);
    }

    /** The photo at a position, for CoverPreloader: peek, so asking doesn't load the next page. */
    @Nullable
    public String coverAt(int position) {
        if (position < 0 || position >= getItemCount()) return null;
        ArtistID3 artist = peek(position);
        return artist != null ? artist.getCoverArtId() : null;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final ItemLibraryCatalogueArtistBinding item;

        ViewHolder(ItemLibraryCatalogueArtistBinding item) {
            super(item.getRoot());
            this.item = item;

            item.artistNameLabel.setSelected(true);

            itemView.setOnClickListener(v -> {
                Bundle bundle = artistAt(getBindingAdapterPosition());
                if (bundle != null) click.onArtistClick(bundle);
            });
            itemView.setOnLongClickListener(v -> {
                Bundle bundle = artistAt(getBindingAdapterPosition());
                if (bundle == null) return false;
                click.onArtistLongClick(bundle);
                return true;
            });
        }

        // Tapped as the list changed: the row has no position then
        private Bundle artistAt(int position) {
            if (position == RecyclerView.NO_POSITION) return null;
            ArtistID3 artist = getItem(position);
            if (artist == null) return null;
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
            return bundle;
        }
    }
}

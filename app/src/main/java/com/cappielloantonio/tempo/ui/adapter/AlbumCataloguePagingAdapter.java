package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.paging.PagingDataAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueAlbumBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.util.Constants;

import java.util.Objects;

/** The album catalogue's grid, page by page (plan Task 3.8); rows as AlbumCatalogueAdapter's. */
public class AlbumCataloguePagingAdapter extends PagingDataAdapter<AlbumID3, AlbumCataloguePagingAdapter.ViewHolder> {
    private static final DiffUtil.ItemCallback<AlbumID3> DIFF = new DiffUtil.ItemCallback<AlbumID3>() {
        @Override
        public boolean areItemsTheSame(@NonNull AlbumID3 oldItem, @NonNull AlbumID3 newItem) {
            return Objects.equals(oldItem.getId(), newItem.getId());
        }

        @Override
        public boolean areContentsTheSame(@NonNull AlbumID3 oldItem, @NonNull AlbumID3 newItem) {
            return Objects.equals(oldItem.getName(), newItem.getName())
                    && Objects.equals(oldItem.getArtist(), newItem.getArtist())
                    && Objects.equals(oldItem.getCoverArtId(), newItem.getCoverArtId());
        }
    };

    private final ClickCallback click;

    public AlbumCataloguePagingAdapter(ClickCallback click) {
        super(DIFF);
        this.click = click;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemLibraryCatalogueAlbumBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        AlbumID3 album = getItem(position);
        if (album == null) return;

        holder.item.albumNameLabel.setText(album.getName());
        holder.item.artistNameLabel.setText(album.getArtist());

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), album.getCoverArtId(), CustomGlideRequest.ResourceType.Album)
                .build()
                .into(holder.item.albumCatalogueCoverImageView);
    }

    /** The cover at a position, for CoverPreloader: peek, so asking doesn't load the next page. */
    @Nullable
    public String coverAt(int position) {
        if (position < 0 || position >= getItemCount()) return null;
        AlbumID3 album = peek(position);
        return album != null ? album.getCoverArtId() : null;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final ItemLibraryCatalogueAlbumBinding item;

        ViewHolder(ItemLibraryCatalogueAlbumBinding item) {
            super(item.getRoot());
            this.item = item;

            item.albumNameLabel.setSelected(true);
            item.artistNameLabel.setSelected(true);

            itemView.setOnClickListener(v -> {
                Bundle bundle = albumAt(getBindingAdapterPosition());
                if (bundle != null) click.onAlbumClick(bundle);
            });
            itemView.setOnLongClickListener(v -> {
                Bundle bundle = albumAt(getBindingAdapterPosition());
                if (bundle == null) return false;
                click.onAlbumLongClick(bundle);
                return true;
            });
        }

        // Tapped as the list changed: the row has no position then
        private Bundle albumAt(int position) {
            if (position == RecyclerView.NO_POSITION) return null;
            AlbumID3 album = getItem(position);
            if (album == null) return null;
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ALBUM_OBJECT, album);
            return bundle;
        }
    }
}

package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueAlbumBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.util.Constants;

import java.util.ArrayList;
import java.util.List;

/** An artist's albums as a cover grid, each with its title and year (the artist browser, UI refresh §3d). */
public class ArtistAlbumsAdapter extends RecyclerView.Adapter<ArtistAlbumsAdapter.ViewHolder> {
    private final ClickCallback click;
    private List<AlbumRow> albums = new ArrayList<>();

    public ArtistAlbumsAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemLibraryCatalogueAlbumBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        AlbumRow album = albums.get(position);

        holder.item.albumNameLabel.setText(album.getName());
        holder.item.artistNameLabel.setText(album.getMaxYear() > 0 ? Integer.toString(album.getMaxYear()) : "");
        holder.item.artistNameLabel.setVisibility(album.getMaxYear() > 0 ? View.VISIBLE : View.INVISIBLE);

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), album.getCoverArt(), CustomGlideRequest.ResourceType.Album)
                .build()
                .into(holder.item.albumCatalogueCoverImageView);
    }

    @Override
    public int getItemCount() {
        return albums.size();
    }

    /** The cover at a position, for CoverPreloader. */
    @Nullable
    public String coverAt(int position) {
        return position >= 0 && position < albums.size() ? albums.get(position).getCoverArt() : null;
    }

    public void setItems(List<AlbumRow> albums) {
        this.albums = albums != null ? new ArrayList<>(albums) : new ArrayList<>();
        notifyDataSetChanged();
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final ItemLibraryCatalogueAlbumBinding item;

        ViewHolder(ItemLibraryCatalogueAlbumBinding item) {
            super(item.getRoot());
            this.item = item;

            itemView.setOnClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return;

                Bundle bundle = new Bundle();
                bundle.putParcelable(Constants.ALBUM_OBJECT, LocalMapping.album(albums.get(position)));
                click.onAlbumClick(bundle);
            });
        }
    }
}

package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.databinding.ItemHorizontalAlbumBinding;
import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueAlbumBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.MusicUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class AlbumHorizontalAdapter extends RecyclerView.Adapter<AlbumHorizontalAdapter.ViewHolder> implements Filterable {
    private final ClickCallback click;
    private final boolean isOffline;
    // Covers in two columns, as the Albums catalogue shows them, rather than rows (UI polish, 2026-10-28)
    private final boolean grid;

    private List<AlbumID3> albumsFull;
    private List<AlbumID3> albums;
    private String currentFilter;

    private final Filter filtering = new Filter() {
        @Override
        protected FilterResults performFiltering(CharSequence constraint) {
            List<AlbumID3> filteredList = new ArrayList<>();

            if (constraint == null || constraint.length() == 0) {
                // A cleared search stays cleared when the list is rebuilt (setItems, ORDER_AS_LISTED)
                currentFilter = "";
                filteredList.addAll(albumsFull);
            } else {
                String filterPattern = constraint.toString().toLowerCase().trim();
                currentFilter = filterPattern;

                for (AlbumID3 item : albumsFull) {
                    if (item.getName().toLowerCase().contains(filterPattern)) {
                        filteredList.add(item);
                    }
                }
            }

            FilterResults results = new FilterResults();
            results.values = filteredList;

            return results;
        }

        @Override
        protected void publishResults(CharSequence constraint, FilterResults results) {
            albums = (List<AlbumID3>) results.values;
            notifyDataSetChanged();
        }
    };

    public AlbumHorizontalAdapter(ClickCallback click, boolean isOffline) {
        this(click, isOffline, false);
    }

    public AlbumHorizontalAdapter(ClickCallback click, boolean isOffline, boolean grid) {
        this.click = click;
        this.isOffline = isOffline;
        this.grid = grid;
        this.albums = Collections.emptyList();
        this.albumsFull = Collections.emptyList();
        this.currentFilter = "";
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (grid) {
            ItemLibraryCatalogueAlbumBinding card = ItemLibraryCatalogueAlbumBinding.inflate(inflater, parent, false);
            return new ViewHolder(card.getRoot(), card.albumNameLabel, card.artistNameLabel, card.albumCatalogueCoverImageView, null);
        }
        ItemHorizontalAlbumBinding row = ItemHorizontalAlbumBinding.inflate(inflater, parent, false);
        return new ViewHolder(row.getRoot(), row.albumTitleTextView, row.albumArtistTextView, row.albumCoverImageView, row.albumMoreButton);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        AlbumID3 album = albums.get(position);

        holder.title.setText(album.getName());
        holder.artist.setText(album.getArtist());

        CustomGlideRequest.Builder
                .from(holder, album.getCoverArtId(), CustomGlideRequest.ResourceType.Album)
                .build()
                .into(holder.cover);
    }

    @Override
    public int getItemCount() {
        return albums.size();
    }

    public void setItems(List<AlbumID3> albums) {
        this.albumsFull = albums != null ? albums : Collections.emptyList();
        filtering.filter(currentFilter);
        notifyDataSetChanged();
    }

    /** Every album set, whatever the filter shows (a page opens the search with them). */
    public List<AlbumID3> getItems() {
        return albumsFull;
    }

    @Override
    public Filter getFilter() {
        return filtering;
    }

    public AlbumID3 getItem(int id) {
        return albums.get(id);
    }

    /** The cover at a position, for CoverPreloader. */
    @Nullable
    public String coverAt(int position) {
        return position >= 0 && position < albums.size() ? albums.get(position).getCoverArtId() : null;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView artist;
        final ImageView cover;

        ViewHolder(View root, TextView title, TextView artist, ImageView cover, @Nullable View more) {
            super(root);

            this.title = title;
            this.artist = artist;
            this.cover = cover;

            title.setSelected(true);

            itemView.setOnClickListener(v -> onClick());
            itemView.setOnLongClickListener(v -> onLongClick());

            if (more != null) more.setOnClickListener(v -> onLongClick());
        }

        private void onClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;

            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ALBUM_OBJECT, albums.get(position));

            click.onAlbumClick(bundle);
        }

        private boolean onLongClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return false;

            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ALBUM_OBJECT, albums.get(position));

            click.onAlbumLongClick(bundle);

            return true;
        }
    }

    /** The order the list came in (Most played, Last played…), back again after another. */
    public static final String ORDER_AS_LISTED = "ORDER_AS_LISTED";

    public void sort(String order) {
        switch (order) {
            case ORDER_AS_LISTED:
                // The filter rebuilds the list from the one that came, in its order
                filtering.filter(currentFilter);
                return;
            case Constants.ALBUM_ORDER_BY_ARTIST:
                albums.sort(Comparator.comparing(AlbumID3::getArtist, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
                break;
            case Constants.ALBUM_ORDER_BY_YEAR:
                albums.sort(Comparator.comparing(AlbumID3::getYear, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.ALBUM_ORDER_BY_NAME:
                albums.sort(Comparator.comparing(AlbumID3::getName));
                break;
            case Constants.ALBUM_ORDER_BY_MOST_RECENTLY_STARRED:
                albums.sort(Comparator.comparing(AlbumID3::getStarred, Comparator.nullsLast(Comparator.reverseOrder())));
                break;
            case Constants.ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED:
                albums.sort(Comparator.comparing(AlbumID3::getStarred, Comparator.nullsLast(Comparator.naturalOrder())));

                break;
        }

        notifyDataSetChanged();
    }
}

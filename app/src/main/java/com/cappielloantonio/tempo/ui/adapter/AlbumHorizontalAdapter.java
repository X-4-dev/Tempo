package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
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
import java.util.Objects;

public class AlbumHorizontalAdapter extends RowDiffAdapter<AlbumHorizontalAdapter.ViewHolder> {
    private final ClickCallback click;
    // Covers in two columns, as the Albums catalogue shows them, rather than rows (UI polish, 2026-10-28)
    private final boolean grid;

    private List<AlbumID3> albumsFull;
    private List<AlbumID3> albums;
    // The order chosen with sort(), kept for the lists set after it (COMP-6); null: as they come
    private String order;

    public AlbumHorizontalAdapter(ClickCallback click) {
        this(click, false);
    }

    public AlbumHorizontalAdapter(ClickCallback click, boolean grid) {
        this.click = click;
        this.grid = grid;
        this.albums = Collections.emptyList();
        this.albumsFull = Collections.emptyList();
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

    // Shown at once: it went through a filter nothing used, on another thread, so a sort right after
    // sorted the old list (code health UI-A7). A copy, since sort() reorders it.
    public void setItems(List<AlbumID3> albums) {
        List<AlbumID3> before = this.albums;
        this.albumsFull = albums != null ? albums : Collections.emptyList();
        this.albums = new ArrayList<>(albumsFull);
        // In the order chosen: a refresh went back to the list's own while the Sort button named another (v1 review COMP-6)
        if (order != null) sortShown(order);
        showRows(before, this.albums, AlbumID3::getId, AlbumHorizontalAdapter::sameRow);
    }

    static boolean sameRow(AlbumID3 a, AlbumID3 b) {
        return a == b || (Objects.equals(a.getName(), b.getName())
                && Objects.equals(a.getArtist(), b.getArtist())
                && Objects.equals(a.getCoverArtId(), b.getCoverArtId()));
    }

    /** Every album set, in the order it came (a page opens the search with them). */
    public List<AlbumID3> getItems() {
        return albumsFull;
    }

    public AlbumID3 getItem(int id) {
        return albums.get(id);
    }

    /** The cover at a position, for CoverPreloader. */
    @Nullable
    public String coverAt(int position) {
        return position >= 0 && position < albums.size() ? albums.get(position).getCoverArtId() : null;
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull ViewHolder holder) {
        return new ImageView[]{holder.cover};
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

    /** Sorts the rows, and the lists set after (a refresh), by {@code order}. */
    public void sort(String order) {
        this.order = ORDER_AS_LISTED.equals(order) ? null : order;
        if (this.order == null) albums = new ArrayList<>(albumsFull);
        else sortShown(order);
        notifyDataSetChanged();
    }

    private void sortShown(String order) {
        switch (order) {
            case Constants.ALBUM_ORDER_BY_ARTIST:
                albums.sort(Comparator.comparing(AlbumID3::getArtist, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
                break;
            case Constants.ALBUM_ORDER_BY_YEAR:
                albums.sort(Comparator.comparing(AlbumID3::getYear, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.ALBUM_ORDER_BY_NAME:
                albums.sort(Comparator.comparing(AlbumID3::getName, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
            case Constants.ALBUM_ORDER_BY_MOST_RECENTLY_STARRED:
                albums.sort(Comparator.comparing(AlbumID3::getStarred, Comparator.nullsLast(Comparator.reverseOrder())));
                break;
            case Constants.ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED:
                albums.sort(Comparator.comparing(AlbumID3::getStarred, Comparator.nullsLast(Comparator.naturalOrder())));
                break;
        }
    }
}

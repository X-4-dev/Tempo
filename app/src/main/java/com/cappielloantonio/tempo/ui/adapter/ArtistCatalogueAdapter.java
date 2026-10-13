package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.Filter;
import android.widget.Filterable;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.databinding.ItemLibraryCatalogueArtistBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.MusicUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public class ArtistCatalogueAdapter extends RecyclerView.Adapter<ArtistCatalogueAdapter.ViewHolder> implements Filterable {
    private final ClickCallback click;

    private final Filter filtering = new Filter() {
        @Override
        protected FilterResults performFiltering(CharSequence constraint) {
            List<ArtistID3> filteredList = new ArrayList<>();

            if (constraint == null || constraint.length() == 0) {
                filteredList.addAll(artistFull);
            } else {
                String filterPattern = constraint.toString().toLowerCase().trim();

                for (ArtistID3 item : artistFull) {
                    if (item.getName() != null && item.getName().toLowerCase().contains(filterPattern)) {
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
            // results.count is never set, so the values decide; replace the list rather than clear it
            artists = results.values != null ? (List<ArtistID3>) results.values : new ArrayList<>();
            notifyDataSetChanged();
        }
    };

    private List<ArtistID3> artists;
    private List<ArtistID3> artistFull;

    public ArtistCatalogueAdapter(ClickCallback click) {
        this.click = click;
        this.artists = Collections.emptyList();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemLibraryCatalogueArtistBinding view = ItemLibraryCatalogueArtistBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        ArtistID3 artist = artists.get(position);

        holder.item.artistNameLabel.setText(artist.getName());

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist)
                .build()
                .into(holder.item.artistCatalogueCoverImageView);
    }

    @Override
    public int getItemCount() {
        return artists.size();
    }

    public ArtistID3 getItem(int position) {
        return artists.get(position);
    }

    // Copied: sort and filter change this list, and the caller's is the view model's LiveData value
    public void setItems(List<ArtistID3> artists) {
        // A failed request answers null, which getItemCount() then threw on during layout
        if (artists == null) artists = new ArrayList<>();
        this.artists = new ArrayList<>(artists);
        this.artistFull = new ArrayList<>(artists);
        notifyDataSetChanged();
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public Filter getFilter() {
        return filtering;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        ItemLibraryCatalogueArtistBinding item;

        ViewHolder(ItemLibraryCatalogueArtistBinding item) {
            super(item.getRoot());

            this.item = item;

            item.artistNameLabel.setSelected(true);

            itemView.setOnClickListener(v -> onClick());
            itemView.setOnLongClickListener(v -> onLongClick());
        }

        public void onClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;

            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artists.get(position));

            click.onArtistClick(bundle);
        }

        public boolean onLongClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return false;

            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artists.get(position));

            click.onArtistLongClick(bundle);

            return true;
        }
    }

    // Orders the full list and lets the shown (possibly filtered) one follow it, so the order
    // survives clearing a search
    public void sort(String order) {
        switch (order) {
            case Constants.ARTIST_ORDER_BY_NAME:
                artistFull.sort(Comparator.comparing(ArtistID3::getName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
                break;
            case Constants.ARTIST_ORDER_BY_RANDOM:
                Collections.shuffle(artistFull);
                break;
        }

        Map<ArtistID3, Integer> position = new IdentityHashMap<>();
        for (int i = 0; i < artistFull.size(); i++) position.put(artistFull.get(i), i);
        artists.sort(Comparator.comparingInt(artist -> position.getOrDefault(artist, Integer.MAX_VALUE)));

        notifyDataSetChanged();
    }
}

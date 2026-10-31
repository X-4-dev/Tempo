package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemSmartPlaylistBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.smartplaylist.Access;
import com.cappielloantonio.tempo.smartplaylist.RulesReader;
import com.cappielloantonio.tempo.smartplaylist.RulesSummary;
import com.cappielloantonio.tempo.smartplaylist.SmartAccess;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.cappielloantonio.tempo.smartplaylist.SmartListItem;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/** Smart playlist rows, on Library and on their own page: generators, then Navidrome's (spec §10.2). */
public class SmartPlaylistAdapter extends RecyclerView.Adapter<SmartPlaylistAdapter.ViewHolder> {
    public interface Listener {
        void onSmartItemClick(SmartListItem item);

        void onSmartItemLongClick(SmartListItem item);

        void onSmartItemMore(SmartListItem item, View anchor);
    }

    private final Listener listener;
    private List<SmartListItem> items = new ArrayList<>();

    public SmartPlaylistAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<SmartListItem> items) {
        this.items = new ArrayList<>(items);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSmartPlaylistBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SmartListItem item = items.get(position);
        Context context = holder.itemView.getContext();
        if (item instanceof SmartListItem.Gen) {
            SmartListItem.Gen gen = (SmartListItem.Gen) item;
            holder.item.smartPlaylistName.setText(gen.getRow().getName());
            holder.item.smartPlaylistSummary.setText(summary(context, gen));
        } else {
            SmartPlaylistRow row = ((SmartListItem.Server) item).getRow();
            holder.item.smartPlaylistName.setText(row.getName());
            holder.item.smartPlaylistSummary.setText(summary(context, row));
        }
        showCover(holder, coverArtId(item));
        holder.itemView.setOnClickListener(v -> listener.onSmartItemClick(item));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onSmartItemLongClick(item);
            return true;
        });
        holder.item.smartPlaylistMore.setOnClickListener(v -> listener.onSmartItemMore(item, v));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    /**
     * The row's cover, as the playlists beside it (owner, 2026-10-31): Navidrome's own mosaic for its
     * smart playlists ("pl-" and the id, then its cover's version so a changed mosaic isn't taken from
     * the image cache), the current song's cover for a generator, none before a generator first
     * generated.
     */
    @Nullable
    static String coverArtId(SmartListItem item) {
        if (item instanceof SmartListItem.Server) {
            SmartPlaylistRow row = ((SmartListItem.Server) item).getRow();
            return row.getCoverVersion() == null ? "pl-" + row.getId() : "pl-" + row.getId() + "_" + row.getCoverVersion();
        }
        QueueSummary queue = ((SmartListItem.Gen) item).getQueue();
        return queue == null ? null : queue.getCoverArtId();
    }

    private static void showCover(ViewHolder holder, @Nullable String coverArtId) {
        // With data saving on no cover is fetched: the rules icon stays rather than a placeholder
        if (coverArtId == null || Preferences.isDataSavingMode()) {
            Glide.with(holder.itemView.getContext()).clear(holder.item.smartPlaylistCover);
            holder.item.smartPlaylistCover.setVisibility(View.GONE);
            return;
        }
        holder.item.smartPlaylistCover.setVisibility(View.VISIBLE);
        CustomGlideRequest.Builder
                .from(holder, coverArtId, CustomGlideRequest.ResourceType.Playlist)
                .build()
                .into(holder.item.smartPlaylistCover);
    }

    /** "Genre · 2 exclusions · 200 songs", or "· not generated yet", or "· waiting for the library" (spec §10.2). */
    public static String summary(Context context, SmartListItem.Gen gen) {
        StringBuilder text = new StringBuilder(SmartLabels.summary(context, RulesSummary.of(rules(gen.getRow().getRules()))));
        Integer songs = gen.getSongCount();
        if (gen.getWaiting()) append(text, context.getString(R.string.generator_row_waiting));
        else if (songs != null) append(text, context.getResources().getQuantityString(R.plurals.generator_row_songs, songs, songs));
        else append(text, context.getString(R.string.generator_row_not_generated));
        return text.toString();
    }

    /** "Genre · Year · 2 exclusions", then whose it is, and "view only": Tempo doesn't edit Navidrome's (spec §10.6). */
    public static String summary(Context context, SmartPlaylistRow row) {
        StringBuilder text = new StringBuilder(SmartLabels.summary(context, RulesSummary.of(row.getRules())));
        Access access = SmartAccess.of(row, Preferences.getUser(), RulesReader.read(row.getRules()));
        if (access == Access.NOT_OWNER) append(text, context.getString(R.string.smart_row_by, row.getOwnerName()));
        append(text, context.getString(R.string.smart_row_view_only));
        return text.toString();
    }

    private static JsonObject rules(String json) {
        try {
            return JsonParser.parseString(json).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            return null;
        }
    }

    private static void append(StringBuilder text, String part) {
        if (text.length() > 0) text.append(" · ");
        text.append(part);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemSmartPlaylistBinding item;

        ViewHolder(ItemSmartPlaylistBinding item) {
            super(item.getRoot());
            this.item = item;
        }
    }
}

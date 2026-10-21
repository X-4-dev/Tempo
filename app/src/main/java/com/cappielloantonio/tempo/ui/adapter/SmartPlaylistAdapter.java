package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemSmartPlaylistBinding;
import com.cappielloantonio.tempo.smartplaylist.Access;
import com.cappielloantonio.tempo.smartplaylist.RulesReader;
import com.cappielloantonio.tempo.smartplaylist.RulesSummary;
import com.cappielloantonio.tempo.smartplaylist.SmartAccess;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.List;

/** Smart playlist rows, on Library and on their own page (smart playlists spec §1–2). */
public class SmartPlaylistAdapter extends RecyclerView.Adapter<SmartPlaylistAdapter.ViewHolder> {
    public interface Listener {
        void onSmartPlaylistClick(SmartPlaylistRow row);

        void onSmartPlaylistLongClick(SmartPlaylistRow row);

        void onSmartPlaylistMore(SmartPlaylistRow row, View anchor);
    }

    private final Listener listener;
    private List<SmartPlaylistRow> rows = new ArrayList<>();

    public SmartPlaylistAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<SmartPlaylistRow> rows) {
        this.rows = new ArrayList<>(rows);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSmartPlaylistBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SmartPlaylistRow row = rows.get(position);
        Context context = holder.itemView.getContext();
        holder.item.smartPlaylistName.setText(row.getName());
        holder.item.smartPlaylistSummary.setText(summary(context, row));
        holder.itemView.setOnClickListener(v -> listener.onSmartPlaylistClick(row));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onSmartPlaylistLongClick(row);
            return true;
        });
        holder.item.smartPlaylistMore.setOnClickListener(v -> listener.onSmartPlaylistMore(row, v));
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    /** "Genre · Year · 2 exclusions", then whose it is and whether it is view-only (spec §1). */
    public static String summary(Context context, SmartPlaylistRow row) {
        StringBuilder text = new StringBuilder(SmartLabels.summary(context, RulesSummary.of(row.getRules())));
        Access access = SmartAccess.of(row, Preferences.getUser(), RulesReader.read(row.getRules()));
        if (access == Access.NOT_OWNER) append(text, context.getString(R.string.smart_row_by, row.getOwnerName()));
        if (access != Access.EDITABLE) append(text, context.getString(R.string.smart_row_view_only));
        return text.toString();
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

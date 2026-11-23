package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHorizontalDownloadBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.viewmodel.DownloadRows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@UnstableApi
public class DownloadHorizontalAdapter extends RowDiffAdapter<DownloadHorizontalAdapter.ViewHolder> {
    private final ClickCallback click;

    // The rows, worked out by DownloadViewModel (code health UI-D): grouping and counting were here
    private DownloadRows rows = DownloadRows.NONE;

    // Selecting several rows for one action (Play next, Add to playlist, Remove): the rows' keys
    // in the order they were picked, which is the order their songs are played or added in
    private boolean selecting;
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private Runnable onSelectionChanged;
    private static final Object SELECTION = new Object();
    // getSelectedSongs' answer until the picks or the downloads change (the header asks on every pick)
    private List<Child> selectedSongs;

    public DownloadHorizontalAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemHorizontalDownloadBinding view = ItemHorizontalDownloadBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        // Only the songs grouped by album show track numbers and a cover at the group's head
        holder.item.trackNumberTextView.setVisibility(View.GONE);
        holder.item.groupCoverImageView.setVisibility(View.GONE);
        switch (rows.view) {
            case Constants.DOWNLOAD_TYPE_TRACK:
                initTrackLayout(holder, position);
                break;
            case Constants.DOWNLOAD_TYPE_ALBUM:
                initAlbumLayout(holder, position);
                break;
            case Constants.DOWNLOAD_TYPE_ARTIST:
                initArtistLayout(holder, position);
                break;
            case Constants.DOWNLOAD_TYPE_GENRE:
                initGenreLayout(holder, position);
                break;
            case Constants.DOWNLOAD_TYPE_YEAR:
                initYearLayout(holder, position);
                break;
        }
        // Cleared only when not shown: clearing a group head's cover before loading it again
        // cancelled a load under way on every redraw (see CustomGlideRequest.createRequestOptions)
        if (holder.item.groupCoverImageView.getVisibility() != View.VISIBLE) clear(holder.item.groupCoverImageView);

        bindSelection(holder, rows.get(position));
    }

    // A pick, an unpick or the selection ending only redraws the rings, not the rows (no covers reloaded)
    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(SELECTION::equals)) {
            bindSelection(holder, rows.get(position));
        } else {
            onBindViewHolder(holder, position);
        }
    }

    // While selecting, a ring takes the place of ⋮, filled with the row's number once picked
    private void bindSelection(ViewHolder holder, DownloadRows.Row row) {
        int number = selecting ? selectionNumber(row) : 0;

        holder.item.downloadedItemMoreIcon.setVisibility(selecting ? View.GONE : View.VISIBLE);
        holder.item.downloadedItemSelectionBadge.setVisibility(selecting ? View.VISIBLE : View.GONE);
        holder.item.downloadedItemSelectionBadge.setText(number > 0 ? String.valueOf(number) : null);
        holder.item.downloadedItemSelectionBadge.setBackgroundResource(number > 0 ? R.drawable.bg_selection_badge_on : R.drawable.bg_selection_badge_off);
        holder.itemView.setActivated(number > 0);
        holder.item.downloadedItemMoreButton.setContentDescription(selecting
                ? holder.itemView.getContext().getString(number > 0 ? R.string.download_select_unpick : R.string.download_select_pick)
                : holder.itemView.getContext().getString(R.string.more_options));
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    /** Shows these rows; the same page's rows changing keeps the picks still shown. */
    public void setRows(DownloadRows rows) {
        boolean samePage = this.rows.samePage(rows);
        DownloadRows before = this.rows;
        this.rows = rows;
        this.selectedSongs = null;

        // Another page (a grouping, a group opened) ends the selection; the same page's rows
        // changing (a download removed) only drops the rows that are gone
        boolean selectionChanged;
        if (samePage) {
            selectionChanged = selected.retainAll(shownKeys());
        } else {
            selectionChanged = selecting;
            selecting = false;
            selected.clear();
        }

        if (samePage) {
            showRows(before.rows, rows.rows, row -> row.key, DownloadHorizontalAdapter::sameRow);
            // A pick gone renumbers the picks after it, on rows the diff leaves alone
            if (selectionChanged) notifySelectionShown();
        } else {
            notifyDataSetChanged();
        }
        if (selectionChanged) selectionChanged();
    }

    private static boolean sameRow(DownloadRows.Row a, DownloadRows.Row b) {
        return SongHorizontalAdapter.sameRow(a.item, b.item) && a.songs.size() == b.songs.size()
                && a.startsGroup == b.startsGroup && a.severalDiscs == b.severalDiscs;
    }

    private Set<String> shownKeys() {
        return rows.rows.stream().map(row -> row.key).collect(Collectors.toSet());
    }

    public boolean isSelecting() {
        return selecting;
    }

    public int getSelectedCount() {
        return selected.size();
    }

    public void setOnSelectionChanged(Runnable onSelectionChanged) {
        this.onSelectionChanged = onSelectionChanged;
    }

    /** Starts selecting, with this row picked first. */
    public void startSelecting(int position) {
        if (position < 0 || position >= rows.size()) return;
        selecting = true;
        selected.clear();
        selected.add(rows.get(position).key);
        notifySelectionShown();
        selectionChanged();
    }

    /** Picks the row, or unpicks it if it was picked (the rows picked after it move up one). */
    public void toggleSelected(int position) {
        if (!selecting || position < 0 || position >= rows.size()) return;
        String key = rows.get(position).key;
        if (!selected.remove(key)) selected.add(key);
        notifySelectionShown();
        selectionChanged();
    }

    public void stopSelecting() {
        if (!selecting) return;
        selecting = false;
        selected.clear();
        notifySelectionShown();
        selectionChanged();
    }

    private void notifySelectionShown() {
        notifyItemRangeChanged(0, getItemCount(), SELECTION);
    }

    /** The picked rows' keys in the order picked, to keep the selection across a rotation. */
    public ArrayList<String> getSelectedKeys() {
        return new ArrayList<>(selected);
    }

    /** Selects again the rows of {@link #getSelectedKeys()} still shown, in their order. */
    public void restoreSelection(List<String> keys) {
        Set<String> shown = shownKeys();
        selecting = true;
        selected.clear();
        for (String key : keys) {
            if (shown.contains(key)) selected.add(key);
        }
        notifySelectionShown();
        selectionChanged();
    }

    /**
     * The picked rows' songs, row by row in the order they were picked (a group's songs in the
     * list's order), each song once.
     */
    public List<Child> getSelectedSongs() {
        if (selectedSongs == null) selectedSongs = Collections.unmodifiableList(pickedSongs());
        return selectedSongs;
    }

    private List<Child> pickedSongs() {
        Map<String, DownloadRows.Row> byKey = new HashMap<>();
        for (DownloadRows.Row row : rows.rows) byKey.putIfAbsent(row.key, row);

        LinkedHashMap<String, Child> picked = new LinkedHashMap<>();
        for (String key : selected) {
            DownloadRows.Row row = byKey.get(key);
            if (row == null) continue;
            for (Child song : row.songs) {
                if (song.getId() != null) picked.putIfAbsent(song.getId(), song);
            }
        }
        return new ArrayList<>(picked.values());
    }

    /** Where the row is in the selection, from 1, or 0 when it isn't picked. */
    private int selectionNumber(DownloadRows.Row row) {
        String key = row.key;
        int number = 1;
        for (String each : selected) {
            if (each.equals(key)) return number;
            number++;
        }
        return 0;
    }

    private void selectionChanged() {
        selectedSongs = null;
        if (onSelectionChanged != null) onSelectionChanged.run();
    }

    public Child getItem(int id) {
        return rows.get(id).item;
    }

    public List<Child> getShuffling() {
        return rows.shuffling;
    }

    /**
     * Whether a new group starts at this row, where its label shows: an album's songs, or an artist's
     * albums. Each group sits on its own panel (UI polish, 2026-10-28).
     */
    public boolean startsGroup(int position) {
        if (position <= 0) return true;
        if (position >= rows.size()) return false;
        return rows.get(position).startsGroup;
    }

    /**
     * A song's number in its album group: its track ("3"), or its disc and track ("2-3") when the
     * group holds songs of more than one disc, where the bare tracks would repeat.
     */
    String trackLabel(Context context, int position) {
        DownloadRows.Row row = rows.get(position);
        Child song = row.item;
        String track = MediaText.getReadableTrackNumber(context, song.getTrack());
        if (song.getDiscNumber() == null || !row.severalDiscs) return track;
        return song.getDiscNumber() + "-" + track;
    }


    private static String groupCount(android.content.Context context, DownloadRows.Row row) {
        int songs = row.songs.size();
        return context.getResources().getQuantityString(R.plurals.download_item_count, songs, songs);
    }

    private void initTrackLayout(ViewHolder holder, int position) {
        DownloadRows.Row row = rows.get(position);
        Child song = row.item;

        holder.item.downloadedItemTitleTextView.setText(song.getTitle());
        holder.item.downloadedItemSubtitleTextView.setText(
                holder.itemView.getContext().getString(
                        R.string.song_subtitle_formatter,
                        song.getArtist(),
                        MediaText.getReadableDurationString(song.getDuration(), false),
                        MediaText.getReadableAudioQualityString(song)
                )
        );

        holder.item.downloadedItemPreTextView.setText(song.getAlbum());

        // The album's cover once, at the head of its group, and each song's track number in the
        // cover's place, as on the album page (owner, 2026-10-31)
        hide(holder.item.itemCoverImageView, View.INVISIBLE);
        holder.item.trackNumberTextView.setVisibility(View.VISIBLE);
        holder.item.trackNumberTextView.setText(trackLabel(holder.itemView.getContext(), position));
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);

        // The group's label opens its panel; the panels keep the groups apart
        boolean head = row.startsGroup;
        holder.item.divider.setVisibility(head ? View.VISIBLE : View.GONE);
        if (head) holder.item.groupCoverImageView.setVisibility(View.VISIBLE);
        if (head) CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(holder.item.groupCoverImageView);
    }

    private void initAlbumLayout(ViewHolder holder, int position) {
        DownloadRows.Row row = rows.get(position);
        Child song = row.item;

        holder.item.downloadedItemTitleTextView.setText(song.getAlbum());
        holder.item.downloadedItemSubtitleTextView.setText(groupCount(holder.itemView.getContext(), row));
        holder.item.downloadedItemPreTextView.setText(song.getArtist());

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(holder.item.itemCoverImageView);

        holder.item.itemCoverImageView.setVisibility(View.VISIBLE);
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);
        holder.item.divider.setVisibility(View.VISIBLE);

        // The group's label opens its panel; the panels keep the groups apart
        if (!startsGroup(position)) holder.item.divider.setVisibility(View.GONE);
    }

    private void initArtistLayout(ViewHolder holder, int position) {
        DownloadRows.Row row = rows.get(position);
        Child song = row.item;

        holder.item.downloadedItemTitleTextView.setText(song.getArtist());
        holder.item.downloadedItemPreTextView.setText(null);
        holder.item.downloadedItemSubtitleTextView.setText(groupCount(holder.itemView.getContext(), row));

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(holder.item.itemCoverImageView);

        holder.item.itemCoverImageView.setVisibility(View.VISIBLE);
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);
        holder.item.divider.setVisibility(View.GONE);
    }

    private void initGenreLayout(ViewHolder holder, int position) {
        DownloadRows.Row row = rows.get(position);
        Child song = row.item;

        // The group's genre: the songs' main sound genre once the library has switched (spec 2026-11-22 §5.4)
        holder.item.downloadedItemTitleTextView.setText(row.key);
        holder.item.downloadedItemPreTextView.setText(null);
        holder.item.downloadedItemSubtitleTextView.setText(groupCount(holder.itemView.getContext(), row));

        hide(holder.item.itemCoverImageView, View.GONE);
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);
        holder.item.divider.setVisibility(View.GONE);
    }

    private void initYearLayout(ViewHolder holder, int position) {
        DownloadRows.Row row = rows.get(position);
        Child song = row.item;

        holder.item.downloadedItemTitleTextView.setText(String.valueOf(song.getYear()));
        holder.item.downloadedItemPreTextView.setText(null);
        holder.item.downloadedItemSubtitleTextView.setText(groupCount(holder.itemView.getContext(), row));

        hide(holder.item.itemCoverImageView, View.GONE);
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);
        holder.item.divider.setVisibility(View.GONE);
    }

    /** A cover the row doesn't show holds no bitmap either (v1 review COMP-11). */
    private static void hide(ImageView cover, int visibility) {
        clear(cover);
        cover.setVisibility(visibility);
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull ViewHolder holder) {
        return new ImageView[]{holder.item.itemCoverImageView, holder.item.groupCoverImageView};
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        ItemHorizontalDownloadBinding item;

        ViewHolder(ItemHorizontalDownloadBinding item) {
            super(item.getRoot());

            this.item = item;

            item.downloadedItemTitleTextView.setSelected(true);
            item.downloadedItemSubtitleTextView.setSelected(true);

            // A long press starts selecting several rows; ⋮ keeps the row's own actions
            itemView.setOnClickListener(v -> onClick());
            itemView.setOnLongClickListener(v -> onLongClick());

            item.downloadedItemMoreButton.setOnClickListener(v -> {
                if (selecting) onClick();
                else openActions();
            });
        }

        public void onClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;

            if (selecting) {
                toggleSelected(position);
                return;
            }

            Bundle bundle = new Bundle();

            Child item = rows.get(position).item;
            switch (rows.view) {
                case Constants.DOWNLOAD_TYPE_TRACK:
                    ArrayList<Child> songs = new ArrayList<>();
                    for (DownloadRows.Row row : rows.rows) songs.add(row.item);
                    bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, songs);
                    bundle.putInt(Constants.ITEM_POSITION, position);
                    click.onMediaClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_ALBUM:
                    bundle.putString(Constants.DOWNLOAD_TYPE_ALBUM, item.getAlbumId());
                    click.onAlbumClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_ARTIST:
                    bundle.putString(Constants.DOWNLOAD_TYPE_ARTIST, item.getArtistId());
                    click.onArtistClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_GENRE:
                    bundle.putString(Constants.DOWNLOAD_TYPE_GENRE, rows.get(position).key);
                    click.onGenreClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_YEAR:
                    bundle.putString(Constants.DOWNLOAD_TYPE_YEAR, item.getYear().toString());
                    click.onYearClick(bundle);
                    break;
            }
        }

        private boolean onLongClick() {
            // Tapped as the list changed (an item removed, a refresh): the row has no
            // position then, and the list lookup below threw
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return false;

            if (selecting) toggleSelected(position);
            else startSelecting(position);
            return true;
        }

        private void openActions() {
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;

            ArrayList<Child> filteredSongs = new ArrayList<>(rows.get(position).songs);
            if (filteredSongs.isEmpty()) return;

            Bundle bundle = new Bundle();

            // Their ids, which the sheet reads the downloads by: the arguments are kept in the saved
            // state, and a big group (a genre of 1,500 songs is 1.2 MB as whole songs) passed the
            // binder's limit, so leaving the app with the sheet open crashed
            ArrayList<String> ids = new ArrayList<>(filteredSongs.size());
            for (Child song : filteredSongs) ids.add(song.getId());
            bundle.putStringArrayList(Constants.DOWNLOAD_GROUP_IDS, ids);
            bundle.putString(Constants.DOWNLOAD_GROUP_TITLE, item.downloadedItemTitleTextView.getText().toString());
            bundle.putString(Constants.DOWNLOAD_GROUP_SUBTITLE, item.downloadedItemSubtitleTextView.getText().toString());
            click.onDownloadGroupLongClick(bundle);
        }
    }
}

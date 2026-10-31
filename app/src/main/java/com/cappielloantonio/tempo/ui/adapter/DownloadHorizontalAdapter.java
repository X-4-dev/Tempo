package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHorizontalDownloadBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.Util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@UnstableApi
public class DownloadHorizontalAdapter extends RecyclerView.Adapter<DownloadHorizontalAdapter.ViewHolder> {
    private final ClickCallback click;

    private String view;
    private String filterKey;
    private String filterValue;

    private List<Child> songs;
    private List<Child> shuffling;
    private List<Child> grouped;
    // Songs per album, artist, genre or year in the shown view, counted once per setItems: each row
    // counted its group by walking every download (code health UI-1)
    private Map<Object, Long> groupCounts = Collections.emptyMap();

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
        this.view = Constants.DOWNLOAD_TYPE_TRACK;
        this.songs = Collections.emptyList();
        this.grouped = Collections.emptyList();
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
        switch (view) {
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

        bindSelection(holder, grouped.get(position));
    }

    // A pick, an unpick or the selection ending only redraws the rings, not the rows (no covers reloaded)
    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(SELECTION::equals)) {
            bindSelection(holder, grouped.get(position));
        } else {
            onBindViewHolder(holder, position);
        }
    }

    // While selecting, a ring takes the place of ⋮, filled with the row's number once picked
    private void bindSelection(ViewHolder holder, Child row) {
        int number = selecting ? selectionNumber(row) : 0;

        holder.item.downloadedItemMoreIcon.setVisibility(selecting ? View.GONE : View.VISIBLE);
        holder.item.downloadedItemSelectionBadge.setVisibility(selecting ? View.VISIBLE : View.GONE);
        holder.item.downloadedItemSelectionBadge.setText(number > 0 ? String.valueOf(number) : null);
        holder.item.downloadedItemSelectionBadge.setBackgroundResource(number > 0 ? R.drawable.bg_selection_badge_on : R.drawable.bg_selection_badge_off);
        holder.itemView.setActivated(number > 0);
        holder.item.downloadedItemMoreButton.setContentDescription(selecting
                ? holder.itemView.getContext().getString(number > 0 ? R.string.download_select_unpick : R.string.download_select_pick)
                : null);
    }

    @Override
    public int getItemCount() {
        return grouped.size();
    }

    public void setItems(String view, String filterKey, String filterValue, List<Child> songs) {
        String shownView = filterValue != null ? view : filterKey;
        boolean samePage = Objects.equals(this.view, shownView) && Objects.equals(this.filterKey, filterKey) && Objects.equals(this.filterValue, filterValue);

        this.view = shownView;
        this.filterKey = filterKey;
        this.filterValue = filterValue;

        // new ArrayList<>(null) below threw for a list that never loaded
        if (songs == null) songs = new ArrayList<>();
        this.songs = songs;
        this.grouped = groupSong(songs);
        this.groupCounts = countByGroup(this.view, songs);
        this.shuffling = shufflingSong(new ArrayList<>(songs));
        this.selectedSongs = null;

        // Another page (a grouping, a group opened) ends the selection; the same page's rows
        // changing (a download removed) only drops the rows that are gone
        boolean selectionChanged;
        if (samePage) {
            Set<String> shown = grouped.stream().map(this::keyOf).collect(Collectors.toSet());
            selectionChanged = selected.retainAll(shown);
        } else {
            selectionChanged = selecting;
            selecting = false;
            selected.clear();
        }

        notifyDataSetChanged();
        if (selectionChanged) selectionChanged();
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
        if (position < 0 || position >= grouped.size()) return;
        selecting = true;
        selected.clear();
        selected.add(keyOf(grouped.get(position)));
        notifySelectionShown();
        selectionChanged();
    }

    /** Picks the row, or unpicks it if it was picked (the rows picked after it move up one). */
    public void toggleSelected(int position) {
        if (!selecting || position < 0 || position >= grouped.size()) return;
        String key = keyOf(grouped.get(position));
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
        Set<String> shown = grouped.stream().map(this::keyOf).collect(Collectors.toSet());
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
        Map<String, Child> rows = new HashMap<>();
        for (Child row : grouped) rows.putIfAbsent(keyOf(row), row);

        LinkedHashMap<String, Child> picked = new LinkedHashMap<>();
        for (String key : selected) {
            Child row = rows.get(key);
            if (row == null) continue;
            for (Child song : songsOf(row)) {
                if (song.getId() != null) picked.putIfAbsent(song.getId(), song);
            }
        }
        return new ArrayList<>(picked.values());
    }

    /** Where the row is in the selection, from 1, or 0 when it isn't picked. */
    private int selectionNumber(Child row) {
        String key = keyOf(row);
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

    /** What a row stands for on this page: the song, or the album, artist, genre or year. */
    private String keyOf(Child row) {
        switch (view) {
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return String.valueOf(row.getAlbumId());
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return String.valueOf(row.getArtistId());
            case Constants.DOWNLOAD_TYPE_GENRE:
                return String.valueOf(row.getGenre());
            case Constants.DOWNLOAD_TYPE_YEAR:
                return String.valueOf(row.getYear());
            default:
                return String.valueOf(row.getId());
        }
    }

    /** The downloaded songs a row stands for: the song itself, or all of its group's. */
    private List<Child> songsOf(Child row) {
        switch (view) {
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return filterSong(Constants.DOWNLOAD_TYPE_ALBUM, row.getAlbumId(), songs);
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return filterSong(Constants.DOWNLOAD_TYPE_ARTIST, row.getArtistId(), songs);
            case Constants.DOWNLOAD_TYPE_GENRE:
                return filterSong(Constants.DOWNLOAD_TYPE_GENRE, row.getGenre(), songs);
            case Constants.DOWNLOAD_TYPE_YEAR:
                return filterSong(Constants.DOWNLOAD_TYPE_YEAR, row.getYear().toString(), songs);
            default:
                return Collections.singletonList(row);
        }
    }

    public Child getItem(int id) {
        return grouped.get(id);
    }

    public List<Child> getShuffling() {
        return shuffling;
    }

    /**
     * Whether a new group starts at this row, where its label shows: an album's songs, or an artist's
     * albums. Each group sits on its own panel (UI polish, 2026-10-28).
     */
    public boolean startsGroup(int position) {
        if (position <= 0) return true;
        if (position >= grouped.size()) return false;
        Child previous = grouped.get(position - 1);
        Child current = grouped.get(position);
        if (previous == null || current == null) return false;
        switch (view) {
            case Constants.DOWNLOAD_TYPE_TRACK:
                // By album, not its name: two "Greatest Hits" side by side are two groups, each with
                // its own cover at its head (finesse review, 2026-10-31)
                return !sameAlbum(previous, current);
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return !Objects.equals(previous.getArtist(), current.getArtist());
            default:
                return false;
        }
    }

    /** The same album: by its id when both have one, else by its name. */
    private static boolean sameAlbum(Child a, Child b) {
        if (a.getAlbumId() != null && b.getAlbumId() != null) return a.getAlbumId().equals(b.getAlbumId());
        return Objects.equals(a.getAlbum(), b.getAlbum());
    }

    /**
     * A song's number in its album group: its track ("3"), or its disc and track ("2-3") when the
     * group holds songs of more than one disc, where the bare tracks would repeat.
     */
    String trackLabel(Context context, int position) {
        Child song = grouped.get(position);
        String track = MusicUtil.getReadableTrackNumber(context, song.getTrack());
        if (song.getDiscNumber() == null || !severalDiscs(position)) return track;
        return song.getDiscNumber() + "-" + track;
    }

    // Whether the album group around this row holds more than one disc
    private boolean severalDiscs(int position) {
        int start = position;
        while (start > 0 && !startsGroup(start)) start--;
        Integer disc = null;
        for (int i = start; i < grouped.size() && (i == start || !startsGroup(i)); i++) {
            Integer current = grouped.get(i).getDiscNumber();
            if (current == null) continue;
            if (disc == null) disc = current;
            else if (!disc.equals(current)) return true;
        }
        return false;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    private List<Child> groupSong(List<Child> songs) {
        switch (view) {
            case Constants.DOWNLOAD_TYPE_TRACK:
                return filterSong(filterKey, filterValue, songs.stream().filter(song -> Objects.nonNull(song.getId())).filter(Util.distinctByKey(Child::getId)).collect(Collectors.toList()));
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return filterSong(filterKey, filterValue, songs.stream().filter(song -> Objects.nonNull(song.getAlbumId())).filter(Util.distinctByKey(Child::getAlbumId)).collect(Collectors.toList()));
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return filterSong(filterKey, filterValue, songs.stream().filter(song -> Objects.nonNull(song.getArtistId())).filter(Util.distinctByKey(Child::getArtistId)).collect(Collectors.toList()));
            case Constants.DOWNLOAD_TYPE_GENRE:
                return filterSong(filterKey, filterValue, songs.stream().filter(song -> Objects.nonNull(song.getGenre())).filter(Util.distinctByKey(Child::getGenre)).collect(Collectors.toList()));
            case Constants.DOWNLOAD_TYPE_YEAR:
                return filterSong(filterKey, filterValue, songs.stream().filter(song -> Objects.nonNull(song.getYear())).filter(Util.distinctByKey(Child::getYear)).collect(Collectors.toList()));
        }

        return Collections.emptyList();
    }

    private List<Child> filterSong(String filterKey, String filterValue, List<Child> songs) {
        if (filterValue != null) {
            switch (filterKey) {
                case Constants.DOWNLOAD_TYPE_TRACK:
                    return songs.stream().filter(child -> child.getId().equals(filterValue)).collect(Collectors.toList());
                case Constants.DOWNLOAD_TYPE_ALBUM:
                    return songs.stream().filter(child -> Objects.equals(child.getAlbumId(), filterValue)).collect(Collectors.toList());
                case Constants.DOWNLOAD_TYPE_GENRE:
                    return songs.stream().filter(child -> Objects.equals(child.getGenre(), filterValue)).collect(Collectors.toList());
                case Constants.DOWNLOAD_TYPE_YEAR:
                    return songs.stream().filter(child -> Objects.equals(child.getYear(), Integer.valueOf(filterValue))).collect(Collectors.toList());
                case Constants.DOWNLOAD_TYPE_ARTIST:
                    return songs.stream().filter(child -> Objects.equals(child.getArtistId(), filterValue)).collect(Collectors.toList());
            }
        }

        return songs;
    }

    private List<Child> shufflingSong(List<Child> songs) {
        if (filterValue == null) {
            return songs;
        }

        switch (filterKey) {
            case Constants.DOWNLOAD_TYPE_TRACK:
                return songs.stream().filter(child -> child.getId().equals(filterValue)).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return songs.stream().filter(child -> Objects.equals(child.getAlbumId(), filterValue)).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_GENRE:
                return songs.stream().filter(child -> Objects.equals(child.getGenre(), filterValue)).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_YEAR:
                return songs.stream().filter(child -> Objects.equals(child.getYear(), Integer.valueOf(filterValue))).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return songs.stream().filter(child -> Objects.equals(child.getArtistId(), filterValue)).collect(Collectors.toList());
            default:
                return songs;
        }
    }

    private static Map<Object, Long> countByGroup(String view, List<Child> songs) {
        Function<Child, Object> key = groupKey(view);
        if (key == null) return Collections.emptyMap();
        return songs.stream().filter(song -> key.apply(song) != null).collect(Collectors.groupingBy(key, Collectors.counting()));
    }

    @Nullable
    private static Function<Child, Object> groupKey(String view) {
        switch (view) {
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return Child::getAlbumId;
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return Child::getArtistId;
            case Constants.DOWNLOAD_TYPE_GENRE:
                return Child::getGenre;
            case Constants.DOWNLOAD_TYPE_YEAR:
                return Child::getYear;
            default:
                return null;
        }
    }

    private String groupCount(Object group) {
        return String.valueOf(groupCounts.getOrDefault(group, 0L));
    }

    private void initTrackLayout(ViewHolder holder, int position) {
        Child song = grouped.get(position);

        holder.item.downloadedItemTitleTextView.setText(song.getTitle());
        holder.item.downloadedItemSubtitleTextView.setText(
                holder.itemView.getContext().getString(
                        R.string.song_subtitle_formatter,
                        song.getArtist(),
                        MusicUtil.getReadableDurationString(song.getDuration(), false),
                        MusicUtil.getReadableAudioQualityString(song)
                )
        );

        holder.item.downloadedItemPreTextView.setText(song.getAlbum());

        // The album's cover once, at the head of its group, and each song's track number in the
        // cover's place, as on the album page (owner, 2026-10-31)
        holder.item.itemCoverImageView.setVisibility(View.INVISIBLE);
        holder.item.trackNumberTextView.setVisibility(View.VISIBLE);
        holder.item.trackNumberTextView.setText(trackLabel(holder.itemView.getContext(), position));
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);

        // The group's label opens its panel; the panels keep the groups apart
        boolean head = startsGroup(position);
        holder.item.divider.setVisibility(head ? View.VISIBLE : View.GONE);
        holder.item.groupCoverImageView.setVisibility(head ? View.VISIBLE : View.GONE);
        if (head) CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(holder.item.groupCoverImageView);
    }

    private void initAlbumLayout(ViewHolder holder, int position) {
        Child song = grouped.get(position);

        holder.item.downloadedItemTitleTextView.setText(song.getAlbum());
        holder.item.downloadedItemSubtitleTextView.setText(holder.itemView.getContext().getString(R.string.download_item_single_subtitle_formatter, groupCount(song.getAlbumId())));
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
        Child song = grouped.get(position);

        holder.item.downloadedItemTitleTextView.setText(song.getArtist());
        holder.item.downloadedItemPreTextView.setText(null);
        holder.item.downloadedItemSubtitleTextView.setText(holder.itemView.getContext().getString(R.string.download_item_single_subtitle_formatter, groupCount(song.getArtistId())));

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(holder.item.itemCoverImageView);

        holder.item.itemCoverImageView.setVisibility(View.VISIBLE);
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);
        holder.item.divider.setVisibility(View.GONE);
    }

    private void initGenreLayout(ViewHolder holder, int position) {
        Child song = grouped.get(position);

        holder.item.downloadedItemTitleTextView.setText(song.getGenre());
        holder.item.downloadedItemPreTextView.setText(null);
        holder.item.downloadedItemSubtitleTextView.setText(holder.itemView.getContext().getString(R.string.download_item_single_subtitle_formatter, groupCount(song.getGenre())));

        holder.item.itemCoverImageView.setVisibility(View.GONE);
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);
        holder.item.divider.setVisibility(View.GONE);
    }

    private void initYearLayout(ViewHolder holder, int position) {
        Child song = grouped.get(position);

        holder.item.downloadedItemTitleTextView.setText(String.valueOf(song.getYear()));
        holder.item.downloadedItemPreTextView.setText(null);
        holder.item.downloadedItemSubtitleTextView.setText(holder.itemView.getContext().getString(R.string.download_item_single_subtitle_formatter, groupCount(song.getYear())));

        holder.item.itemCoverImageView.setVisibility(View.GONE);
        holder.item.downloadedItemMoreButton.setVisibility(View.VISIBLE);
        holder.item.divider.setVisibility(View.GONE);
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

            switch (view) {
                case Constants.DOWNLOAD_TYPE_TRACK:
                    bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(grouped));
                    bundle.putInt(Constants.ITEM_POSITION, position);
                    click.onMediaClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_ALBUM:
                    bundle.putString(Constants.DOWNLOAD_TYPE_ALBUM, grouped.get(position).getAlbumId());
                    click.onAlbumClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_ARTIST:
                    bundle.putString(Constants.DOWNLOAD_TYPE_ARTIST, grouped.get(position).getArtistId());
                    click.onArtistClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_GENRE:
                    bundle.putString(Constants.DOWNLOAD_TYPE_GENRE, grouped.get(position).getGenre());
                    click.onGenreClick(bundle);
                    break;
                case Constants.DOWNLOAD_TYPE_YEAR:
                    bundle.putString(Constants.DOWNLOAD_TYPE_YEAR, grouped.get(position).getYear().toString());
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

            ArrayList<Child> filteredSongs = new ArrayList<>(songsOf(grouped.get(position)));
            if (filteredSongs.isEmpty()) return;

            Bundle bundle = new Bundle();

            bundle.putParcelableArrayList(Constants.DOWNLOAD_GROUP, new ArrayList<>(filteredSongs));
            bundle.putString(Constants.DOWNLOAD_GROUP_TITLE, item.downloadedItemTitleTextView.getText().toString());
            bundle.putString(Constants.DOWNLOAD_GROUP_SUBTITLE, item.downloadedItemSubtitleTextView.getText().toString());
            click.onDownloadGroupLongClick(bundle);
        }
    }
}

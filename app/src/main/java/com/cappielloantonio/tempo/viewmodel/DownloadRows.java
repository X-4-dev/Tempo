package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The Downloads page's rows for one level (code health UI-D: worked out by DownloadViewModel, once
 * per list of downloads and level, not by the adapter): songs, or one row per album, artist, genre
 * or year, each with the songs it stands for, how many, and where its group starts.
 */
public final class DownloadRows {
    /** One row: a song, or a group shown by its first song. */
    public static final class Row {
        /** The song shown, or the group's first song (its album, artist, genre or year). */
        @NonNull
        public final Child item;
        /** What the row stands for on its page: the song's id, or the group's album, artist, genre or year. */
        @NonNull
        public final String key;
        /** The downloaded songs the row stands for, in the downloads' order: the song itself, or its group's. */
        @NonNull
        public final List<Child> songs;
        /** Whether a new group (an album's songs, an artist's albums) starts here, where its label shows. */
        public final boolean startsGroup;
        /** Whether the album group around this song holds more than one disc (its track then shows the disc). */
        public final boolean severalDiscs;

        Row(@NonNull Child item, @NonNull String key, @NonNull List<Child> songs, boolean startsGroup, boolean severalDiscs) {
            this.item = item;
            this.key = key;
            this.songs = songs;
            this.startsGroup = startsGroup;
            this.severalDiscs = severalDiscs;
        }
    }

    public static final DownloadRows NONE = new DownloadRows(Constants.DOWNLOAD_TYPE_TRACK, null, null, Collections.emptyList(), Collections.emptyList());

    /** The rows' kind: Constants.DOWNLOAD_TYPE_TRACK, _ALBUM, _ARTIST, _GENRE or _YEAR. */
    @NonNull
    public final String view;
    /** The group opened (its kind and value), or none on the first level. */
    @Nullable
    public final String filterKey;
    @Nullable
    public final String filterValue;
    @NonNull
    public final List<Row> rows;
    /** The level's songs, for its Shuffle (all of them on the first level). */
    @NonNull
    public final List<Child> shuffling;

    private DownloadRows(@NonNull String view, @Nullable String filterKey, @Nullable String filterValue, @NonNull List<Row> rows, @NonNull List<Child> shuffling) {
        this.view = view;
        this.filterKey = filterKey;
        this.filterValue = filterValue;
        this.rows = rows;
        this.shuffling = shuffling;
    }

    /**
     * The rows of {@code view} over {@code songs}; inside the group {@code filterKey} = {@code filterValue}
     * when a value is given (an artist opened shows its albums, any other group its songs). With no
     * value, {@code filterKey} is the grouping shown.
     */
    @NonNull
    public static DownloadRows of(String view, @Nullable String filterKey, @Nullable String filterValue, @Nullable List<Child> songs) {
        return of(view, filterKey, filterValue, songs, Collections.emptyMap());
    }

    /**
     * As {@link #of(String, String, String, List)}, each song's genre taken from {@code soundGenres}
     * (its main sound genre by song id, spec 2026-11-22 §5.4) where it has one, else its file genre.
     */
    @NonNull
    public static DownloadRows of(String view, @Nullable String filterKey, @Nullable String filterValue, @Nullable List<Child> songs,
                                  @NonNull Map<String, String> soundGenres) {
        String shown = filterValue != null ? view : filterKey;
        if (songs == null) songs = Collections.emptyList();
        Function<Child, String> genre = song -> {
            String sound = soundGenres.get(song.getId());
            return sound != null ? sound : song.getGenre();
        };

        List<Child> heads = filter(filterKey, filterValue, distinctHeads(shown, songs, genre), genre);
        Function<Child, Object> group = groupKey(shown, genre);
        Map<Object, List<Child>> songsByGroup = group != null ? byGroup(group, songs) : Collections.emptyMap();

        List<Row> rows = new ArrayList<>(heads.size());
        for (int i = 0; i < heads.size(); i++) {
            Child item = heads.get(i);
            List<Child> rowSongs = group != null ? songsByGroup.getOrDefault(group.apply(item), Collections.emptyList())
                    : Collections.singletonList(item);
            boolean starts = startsGroup(shown, i > 0 ? heads.get(i - 1) : null, item, i);
            rows.add(new Row(item, keyOf(shown, item, genre), Collections.unmodifiableList(rowSongs), starts, false));
        }
        if (Constants.DOWNLOAD_TYPE_TRACK.equals(shown)) markDiscs(rows);

        List<Child> shuffling = filterValue == null ? new ArrayList<>(songs) : filter(filterKey, filterValue, songs, genre);
        return new DownloadRows(shown, filterKey, filterValue, Collections.unmodifiableList(rows), shuffling);
    }

    public int size() {
        return rows.size();
    }

    @NonNull
    public Row get(int position) {
        return rows.get(position);
    }

    /** Whether these rows are for the same page as {@code other} (a grouping, a group opened). */
    public boolean samePage(@NonNull DownloadRows other) {
        return Objects.equals(view, other.view) && Objects.equals(filterKey, other.filterKey) && Objects.equals(filterValue, other.filterValue);
    }

    // One song per id, album, artist, genre or year, those with none left out, in the downloads' order
    private static List<Child> distinctHeads(String view, List<Child> songs, Function<Child, String> genre) {
        Function<Child, Object> key = Constants.DOWNLOAD_TYPE_TRACK.equals(view) ? Child::getId : groupKey(view, genre);
        if (key == null) return Collections.emptyList();
        return songs.stream().filter(song -> Objects.nonNull(key.apply(song))).filter(Util.distinctByKey(key)).collect(Collectors.toList());
    }

    private static List<Child> filter(@Nullable String filterKey, @Nullable String filterValue, List<Child> songs, Function<Child, String> genre) {
        if (filterValue == null || filterKey == null) return songs;
        switch (filterKey) {
            case Constants.DOWNLOAD_TYPE_TRACK:
                return songs.stream().filter(child -> child.getId().equals(filterValue)).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return songs.stream().filter(child -> Objects.equals(child.getAlbumId(), filterValue)).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_GENRE:
                return songs.stream().filter(child -> Objects.equals(genre.apply(child), filterValue)).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_YEAR:
                return songs.stream().filter(child -> Objects.equals(child.getYear(), Integer.valueOf(filterValue))).collect(Collectors.toList());
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return songs.stream().filter(child -> Objects.equals(child.getArtistId(), filterValue)).collect(Collectors.toList());
            default:
                return songs;
        }
    }

    // Every download by group, in the downloads' order (counted once: each row counted its group by
    // walking every download, code health UI-1)
    private static Map<Object, List<Child>> byGroup(Function<Child, Object> key, List<Child> songs) {
        Map<Object, List<Child>> groups = new LinkedHashMap<>();
        for (Child song : songs) {
            Object group = key.apply(song);
            if (group != null) groups.computeIfAbsent(group, k -> new ArrayList<>()).add(song);
        }
        return groups;
    }

    @Nullable
    private static Function<Child, Object> groupKey(String view, Function<Child, String> genre) {
        switch (view) {
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return Child::getAlbumId;
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return Child::getArtistId;
            case Constants.DOWNLOAD_TYPE_GENRE:
                return genre::apply;
            case Constants.DOWNLOAD_TYPE_YEAR:
                return Child::getYear;
            default:
                return null;
        }
    }

    private static String keyOf(String view, Child row, Function<Child, String> genre) {
        switch (view) {
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return String.valueOf(row.getAlbumId());
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return String.valueOf(row.getArtistId());
            case Constants.DOWNLOAD_TYPE_GENRE:
                return String.valueOf(genre.apply(row));
            case Constants.DOWNLOAD_TYPE_YEAR:
                return String.valueOf(row.getYear());
            default:
                return String.valueOf(row.getId());
        }
    }

    // Each group (an album's songs, an artist's albums) sits on its own panel (UI polish, 2026-10-28)
    private static boolean startsGroup(String view, @Nullable Child previous, Child current, int position) {
        if (position <= 0) return true;
        if (previous == null) return false;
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

    // Marks the songs of each album group that holds more than one disc
    private static void markDiscs(List<Row> rows) {
        int start = 0;
        while (start < rows.size()) {
            int end = start + 1;
            while (end < rows.size() && !rows.get(end).startsGroup) end++;
            Integer disc = null;
            boolean several = false;
            for (int i = start; i < end && !several; i++) {
                Integer current = rows.get(i).item.getDiscNumber();
                if (current == null) continue;
                if (disc == null) disc = current;
                else if (!disc.equals(current)) several = true;
            }
            if (several) {
                for (int i = start; i < end; i++) {
                    Row row = rows.get(i);
                    rows.set(i, new Row(row.item, row.key, row.songs, row.startsGroup, true));
                }
            }
            start = end;
        }
    }
}

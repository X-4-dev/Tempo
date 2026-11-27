package com.cappielloantonio.tempo.library.db;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.RoomDatabase;
import androidx.room.Transaction;
import androidx.room.Upsert;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.navidrome.ArtistDataItem;
import com.cappielloantonio.tempo.navidrome.SameAudioItem;
import com.cappielloantonio.tempo.navidrome.SongTagsItem;
import com.cappielloantonio.tempo.navidrome.SoundsLikeItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The sync's writes. Rows are upserted, never REPLACEd: REPLACE deletes the old row first, which
 * cascades its join rows away. Methods taking a list of ids bind it in {@link Chunks} of at most
 * {@link Chunks#MAX}; callers run them inside their page's transaction.
 */
@Dao
public abstract class SyncDao {
    private final RoomDatabase database;

    public SyncDao(RoomDatabase database) {
        this.database = database;
    }

    // Unchanged rows aren't rewritten, only stamped seen (code health LIB-P1, ChangedUpsert). In a
    // Room transaction (nested in the page's): its end tells Room's observers, as its own writes do
    private <T> void write(ChangedUpsert<T> upsert, List<T> rows) {
        if (rows.isEmpty()) return;
        database.runInTransaction(() -> upsert.write(database.getOpenHelper().getWritableDatabase(), rows));
    }

    public void upsertGenres(List<GenreRow> rows) {
        write(ChangedUpsert.GENRES, rows);
    }

    public void upsertArtists(List<ArtistRow> rows) {
        write(ChangedUpsert.ARTISTS, rows);
    }

    public void upsertAlbums(List<AlbumRow> rows) {
        write(ChangedUpsert.ALBUMS, rows);
    }

    public void upsertSongs(List<SongRow> rows) {
        write(ChangedUpsert.SONGS, rows);
    }

    /** Stubs for genres a row names that aren't stored yet. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreGenres(List<GenreRow> rows);

    /** Stubs for album artists an album names that aren't stored yet. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreArtists(List<ArtistRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreAlbumGenres(List<AlbumGenreRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreSongGenres(List<SongGenreRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreAlbumArtists(List<AlbumArtistRow> rows);

    @Transaction
    public void deleteSongs(List<String> ids) {
        Chunks.each(ids, Chunks.MAX, chunk -> deleteSongsChunk(chunk));
    }

    @Transaction
    public void deleteAlbums(List<String> ids) {
        Chunks.each(ids, Chunks.MAX, chunk -> deleteAlbumsChunk(chunk));
    }

    /** These albums and their songs (songs have no foreign key to their album). */
    @Transaction
    public void deleteAlbumsWithSongs(List<String> ids) {
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) {
            deleteSongsOfAlbumsChunk(chunk);
            deleteAlbumsChunk(chunk);
        }
    }

    /**
     * The songs of these albums that scan {@code scanId} didn't write: gone from them (a Quick Scan
     * writes an album's songs, then drops the rest). Deleting them all first, and writing them again,
     * gave every song a new rowid, so new facts and words, and gaps in the rowids random picks use
     * (code health LIB-P3).
     */
    @Transaction
    public void deleteSongsOfAlbumsNotSeen(List<String> albumIds, long scanId) {
        Chunks.each(albumIds, Chunks.MAX - 1, chunk -> deleteSongsOfAlbumsNotSeenChunk(chunk, scanId));
    }

    /**
     * The albums other than {@code albumIds} that these songs are stored under: where they moved from.
     * {@code albumIds} is bound whole into every chunk's query, so it may fill at most half of one
     * (Quick Scan passes 50); past that the songs' chunks would shrink to nothing (LIB-7).
     */
    @Transaction
    public List<String> albumsSongsLeave(List<String> songIds, List<String> albumIds) {
        if (albumIds.size() > Chunks.MAX / 2) throw new IllegalArgumentException(albumIds.size() + " albums: at most " + Chunks.MAX / 2);
        return Chunks.collect(songIds, Chunks.MAX - albumIds.size(), chunk -> albumsSongsLeaveChunk(chunk, albumIds));
    }

    /** The album artists these albums name, by their own column or the join. */
    @Transaction
    public List<String> albumArtistIdsOf(List<String> albumIds) {
        // the query binds the ids twice
        return Chunks.collect(albumIds, Chunks.MAX / 2, chunk -> albumArtistIdsOfChunk(chunk));
    }

    /** Those of these albums that no stored song belongs to. */
    @Transaction
    public List<String> albumsWithoutSongs(List<String> albumIds) {
        return Chunks.collect(albumIds, Chunks.MAX, chunk -> albumsWithoutSongsChunk(chunk));
    }

    /** These albums' song count and duration, from their stored songs. */
    @Transaction
    public void recountAlbums(List<String> albumIds) {
        Chunks.each(albumIds, Chunks.MAX, chunk -> recountAlbumsChunk(chunk));
    }

    /** The artists stored without a photo never asked about, or not since {@code before} (ms; LIB-2). */
    @Query("SELECT id FROM artist WHERE cover_art IS NULL AND (cover_checked_at = 0 OR cover_checked_at < :before)")
    public abstract List<String> artistsWithoutCover(long before);

    /** Notes that the server was asked about these artists at {@code at} (ms). */
    @Transaction
    public void markCoverChecked(List<String> ids, long at) {
        Chunks.each(ids, Chunks.MAX - 1, chunk -> markCoverCheckedChunk(chunk, at));
    }

    @Query("UPDATE artist SET cover_checked_at = :at WHERE id IN (:ids)")
    protected abstract void markCoverCheckedChunk(List<String> ids, long at);

    /** Those of these artists that no stored album names. */
    @Transaction
    public List<String> unreferencedArtists(List<String> artistIds) {
        return Chunks.collect(artistIds, Chunks.MAX, chunk -> unreferencedArtistsChunk(chunk));
    }

    @Transaction
    public void deleteArtists(List<String> ids) {
        Chunks.each(ids, Chunks.MAX, chunk -> deleteArtistsChunk(chunk));
    }

    /**
     * The sound genre tree replaced whole (spec 2026-11-22 §5.2), and the stored sound genres
     * renamed where the tree now spells them otherwise ("Hip Hop" to "Hip-Hop").
     */
    @Transaction
    public void replaceGenreTree(List<GenreNodeRow> nodes) {
        deleteGenreNodes();
        insertGenreNodes(nodes);
        for (GenreNodeRow node : nodes) renameSoundGenre("am:" + node.getNameKey(), node.getName());
    }

    @Query("DELETE FROM genre_node")
    abstract void deleteGenreNodes();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract void insertGenreNodes(List<GenreNodeRow> nodes);

    @Query("UPDATE genre SET name = :name WHERE id = :id AND name IS NOT :name")
    abstract void renameSoundGenre(String id, String name);

    /** Every genre and its joins: the switch to sound genres (spec 2026-11-22 §5.3), before any is written. */
    @Transaction
    public void deleteAllGenres() {
        deleteAllSongGenres();
        deleteAllAlbumGenres();
        deleteAllGenreRows();
    }

    @Query("DELETE FROM song_genre")
    abstract void deleteAllSongGenres();

    /** How many genres there are: the switch's progress (spec 2026-11-22 §5.3). */
    @Query("SELECT COUNT(*) FROM genre")
    public abstract int genreCount();

    @Query("DELETE FROM album_genre")
    abstract void deleteAllAlbumGenres();

    @Query("DELETE FROM genre")
    abstract void deleteAllGenreRows();

    /** Every album's id: the end of a full tags re-read derives each one's genres once. */
    @Query("SELECT id FROM album")
    public abstract List<String> allAlbumIds();

    /** The sound genres' ids. */
    @Query("SELECT id FROM genre WHERE id LIKE 'am:%'")
    public abstract List<String> soundGenreIds();

    /** AudioMuse's sound genre tree (spec 2026-11-22 §5.1). */
    @Query("SELECT * FROM genre_node")
    public abstract List<GenreNodeRow> genreNodes();

    /** The albums of these stored songs. */
    public List<String> albumIdsOfSongs(List<String> songIds) {
        return new ArrayList<>(new java.util.LinkedHashSet<>(Chunks.collect(songIds, Chunks.MAX, chunk -> albumIdsOfSongsChunk(chunk))));
    }

    @Query("SELECT DISTINCT album_id FROM song WHERE id IN (:songIds) AND album_id IS NOT NULL")
    protected abstract List<String> albumIdsOfSongsChunk(List<String> songIds);

    /** The albums of the songs a Full Scan didn't see: those its sweep will delete. */
    @Query("SELECT DISTINCT album_id FROM song WHERE seen_scan < :scanId AND album_id IS NOT NULL")
    public abstract List<String> albumIdsOfSongsNotSeen(long scanId);

    /** The genres of an album's stored songs, by disc and track, each song's by rank. */
    @Query("SELECT sg.song_id AS song_id, g.name AS name FROM song s JOIN song_genre sg ON sg.song_id = s.id "
            + "JOIN genre g ON g.id = sg.genre_id WHERE s.album_id = :albumId AND g.name IS NOT NULL ORDER BY s.disc, s.track, s.id, sg.rank")
    public abstract List<SongGenreName> songGenresOfAlbum(String albumId);

    /** These albums' genre ids. */
    public List<String> albumGenreIds(List<String> albumIds) {
        return Chunks.collect(albumIds, Chunks.MAX, chunk -> albumGenreIdsChunk(chunk));
    }

    @Query("SELECT DISTINCT genre_id FROM album_genre WHERE album_id IN (:albumIds)")
    protected abstract List<String> albumGenreIdsChunk(List<String> albumIds);

    /** The sound genres among these that no song or album holds any more (spec 2026-11-22 §5.2). */
    @Transaction
    public void deleteEmptySoundGenres(List<String> genreIds) {
        Chunks.each(genreIds, Chunks.MAX, chunk -> deleteEmptySoundGenresChunk(chunk));
    }

    @Query("DELETE FROM genre WHERE id IN (:genreIds) AND id LIKE 'am:%' "
            + "AND NOT EXISTS (SELECT 1 FROM song_genre WHERE song_genre.genre_id = genre.id) "
            + "AND NOT EXISTS (SELECT 1 FROM album_genre WHERE album_genre.genre_id = genre.id)")
    protected abstract void deleteEmptySoundGenresChunk(List<String> genreIds);

    @Transaction
    public void deleteAlbumGenres(List<String> albumIds) {
        Chunks.each(albumIds, Chunks.MAX, chunk -> deleteAlbumGenresChunk(chunk));
    }

    @Transaction
    public void deleteSongGenres(List<String> songIds) {
        Chunks.each(songIds, Chunks.MAX, chunk -> deleteSongGenresChunk(chunk));
    }

    @Transaction
    public void deleteAlbumArtists(List<String> albumIds) {
        Chunks.each(albumIds, Chunks.MAX, chunk -> deleteAlbumArtistsChunk(chunk));
    }

    /** Marks these genres seen in this scan, so the sweep keeps them. */
    @Transaction
    public void touchGenres(List<String> ids, long scanId) {
        Chunks.each(ids, Chunks.MAX, chunk -> touchGenresChunk(chunk, scanId));
    }

    /** Marks these artists seen in this scan, so the sweep keeps them. */
    @Transaction
    public void touchArtists(List<String> ids, long scanId) {
        Chunks.each(ids, Chunks.MAX, chunk -> touchArtistsChunk(chunk, scanId));
    }

    @Transaction
    public void replaceLibraries(List<LibraryRow> rows) {
        deleteLibraries();
        insertLibraries(rows);
    }

    // Sweeps: rows a Full Scan didn't see, up to 10,000 at a time (each call its own transaction).
    // "<" rather than "<>": it plans as a range search on the seen_scan index; scan ids only grow.

    @Query("DELETE FROM song WHERE rowid IN (SELECT rowid FROM song WHERE seen_scan < :scanId LIMIT 10000)")
    public abstract int sweepSongs(long scanId);

    @Query("DELETE FROM album WHERE rowid IN (SELECT rowid FROM album WHERE seen_scan < :scanId LIMIT 10000)")
    public abstract int sweepAlbums(long scanId);

    @Query("DELETE FROM artist WHERE rowid IN (SELECT rowid FROM artist WHERE seen_scan < :scanId LIMIT 10000)")
    public abstract int sweepArtists(long scanId);

    @Query("DELETE FROM genre WHERE rowid IN (SELECT rowid FROM genre WHERE seen_scan < :scanId LIMIT 10000)")
    public abstract int sweepGenres(long scanId);

    /** Artist data rows this Full Scan didn't see, with their similar artists and top songs. */
    @Transaction
    public int sweepArtistData(long scanId) {
        List<String> ids = unseenArtistDataChunk(scanId);
        deleteArtistData(ids);
        return ids.size();
    }

    // ---- Artist data (instant mixes, artist pages) ----------------------------------------------

    /** Upserts each artist's row and replaces its similar artists and top songs, in the server's order. */
    @Transaction
    public void replaceArtistData(List<ArtistDataItem> items, long scanId) {
        List<ArtistDataRow> rows = new ArrayList<>();
        List<ArtistSimilarRow> similar = new ArrayList<>();
        List<ArtistTopSongRow> top = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (ArtistDataItem item : items) {
            ids.add(item.getArtistId());
            rows.add(new ArtistDataRow(item.getArtistId(), item.getBiography(), item.getChangedAt(), item.getFetchedAt(), scanId));
            List<String> similarIds = item.getSimilarIds();
            for (int i = 0; i < similarIds.size(); i++) similar.add(new ArtistSimilarRow(item.getArtistId(), i, similarIds.get(i)));
            List<String> topSongIds = item.getTopSongIds();
            for (int i = 0; i < topSongIds.size(); i++) top.add(new ArtistTopSongRow(item.getArtistId(), i, topSongIds.get(i)));
        }
        upsertArtistData(rows);
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) {
            deleteSimilarOfChunk(chunk);
            deleteTopSongsOfChunk(chunk);
        }
        insertSimilar(similar);
        insertTopSongs(top);
    }

    @Transaction
    public void deleteArtistData(List<String> artistIds) {
        for (List<String> chunk : Chunks.of(artistIds, Chunks.MAX)) {
            deleteSimilarOfChunk(chunk);
            deleteTopSongsOfChunk(chunk);
            deleteArtistDataChunk(chunk);
        }
    }

    /** The newest {@code changed_at} stored (ms), or null without artist data. */
    @Query("SELECT MAX(changed_at) FROM artist_data")
    public abstract Long maxArtistDataChangedAt();

    @Upsert
    protected abstract void upsertArtistData(List<ArtistDataRow> rows);

    @Insert
    protected abstract void insertSimilar(List<ArtistSimilarRow> rows);

    @Insert
    protected abstract void insertTopSongs(List<ArtistTopSongRow> rows);

    @Query("SELECT artist_id FROM artist_data WHERE seen_scan < :scanId LIMIT 10000")
    protected abstract List<String> unseenArtistDataChunk(long scanId);

    @Query("DELETE FROM artist_similar WHERE artist_id IN (:artistIds)")
    protected abstract void deleteSimilarOfChunk(List<String> artistIds);

    @Query("DELETE FROM artist_top_song WHERE artist_id IN (:artistIds)")
    protected abstract void deleteTopSongsOfChunk(List<String> artistIds);

    @Query("DELETE FROM artist_data WHERE artist_id IN (:artistIds)")
    protected abstract void deleteArtistDataChunk(List<String> artistIds);

    /** Each genre's song and album counts, from the join tables. */
    @Query("UPDATE genre SET song_count = (SELECT COUNT(*) FROM song_genre WHERE song_genre.genre_id = genre.id), "
            + "album_count = (SELECT COUNT(*) FROM album_genre WHERE album_genre.genre_id = genre.id)")
    public abstract void recountGenres();

    /**
     * These genres' counts only: a Quick Scan's, as recounting every genre read the whole
     * (genre, song) index, 7.1 M rows on a large library, for one changed album (v1 review LIB-4).
     */
    @Transaction
    public void recountGenres(List<String> ids) {
        Chunks.each(ids, Chunks.MAX, chunk -> recountGenresChunk(chunk));
    }

    @Query("UPDATE genre SET song_count = (SELECT COUNT(*) FROM song_genre WHERE song_genre.genre_id = genre.id), "
            + "album_count = (SELECT COUNT(*) FROM album_genre WHERE album_genre.genre_id = genre.id) WHERE id IN (:ids)")
    protected abstract void recountGenresChunk(List<String> ids);

    /** The genres of these albums and of their stored songs. */
    @Transaction
    public List<String> genreIdsOfAlbums(List<String> albumIds) {
        // the query binds the ids twice
        return Chunks.collect(albumIds, Chunks.MAX / 2, chunk -> genreIdsOfAlbumsChunk(chunk));
    }

    @Query("SELECT genre_id FROM album_genre WHERE album_id IN (:albumIds) "
            + "UNION SELECT song_genre.genre_id FROM song JOIN song_genre ON song_genre.song_id = song.id WHERE song.album_id IN (:albumIds)")
    protected abstract List<String> genreIdsOfAlbumsChunk(List<String> albumIds);

    /** The genres these stored songs have. */
    @Transaction
    public List<String> genreIdsOfSongs(List<String> songIds) {
        return Chunks.collect(songIds, Chunks.MAX, chunk -> genreIdsOfSongsChunk(chunk));
    }

    @Query("SELECT DISTINCT genre_id FROM song_genre WHERE song_id IN (:songIds)")
    protected abstract List<String> genreIdsOfSongsChunk(List<String> songIds);

    /** Every stored genre, with its counts. */
    @Query("SELECT * FROM genre")
    public abstract List<GenreRow> storedGenres();

    /** The music libraries that have synced albums (the only ones offered, plan deviation 25). */
    @Query("SELECT id FROM library WHERE EXISTS (SELECT 1 FROM album WHERE album.library_id = library.id)")
    public abstract List<Integer> syncedLibraryIds();

    @Query("SELECT * FROM sync_state WHERE id = 1")
    public abstract SyncStateRow state();

    @Upsert
    public abstract void saveState(SyncStateRow state);

    @Query("DELETE FROM song WHERE id IN (:ids)")
    protected abstract void deleteSongsChunk(List<String> ids);

    @Query("DELETE FROM album WHERE id IN (:ids)")
    protected abstract void deleteAlbumsChunk(List<String> ids);

    @Query("DELETE FROM artist WHERE id IN (:ids)")
    protected abstract void deleteArtistsChunk(List<String> ids);

    @Query("DELETE FROM song WHERE album_id IN (:albumIds)")
    protected abstract void deleteSongsOfAlbumsChunk(List<String> albumIds);

    @Query("DELETE FROM song WHERE album_id IN (:albumIds) AND seen_scan < :scanId")
    protected abstract void deleteSongsOfAlbumsNotSeenChunk(List<String> albumIds, long scanId);

    @Query("SELECT DISTINCT album_id FROM song WHERE id IN (:songIds) AND album_id IS NOT NULL AND album_id NOT IN (:albumIds)")
    protected abstract List<String> albumsSongsLeaveChunk(List<String> songIds, List<String> albumIds);

    @Query("SELECT artist_id FROM album_artist WHERE album_id IN (:albumIds) "
            + "UNION SELECT album_artist_id FROM album WHERE id IN (:albumIds) AND album_artist_id IS NOT NULL")
    protected abstract List<String> albumArtistIdsOfChunk(List<String> albumIds);

    @Query("SELECT id FROM album WHERE id IN (:albumIds) AND NOT EXISTS (SELECT 1 FROM song WHERE song.album_id = album.id)")
    protected abstract List<String> albumsWithoutSongsChunk(List<String> albumIds);

    @Query("UPDATE album SET song_count = (SELECT COUNT(*) FROM song WHERE song.album_id = album.id), "
            + "duration = (SELECT COALESCE(SUM(song.duration), 0) FROM song WHERE song.album_id = album.id) WHERE id IN (:albumIds)")
    protected abstract void recountAlbumsChunk(List<String> albumIds);

    @Query("SELECT id FROM artist WHERE id IN (:artistIds) "
            + "AND NOT EXISTS (SELECT 1 FROM album WHERE album.album_artist_id = artist.id) "
            + "AND NOT EXISTS (SELECT 1 FROM album_artist WHERE album_artist.artist_id = artist.id)")
    protected abstract List<String> unreferencedArtistsChunk(List<String> artistIds);

    @Query("DELETE FROM album_genre WHERE album_id IN (:albumIds)")
    protected abstract void deleteAlbumGenresChunk(List<String> albumIds);

    @Query("DELETE FROM song_genre WHERE song_id IN (:songIds)")
    protected abstract void deleteSongGenresChunk(List<String> songIds);

    @Query("DELETE FROM album_artist WHERE album_id IN (:albumIds)")
    protected abstract void deleteAlbumArtistsChunk(List<String> albumIds);

    @Query("UPDATE genre SET seen_scan = :scanId WHERE id IN (:ids)")
    protected abstract void touchGenresChunk(List<String> ids, long scanId);

    @Query("UPDATE artist SET seen_scan = :scanId WHERE id IN (:ids)")
    protected abstract void touchArtistsChunk(List<String> ids, long scanId);

    // ---- AudioMuse listings (spec 2026-11-09 §5.2, T1, T7, T8) ----------------------------------

    /**
     * The tag listing's tracks (Quick Scan's TAGS pass): for each one stored, its moods, vocals and
     * instruments replaced and its BPM set, nothing else. Not {@code RowWriter.facts}, which rewrites
     * play counts, ratings and stars and diffs every value kind, album types included (spec T1).
     * Tracks not stored are skipped. Only what changed is written: a retune lists most of the library
     * again with one kind changed (1.53M of 1.85M rows, 2026-11-27), and deleting and inserting every
     * song's rows touched the value keys at random, ~2.7 s a page on production's library against
     * 0.01 s to read them.
     */
    @Transaction
    public void replaceSongTags(List<SongTagsItem> items) {
        if (items.isEmpty()) return;
        Map<String, SongTagsItem> byId = new HashMap<>();
        List<String> ids = new ArrayList<>();
        for (SongTagsItem item : items) {
            if (byId.put(item.getId(), item) == null) ids.add(item.getId());
        }
        List<SongRowid> rowids = rowidsOf(ids);
        if (rowids.isEmpty()) return;
        List<Long> keys = new ArrayList<>();
        // Two moods can fold to one key ("Happy", "happy")
        Set<SongValueRow> wanted = new LinkedHashSet<>();
        List<SongFactsRow> bare = new ArrayList<>();
        List<ValueLabelRow> labels = new ArrayList<>();
        for (SongRowid r : rowids) {
            SongTagsItem item = byId.get(r.getId());
            for (String mood : item.getMoods()) {
                wanted.add(new SongValueRow(SongValueRow.KIND_MOOD, lower(mood), r.getSongRowid()));
                labels.add(new ValueLabelRow(SongValueRow.KIND_MOOD, lower(mood), mood, 0));
            }
            if (item.getVocals() != null) wanted.add(new SongValueRow(SongValueRow.KIND_VOCALS, lower(item.getVocals()), r.getSongRowid()));
            for (String instrument : item.getInstruments()) {
                wanted.add(new SongValueRow(SongValueRow.KIND_INSTRUMENT, lower(instrument), r.getSongRowid()));
                labels.add(new ValueLabelRow(SongValueRow.KIND_INSTRUMENT, lower(instrument), instrument, 0));
            }
            keys.add(r.getSongRowid());
            SongFactsRow row = new SongFactsRow();
            row.setSongRowid(r.getSongRowid());
            bare.add(row);
        }
        List<Integer> kinds = java.util.Arrays.asList(SongValueRow.KIND_MOOD, SongValueRow.KIND_VOCALS, SongValueRow.KIND_INSTRUMENT);
        List<SongValueRow> stored = Chunks.collect(keys, Chunks.MAX - kinds.size(), chunk -> valuesOfKindsChunk(chunk, kinds));
        Set<SongValueRow> have = new HashSet<>(stored);
        List<SongValueRow> gone = new ArrayList<>();
        for (SongValueRow row : stored) if (!wanted.contains(row)) gone.add(row);
        List<SongValueRow> added = new ArrayList<>();
        for (SongValueRow row : wanted) if (!have.contains(row)) added.add(row);
        if (!gone.isEmpty()) deleteValueRows(gone);
        if (!added.isEmpty()) insertIgnoreValues(added);
        writeValueLabels(labels);
        // A song without facts gets a bare row first; then BPM alone, never upsertFacts (it would zero the rest)
        insertIgnoreFacts(bare);
        for (SongRowid r : rowids) setBpm(r.getSongRowid(), byId.get(r.getId()).getBpm());
    }

    /**
     * The display spelling of song values (spec 2026-11-22 §5.1): new ones added, a changed spelling
     * updated; their song counts stay until {@link #recountValueLabels}.
     */
    @Transaction
    public void writeValueLabels(List<ValueLabelRow> rows) {
        if (rows.isEmpty()) return;
        Map<String, ValueLabelRow> distinct = new LinkedHashMap<>();
        for (ValueLabelRow row : rows) distinct.put(row.getKind() + ":" + row.getValue(), row);
        List<ValueLabelRow> all = new ArrayList<>(distinct.values());
        insertIgnoreValueLabels(all);
        for (ValueLabelRow row : all) setValueLabel(row.getKind(), row.getValue(), row.getLabel());
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract void insertIgnoreValueLabels(List<ValueLabelRow> rows);

    @Query("UPDATE value_label SET label = :label WHERE kind = :kind AND value = :value AND label != :label")
    abstract void setValueLabel(int kind, String value, String label);

    /**
     * Each labelled value's song count, and labels no song has any more removed: after a sync read
     * AudioMuse's values (a TAGS pass, a Full Scan), not on every Quick Scan, as it reads every row.
     */
    @Transaction
    public void recountValueLabels() {
        countValueLabels();
        deleteUnusedValueLabels();
    }

    @Query("UPDATE value_label SET song_count = (SELECT COUNT(*) FROM song_value v WHERE v.kind = value_label.kind AND v.value = value_label.value)")
    abstract void countValueLabels();

    @Query("DELETE FROM value_label WHERE song_count = 0")
    abstract void deleteUnusedValueLabels();

    /** Replaces each listed artist's "Sounds like" artists, in the server's rank; {@code []} leaves none (a tombstone). */
    @Transaction
    public void replaceArtistSoundsLike(List<SoundsLikeItem> items) {
        List<String> ids = new ArrayList<>();
        List<ArtistSoundsLikeRow> rows = new ArrayList<>();
        for (SoundsLikeItem item : items) {
            ids.add(item.getId());
            List<String> others = item.getSoundsLike();
            for (int i = 0; i < others.size(); i++) rows.add(new ArtistSoundsLikeRow(item.getId(), i, others.get(i)));
        }
        Chunks.each(ids, Chunks.MAX, chunk -> deleteArtistSoundsLikeChunk(chunk));
        insertArtistSoundsLike(rows);
    }

    /** Replaces each listed album's "Sounds like" albums, in the server's rank; {@code []} leaves none (a tombstone). */
    @Transaction
    public void replaceAlbumSoundsLike(List<SoundsLikeItem> items) {
        List<String> ids = new ArrayList<>();
        List<AlbumSoundsLikeRow> rows = new ArrayList<>();
        for (SoundsLikeItem item : items) {
            ids.add(item.getId());
            List<String> others = item.getSoundsLike();
            for (int i = 0; i < others.size(); i++) rows.add(new AlbumSoundsLikeRow(item.getId(), i, others.get(i)));
        }
        Chunks.each(ids, Chunks.MAX, chunk -> deleteAlbumSoundsLikeChunk(chunk));
        insertAlbumSoundsLike(rows);
    }

    /**
     * Replaces each listed track's same-audio group, by Navidrome id; {@code []} leaves none. Tracks
     * not synced yet are stored too: readers skip ids that aren't songs.
     */
    @Transaction
    public void replaceSameAudio(List<SameAudioItem> items) {
        List<String> ids = new ArrayList<>();
        List<SongSameAudioRow> rows = new ArrayList<>();
        for (SameAudioItem item : items) {
            ids.add(item.getId());
            for (String other : item.getSameAudio()) rows.add(new SongSameAudioRow(item.getId(), other));
        }
        Chunks.each(ids, Chunks.MAX, chunk -> deleteSameAudioChunk(chunk));
        insertIgnoreSameAudio(rows);
    }

    /** Same-audio groups of tracks no longer stored (Full Scan's finish: the table has no trigger). */
    @Query("DELETE FROM song_same_audio WHERE song_id NOT IN (SELECT id FROM song)")
    public abstract void deleteOrphanSameAudio();

    @Query("SELECT * FROM listing_pass WHERE listing = :listing")
    @Nullable
    public abstract ListingPassRow listingPass(String listing);

    @Upsert
    public abstract void saveListingPass(ListingPassRow row);

    /** Whether a Quick Scan's listing pass was left part way (killed or stopped). */
    @Query("SELECT EXISTS (SELECT 1 FROM listing_pass WHERE pass IS NOT NULL)")
    public abstract boolean listingPassUnderWay();

    private static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    /**
     * Songs' values of some kinds, by the song index: plain {@code kind IN} had SQLite walk the
     * kind-first key, every mood and vocals row (4 M on production) for each chunk, so a full tags
     * re-read took hours (device check 2026-11-22). {@code +kind} keeps it off that key.
     */
    static final String VALUES_OF_KINDS = "SELECT * FROM song_value WHERE song_rowid IN (:rowids) AND +kind IN (:kinds)";

    @Query(VALUES_OF_KINDS)
    protected abstract List<SongValueRow> valuesOfKindsChunk(List<Long> rowids, List<Integer> kinds);

    /** A song's BPM, written only when it differs: an unchanged row isn't rewritten (1.4 s a tags page on production's library). */
    @Query("UPDATE song_facts SET bpm = :bpm WHERE song_rowid = :rowid AND bpm IS NOT :bpm")
    protected abstract void setBpm(long rowid, @Nullable Integer bpm);

    @Query("DELETE FROM artist_sounds_like WHERE artist_id IN (:ids)")
    protected abstract void deleteArtistSoundsLikeChunk(List<String> ids);

    @Query("DELETE FROM album_sounds_like WHERE album_id IN (:ids)")
    protected abstract void deleteAlbumSoundsLikeChunk(List<String> ids);

    @Query("DELETE FROM song_same_audio WHERE song_id IN (:ids)")
    protected abstract void deleteSameAudioChunk(List<String> ids);

    // The server's rank is unique per item; IGNORE only guards a listing that repeats an item in one page
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract void insertArtistSoundsLike(List<ArtistSoundsLikeRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract void insertAlbumSoundsLike(List<AlbumSoundsLikeRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract void insertIgnoreSameAudio(List<SongSameAudioRow> rows);

    // ---- Rule fields (smart playlist generators), keyed on song.rowid ---------------------------

    /** The rowids of the stored songs among {@code ids}; songs not stored are left out. */
    @Transaction
    public List<SongRowid> rowidsOf(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> rowidsOfChunk(chunk));
    }

    @Upsert
    public abstract void upsertFacts(List<SongFactsRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreValues(List<SongValueRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreSongArtists(List<SongArtistRow> rows);

    @Transaction
    public void deleteValuesOf(List<Long> rowids) {
        Chunks.each(rowids, Chunks.MAX, chunk -> deleteValuesOfChunk(chunk));
    }

    @Transaction
    public void deleteSongArtistsOf(List<Long> rowids) {
        Chunks.each(rowids, Chunks.MAX, chunk -> deleteSongArtistsOfChunk(chunk));
    }

    @Query("DELETE FROM loved_artist")
    public abstract void clearLovedArtists();

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertLovedArtists(List<LovedArtistRow> rows);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract void insertIgnoreFacts(List<SongFactsRow> rows);

    @Query("UPDATE song_facts SET play_count = play_count + 1, play_date = :atMs WHERE song_rowid = :rowid")
    public abstract void bumpPlay(long rowid, long atMs);

    @Query("UPDATE song_facts SET rating = :rating WHERE song_rowid = :rowid")
    public abstract void setSongRating(long rowid, int rating);

    /** A love dates the song; an unlove keeps the date it was loved on. */
    @Query("UPDATE song_facts SET starred = :loved, starred_at = CASE WHEN :loved THEN :atMs ELSE starred_at END WHERE song_rowid = :rowid")
    public abstract void setSongLoved(long rowid, boolean loved, long atMs);

    @Query("UPDATE album SET rating = :rating WHERE id = :albumId")
    public abstract void setAlbumRating(String albumId, int rating);

    @Query("DELETE FROM loved_artist WHERE artist_id = :artistId")
    public abstract void removeLovedArtist(String artistId);

    @Query("DELETE FROM loved_album")
    public abstract void clearLovedAlbums();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public abstract void insertLovedAlbums(List<LovedAlbumRow> rows);

    @Query("DELETE FROM loved_album WHERE album_id = :albumId")
    public abstract void removeLovedAlbum(String albumId);

    @Query("SELECT artist_id AS id, starred_at FROM loved_artist")
    public abstract List<LovedRow> lovedArtistRows();

    @Query("UPDATE sync_state SET listening_checked = 1 WHERE id = 1")
    public abstract void setListeningChecked();

    /** Every song unloved; the dates they were loved on stay. */
    @Query("UPDATE song_facts SET starred = 0 WHERE starred != 0")
    public abstract void clearLoved();

    static final String RATED_ROWIDS = "SELECT song_rowid FROM song_facts WHERE rating != 0";

    @Query(RATED_ROWIDS)
    public abstract List<Long> ratedRowids();

    @Transaction
    public void zeroRatings(List<Long> rowids) {
        Chunks.each(rowids, Chunks.MAX, chunk -> zeroRatingsChunk(chunk));
    }

    @Query("UPDATE song_facts SET rating = 0 WHERE song_rowid IN (:rowids)")
    protected abstract void zeroRatingsChunk(List<Long> rowids);

    /** The albums rated in the local copy (their partial index, LibraryDatabase.TRIGGERS). */
    @Query("SELECT id FROM album WHERE rating != 0")
    public abstract List<String> ratedAlbumIds();

    @Transaction
    public void zeroAlbumRatings(List<String> ids) {
        Chunks.each(ids, Chunks.MAX, chunk -> zeroAlbumRatingsChunk(chunk));
    }

    @Query("UPDATE album SET rating = 0 WHERE id IN (:ids)")
    protected abstract void zeroAlbumRatingsChunk(List<String> ids);

    @Query("UPDATE sync_state SET listening_mark = :atMs WHERE id = 1")
    public abstract void setListeningMark(long atMs);

    @Query("SELECT rowid AS song_rowid, id FROM song WHERE id IN (:ids)")
    protected abstract List<SongRowid> rowidsOfChunk(List<String> ids);

    // ---- The songs' join rows as stored, to write only what changed (RowWriter) ----

    public List<SongGenreRow> storedSongGenres(List<String> songIds) {
        return Chunks.collect(songIds, Chunks.MAX, chunk -> storedSongGenresChunk(chunk));
    }

    public List<SongValueRow> storedValuesOf(List<Long> rowids) {
        return Chunks.collect(rowids, Chunks.MAX, chunk -> storedValuesOfChunk(chunk));
    }

    public List<SongArtistRow> storedSongArtistsOf(List<Long> rowids) {
        return Chunks.collect(rowids, Chunks.MAX, chunk -> storedSongArtistsOfChunk(chunk));
    }

    @Query("SELECT * FROM song_genre WHERE song_id IN (:songIds)")
    protected abstract List<SongGenreRow> storedSongGenresChunk(List<String> songIds);

    @Query("SELECT * FROM song_value WHERE song_rowid IN (:rowids)")
    protected abstract List<SongValueRow> storedValuesOfChunk(List<Long> rowids);

    @Query("SELECT * FROM song_artist WHERE song_rowid IN (:rowids)")
    protected abstract List<SongArtistRow> storedSongArtistsOfChunk(List<Long> rowids);

    /** By their primary keys. */
    @Delete
    public abstract void deleteSongGenreRows(List<SongGenreRow> rows);

    @Delete
    public abstract void deleteValueRows(List<SongValueRow> rows);

    @Delete
    public abstract void deleteSongArtistRows(List<SongArtistRow> rows);

    @Query("DELETE FROM song_value WHERE song_rowid IN (:rowids)")
    protected abstract void deleteValuesOfChunk(List<Long> rowids);

    @Query("DELETE FROM song_artist WHERE song_rowid IN (:rowids)")
    protected abstract void deleteSongArtistsOfChunk(List<Long> rowids);

    @Query("DELETE FROM library")
    protected abstract void deleteLibraries();

    @Insert
    protected abstract void insertLibraries(List<LibraryRow> rows);
}

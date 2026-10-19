package com.cappielloantonio.tempo.library.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Upsert;

import java.util.List;

/**
 * The sync's writes. Rows are upserted, never REPLACEd: REPLACE deletes the old row first, which
 * cascades its join rows away. Methods taking a list of ids bind it in {@link Chunks} of at most
 * {@link Chunks#MAX}; callers run them inside their page's transaction.
 */
@Dao
public abstract class SyncDao {
    @Upsert
    public abstract void upsertGenres(List<GenreRow> rows);

    @Upsert
    public abstract void upsertArtists(List<ArtistRow> rows);

    @Upsert
    public abstract void upsertAlbums(List<AlbumRow> rows);

    @Upsert
    public abstract void upsertSongs(List<SongRow> rows);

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
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) deleteSongsChunk(chunk);
    }

    @Transaction
    public void deleteAlbums(List<String> ids) {
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) deleteAlbumsChunk(chunk);
    }

    /** These albums and their songs (songs have no foreign key to their album). */
    @Transaction
    public void deleteAlbumsWithSongs(List<String> ids) {
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) {
            deleteSongsOfAlbumsChunk(chunk);
            deleteAlbumsChunk(chunk);
        }
    }

    @Transaction
    public void deleteArtists(List<String> ids) {
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) deleteArtistsChunk(chunk);
    }

    @Transaction
    public void deleteAlbumGenres(List<String> albumIds) {
        for (List<String> chunk : Chunks.of(albumIds, Chunks.MAX)) deleteAlbumGenresChunk(chunk);
    }

    @Transaction
    public void deleteSongGenres(List<String> songIds) {
        for (List<String> chunk : Chunks.of(songIds, Chunks.MAX)) deleteSongGenresChunk(chunk);
    }

    @Transaction
    public void deleteAlbumArtists(List<String> albumIds) {
        for (List<String> chunk : Chunks.of(albumIds, Chunks.MAX)) deleteAlbumArtistsChunk(chunk);
    }

    /** Marks these genres seen in this scan, so the sweep keeps them. */
    @Transaction
    public void touchGenres(List<String> ids, long scanId) {
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) touchGenresChunk(chunk, scanId);
    }

    /** Marks these artists seen in this scan, so the sweep keeps them. */
    @Transaction
    public void touchArtists(List<String> ids, long scanId) {
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) touchArtistsChunk(chunk, scanId);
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

    /** Each genre's song and album counts, from the join tables. */
    @Query("UPDATE genre SET song_count = (SELECT COUNT(*) FROM song_genre WHERE song_genre.genre_id = genre.id), "
            + "album_count = (SELECT COUNT(*) FROM album_genre WHERE album_genre.genre_id = genre.id)")
    public abstract void recountGenres();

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

    @Query("DELETE FROM library")
    protected abstract void deleteLibraries();

    @Insert
    protected abstract void insertLibraries(List<LibraryRow> rows);
}

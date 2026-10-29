package com.cappielloantonio.tempo.library.db;

import android.database.Cursor;

import androidx.paging.PagingSource;
import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.RawQuery;
import androidx.sqlite.db.SupportSQLiteQuery;

import java.util.ArrayList;
import java.util.List;

/** What the app reads from the local library. */
@Dao
public abstract class BrowseDao {
    // Queries whose plans LibraryQueryPlanTest checks. Without a library ("ALL") a query names no
    // library_id, so it reads an index, not every row.

    // Flashback's first decade: the collection's oldest recordings are from the 1920s, and 1900 is a
    // fallback year some tags carry, so nothing earlier is offered
    static final int FIRST_DECADE = 1920;

    // Each decade from FIRST_DECADE to :maxYear that has an album: one index lookup per decade
    // (DISTINCT over the years would read every album)
    static final String DECADES_WITH_MUSIC = "WITH RECURSIVE d(decade) AS (SELECT " + FIRST_DECADE + " UNION ALL SELECT decade + 10 FROM d WHERE decade + 10 <= :maxYear) "
            + "SELECT decade FROM d WHERE EXISTS (SELECT 1 FROM album WHERE max_year BETWEEN decade AND MIN(decade + 9, :maxYear) "
            + "AND (:lib IS NULL OR library_id = :lib)) ORDER BY decade";
    static final String ALBUMS_OF_YEAR = "SELECT * FROM album WHERE max_year = :year AND (:lib IS NULL OR library_id = :lib) ORDER BY created_at DESC, id DESC LIMIT :size";
    static final String NEWEST_ALBUMS = "SELECT * FROM album WHERE (:lib IS NULL OR library_id = :lib) ORDER BY created_at DESC, id DESC LIMIT :size";
    // The catalogues' pages (CountedPagingSource): the library is a filter on the sort's index (an OR
    // with a parameter takes no index), since a library_id lookup would sort the library every page
    static final String ALBUMS_BY_NAME = "SELECT * FROM album WHERE (:lib IS NULL OR library_id = :lib) ORDER BY sort_name, id";
    static final String ALBUMS_BY_ARTIST = "SELECT * FROM album WHERE (:lib IS NULL OR library_id = :lib) ORDER BY album_artist_sort, sort_name, id";
    static final String ALBUMS_BY_YEAR = "SELECT * FROM album WHERE (:lib IS NULL OR library_id = :lib) ORDER BY max_year, sort_name, id";
    static final String ALBUMS_NEWEST = "SELECT * FROM album WHERE (:lib IS NULL OR library_id = :lib) ORDER BY created_at DESC, id DESC";
    static final String ARTISTS_BY_NAME = "SELECT * FROM artist WHERE (:lib IS NULL OR EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id "
            + "WHERE aa.artist_id = artist.id AND a.library_id = :lib)) ORDER BY sort_name, id";
    // album_artist rows go with their album (ON DELETE CASCADE): without a library no album is read
    static final String ALBUM_ARTISTS_ALL = "SELECT * FROM artist WHERE EXISTS (SELECT 1 FROM album_artist aa WHERE aa.artist_id = artist.id) ORDER BY sort_name, id";
    static final String SONGS_OF_ALBUM = "SELECT * FROM song WHERE album_id = :albumId ORDER BY disc, track, title COLLATE NOCASE, id";
    static final String SYNCED_LIBRARIES = "SELECT * FROM library WHERE EXISTS (SELECT 1 FROM album WHERE album.library_id = library.id) ORDER BY name COLLATE NOCASE, id";
    static final String ALBUM_IDS_OF_YEARS_ALL = "SELECT id FROM album WHERE max_year BETWEEN :fromYear AND :toYear";
    static final String SONG_IDS_ALL = "SELECT id FROM song";
    // Home's listening sections, from the partial indexes LibraryDatabase makes on open (a few rows
    // among one per song): newest love first, last played first
    static final String LOVED_SONGS = "SELECT s.id AS id, f.starred_at AS starred_at FROM song_facts f JOIN song s ON s.rowid = f.song_rowid "
            + "WHERE f.starred = 1 ORDER BY f.starred_at DESC";
    static final String PLAYED_ALBUM_IDS = "SELECT s.album_id FROM song_facts f JOIN song s ON s.rowid = f.song_rowid "
            + "WHERE f.play_date > 0 AND (:lib IS NULL OR s.library_id = :lib) ORDER BY f.play_date DESC";
    // Their counts, without the sort: Room's paging source counts COUNT(*) FROM (the ordered query),
    // which SQLite runs in the sort's order, row by row
    static final String ALBUM_COUNT = "SELECT COUNT(*) FROM album WHERE :lib IS NULL OR library_id = :lib";
    static final String ARTIST_COUNT = "SELECT COUNT(*) FROM artist WHERE :lib IS NULL OR EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id "
            + "WHERE aa.artist_id = artist.id AND a.library_id = :lib)";

    /** The music libraries that have synced albums, by name (the only ones offered, plan deviation 25). */
    @Query(SYNCED_LIBRARIES)
    public abstract List<LibraryRow> syncedLibraries();

    @Query("SELECT (SELECT COUNT(*) FROM artist) AS artists, (SELECT COUNT(*) FROM album) AS albums, (SELECT COUNT(*) FROM song) AS songs")
    public abstract LibraryCounts counts();

    // An artist's synced bio, similar artists and top songs. The ids may name artists or songs that
    // aren't synced: readers drop those.

    @Query("SELECT * FROM artist_data WHERE artist_id = :artistId")
    public abstract ArtistDataRow artistData(String artistId);

    @Query("SELECT similar_id FROM artist_similar WHERE artist_id = :artistId ORDER BY position")
    public abstract List<String> similarIds(String artistId);

    @Query("SELECT song_id FROM artist_top_song WHERE artist_id = :artistId ORDER BY position")
    public abstract List<String> topSongIds(String artistId);

    // What instant mixes read besides: an artist's own songs (as track artist or album artist, each by
    // its index), and the genres, moods and BPM that lean a mix towards its seed

    /** At most {@code limit} of the artist's songs at random: sorted in SQLite, so a huge artist
     * (Various Artists) isn't read whole into the app for a mix that keeps ten of its songs. */
    @Query("SELECT * FROM (SELECT * FROM song WHERE artist_id = :artistId "
            + "UNION SELECT song.* FROM song JOIN album ON album.id = song.album_id WHERE album.album_artist_id = :artistId) "
            + "ORDER BY RANDOM() LIMIT :limit")
    public abstract List<SongRow> songsOfArtist(String artistId, int limit);

    @Query("SELECT genre_id FROM album_genre WHERE album_id = :albumId")
    public abstract List<String> genreIdsOfAlbum(String albumId);

    // Short runs of a genre's or mood's songs from a point, for a random sample without reading the
    // whole set (a genre can hold hundreds of thousands): genres by song id, from the
    // (genre_id, song_id) index, starting at a random song's id; moods by song rowid, from the key

    /** The id of the song at or after this rowid: a random one, for a random rowid, whatever form the server's ids take. */
    @Query("SELECT id FROM song WHERE rowid >= :rowid ORDER BY rowid LIMIT 1")
    public abstract String songIdFromRowid(long rowid);

    @Query("SELECT song_id FROM song_genre WHERE genre_id = :genreId AND song_id >= :from ORDER BY song_id LIMIT :limit")
    public abstract List<String> genreSongIdsFrom(String genreId, String from, int limit);

    @Query("SELECT song_id FROM song_genre WHERE genre_id = :genreId AND song_id < :from ORDER BY song_id LIMIT :limit")
    public abstract List<String> genreSongIdsBefore(String genreId, String from, int limit);

    /** Moods are stored lower-cased. */
    @Query("SELECT song.id FROM song_value JOIN song ON song.rowid = song_value.song_rowid "
            + "WHERE song_value.kind = 0 AND song_value.value = :mood AND song_value.song_rowid >= :from ORDER BY song_value.song_rowid LIMIT :limit")
    public abstract List<String> moodSongIdsFrom(String mood, long from, int limit);

    @Query("SELECT song.id FROM song_value JOIN song ON song.rowid = song_value.song_rowid "
            + "WHERE song_value.kind = 0 AND song_value.value = :mood AND song_value.song_rowid < :from ORDER BY song_value.song_rowid LIMIT :limit")
    public abstract List<String> moodSongIdsBefore(String mood, long from, int limit);

    public List<ArtistRow> artistsByIds(List<String> ids) {
        List<ArtistRow> artists = new ArrayList<>();
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) artists.addAll(artistsByIdsChunk(chunk));
        return artists;
    }

    /** The songs' genre ids, as {@link SongTag#getValue()}. */
    public List<SongTag> genresOfSongs(List<String> songIds) {
        List<SongTag> tags = new ArrayList<>();
        for (List<String> chunk : Chunks.of(songIds, Chunks.MAX)) tags.addAll(genresOfSongsChunk(chunk));
        return tags;
    }

    public List<SongTag> moodsOfSongs(List<String> songIds) {
        List<SongTag> tags = new ArrayList<>();
        for (List<String> chunk : Chunks.of(songIds, Chunks.MAX)) tags.addAll(moodsOfSongsChunk(chunk));
        return tags;
    }

    public List<SongNumber> bpmsOfSongs(List<String> songIds) {
        List<SongNumber> bpms = new ArrayList<>();
        for (List<String> chunk : Chunks.of(songIds, Chunks.MAX)) bpms.addAll(bpmsOfSongsChunk(chunk));
        return bpms;
    }

    /** The user's ratings of the songs rated (1 to 5). */
    public List<SongNumber> ratingsOfSongs(List<String> songIds) {
        List<SongNumber> ratings = new ArrayList<>();
        for (List<String> chunk : Chunks.of(songIds, Chunks.MAX)) ratings.addAll(ratingsOfSongsChunk(chunk));
        return ratings;
    }

    @Query("SELECT * FROM artist WHERE id IN (:ids)")
    protected abstract List<ArtistRow> artistsByIdsChunk(List<String> ids);

    @Query("SELECT song_id AS id, genre_id AS value FROM song_genre WHERE song_id IN (:songIds)")
    protected abstract List<SongTag> genresOfSongsChunk(List<String> songIds);

    @Query("SELECT song.id AS id, song_value.value AS value FROM song JOIN song_value ON song_value.song_rowid = song.rowid "
            + "WHERE song_value.kind = 0 AND song.id IN (:songIds)")
    protected abstract List<SongTag> moodsOfSongsChunk(List<String> songIds);

    @Query("SELECT song.id AS id, song_facts.bpm AS number FROM song JOIN song_facts ON song_facts.song_rowid = song.rowid "
            + "WHERE song_facts.bpm > 0 AND song.id IN (:songIds)")
    protected abstract List<SongNumber> bpmsOfSongsChunk(List<String> songIds);

    @Query("SELECT song.id AS id, song_facts.rating AS number FROM song JOIN song_facts ON song_facts.song_rowid = song.rowid "
            + "WHERE song_facts.rating > 0 AND song.id IN (:songIds)")
    protected abstract List<SongNumber> ratingsOfSongsChunk(List<String> songIds);

    // Every query takes the active library (null for all): albums and songs by library_id; artists and
    // genres through their albums, so an album artist credited only in the album_artist join isn't hidden.

    /** Genres by name; with a library, those with albums in it. */
    @Query("SELECT * FROM genre WHERE :lib IS NULL OR EXISTS (SELECT 1 FROM album_genre ag JOIN album a ON a.id = ag.album_id "
            + "WHERE ag.genre_id = genre.id AND a.library_id = :lib) ORDER BY name COLLATE NOCASE, id")
    public abstract List<GenreRow> genres(Integer lib);

    @Query("SELECT * FROM album WHERE id = :id")
    public abstract AlbumRow album(String id);

    /** The album's genres by name (the join keeps no order of its own). */
    @Query("SELECT g.name FROM album_genre ag JOIN genre g ON g.id = ag.genre_id WHERE ag.album_id = :albumId AND g.name IS NOT NULL "
            + "ORDER BY g.name COLLATE NOCASE, g.id")
    public abstract List<String> genreNamesOfAlbum(String albumId);

    @Query("SELECT * FROM artist WHERE id = :id")
    public abstract ArtistRow artist(String id);

    /** An artist's albums, newest first: as album artist, or credited through the album_artist join. */
    @Query("SELECT * FROM album WHERE (album_artist_id = :artistId OR id IN (SELECT album_id FROM album_artist WHERE artist_id = :artistId)) "
            + "AND (:lib IS NULL OR library_id = :lib) ORDER BY max_year DESC, sort_name, id")
    public abstract List<AlbumRow> albumsOfArtist(String artistId, Integer lib);

    @Query(SONGS_OF_ALBUM)
    public abstract List<SongRow> songsOfAlbum(String albumId);

    /** The songs of these albums, album by album in disc and track order. */
    public List<SongRow> songsOfAlbums(List<String> albumIds) {
        List<SongRow> songs = new ArrayList<>();
        for (List<String> chunk : Chunks.of(albumIds, Chunks.MAX)) songs.addAll(songsOfAlbumsChunk(chunk));
        return songs;
    }

    public List<AlbumRow> albumsByIds(List<String> ids) {
        List<AlbumRow> albums = new ArrayList<>();
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) albums.addAll(albumsByIdsChunk(chunk));
        return albums;
    }

    public List<SongRow> songsByIds(List<String> ids) {
        List<SongRow> songs = new ArrayList<>();
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) songs.addAll(songsByIdsChunk(chunk));
        return songs;
    }

    /** Songs whose title matches [match] (an FtsQuery.matchText), in title order. */
    @Query("SELECT song.* FROM song JOIN song_fts ON song_fts.rowid = song.rowid WHERE song_fts MATCH :match "
            + "AND (:lib IS NULL OR song.library_id = :lib) ORDER BY song.sort_title, song.id LIMIT :limit")
    public abstract List<SongRow> searchSongs(String match, Integer lib, int limit);

    @Query("SELECT album.* FROM album JOIN album_fts ON album_fts.rowid = album.rowid WHERE album_fts MATCH :match "
            + "AND (:lib IS NULL OR album.library_id = :lib) ORDER BY album.sort_name, album.id LIMIT :limit")
    public abstract List<AlbumRow> searchAlbums(String match, Integer lib, int limit);

    @Query("SELECT artist.* FROM artist JOIN artist_fts ON artist_fts.rowid = artist.rowid WHERE artist_fts MATCH :match "
            + "AND (:lib IS NULL OR EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id "
            + "WHERE aa.artist_id = artist.id AND a.library_id = :lib)) ORDER BY artist.sort_name, artist.id LIMIT :limit")
    public abstract List<ArtistRow> searchArtists(String match, Integer lib, int limit);

    /** The decades from 1920 to [maxYear] that have an album (a mistagged year 5, 1900 or 2099 adds none), oldest first. */
    @Query(DECADES_WITH_MUSIC)
    public abstract List<Integer> decadesWithMusic(Integer lib, int maxYear);

    // ---- The artist browser (ArtistIndex, UI refresh §3) ----

    /** The album artists of the library, in Navidrome's index order (orderArtistName, byte order). */
    public List<ArtistRow> albumArtistsOf(Integer lib) {
        return lib == null ? albumArtistsAll() : albumArtistsIn(lib);
    }

    @Query(ALBUM_ARTISTS_ALL)
    protected abstract List<ArtistRow> albumArtistsAll();

    @Query("SELECT * FROM artist WHERE EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id "
            + "WHERE aa.artist_id = artist.id AND a.library_id = :lib) ORDER BY sort_name, id")
    protected abstract List<ArtistRow> albumArtistsIn(int lib);

    /** An artist's albums as its folder lists them, as Navidrome does: by year, then release date. */
    @Query("SELECT * FROM album WHERE (album_artist_id = :artistId OR id IN (SELECT album_id FROM album_artist WHERE artist_id = :artistId)) "
            + "AND (:lib IS NULL OR library_id = :lib) ORDER BY max_year, date, sort_name, id")
    public abstract List<AlbumRow> folderAlbumsOfArtist(String artistId, Integer lib);

    // ---- Home's Recently added and New releases (plain lists, with their "See all") ----

    @Query(NEWEST_ALBUMS)
    public abstract List<AlbumRow> newestAlbumList(Integer lib, int size);

    /** New releases: a single year's albums come from the album(max_year, created_at, id) index in order. */
    public List<AlbumRow> albumListOfYears(Integer lib, int fromYear, int toYear, int size) {
        return fromYear == toYear ? albumListOfYear(lib, fromYear, size) : albumListOfYearRange(lib, fromYear, toYear, size);
    }

    @Query(ALBUMS_OF_YEAR)
    protected abstract List<AlbumRow> albumListOfYear(Integer lib, int year, int size);

    @Query("SELECT * FROM album WHERE max_year BETWEEN :fromYear AND :toYear AND (:lib IS NULL OR library_id = :lib) "
            + "ORDER BY created_at DESC, id DESC LIMIT :size")
    protected abstract List<AlbumRow> albumListOfYearRange(Integer lib, int fromYear, int toYear, int size);

    // ---- The album catalogue (AlbumPagingSources): offset pages, each order ending in id ----

    static final String LIB = "(:lib IS NULL OR album.library_id = :lib)";
    static final String MATCH = "JOIN album_fts ON album_fts.rowid = album.rowid WHERE album_fts MATCH :match AND ";

    @Query(ALBUM_COUNT)
    public abstract int albumCount(Integer lib);

    @Query(ALBUMS_BY_NAME + " LIMIT :limit OFFSET :offset")
    public abstract List<AlbumRow> albumsByNamePage(Integer lib, int limit, int offset);

    @Query(ALBUMS_BY_ARTIST + " LIMIT :limit OFFSET :offset")
    public abstract List<AlbumRow> albumsByArtistPage(Integer lib, int limit, int offset);

    @Query(ALBUMS_BY_YEAR + " LIMIT :limit OFFSET :offset")
    public abstract List<AlbumRow> albumsByYearPage(Integer lib, int limit, int offset);

    @Query(ALBUMS_NEWEST + " LIMIT :limit OFFSET :offset")
    public abstract List<AlbumRow> albumsNewestPage(Integer lib, int limit, int offset);

    /**
     * A stable random order: {@code seed} in [1, 2147483646] makes {@code rowid * seed mod 2147483647}
     * a bijection on rowids below that prime, so the order holds from page to page.
     */
    @Query("SELECT * FROM album WHERE " + LIB + " ORDER BY (rowid * :seed) % 2147483647, id")
    public abstract PagingSource<Integer, AlbumRow> albumsRandom(Integer lib, long seed);

    @Query("SELECT album.* FROM album " + MATCH + LIB + " ORDER BY album.sort_name, album.id")
    public abstract PagingSource<Integer, AlbumRow> albumsByNameMatching(String match, Integer lib);

    @Query("SELECT album.* FROM album " + MATCH + LIB + " ORDER BY album.album_artist_sort, album.sort_name, album.id")
    public abstract PagingSource<Integer, AlbumRow> albumsByArtistMatching(String match, Integer lib);

    @Query("SELECT album.* FROM album " + MATCH + LIB + " ORDER BY album.max_year, album.sort_name, album.id")
    public abstract PagingSource<Integer, AlbumRow> albumsByYearMatching(String match, Integer lib);

    @Query("SELECT album.* FROM album " + MATCH + LIB + " ORDER BY album.created_at DESC, album.id DESC")
    public abstract PagingSource<Integer, AlbumRow> albumsNewestMatching(String match, Integer lib);

    @Query("SELECT album.* FROM album " + MATCH + LIB + " ORDER BY (album.rowid * :seed) % 2147483647, album.id")
    public abstract PagingSource<Integer, AlbumRow> albumsRandomMatching(String match, Integer lib, long seed);

    // ---- The artist catalogue (ArtistPagingSources) ----

    static final String ARTIST_LIB = "(:lib IS NULL OR EXISTS (SELECT 1 FROM album_artist aa JOIN album a ON a.id = aa.album_id "
            + "WHERE aa.artist_id = artist.id AND a.library_id = :lib))";
    static final String ARTIST_MATCH = "JOIN artist_fts ON artist_fts.rowid = artist.rowid WHERE artist_fts MATCH :match AND ";

    @Query(ARTIST_COUNT)
    public abstract int artistCount(Integer lib);

    @Query(ARTISTS_BY_NAME + " LIMIT :limit OFFSET :offset")
    public abstract List<ArtistRow> artistsByNamePage(Integer lib, int limit, int offset);

    @Query("SELECT * FROM artist WHERE " + ARTIST_LIB + " ORDER BY (rowid * :seed) % 2147483647, id")
    public abstract PagingSource<Integer, ArtistRow> artistsRandom(Integer lib, long seed);

    @Query("SELECT artist.* FROM artist " + ARTIST_MATCH + ARTIST_LIB + " ORDER BY artist.sort_name, artist.id")
    public abstract PagingSource<Integer, ArtistRow> artistsByNameMatching(String match, Integer lib);

    @Query("SELECT artist.* FROM artist " + ARTIST_MATCH + ARTIST_LIB + " ORDER BY (artist.rowid * :seed) % 2147483647, artist.id")
    public abstract PagingSource<Integer, ArtistRow> artistsRandomMatching(String match, Integer lib, long seed);

    // ---- What the local copy has (LocalFilter) ----

    public List<String> storedAlbumIds(List<String> ids) {
        List<String> stored = new ArrayList<>();
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) stored.addAll(storedAlbumIdsChunk(chunk));
        return stored;
    }

    public List<String> storedArtistIds(List<String> ids) {
        List<String> stored = new ArrayList<>();
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) stored.addAll(storedArtistIdsChunk(chunk));
        return stored;
    }

    public List<String> storedSongIds(List<String> ids) {
        List<String> stored = new ArrayList<>();
        for (List<String> chunk : Chunks.of(ids, Chunks.MAX)) stored.addAll(storedSongIdsChunk(chunk));
        return stored;
    }

    @Query("SELECT id FROM album WHERE id IN (:ids)")
    protected abstract List<String> storedAlbumIdsChunk(List<String> ids);

    @Query("SELECT id FROM artist WHERE id IN (:ids)")
    protected abstract List<String> storedArtistIdsChunk(List<String> ids);

    @Query("SELECT id FROM song WHERE id IN (:ids)")
    protected abstract List<String> storedSongIdsChunk(List<String> ids);

    // ---- Loves and plays (LocalListeningLists) ----

    @Query(LOVED_SONGS)
    public abstract List<LovedRow> lovedSongs();

    @Query("SELECT album_id AS id, starred_at FROM loved_album ORDER BY starred_at DESC, album_id")
    public abstract List<LovedRow> lovedAlbums();

    @Query("SELECT a.*, l.starred_at AS starred_at FROM loved_artist l JOIN artist a ON a.id = l.artist_id ORDER BY l.starred_at DESC, a.sort_name, a.id")
    public abstract List<LovedArtist> lovedArtists();

    /** Each played song's album, last played first; the caller stops once it has enough albums. */
    @Query(PLAYED_ALBUM_IDS)
    public abstract Cursor playedAlbumIds(Integer lib);

    // ---- Random samples (RandomSample) ----

    @Query("SELECT MAX(rowid) FROM song")
    public abstract Long maxSongRowid();

    @Query("SELECT MAX(rowid) FROM album")
    public abstract Long maxAlbumRowid();

    public List<SongRow> songsByRowids(List<Long> rowids, Integer lib) {
        List<SongRow> songs = new ArrayList<>();
        for (List<Long> chunk : Chunks.of(rowids, Chunks.MAX - 1)) songs.addAll(songsByRowidsChunk(chunk, lib));
        return songs;
    }

    public List<AlbumRow> albumsByRowids(List<Long> rowids, Integer lib) {
        List<AlbumRow> albums = new ArrayList<>();
        for (List<Long> chunk : Chunks.of(rowids, Chunks.MAX - 1)) albums.addAll(albumsByRowidsChunk(chunk, lib));
        return albums;
    }

    /** Every song id in the library, for one sampling pass (from an index alone without a library). */
    public Cursor songIds(Integer lib) {
        return lib == null ? songIdsAll() : songIdsIn(lib);
    }

    /** Album ids of these years (from the album(max_year, sort_name, id) index alone without a library). */
    public Cursor albumIdsOfYears(int fromYear, int toYear, Integer lib) {
        return lib == null ? albumIdsOfYearsAll(fromYear, toYear) : albumIdsOfYearsIn(fromYear, toYear, lib);
    }

    @Query(SONG_IDS_ALL)
    protected abstract Cursor songIdsAll();

    @Query("SELECT id FROM song WHERE library_id = :lib")
    protected abstract Cursor songIdsIn(int lib);

    @Query(ALBUM_IDS_OF_YEARS_ALL)
    protected abstract Cursor albumIdsOfYearsAll(int fromYear, int toYear);

    @Query("SELECT id FROM album WHERE max_year BETWEEN :fromYear AND :toYear AND library_id = :lib")
    protected abstract Cursor albumIdsOfYearsIn(int fromYear, int toYear, int lib);

    @Query("SELECT id FROM genre WHERE name = :name COLLATE NOCASE ORDER BY id LIMIT 1")
    public abstract String genreIdByName(String name);

    /** A genre's song ids, from the song_genre(genre_id, song_id) index alone. */
    @Query("SELECT song_id FROM song_genre WHERE genre_id = :genreId")
    public abstract Cursor songIdsOfGenre(String genreId);

    @Query("SELECT sg.song_id FROM song_genre sg JOIN song ON song.id = sg.song_id WHERE sg.genre_id = :genreId AND song.library_id = :lib")
    public abstract Cursor songIdsOfGenreInLibrary(String genreId, int lib);

    @Query("SELECT * FROM song WHERE rowid IN (:rowids) AND (:lib IS NULL OR library_id = :lib)")
    protected abstract List<SongRow> songsByRowidsChunk(List<Long> rowids, Integer lib);

    @Query("SELECT * FROM album WHERE rowid IN (:rowids) AND (:lib IS NULL OR library_id = :lib)")
    protected abstract List<AlbumRow> albumsByRowidsChunk(List<Long> rowids, Integer lib);

    @Query("SELECT * FROM song WHERE album_id IN (:albumIds) ORDER BY album_id, disc, track, id")
    protected abstract List<SongRow> songsOfAlbumsChunk(List<String> albumIds);

    @Query("SELECT * FROM album WHERE id IN (:ids)")
    protected abstract List<AlbumRow> albumsByIdsChunk(List<String> ids);

    @Query("SELECT * FROM song WHERE id IN (:ids)")
    protected abstract List<SongRow> songsByIdsChunk(List<String> ids);

    // ---- The unified search (search.SearchSql builds these) ----

    @RawQuery(observedEntities = {SongRow.class})
    public abstract List<SongRow> searchSongsRaw(SupportSQLiteQuery query);

    @RawQuery(observedEntities = {AlbumRow.class})
    public abstract List<AlbumRow> searchAlbumsRaw(SupportSQLiteQuery query);

    @RawQuery(observedEntities = {ArtistRow.class})
    public abstract List<ArtistRow> searchArtistsRaw(SupportSQLiteQuery query);

    @RawQuery
    public abstract int countRaw(SupportSQLiteQuery query);

    /**
     * The genres played most, for the search's start page, by plays of their songs. From the played
     * songs out, the order forced by CROSS JOIN: left to SQLite it read every genre's songs first,
     * 60–80 s on 1.7 M songs; this way 0.2 s (emulator pass 2026-10-29).
     */
    @Query("SELECT g.name FROM song_facts f CROSS JOIN song s ON s.rowid = f.song_rowid CROSS JOIN song_genre sg ON sg.song_id = s.id "
            + "CROSS JOIN genre g ON g.id = sg.genre_id WHERE f.play_count > 0 AND g.name IS NOT NULL AND g.name != '' "
            + "GROUP BY g.id ORDER BY SUM(f.play_count) DESC, g.name LIMIT :limit")
    public abstract List<String> playedGenreNames(int limit);

    /** The largest genres, to fill the start page's genres when few have been played. */
    @Query("SELECT name FROM genre WHERE name IS NOT NULL AND name != '' ORDER BY song_count DESC, name LIMIT :limit")
    public abstract List<String> largestGenreNames(int limit);

    /** {@link #playedGenreNames}, then the largest genres not among them, up to {@code limit}. */
    public List<String> topGenreNames(int limit) {
        List<String> names = new ArrayList<>(playedGenreNames(limit));
        for (String name : largestGenreNames(limit)) {
            if (names.size() >= limit) break;
            if (!names.contains(name)) names.add(name);
        }
        return names;
    }
}

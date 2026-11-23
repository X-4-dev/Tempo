package com.cappielloantonio.tempo.library.db;

import android.database.Cursor;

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
    static final String ARTISTS_BY_NAME = "SELECT * FROM artist WHERE " + LibrarySql.ARTIST_IN_LIB_OR_ALL + " ORDER BY sort_name, id";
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
    static final String RANDOM_KEY = "(rowid * :seed) % 2147483647";
    static final String ALBUMS_RANDOM = "SELECT * FROM album WHERE rowid IN (SELECT rowid FROM album INDEXED BY index_album_library_id "
            + "WHERE (:lib IS NULL OR library_id = :lib) ORDER BY " + RANDOM_KEY + " LIMIT :limit OFFSET :offset) ORDER BY " + RANDOM_KEY;
    // The name index holds the id the library's EXISTS needs: no artist row is read for the sort
    static final String ARTISTS_RANDOM = "SELECT * FROM artist WHERE rowid IN (SELECT rowid FROM artist INDEXED BY index_artist_sort_name_id "
            + "WHERE " + LibrarySql.ARTIST_IN_LIB_OR_ALL + " ORDER BY " + RANDOM_KEY + " LIMIT :limit OFFSET :offset) ORDER BY " + RANDOM_KEY;
    static final String ARTIST_COUNT ="SELECT COUNT(*) FROM artist WHERE " + LibrarySql.ARTIST_IN_LIB_OR_ALL;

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

    /**
     * The artist's similar artists ("More like this") that are synced, in the server's order; with a
     * library, those with an album in it (owner, 2026-11-12: as "Sounds like").
     */
    @Query("SELECT artist.* FROM artist_similar s JOIN artist ON artist.id = s.similar_id "
            + "WHERE s.artist_id = :artistId AND " + LibrarySql.ARTIST_IN_LIB_OR_ALL + " ORDER BY s.position")
    public abstract List<ArtistRow> similarArtists(String artistId, Integer lib);

    // AudioMuse's "Sounds like" lists (spec 2026-11-09 T7), kept apart from "More like this" (O5).
    // Ids that aren't synced, the item itself and, with a library, what's outside it are left out.

    /** The artists that sound like {@code artistId}, in AudioMuse's rank; with a library, those with an album in it. */
    @Query("SELECT artist.* FROM artist_sounds_like s JOIN artist ON artist.id = s.other_id "
            + "WHERE s.artist_id = :artistId AND s.other_id != :artistId AND " + LibrarySql.ARTIST_IN_LIB_OR_ALL + " ORDER BY s.rank")
    public abstract List<ArtistRow> soundsLikeArtists(String artistId, Integer lib);

    /** The albums that sound like {@code albumId}, in AudioMuse's rank; with a library, those in it. */
    @Query("SELECT album.* FROM album_sounds_like s JOIN album ON album.id = s.other_id "
            + "WHERE s.album_id = :albumId AND s.other_id != :albumId AND (:lib IS NULL OR album.library_id = :lib) ORDER BY s.rank")
    public abstract List<AlbumRow> soundsLikeAlbums(String albumId, Integer lib);

    @Query("SELECT song_id FROM artist_top_song WHERE artist_id = :artistId ORDER BY position")
    public abstract List<String> topSongIds(String artistId);

    public List<ArtistRow> artistsByIds(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> artistsByIdsChunk(chunk));
    }

    /** The user's ratings of the songs rated (1 to 5). */
    public List<SongNumber> ratingsOfSongs(List<String> songIds) {
        return Chunks.collect(songIds, Chunks.MAX, chunk -> ratingsOfSongsChunk(chunk));
    }

    @Query("SELECT * FROM artist WHERE id IN (:ids)")
    protected abstract List<ArtistRow> artistsByIdsChunk(List<String> ids);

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
        return Chunks.collect(albumIds, Chunks.MAX, chunk -> songsOfAlbumsChunk(chunk));
    }

    public List<AlbumRow> albumsByIds(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> albumsByIdsChunk(chunk));
    }

    public List<SongRow> songsByIds(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> songsByIdsChunk(chunk));
    }

    /** The same-audio rows of these songs (T8): the ids need not be synced, the other ids may name songs not synced or in another library. */
    public List<SongSameAudioRow> sameAudioOf(List<String> songIds) {
        return Chunks.collect(songIds, Chunks.MAX, chunk -> sameAudioOfChunk(chunk));
    }

    /** Albums whose name matches [match] (the name column alone: the index holds the album artist too), by name. */
    @Query("SELECT album.* FROM album JOIN album_fts ON album_fts.rowid = album.rowid WHERE album_fts.search_name MATCH :match "
            + "AND (:lib IS NULL OR album.library_id = :lib) ORDER BY album.sort_name, album.id LIMIT :limit")
    public abstract List<AlbumRow> searchAlbums(String match, Integer lib, int limit);

    @Query("SELECT artist.* FROM artist JOIN artist_fts ON artist_fts.rowid = artist.rowid WHERE artist_fts MATCH :match "
            + "AND " + LibrarySql.ARTIST_IN_LIB_OR_ALL + " ORDER BY artist.sort_name, artist.id LIMIT :limit")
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

    @Query("SELECT * FROM artist WHERE " + LibrarySql.ARTIST_IN_LIB + " ORDER BY sort_name, id")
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
     * a bijection on rowids below that prime, so the order holds from page to page (and no tie-break
     * is needed). The page's rowids are sorted from the small library index alone, then only the
     * page's rows are read: sorting the table's own rows read every album (LIB-P4/P5, 3.5 s cold on
     * 199 k albums, 0.29 s this way).
     */
    @Query(ALBUMS_RANDOM)
    public abstract List<AlbumRow> albumsRandomPage(Integer lib, long seed, int limit, int offset);

    // ---- The artist catalogue (ArtistPagingSources) ----

    @Query(ARTIST_COUNT)
    public abstract int artistCount(Integer lib);

    @Query(ARTISTS_BY_NAME + " LIMIT :limit OFFSET :offset")
    public abstract List<ArtistRow> artistsByNamePage(Integer lib, int limit, int offset);

    /** The artists' stable random order, sorted from an index as {@link #albumsRandomPage}. */
    @Query(ARTISTS_RANDOM)
    public abstract List<ArtistRow> artistsRandomPage(Integer lib, long seed, int limit, int offset);

    // ---- What the local copy has (LocalFilter) ----

    public List<String> storedAlbumIds(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> storedAlbumIdsChunk(chunk));
    }

    public List<String> storedArtistIds(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> storedArtistIdsChunk(chunk));
    }

    /** Those of these artists that have a "Sounds like" list (spec 2026-11-09 T7): AudioMuse has their profile. */
    public List<String> artistsWithSoundsLike(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> artistsWithSoundsLikeChunk(chunk));
    }

    /** Whether any artist has a "Sounds like" list: a server without the listing has none. */
    @Query("SELECT EXISTS(SELECT 1 FROM artist_sounds_like)")
    public abstract boolean anySoundsLike();

    @Query("SELECT DISTINCT artist_id FROM artist_sounds_like WHERE artist_id IN (:ids)")
    protected abstract List<String> artistsWithSoundsLikeChunk(List<String> ids);

    public List<String> storedSongIds(List<String> ids) {
        return Chunks.collect(ids, Chunks.MAX, chunk -> storedSongIdsChunk(chunk));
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
        return Chunks.collect(rowids, Chunks.MAX - 1, chunk -> songsByRowidsChunk(chunk, lib));
    }

    public List<AlbumRow> albumsByRowids(List<Long> rowids, Integer lib) {
        return Chunks.collect(rowids, Chunks.MAX - 1, chunk -> albumsByRowidsChunk(chunk, lib));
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

    static final String SONG_IDS_OF_LIBRARY = "SELECT id FROM song WHERE library_id = :lib";

    @Query(SONG_IDS_OF_LIBRARY)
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

    // Within an album as SONGS_OF_ALBUM orders them (LIB-6): untagged songs (disc and track 0) by title
    @Query("SELECT * FROM song WHERE album_id IN (:albumIds) ORDER BY album_id, disc, track, title COLLATE NOCASE, id")
    protected abstract List<SongRow> songsOfAlbumsChunk(List<String> albumIds);

    @Query("SELECT * FROM album WHERE id IN (:ids)")
    protected abstract List<AlbumRow> albumsByIdsChunk(List<String> ids);

    @Query("SELECT * FROM song WHERE id IN (:ids)")
    protected abstract List<SongRow> songsByIdsChunk(List<String> ids);

    @Query("SELECT * FROM song_same_audio WHERE song_id IN (:ids)")
    protected abstract List<SongSameAudioRow> sameAudioOfChunk(List<String> ids);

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
     * 60–80 s on 1.7 M songs; this way 0.2 s (emulator pass 2026-10-29). With a library, its songs'
     * plays only: a genre chip searches within it.
     */
    static final String PLAYED_GENRE_NAMES = "SELECT g.name FROM song_facts f CROSS JOIN song s ON s.rowid = f.song_rowid CROSS JOIN song_genre sg ON sg.song_id = s.id "
            + "CROSS JOIN genre g ON g.id = sg.genre_id WHERE f.play_count > 0 AND (:lib IS NULL OR s.library_id = :lib) AND g.name IS NOT NULL AND g.name != '' "
            + "GROUP BY g.id ORDER BY SUM(f.play_count) DESC, g.name LIMIT :limit";

    @Query(PLAYED_GENRE_NAMES)
    public abstract List<String> playedGenreNames(int limit, Integer lib);

    /**
     * The distinct values of one kind (moods, say), sorted: a skip-scan over the (kind, value, song)
     * key, one seek per value. A plain DISTINCT walks every row of the kind, one or more per song.
     */
    @Query("WITH RECURSIVE m(v) AS ("
            + "SELECT (SELECT MIN(value) FROM song_value WHERE kind = :kind) "
            + "UNION ALL SELECT (SELECT MIN(value) FROM song_value WHERE kind = :kind AND value > m.v) FROM m WHERE v IS NOT NULL"
            + ") SELECT v FROM m WHERE v IS NOT NULL")
    public abstract List<String> distinctValues(int kind);

    @Query("SELECT genre_source FROM sync_state WHERE id = 1")
    abstract Integer genreSource();

    /** Whether the genre tables hold AudioMuse's sound genres (spec 2026-11-22 §5.3). */
    public boolean soundGenres() {
        Integer source = genreSource();
        return source != null && source == SyncStateRow.GENRE_SOURCE_SOUND;
    }

    /** The album's genres in the order they were derived: its main genre first (spec 2026-11-22 §5.2). */
    @Query("SELECT g.name FROM album_genre ag JOIN genre g ON g.id = ag.genre_id WHERE ag.album_id = :albumId AND g.name IS NOT NULL ORDER BY ag.rowid")
    public abstract List<String> rankedGenreNamesOfAlbum(String albumId);

    /** These songs' genres by song, each song's by rank. */
    public List<SongGenreName> rankedGenresOfSongs(List<String> songIds) {
        return Chunks.collect(songIds, Chunks.MAX, chunk -> rankedGenresOfSongsChunk(chunk));
    }

    @Query("SELECT sg.song_id AS song_id, g.name AS name FROM song_genre sg JOIN genre g ON g.id = sg.genre_id "
            + "WHERE sg.song_id IN (:songIds) AND g.name IS NOT NULL ORDER BY sg.song_id, sg.rank")
    abstract List<SongGenreName> rankedGenresOfSongsChunk(List<String> songIds);

    /** The played songs' genres with their plays, as {@link #PLAYED_GENRE_NAMES} reads them, each song's by rank. */
    @Query("SELECT sg.song_id AS song_id, g.name AS name, f.play_count AS plays FROM song_facts f CROSS JOIN song s ON s.rowid = f.song_rowid "
            + "CROSS JOIN song_genre sg ON sg.song_id = s.id CROSS JOIN genre g ON g.id = sg.genre_id "
            + "WHERE f.play_count > 0 AND (:lib IS NULL OR s.library_id = :lib) AND g.name IS NOT NULL AND g.name != '' ORDER BY sg.song_id, sg.rank")
    abstract List<PlayedSongGenre> playedSongGenres(Integer lib);

    /** The largest sound genres with no subgenre in the tree, as {@link #largestGenreNames} (spec 2026-11-22 §5.4). */
    @Query("SELECT name FROM genre WHERE name IS NOT NULL AND name != '' "
            + "AND NOT EXISTS (SELECT 1 FROM genre_node n WHERE lower(n.parent) = substr(genre.id, 4)) "
            + "AND (:lib IS NULL OR EXISTS (SELECT 1 FROM album_genre ag "
            + "JOIN album a ON a.id = ag.album_id WHERE ag.genre_id = genre.id AND a.library_id = :lib)) ORDER BY song_count DESC, name LIMIT :limit")
    abstract List<String> largestMostSpecificGenreNames(int limit, Integer lib);

    /**
     * The sound genre families (the tree's level-1 genres, Electronic included) with songs, most songs
     * first; with a library, those with albums in it: the Library page's Genres tiles (owner 2026-11-22).
     */
    @Query("SELECT genre.* FROM genre JOIN genre_node n ON genre.id = 'am:' || n.name_key WHERE n.level = 1 AND genre.song_count > 0 "
            + "AND (:lib IS NULL OR EXISTS (SELECT 1 FROM album_genre ag JOIN album a ON a.id = ag.album_id WHERE ag.genre_id = genre.id AND a.library_id = :lib)) "
            + "ORDER BY genre.song_count DESC, genre.name COLLATE NOCASE")
    public abstract List<GenreRow> familyGenres(Integer lib);

    /** AudioMuse's sound genre tree (spec 2026-11-22 §5.1). */
    @Query("SELECT * FROM genre_node")
    public abstract List<GenreNodeRow> genreTree();

    /** Song [songId]'s genres, by their rank in the song (best first for sound genres). */
    @Query("SELECT g.name FROM song_genre sg JOIN genre g ON g.id = sg.genre_id WHERE sg.song_id = :songId AND g.name IS NOT NULL ORDER BY sg.rank, g.name")
    public abstract List<String> rankedGenreNames(String songId);

    /** The song's values of [kind], as stored, in name order. */
    /**
     * By the song index: plain {@code kind = ?} had SQLite walk the kind-first key, every row of the
     * kind (20 s a kind on production), so Track info took a minute (device check 2026-11-23).
     */
    static final String VALUES_OF_SONG = "SELECT value FROM song_value WHERE song_rowid = :songRowid AND +kind = :kind ORDER BY value";

    @Query(VALUES_OF_SONG)
    public abstract List<String> valuesOfSong(long songRowid, int kind);

    @Query("SELECT * FROM value_label WHERE kind = :kind")
    public abstract List<ValueLabelRow> labels(int kind);

    @Query("SELECT bpm FROM song_facts WHERE song_rowid = :songRowid")
    public abstract Integer bpmOf(long songRowid);

    /** The labelled values of [kind], most songs first (spec 2026-11-22 G4); empty before a recount. */
    @Query("SELECT value FROM value_label WHERE kind = :kind ORDER BY song_count DESC, value")
    public abstract List<String> labelledValuesByCount(int kind);

    /**
     * The values of [kind], most songs first; those without a label yet (a library from version 12,
     * whose songs' moods no sync has read again) after them in name order, so none is left out.
     */
    public List<String> valuesByCount(int kind) {
        List<String> values = new ArrayList<>(labelledValuesByCount(kind));
        java.util.Set<String> seen = new java.util.HashSet<>(values);
        for (String value : distinctValues(kind)) if (seen.add(value)) values.add(value);
        return values;
    }

    /** The largest genres (with a library, those with albums in it), to fill the start page's genres when few have been played. */
    @Query("SELECT name FROM genre WHERE name IS NOT NULL AND name != '' AND (:lib IS NULL OR EXISTS (SELECT 1 FROM album_genre ag "
            + "JOIN album a ON a.id = ag.album_id WHERE ag.genre_id = genre.id AND a.library_id = :lib)) ORDER BY song_count DESC, name LIMIT :limit")
    public abstract List<String> largestGenreNames(int limit, Integer lib);

    /** The played songs' main sound genres, most plays first. */
    List<String> playedMainGenreNames(int limit, Integer lib) {
        java.util.Map<String, GenreNodeRow> tree = com.cappielloantonio.tempo.library.read.GenreTreeText.byKey(genreTree());
        java.util.Map<String, Long> plays = new java.util.HashMap<>();
        List<PlayedSongGenre> rows = playedSongGenres(lib);
        int i = 0;
        while (i < rows.size()) {
            String song = rows.get(i).getSongId();
            long count = rows.get(i).getPlays();
            List<String> ranked = new ArrayList<>();
            for (; i < rows.size() && rows.get(i).getSongId().equals(song); i++) ranked.add(rows.get(i).getName());
            String main = com.cappielloantonio.tempo.library.read.GenreTreeText.mainGenre(ranked, tree);
            if (main != null) plays.merge(main, count, Long::sum);
        }
        List<String> names = new ArrayList<>(plays.keySet());
        names.sort((a, b) -> {
            int byPlays = Long.compare(plays.get(b), plays.get(a));
            return byPlays != 0 ? byPlays : a.compareTo(b);
        });
        return names.size() > limit ? new ArrayList<>(names.subList(0, limit)) : names;
    }

    /**
     * {@link #playedGenreNames}, then the largest genres not among them, up to {@code limit}; in library {@code lib} when given.
     * With sound genres, each song counts for its main genre only (spec 2026-11-22 §5.4): every Minimal Techno
     * song is Electronic too, which would otherwise always come first.
     */
    public List<String> topGenreNames(int limit, Integer lib) {
        boolean sound = soundGenres();
        List<String> names = new ArrayList<>(sound ? playedMainGenreNames(limit, lib) : playedGenreNames(limit, lib));
        for (String name : sound ? largestMostSpecificGenreNames(limit, lib) : largestGenreNames(limit, lib)) {
            if (names.size() >= limit) break;
            if (!names.contains(name)) names.add(name);
        }
        return names;
    }
}

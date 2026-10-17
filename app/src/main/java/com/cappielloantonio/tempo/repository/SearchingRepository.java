package com.cappielloantonio.tempo.repository;

import com.cappielloantonio.tempo.library.Cancellable;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.db.ArtistRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.FtsQuery;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.RecentSearchDao;
import com.cappielloantonio.tempo.model.RecentSearch;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.SearchResult3;
import com.cappielloantonio.tempo.util.FavoriteRegistry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;

public class SearchingRepository {
    private final RecentSearchDao recentSearchDao = AppDatabase.getInstance().recentSearchDao();

    /**
     * The results page's search, in the local copy: up to 20 artists, albums and songs whose names
     * have words starting with the query's words, accents and case aside. {@code onResult} with the
     * result (an empty one for text without words, or before the library is synced), or
     * {@code onFailure} for a failed read. Returns a handle for the caller to cancel when a newer
     * search replaces it; a cancelled or superseded search answers nothing.
     */
    public Cancellable search3(String query, Consumer<SearchResult3> onResult, Runnable onFailure) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        Integer lib = db != null ? library.libraryFilter() : null;
        String match = FtsQuery.matchText(query != null ? query : "");

        return library.search(() -> find(library, db, match, lib, 20), onResult, "search", onFailure);
    }

    /**
     * Artist, album and song names matching {@code query} in the local copy, five of each, each
     * name once, for the search box; nothing when the read fails. Returns a handle for the caller
     * to cancel when the text changes.
     */
    public Cancellable getSuggestions(String query, Consumer<List<String>> onSuggestions) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        Integer lib = db != null ? library.libraryFilter() : null;
        String match = FtsQuery.matchText(query != null ? query : "");

        return library.search(() -> {
            SearchResult3 result = find(library, db, match, lib, 5);
            List<String> names = new ArrayList<>();
            for (ArtistID3 artist : result.getArtists()) names.add(artist.getName());
            for (AlbumID3 album : result.getAlbums()) names.add(album.getName());
            for (Child song : result.getSongs()) names.add(song.getTitle());
            return (List<String>) new ArrayList<>(new LinkedHashSet<>(names));
        }, onSuggestions, "suggestions", null);
    }

    // Each kind once its stage is synced; nothing for text without words. Blocking.
    private static SearchResult3 find(LocalLibrary library, LibraryDatabase db, String match, Integer lib, int limit) {
        SearchResult3 result = new SearchResult3();
        List<ArtistID3> artists = new ArrayList<>();
        List<AlbumID3> albums = new ArrayList<>();
        List<Child> songs = new ArrayList<>();
        if (db != null && match != null) {
            if (library.isReady(Stage.ARTISTS)) {
                for (ArtistRow row : db.browseDao().searchArtists(match, lib, limit)) artists.add(LocalMapping.artist(row));
            }
            if (library.isReady(Stage.ALBUMS)) {
                for (AlbumRow row : db.browseDao().searchAlbums(match, lib, limit)) albums.add(LocalMapping.album(row));
            }
            if (library.isReady(Stage.SONGS)) {
                for (SongRow row : db.browseDao().searchSongs(match, lib, limit)) songs.add(LocalMapping.song(row));
            }
        }
        result.setArtists(LocalStarred.apply(artists, FavoriteRegistry.Kind.ARTIST));
        result.setAlbums(LocalStarred.apply(albums, FavoriteRegistry.Kind.ALBUM));
        result.setSongs(LocalStarred.apply(songs, FavoriteRegistry.Kind.SONG));
        return result;
    }

    public void insert(RecentSearch recentSearch) {
        DatabaseWorker.write(() -> recentSearchDao.insert(recentSearch));
    }

    public void delete(RecentSearch recentSearch) {
        DatabaseWorker.write(() -> recentSearchDao.delete(recentSearch));
    }

    public List<String> getRecentSearchSuggestion() {
        return DatabaseWorker.read(recentSearchDao::getRecent, new ArrayList<>());
    }
}

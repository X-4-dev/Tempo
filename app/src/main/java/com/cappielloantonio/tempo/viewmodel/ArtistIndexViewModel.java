package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.ArtistIndex;
import com.cappielloantonio.tempo.library.read.IndexArtist;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.subsonic.models.Child;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * The artist browser (UI refresh §3b, §3c), from the local copy: every album artist, loaded once,
 * and what the filter finds, artists from the first character and albums from the third.
 */
public class ArtistIndexViewModel extends AndroidViewModel {
    static final long DEBOUNCE_MS = 250;

    /** What the filter found for {@code text}: everyone, and no albums, for blank text. */
    public static final class Results {
        private final String text;
        private final List<IndexArtist> artists;
        private final List<AlbumRow> albums;

        public Results(String text, List<IndexArtist> artists, List<AlbumRow> albums) {
            this.text = text;
            this.artists = artists;
            this.albums = albums;
        }

        public String getText() {
            return text;
        }

        public List<IndexArtist> getArtists() {
            return artists;
        }

        public List<AlbumRow> getAlbums() {
            return albums;
        }
    }

    private final MutableLiveData<List<IndexArtist>> artists = new MutableLiveData<>();
    private final MutableLiveData<Results> results = new MutableLiveData<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private volatile List<IndexArtist> all;
    private boolean loading;
    private String text = "";
    private Runnable pending;
    private int generation;

    public ArtistIndexViewModel(@NonNull Application application) {
        super(application);
    }

    /** Every album artist of the active library, A–Z; read once. */
    public LiveData<List<IndexArtist>> getArtists() {
        if (!loading) {
            loading = true;
            LocalLibrary library = LocalLibrary.get();
            LibraryDatabase db = library.database();
            Integer lib = library.libraryFilter();
            library.read(() -> db != null ? ArtistIndex.load(db, lib) : Collections.<IndexArtist>emptyList(), list -> {
                all = list;
                artists.setValue(list);
                // The filter may have been typed before the list arrived
                if (text.trim().isEmpty()) results.setValue(new Results(text, list, Collections.emptyList()));
            }, () -> artists.setValue(Collections.emptyList()));
        }
        return artists;
    }

    public LiveData<Results> getResults() {
        return results;
    }

    /** Filters by {@code text} after a short pause in typing; only the latest text's answer is shown. */
    public void setFilter(String text) {
        this.text = text;
        int current = ++generation;
        if (pending != null) handler.removeCallbacks(pending);
        pending = null;

        if (text.trim().isEmpty()) {
            List<IndexArtist> everyone = all;
            if (everyone != null) results.setValue(new Results(text, everyone, Collections.emptyList()));
            return;
        }

        pending = () -> {
            LocalLibrary library = LocalLibrary.get();
            LibraryDatabase db = library.database();
            Integer lib = library.libraryFilter();
            library.read(() -> {
                if (db == null) return new Results(text, Collections.emptyList(), Collections.emptyList());
                List<IndexArtist> everyone = all != null ? all : ArtistIndex.load(db, lib);
                return new Results(text, ArtistIndex.filter(everyone, text), ArtistIndex.albumMatches(db, text, lib));
            }, found -> deliver(current, found), () -> {
            });
        };
        handler.postDelayed(pending, DEBOUNCE_MS);
    }

    /** Shows {@code found} unless the filter has changed since the read for it began. */
    @VisibleForTesting
    public void deliver(int generation, Results found) {
        if (generation != this.generation) return;
        results.setValue(found);
    }

    @VisibleForTesting
    public int getGeneration() {
        return generation;
    }

    /** An artist's songs, album by album (oldest first). */
    public void artistSongs(String artistId, Consumer<List<Child>> onSongs) {
        songs(db -> ArtistIndex.artistSongs(db, artistId, LocalLibrary.get().libraryFilter()), onSongs);
    }

    /** An album's songs, in track order. */
    public void albumSongs(String albumId, Consumer<List<Child>> onSongs) {
        songs(db -> db.browseDao().songsOfAlbum(albumId), onSongs);
    }

    private void songs(java.util.function.Function<LibraryDatabase, List<SongRow>> query, Consumer<List<Child>> onSongs) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        library.read(() -> {
            List<Child> songs = new ArrayList<>();
            if (db == null) return songs;
            for (SongRow row : query.apply(db)) songs.add(LocalMapping.song(row));
            return songs;
        }, onSongs, () -> onSongs.accept(Collections.emptyList()));
    }

    @Override
    protected void onCleared() {
        if (pending != null) handler.removeCallbacks(pending);
        super.onCleared();
    }
}

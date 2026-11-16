package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The artist browser (UI refresh §3b, §3c), from the local copy: every album artist, loaded once,
 * and what the filter finds, artists from the first character and albums from the third.
 */
public class ArtistIndexViewModel extends AndroidViewModel {
    private static final String TAG = "ArtistIndexViewModel";
    static final long DEBOUNCE_MS = 250;
    // Filters run in their own search lane: a newer filter makes an older one skip or drop its answer
    private static final String FILTER_LANE = "artist-index";

    /** What the filter found for {@code text}: everyone, and no albums, for blank text. */
    public static final class Results {
        private final String text;
        private final List<IndexArtist> artists;
        private final List<AlbumRow> albums;
        private final boolean failed;

        public Results(String text, List<IndexArtist> artists, List<AlbumRow> albums) {
            this(text, artists, albums, false);
        }

        Results(String text, List<IndexArtist> artists, List<AlbumRow> albums, boolean failed) {
            this.text = text;
            this.artists = artists;
            this.albums = albums;
            this.failed = failed;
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

        /** The library couldn't be read: there is nothing to show, and not because it is empty. */
        public boolean isFailed() {
            return failed;
        }
    }

    private final MutableLiveData<List<IndexArtist>> artists = new MutableLiveData<>();
    private final MutableLiveData<Results> results = new MutableLiveData<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Object loadLock = new Object();
    private volatile List<IndexArtist> all;
    // How many times every artist was read (once is the aim)
    private final AtomicInteger loads = new AtomicInteger();
    // A read is on its way; what the last good one read: the library's content version and its database
    private boolean reading;
    private int readAt = -1;
    private LibraryDatabase readFrom;
    private Integer readFilter;
    private String text = "";
    private Runnable pending;
    private int generation;

    public ArtistIndexViewModel(@NonNull Application application) {
        super(application);
    }

    /**
     * Every album artist of the active library, A–Z. Read once, and again when the page asks after a
     * failed read, after a sync has ended since, or when another library was chosen (v1 review VM-6:
     * a page kept on the back stack showed its first list, or its first failure, for as long as it lived).
     */
    @NonNull
    public LiveData<List<IndexArtist>> getArtists() {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        int version = LocalLibrary.contentVersion();
        Integer lib = library.libraryFilter();
        if (!reading && (readAt != version || readFrom != db || !java.util.Objects.equals(readFilter, lib))) {
            reading = true;
            // A read again starts afresh: everyone() would hand back the old list
            all = null;
            library.read(() -> db != null ? everyone(db, lib) : Collections.<IndexArtist>emptyList(), list -> {
                reading = false;
                readAt = version;
                readFrom = db;
                readFilter = lib;
                artists.setValue(list);
                // A filter typed before the list arrived was answered from the name index: run it
                // again on the list, which finds every match
                if (text.trim().isEmpty()) results.setValue(new Results(text, list, Collections.emptyList()));
                else setFilter(text);
            }, () -> {
                // Asked again the next time the page shows
                reading = false;
                readAt = -1;
                artists.setValue(Collections.emptyList());
                results.setValue(new Results(text, Collections.emptyList(), Collections.emptyList(), true));
            });
        }
        return artists;
    }

    /**
     * Every artist, read once and shared: a filter typed while the first read runs waits for it.
     * Reading them again alongside it doubled the work, and on a large library a first filter after a
     * cold start answered only after about 10 s.
     */
    private List<IndexArtist> everyone(LibraryDatabase db, Integer lib) {
        List<IndexArtist> loaded = all;
        if (loaded != null) return loaded;
        synchronized (loadLock) {
            if (all == null) {
                loads.incrementAndGet();
                long start = SystemClock.elapsedRealtime();
                all = ArtistIndex.load(db, lib);
                Log.d(TAG, "Read " + all.size() + " artists in " + (SystemClock.elapsedRealtime() - start) + " ms");
            }
            return all;
        }
    }

    @NonNull
    public LiveData<Results> getResults() {
        return results;
    }

    /** Filters by {@code text} after a short pause in typing; only the latest text's answer is shown. */
    public void setFilter(@NonNull String text) {
        this.text = text;
        int current = ++generation;
        if (pending != null) handler.removeCallbacks(pending);
        pending = null;

        if (text.trim().isEmpty()) {
            List<IndexArtist> loaded = all;
            if (loaded != null) results.setValue(new Results(text, loaded, Collections.emptyList()));
            return;
        }

        pending = () -> {
            LocalLibrary library = LocalLibrary.get();
            LibraryDatabase db = library.database();
            Integer lib = library.libraryFilter();
            long asked = SystemClock.elapsedRealtime();
            library.search(() -> {
                if (db == null) return new Results(text, Collections.emptyList(), Collections.emptyList());
                // Before the list has loaded (seconds on a cold start) the name index answers
                List<IndexArtist> loaded = all;
                List<IndexArtist> found = loaded != null ? ArtistIndex.filter(loaded, text) : ArtistIndex.searchArtists(db, text, lib);
                return new Results(text, found, ArtistIndex.albumMatches(db, text, lib));
            }, found -> {
                Log.d(TAG, "Filter answered " + (SystemClock.elapsedRealtime() - asked) + " ms after it was asked");
                deliver(current, found);
            }, FILTER_LANE, () -> {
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

    @VisibleForTesting
    public int getLoads() {
        return loads.get();
    }

    /** An album's songs, in track order. */
    public void albumSongs(String albumId, @NonNull Consumer<List<Child>> onSongs) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        library.read(() -> {
            List<Child> songs = new ArrayList<>();
            if (db == null) return songs;
            for (SongRow row : db.browseDao().songsOfAlbum(albumId)) songs.add(LocalMapping.song(row));
            return LocalMapping.rate(db.browseDao(), songs);
        }, onSongs, () -> onSongs.accept(Collections.emptyList()));
    }

    @Override
    protected void onCleared() {
        if (pending != null) handler.removeCallbacks(pending);
        super.onCleared();
    }
}

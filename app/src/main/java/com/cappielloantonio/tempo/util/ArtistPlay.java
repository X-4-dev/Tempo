package com.cappielloantonio.tempo.util;

import com.cappielloantonio.tempo.repository.RatingRepository;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.ArtistIndex;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.google.common.util.concurrent.ListenableFuture;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Plays an artist from the local copy as Instant Mix plays a mix: the first song starts at once and
 * the others follow when they have been read. Reading every song of a large artist first left a
 * silent pause after the tap.
 */
@OptIn(markerClass = UnstableApi.class)
public final class ArtistPlay {
    // As a genre's shuffle: a very large artist plays its first 500 songs
    static final int MAX_SONGS = 500;

    private ArtistPlay() {
    }

    /**
     * Starts {@code artistId}'s first song (a random one with {@code shuffle}) through {@code browser},
     * the activity's, then adds the rest, in album order or shuffled. Both come after a read: if a
     * rotation closed that browser meanwhile, MediaManager sends them elsewhere. {@code onStarted}
     * runs once the first song is queued.
     */
    public static void play(ListenableFuture<MediaBrowser> browser, String artistId, String artistName, boolean shuffle, Runnable onStarted) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        if (db == null) return;
        Integer lib = library.libraryFilter();
        Random random = shuffle ? new Random() : null;
        // Held weakly across the reads: it is built on the tapped activity, which it would keep alive
        WeakReference<ListenableFuture<MediaBrowser>> held = new WeakReference<>(browser);

        library.read(() -> firstToPlay(db, artistId, lib, random), first -> {
            if (first == null) return;
            QueueSource source = shuffle
                    ? new QueueSource(QueueSource.Type.ARTIST_SHUFFLE, artistId, App.getContext().getString(R.string.queue_name_artist_shuffle, artistName))
                    : new QueueSource(QueueSource.Type.ARTIST, artistId, artistName != null ? artistName : "");
            // After a read: a rotation meanwhile has closed the tap's browser (MediaManager sends it elsewhere)
            MediaManager.startMix(held.get(), first, source);
            onStarted.run();

            library.read(() -> {
                List<Child> rest = new ArrayList<>();
                for (Child song : playable(db, artistId, lib)) {
                    if (!song.getId().equals(first.getId())) rest.add(song);
                }
                if (shuffle) Collections.shuffle(rest, random);
                return rest.size() < MAX_SONGS ? rest : new ArrayList<>(rest.subList(0, MAX_SONGS - 1));
            }, rest -> {
                if (!rest.isEmpty()) MediaManager.addToMix(held.get(), first.getId(), rest);
            }, () -> {
            });
        }, () -> {
        });
    }

    /** The artist's songs that may play: those the minimum rating lets through (owner, 2026-11-12), in album order. */
    private static List<Child> playable(LibraryDatabase db, String artistId, Integer lib) {
        List<Child> songs = new ArrayList<>();
        for (SongRow row : ArtistIndex.artistSongs(db, artistId, lib)) songs.add(LocalMapping.song(row));
        return RatingRepository.withMinimum(LocalMapping.rate(db.browseDao(), songs));
    }

    // The song to start with: the first (or a random one), read alone so it starts at once; if it is
    // rated under the minimum, the first (or a random one) of those that aren't. Null with none to play
    private static Child firstToPlay(LibraryDatabase db, String artistId, Integer lib, Random random) {
        SongRow row = ArtistIndex.firstSong(db, artistId, lib, random);
        if (row == null) return null;
        Child first = LocalMapping.rate(db.browseDao(), new ArrayList<>(Collections.singletonList(LocalMapping.song(row)))).get(0);
        if (RatingRepository.meetsMinimum(first)) return first;
        List<Child> others = playable(db, artistId, lib);
        if (others.isEmpty()) return null;
        return others.get(random != null ? random.nextInt(others.size()) : 0);
    }
}

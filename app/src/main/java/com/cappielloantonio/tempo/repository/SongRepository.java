package com.cappielloantonio.tempo.repository;


import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.LocalArtistData;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.library.read.RandomSample;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.FavoriteRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class SongRepository {

    public MutableLiveData<List<Child>> getStarredSongs(boolean random, int size) {
        // No initial value, as in AlbumRepository.getAlbums: an empty list before the answer hid
        // Home's outlined sections at once
        MutableLiveData<List<Child>> starredSongs = new MutableLiveData<>();

        StarredLoader.getInstance().load(starred -> {
            // The synced ones (a new list: the other starred sections share the answer), sampled after
            // filtering (plan deviation 22). None starred is an empty list.
            LocalFilter.songsThen(starred.getSongs(), songs -> {
                if (!random) {
                    starredSongs.setValue(songs);
                } else {
                    Collections.shuffle(songs);
                    starredSongs.setValue(songs.subList(0, Math.min(size, songs.size())));
                }
            });
        });

        return starredSongs;
    }

    /**
     * The song's instant mix from the synced artist data (never the server), without the song: its
     * callers (Continuous Play, the player's mix button) add it after the song playing. Null when
     * there's nothing to mix (an unknown song, no library) or the read fails.
     */
    public MutableLiveData<List<Child>> getInstantMix(String id, int count) {
        MutableLiveData<List<Child>> instantMix = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();

        library.read(() -> db == null ? new ArrayList<Child>() : starred(LocalArtistData.songMix(db, id, count, false)),
                songs -> instantMix.setValue(songs.isEmpty() ? null : songs), () -> instantMix.setValue(null));

        return instantMix;
    }

    public interface SimilarSongsCallback {
        void onSongsAvailable(List<Child> songs);
    }

    /**
     * Songs similar to {@code seed}, without the seed itself: its song mix from the synced artist
     * data (never the server). Always calls back exactly once, with an empty list when nothing was
     * found or the read fails, so callers can tell the user.
     */
    public void getSimilarToTrack(Child seed, int count, SimilarSongsCallback callback) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();

        library.read(() -> db == null ? new ArrayList<Child>() : starred(LocalArtistData.songMix(db, seed.getId(), count, false)),
                callback::onSongsAvailable, () -> callback.onSongsAvailable(new ArrayList<>()));
    }

    /**
     * Up to {@code number} random songs from the local copy (Home's Discover and its Shuffle all);
     * none before the songs are synced. Years, when given, keep only the sampled songs of those
     * years. Answers nothing when the read fails, as a failed request did.
     */
    public MutableLiveData<List<Child>> getRandomSample(int number, Integer fromYear, Integer toYear) {
        MutableLiveData<List<Child>> randomSongsSample = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.SONGS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            if (!ready) return new ArrayList<Child>();
            return starred(ofYears(new RandomSample(db.browseDao(), new Random()).songs(number, lib), fromYear, toYear));
        }, randomSongsSample::setValue, () -> {
        });

        return randomSongsSample;
    }

    /**
     * Up to {@code number} random songs of the genre from the local copy (the genre page and the
     * genre mix); none before the songs are synced. Years, when given, keep only the sampled songs
     * of those years. Answers nothing when the read fails.
     */
    public MutableLiveData<List<Child>> getRandomSampleWithGenre(int number, Integer fromYear, Integer toYear, String genre) {
        return getRandomSampleWithGenre(number, fromYear, toYear, genre, () -> {
        });
    }

    /**
     * As {@link #getRandomSampleWithGenre(int, Integer, Integer, String)}, for a page that tells the
     * user when its list can't load: a failed read runs {@code onFailure} instead.
     */
    public MutableLiveData<List<Child>> getRandomSampleWithGenre(int number, Integer fromYear, Integer toYear, String genre, Runnable onFailure) {
        MutableLiveData<List<Child>> randomSongsSample = new MutableLiveData<>();
        readGenreSample(number, fromYear, toYear, genre, randomSongsSample::setValue, onFailure);
        return randomSongsSample;
    }

    /**
     * Up to {@code count} random songs of {@code genre} from the local copy, for the genre instant
     * mix. Always calls back exactly once, on the main thread: an empty list when the songs aren't
     * synced, the genre is unknown or the read fails.
     */
    public void getGenreMix(String genre, int count, SimilarSongsCallback callback) {
        readGenreSample(count, null, null, genre, callback::onSongsAvailable, () -> callback.onSongsAvailable(new ArrayList<>()));
    }

    // The genre page's sample and the genre mix: one read of the local copy
    private static void readGenreSample(int number, Integer fromYear, Integer toYear, String genre, Consumer<List<Child>> onSongs, Runnable onFailure) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.SONGS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            if (!ready || genre == null) return new ArrayList<Child>();
            return starred(ofYears(new RandomSample(db.browseDao(), new Random()).songsOfGenre(genre, number, lib), fromYear, toYear));
        }, onSongs::accept, onFailure);
    }

    // The songs of those years, mapped; no bound given keeps them all
    private static List<Child> ofYears(List<SongRow> rows, Integer fromYear, Integer toYear) {
        List<Child> songs = new ArrayList<>();
        for (SongRow row : rows) {
            if (fromYear != null && row.getYear() < fromYear) continue;
            if (toYear != null && row.getYear() > toYear) continue;
            songs.add(LocalMapping.song(row));
        }
        return songs;
    }

    private static List<Child> starred(List<Child> songs) {
        return LocalStarred.apply(songs, FavoriteRegistry.Kind.SONG);
    }

    public void scrobble(String id, boolean submission) {
        // The server counts a play only for a submission; so does the local copy
        if (submission && id != null) LocalListening.played(id, System.currentTimeMillis());
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .scrobble(id, submission)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void setRating(String id, int rating) {
        LocalListening.songRated(id, rating);
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    /**
     * Songs of every genre in {@code genres} (names) from the local copy, genre by genre in that
     * order, up to 500 random ones each as the genre requests were, each song once (a song tagged
     * with two of the genres comes with the first). None before the songs are synced, nor for a
     * failed read.
     */
    public MutableLiveData<List<Child>> getSongsByGenres(ArrayList<String> genres) {
        MutableLiveData<List<Child>> songsByGenre = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.SONGS);
        Integer lib = ready ? library.libraryFilter() : null;
        List<String> names = new ArrayList<>(genres);

        library.read(() -> {
            List<Child> songs = new ArrayList<>();
            if (!ready) return songs;
            RandomSample sample = new RandomSample(db.browseDao(), new Random());
            Set<String> seen = new HashSet<>();
            for (String genre : names) {
                for (SongRow row : sample.songsOfGenre(genre, 500, lib)) {
                    if (seen.add(row.getId())) songs.add(LocalMapping.song(row));
                }
            }
            return starred(songs);
        }, songsByGenre::setValue, () -> songsByGenre.setValue(new ArrayList<>()));

        return songsByGenre;
    }

    /** The song (null when the reply has none); nothing when the request fails. */
    public MutableLiveData<Child> getSong(String id) {
        MutableLiveData<Child> song = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSong(id)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null) song.setValue(response.getSong());
                }));

        return song;
    }

    public MutableLiveData<String> getSongLyrics(Child song) {
        MutableLiveData<String> lyrics = new MutableLiveData<>(null);

        App.getSubsonicClientInstance(false)
                .getMediaRetrievalClient()
                .getLyrics(song.getArtist(), song.getTitle())
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getLyrics() != null) {
                            lyrics.setValue(response.body().getSubsonicResponse().getLyrics().getValue());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });

        return lyrics;
    }
}

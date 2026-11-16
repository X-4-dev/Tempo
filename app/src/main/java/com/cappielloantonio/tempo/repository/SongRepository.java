package com.cappielloantonio.tempo.repository;


import androidx.annotation.Nullable;
import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.BrowseDao;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.library.read.RandomSample;
import com.cappielloantonio.tempo.library.read.SameAudio;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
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

    @NonNull
    public MutableLiveData<List<Child>> getStarredSongs(boolean random, int size) {
        // No initial value, as in AlbumRepository.getAlbums: an empty list before the answer hid
        // Home's outlined sections at once
        MutableLiveData<List<Child>> starredSongs = new MutableLiveData<>();

        StarredLoader.getInstance().load(starred -> {
            if (starred == null) {
                starredSongs.setValue(null);
                return;
            }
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

    public interface SimilarSongsCallback {
        void onSongsAvailable(List<Child> songs);
    }

    /**
     * Up to {@code number} random songs from the local copy (Home's Discover and its Shuffle all);
     * none before the songs are synced. Years, when given, keep only the sampled songs of those
     * years. One copy of each recording (T8), so it may come back a few short. Null when the read
     * fails.
     */
    @NonNull
    public MutableLiveData<List<Child>> getRandomSample(int number, Integer fromYear, Integer toYear) {
        return LocalQuery.load((db, lib) -> {
            BrowseDao dao = db.browseDao();
            return starred(SameAudio.dropRepeats(dao, ofYears(new RandomSample(dao, new Random()).songs(number, lib), fromYear, toYear)));
        }, new ArrayList<>(), Stage.SONGS);
    }

    /**
     * Up to {@code number} random songs of the genre from the local copy (the genre page and the
     * genre mix); none before the songs are synced. Years, when given, keep only the sampled songs
     * of those years. Same-audio repeats stay: the page pages on, and a page cut short would read as
     * the genre's last. Answers nothing when the read fails.
     */
    @NonNull
    public MutableLiveData<List<Child>> getRandomSampleWithGenre(int number, Integer fromYear, Integer toYear, String genre) {
        return getRandomSampleWithGenre(number, fromYear, toYear, genre, () -> {
        });
    }

    /**
     * As {@link #getRandomSampleWithGenre(int, Integer, Integer, String)}, for a page that tells the
     * user when its list can't load: a failed read runs {@code onFailure} instead.
     */
    @NonNull
    public MutableLiveData<List<Child>> getRandomSampleWithGenre(int number, Integer fromYear, Integer toYear, String genre, Runnable onFailure) {
        return getRandomSampleWithGenre(number, fromYear, toYear, genre, Collections.emptySet(), onFailure);
    }

    /** A page's next songs: none of {@code leftOut}, so fewer than asked for means the genre's last. */
    @NonNull
    public MutableLiveData<List<Child>> getRandomSampleWithGenre(int number, Integer fromYear, Integer toYear, String genre, Set<String> leftOut, Runnable onFailure) {
        MutableLiveData<List<Child>> randomSongsSample = new MutableLiveData<>();
        readGenreSample(number, fromYear, toYear, genre, leftOut, false, randomSongsSample::setValue, onFailure);
        return randomSongsSample;
    }

    /**
     * Up to {@code count} random songs of {@code genre} from the local copy, for the genre instant
     * mix, one copy of each recording (T8), so it may come back a few short. Always calls back
     * exactly once, on the main thread: an empty list when the songs aren't synced, the genre is
     * unknown or the read fails.
     */
    public void getGenreMix(String genre, int count, @NonNull SimilarSongsCallback callback) {
        readGenreSample(count, null, null, genre, Collections.emptySet(), true, callback::onSongsAvailable, () -> callback.onSongsAvailable(new ArrayList<>()));
    }

    // The genre page's sample and the genre mix (without a recording's repeats): one read of the local copy
    private static void readGenreSample(int number, Integer fromYear, Integer toYear, String genre, Set<String> leftOut, boolean dropRepeats, Consumer<List<Child>> onSongs, Runnable onFailure) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.SONGS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            if (!ready || genre == null) return new ArrayList<Child>();
            BrowseDao dao = db.browseDao();
            List<Child> songs = ofYears(new RandomSample(dao, new Random()).songsOfGenre(genre, number, lib, leftOut), fromYear, toYear);
            return starred(dropRepeats ? SameAudio.dropRepeats(dao, songs) : songs);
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

    public void scrobble(@Nullable String id, boolean submission) {
        // The server counts a play only for a submission; so does the local copy
        if (submission && id != null) LocalListening.played(id, System.currentTimeMillis());
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .scrobble(id, submission)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    /** The song; null when the reply has none or the request fails. */
    @NonNull
    public MutableLiveData<Child> getSong(String id) {
        MutableLiveData<Child> song = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSong(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> song.setValue(response != null ? response.getSong() : null)));

        return song;
    }

    @NonNull
    public MutableLiveData<String> getSongLyrics(@NonNull Child song) {
        MutableLiveData<String> lyrics = new MutableLiveData<>(null);

        App.getSubsonicClientInstance(false)
                .getMediaRetrievalClient()
                .getLyrics(song.getArtist(), song.getTitle())
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        // A reply with "subsonic-response": null parses to null (code health DATA-5)
                        SubsonicResponse answer = response.isSuccessful() && response.body() != null ? response.body().getSubsonicResponse() : null;
                        if (answer != null && answer.getLyrics() != null) {
                            lyrics.setValue(answer.getLyrics().getValue());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });

        return lyrics;
    }
}

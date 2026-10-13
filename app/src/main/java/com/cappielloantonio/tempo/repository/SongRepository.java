package com.cappielloantonio.tempo.repository;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class SongRepository {
    private static final String TAG = "SongRepository";

    public MutableLiveData<List<Child>> getStarredSongs(boolean random, int size) {
        MutableLiveData<List<Child>> starredSongs = new MutableLiveData<>(Collections.emptyList());

        StarredLoader.getInstance().load(starred -> {
            if (starred.getSongs() == null) return;

            // A copy: the other starred sections share these lists.
            List<Child> songs = new ArrayList<>(starred.getSongs());
            if (!random) {
                starredSongs.setValue(songs);
            } else {
                Collections.shuffle(songs);
                starredSongs.setValue(songs.subList(0, Math.min(size, songs.size())));
            }
        });

        return starredSongs;
    }

    /** The similar songs (null when the reply has none), null too when the request fails; nothing on an HTTP error. */
    public MutableLiveData<List<Child>> getInstantMix(String id, int count) {
        MutableLiveData<List<Child>> instantMix = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSimilarSongs2(id, count)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getSimilarSongs2() != null) {
                        instantMix.setValue(response.getSimilarSongs2().getSongs());
                    }
                }, () -> instantMix.setValue(null)));

        return instantMix;
    }

    public interface SimilarSongsCallback {
        void onSongsAvailable(List<Child> songs);
    }

    /**
     * Songs similar to {@code seed}, without the seed itself: the track's own similar songs,
     * or the artist's when the track has none or the request fails. Always calls back exactly
     * once, with an empty list when nothing was found, so callers can tell the user.
     */
    public void getSimilarToTrack(Child seed, int count, SimilarSongsCallback callback) {
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSimilarSongs(seed.getId(), count)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    List<Child> songs = response != null && response.getSimilarSongs() != null && response.getSimilarSongs().getSongs() != null
                            ? withoutSeed(response.getSimilarSongs().getSongs(), seed.getId(), count)
                            : new ArrayList<>();

                    if (!songs.isEmpty()) {
                        callback.onSongsAvailable(songs);
                    } else {
                        getSimilarToArtist(seed, count, callback);
                    }
                }, () -> {
                    Log.e(TAG, "getSimilarToTrack: no reply");
                    getSimilarToArtist(seed, count, callback);
                }));
    }

    private void getSimilarToArtist(Child seed, int count, SimilarSongsCallback callback) {
        String artistId = seed.getArtistId();
        if (artistId == null || artistId.isEmpty()) {
            callback.onSongsAvailable(new ArrayList<>());
            return;
        }

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSimilarSongs2(artistId, count)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null) Log.e(TAG, "getSimilarToArtist: no answer");
                    callback.onSongsAvailable(response != null && response.getSimilarSongs2() != null && response.getSimilarSongs2().getSongs() != null
                            ? withoutSeed(response.getSimilarSongs2().getSongs(), seed.getId(), count)
                            : new ArrayList<>());
                }));
    }

    /**
     * At most {@code count} of {@code songs}, dropping the seed and repeats. Returns a new
     * mutable list.
     */
    static List<Child> withoutSeed(List<Child> songs, String seedId, int count) {
        List<Child> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        seen.add(seedId);
        for (Child song : songs) {
            if (result.size() >= count) break;
            if (seen.add(song.getId())) {
                result.add(song);
            }
        }
        return result;
    }

    public MutableLiveData<List<Child>> getRandomSample(int number, Integer fromYear, Integer toYear) {
        MutableLiveData<List<Child>> randomSongsSample = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getRandomSongs(number, fromYear, toYear)
                .enqueue(SubsonicCallbacks.onReply(response -> randomSongsSample.setValue(randomSongs(response))));

        return randomSongsSample;
    }

    public MutableLiveData<List<Child>> getRandomSampleWithGenre(int number, Integer fromYear, Integer toYear, String genre) {
        MutableLiveData<List<Child>> randomSongsSample = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getRandomSongs(number, fromYear, toYear, genre)
                .enqueue(SubsonicCallbacks.onReply(response -> randomSongsSample.setValue(randomSongs(response))));

        return randomSongsSample;
    }

    /**
     * As {@link #getRandomSample(int, Integer, Integer)}, for a page that tells the user when its
     * list can't load: answers nothing and runs {@code onFailure} instead (see
     * {@link #randomSongsOrFailure}).
     */
    public MutableLiveData<List<Child>> getRandomSample(int number, Integer fromYear, Integer toYear, Runnable onFailure) {
        MutableLiveData<List<Child>> randomSongsSample = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getRandomSongs(number, fromYear, toYear)
                .enqueue(randomSongsOrFailure(randomSongsSample, onFailure));

        return randomSongsSample;
    }

    /** As {@link #getRandomSample(int, Integer, Integer, Runnable)}, for one genre. */
    public MutableLiveData<List<Child>> getRandomSampleWithGenre(int number, Integer fromYear, Integer toYear, String genre, Runnable onFailure) {
        MutableLiveData<List<Child>> randomSongsSample = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getRandomSongs(number, fromYear, toYear, genre)
                .enqueue(randomSongsOrFailure(randomSongsSample, onFailure));

        return randomSongsSample;
    }

    /**
     * The reply's songs into {@code target}, or {@code onFailure} when there are none to give: no
     * reply (no network, a timeout, an answer that couldn't be read), an HTTP error, or the
     * server's refusal. Without it a page waited for ever on a request that had failed.
     */
    private static Callback<ApiResponse> randomSongsOrFailure(MutableLiveData<List<Child>> target, Runnable onFailure) {
        return SubsonicCallbacks.onReply(response -> {
            if (response == null || ResponseStatus.FAILED.equals(response.getStatus())) {
                Log.e(TAG, "getRandomSongs: " + (response == null ? "HTTP error" : "refused by the server"));
                onFailure.run();
            } else {
                target.setValue(randomSongs(response));
            }
        }, failure -> {
            Log.e(TAG, "getRandomSongs: no reply", failure);
            onFailure.run();
        });
    }

    // A new list: the reply's songs, or none for a reply without them or an HTTP error
    private static List<Child> randomSongs(SubsonicResponse response) {
        List<Child> songs = new ArrayList<>();
        if (response != null && response.getRandomSongs() != null && response.getRandomSongs().getSongs() != null) {
            songs.addAll(response.getRandomSongs().getSongs());
        }
        return songs;
    }

    public void scrobble(String id, boolean submission) {
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .scrobble(id, submission)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public void setRating(String id, int rating) {
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    public MutableLiveData<List<Child>> getSongsByGenre(String id, int page) {
        MutableLiveData<List<Child>> songsByGenre = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getSongsByGenre(id, 100, 100 * page)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getSongsByGenre() != null) {
                        songsByGenre.setValue(response.getSongsByGenre().getSongs());
                    }
                }));

        return songsByGenre;
    }

    /**
     * The songs of every genre in {@code genresId}, genre by genre in that order, each song once
     * (a song tagged with two of the genres is in both answers). Answers once every genre has, a
     * failed one adding nothing. Each genre's answer used to replace the last one, so the list
     * showed whichever genre happened to answer last.
     */
    public MutableLiveData<List<Child>> getSongsByGenres(ArrayList<String> genresId) {
        MutableLiveData<List<Child>> songsByGenre = new MutableLiveData<>();
        if (genresId.isEmpty()) {
            songsByGenre.setValue(new ArrayList<>());
            return songsByGenre;
        }

        List<List<Child>> songsPerGenre = new ArrayList<>(Collections.nCopies(genresId.size(), Collections.<Child>emptyList()));
        int[] pending = {genresId.size()};

        // Answers come on the main thread, so the count needs no lock
        Runnable onGenreDone = () -> {
            if (--pending[0] > 0) return;

            List<Child> songs = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (List<Child> genre : songsPerGenre) {
                for (Child song : genre) {
                    if (seen.add(song.getId())) songs.add(song);
                }
            }
            songsByGenre.setValue(songs);
        };

        for (int i = 0; i < genresId.size(); i++) {
            int slot = i;
            App.getSubsonicClientInstance(false)
                    .getAlbumSongListClient()
                    .getSongsByGenre(genresId.get(i), 500, 0)
                    .enqueue(SubsonicCallbacks.onAnswer(response -> {
                        if (response != null && response.getSongsByGenre() != null && response.getSongsByGenre().getSongs() != null) {
                            songsPerGenre.set(slot, response.getSongsByGenre().getSongs());
                        }
                        onGenreDone.run();
                    }));
        }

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

package com.cappielloantonio.tempo.repository;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2;
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.IndexID3;
import com.cappielloantonio.tempo.util.ArtistSongs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ArtistRepository {
    private final AlbumRepository albumRepository;

    public ArtistRepository() {
        this.albumRepository = new AlbumRepository();
    }

    public interface ArtistSongsCallback {
        void onSongsCollected(List<Child> songs);
    }

    public MutableLiveData<List<ArtistID3>> getStarredArtists(boolean random, int size) {
        MutableLiveData<List<ArtistID3>> starredArtists = new MutableLiveData<>(new ArrayList<>());

        StarredLoader.getInstance().load(starred -> {
            if (starred.getArtists() == null) return;

            // A copy: the other starred sections share these lists. The starred answer already has
            // each artist's name, cover and album count, which is all the starred lists show, so no
            // getArtist request per artist.
            List<ArtistID3> artists = new ArrayList<>(starred.getArtists());
            if (random) {
                Collections.shuffle(artists);
                artists = new ArrayList<>(artists.subList(0, Math.min(size, artists.size())));
            }

            starredArtists.setValue(artists);
            fetchMissingCovers(artists, starredArtists);
        });

        return starredArtists;
    }

    /*
     * The cover is optional in the starred answer. Navidrome always sends it, but for a server that
     * leaves it out, the artists without one are fetched and replaced as their details arrive.
     */
    private void fetchMissingCovers(List<ArtistID3> artists, MutableLiveData<List<ArtistID3>> list) {
        for (ArtistID3 artist : artists) {
            if (artist.getCoverArtId() != null || artist.getId() == null) continue;

            fetchArtist(artist.getId(), details -> {
                List<ArtistID3> shown = list.getValue();
                if (details == null || shown == null) return;

                // A new list, so adapters holding the old one are not changed under them.
                List<ArtistID3> updated = new ArrayList<>(shown);
                for (int i = 0; i < updated.size(); i++) {
                    if (artist.getId().equals(updated.get(i).getId())) updated.set(i, details);
                }
                list.setValue(updated);
            });
        }
    }

    /*
     * Random artists, taken from the artists of random albums. getArtists returns every artist in
     * the library (14 MB of JSON for ~30k artists), which made the Library page wait seconds for a
     * sample of ten. Artists with more albums are a little more likely to be picked.
     */
    public MutableLiveData<List<ArtistID3>> getRandomArtists(int size) {
        MutableLiveData<List<ArtistID3>> listLiveArtists = new MutableLiveData<>();

        // Twice the size, so duplicate artists and albums without an artist id still leave enough.
        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2("random", size * 2, 0, null, null)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            List<AlbumID3> albums = response.body().getSubsonicResponse().getAlbumList2() != null
                                    ? response.body().getSubsonicResponse().getAlbumList2().getAlbums()
                                    : null;

                            List<String> artistIds = sampleArtistIds(albums, size);
                            boolean missingIds = albums != null && albums.stream()
                                    .anyMatch(album -> album.getArtistId() == null || album.getArtistId().isEmpty());
                            if (artistIds.size() < size && missingIds) {
                                // artistId is optional in album lists, and this server left it out
                                // of some, so the sample came up short. Pick from the full artist
                                // index as before.
                                sampleFromArtistIndex(size, listLiveArtists);
                            } else {
                                getArtistInfoByIds(artistIds, listLiveArtists);
                            }
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                    }
                });

        return listLiveArtists;
    }

    private void sampleFromArtistIndex(int size, MutableLiveData<List<ArtistID3>> listLiveArtists) {
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtists()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (!response.isSuccessful() || response.body() == null) return;

                        List<String> artistIds = new ArrayList<>();
                        if (response.body().getSubsonicResponse().getArtists() != null && response.body().getSubsonicResponse().getArtists().getIndices() != null) {
                            for (IndexID3 index : response.body().getSubsonicResponse().getArtists().getIndices()) {
                                if (index.getArtists() == null) continue;
                                for (ArtistID3 artist : index.getArtists()) artistIds.add(artist.getId());
                            }
                        }

                        Collections.shuffle(artistIds);
                        getArtistInfoByIds(artistIds.subList(0, Math.min(size, artistIds.size())), listLiveArtists);
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                    }
                });
    }

    static List<String> sampleArtistIds(List<AlbumID3> albums, int size) {
        if (albums == null) return Collections.emptyList();

        return albums.stream()
                .map(AlbumID3::getArtistId)
                .filter(id -> id != null && !id.isEmpty())
                .distinct()
                .limit(size)
                .collect(Collectors.toList());
    }

    /*
     * Method that returns essential artist information (cover, album number, etc.)
     */
    /**
     * Posts the artists once every request has answered, in the order of {@code artistIds} and
     * without the ones that failed. Posting each as it arrived redrew the list ten times, and a
     * refresh emptied it first.
     */
    private void getArtistInfoByIds(List<String> artistIds, MutableLiveData<List<ArtistID3>> list) {
        if (artistIds.isEmpty()) {
            list.setValue(new ArrayList<>());
            return;
        }

        ArtistID3[] answers = new ArtistID3[artistIds.size()];
        int[] pending = {artistIds.size()};

        for (int i = 0; i < artistIds.size(); i++) {
            int index = i;
            // Answers come on the main thread, so the count needs no lock.
            fetchArtist(artistIds.get(i), artist -> {
                answers[index] = artist;
                if (--pending[0] > 0) return;

                List<ArtistID3> artists = new ArrayList<>();
                for (ArtistID3 answer : answers) {
                    if (answer != null) artists.add(answer);
                }
                list.setValue(artists);
            });
        }
    }

    // Recent getArtist answers, shared by every getArtist sent through fetchArtist (all of this
    // class's and AlbumRepository's; Android Auto's AutomotiveRepository still sends its own).
    // Opening an artist from an album page or the player asked for the artist to have something to
    // open, then the artist page asked for the same artist again straight away for its albums. An
    // answer this recent is reused.
    private static final long ARTIST_MEMO_MS = 60_000;
    // Room for Library's ten-artist sample (getArtistInfoByIds) plus the artists the user opened,
    // so loading the sample doesn't push those out.
    @VisibleForTesting
    static final int ARTIST_MEMO_SIZE = 24;

    // Hands a remembered answer over the way a network answer comes: on the main thread, after
    // fetchArtist has returned. Callers then see one timing, and a LiveData they return is never
    // already holding its answer (observeAnswer would take it for a placeholder). Tests replace it.
    @VisibleForTesting
    static Executor rememberedAnswers = new Handler(Looper.getMainLooper())::post;

    private static final class MemoArtist {
        final ArtistWithAlbumsID3 artist;
        final long at;

        MemoArtist(ArtistWithAlbumsID3 artist, long at) {
            this.artist = artist;
            this.at = at;
        }
    }

    // Access order: an artist read again from the memo is kept over ones only fetched once, such as
    // an older Library sample.
    private static final Map<String, MemoArtist> artistMemo = new LinkedHashMap<String, MemoArtist>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, MemoArtist> eldest) {
            return size() > ARTIST_MEMO_SIZE;
        }
    };

    // Bumped by forgetArtists, so an answer to a request sent before then (to the previous server
    // or account) is not remembered.
    private static int memoGeneration = 0;

    /** A getArtist answer for this artist from the last minute, or null. */
    @Nullable
    private static synchronized ArtistWithAlbumsID3 memoArtist(String id) {
        MemoArtist memo = artistMemo.get(id);
        if (memo == null) return null;
        if (SystemClock.elapsedRealtime() - memo.at >= ARTIST_MEMO_MS) {
            artistMemo.remove(id);
            return null;
        }
        return memo.artist;
    }

    private static synchronized int memoGeneration() {
        return memoGeneration;
    }

    private static synchronized void rememberArtist(String id, ArtistWithAlbumsID3 artist, int generation) {
        if (id == null || artist == null || generation != memoGeneration) return;

        long now = SystemClock.elapsedRealtime();
        // Expired answers would otherwise stay in memory, full album lists and all, until their
        // artist is asked for again or pushed out.
        artistMemo.values().removeIf(memo -> now - memo.at >= ARTIST_MEMO_MS);
        artistMemo.put(id, new MemoArtist(artist, now));
    }

    /** Drops the remembered artists, as when the server or account changes. */
    public static synchronized void forgetArtists() {
        artistMemo.clear();
        memoGeneration++;
    }

    interface ArtistAnswer {
        /**
         * @param artist the artist, or null when the lookup failed (HTTP, API error, unknown
         *               artist or no network). A remembered artist is shared: copy its album list
         *               before changing it.
         */
        void onArtist(@Nullable ArtistWithAlbumsID3 artist);
    }

    /**
     * getArtist, answered from the memo when the artist was fetched in the last minute. Answers
     * once, on the main thread, always after this returns.
     */
    static void fetchArtist(String id, ArtistAnswer onAnswer) {
        ArtistWithAlbumsID3 remembered = memoArtist(id);
        if (remembered != null) {
            rememberedAnswers.execute(() -> onAnswer.onArtist(remembered));
            return;
        }

        int generation = memoGeneration();
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtist(id)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        ArtistWithAlbumsID3 artist = response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse() != null
                                ? response.body().getSubsonicResponse().getArtist() : null;
                        rememberArtist(id, artist, generation);
                        onAnswer.onArtist(artist);
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        onAnswer.onArtist(null);
                    }
                });
    }

    /** The artist, or null when the lookup fails (HTTP, API error, unknown artist or no network). */
    public MutableLiveData<ArtistID3> getArtistInfo(String id) {
        MutableLiveData<ArtistID3> artist = new MutableLiveData<>();
        fetchArtist(id, artist::setValue);
        return artist;
    }

    public MutableLiveData<ArtistInfo2> getArtistFullInfo(String id) {
        MutableLiveData<ArtistInfo2> artistFullInfo = new MutableLiveData<>(null);

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtistInfo2(id)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getArtistInfo2() != null) {
                            artistFullInfo.setValue(response.body().getSubsonicResponse().getArtistInfo2());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });

        return artistFullInfo;
    }

    public void setRating(String id, int rating) {
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {

                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });
    }

    /** As {@link #getArtistInfo(String)}, but answers nothing when the lookup fails. */
    public MutableLiveData<ArtistID3> getArtist(String id) {
        MutableLiveData<ArtistID3> artist = new MutableLiveData<>();
        fetchArtist(id, answer -> {
            if (answer != null) artist.setValue(answer);
        });
        return artist;
    }

    public MutableLiveData<List<Child>> getInstantMix(ArtistID3 artist, int count) {
        MutableLiveData<List<Child>> instantMix = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSimilarSongs2(artist.getId(), count)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getSimilarSongs2() != null) {
                            instantMix.setValue(response.body().getSubsonicResponse().getSimilarSongs2().getSongs());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {

                    }
                });

        return instantMix;
    }

    /**
     * As {@link #getRandomSong(ArtistID3, int)}, from an album list the caller already has, such
     * as the artist page's, so the artist is not asked for again.
     */
    public MutableLiveData<List<Child>> getRandomSong(List<AlbumID3> albums, int count) {
        MutableLiveData<List<Child>> randomSongs = new MutableLiveData<>();
        randomSongsFromAlbums(new ArrayList<>(albums), count, randomSongs);
        return randomSongs;
    }

    private void randomSongsFromAlbums(List<AlbumID3> albums, int count, MutableLiveData<List<Child>> randomSongs) {
        // Answered, so the caller shows its "no tracks" toast; Shuffle used to do nothing at all
        if (albums.isEmpty()) {
            Log.d("ArtistRepository", "No albums found in artist response");
            randomSongs.setValue(new ArrayList<>());
            return;
        }

        Collections.shuffle(albums);
        int[] counts = albums.stream().mapToInt(album -> album.getSongCount() != null ? album.getSongCount() : 0).toArray();
        Arrays.parallelPrefix(counts, Integer::sum);
        int multiplier = 4; // get more than the limit so we can shuffle them
        int albumLimit = 0;
        while (albumLimit < albums.size() && counts[albumLimit] < count * multiplier)
            albumLimit++;
        // Include the album that crosses the target, so a single large album is never dropped
        albumLimit = Math.min(albumLimit + 1, albums.size());
        Log.d("ArtistRepository", String.format("Retaining %d/%d albums", albumLimit, albums.size()));

        albumRepository.getTracksOfAlbums(albums.stream().limit(albumLimit).collect(Collectors.toList()), songs -> {
            Collections.shuffle(songs);
            randomSongs.setValue(songs.stream().limit(count).collect(Collectors.toList()));
        });
    }

    public MutableLiveData<List<Child>> getRandomSong(ArtistID3 artist, int count) {
        MutableLiveData<List<Child>> randomSongs = new MutableLiveData<>();

        fetchArtist(artist.getId(), answer -> {
            if (answer == null || answer.getAlbums() == null) {
                Log.d("ArtistRepository", "Failed to get artist info");
                randomSongs.setValue(new ArrayList<>());
                return;
            }
            // A copy: the list is shuffled, and a remembered answer keeps its album order.
            randomSongsFromAlbums(new ArrayList<>(answer.getAlbums()), count, randomSongs);
        });

        return randomSongs;
    }

    /**
     * All of the artist's songs, for adding to the queue or a playlist (B9, Tempus c8c28d44):
     * album by album in the server's order, in track order within each, and on compilations only
     * the artist's own tracks. Answers an empty list when the artist can't be loaded.
     */
    public MutableLiveData<List<Child>> getArtistAllSongs(String artistId) {
        MutableLiveData<List<Child>> allSongs = new MutableLiveData<>();
        getArtistAllSongs(artistId, allSongs::setValue);
        return allSongs;
    }

    /** As {@link #getArtistAllSongs(String)}, answered once on the main thread. */
    public void getArtistAllSongs(String artistId, ArtistSongsCallback callback) {
        fetchArtist(artistId, artist -> {
            if (artist == null || artist.getAlbums() == null || artist.getAlbums().isEmpty()) {
                callback.onSongsCollected(new ArrayList<>());
                return;
            }

            String name = artist.getName();
            albumRepository.getTracksOfAlbums(artist.getAlbums(), songs ->
                    callback.onSongsCollected(ArtistSongs.ownTracks(songs, artistId, name)));
        });
    }

    public MutableLiveData<List<Child>> getTopSongs(String artistName, int count) {
        MutableLiveData<List<Child>> topSongs = new MutableLiveData<>(new ArrayList<>());

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getTopSongs(artistName, count)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        List<Child> fetched = null;
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse() != null && response.body().getSubsonicResponse().getTopSongs() != null) {
                            fetched = response.body().getSubsonicResponse().getTopSongs().getSongs();
                        }
                        // A new list even when empty, so callers can tell the answer from the placeholder
                        topSongs.setValue(fetched != null ? fetched : new ArrayList<>());
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        topSongs.setValue(new ArrayList<>());
                    }
                });

        return topSongs;
    }
}

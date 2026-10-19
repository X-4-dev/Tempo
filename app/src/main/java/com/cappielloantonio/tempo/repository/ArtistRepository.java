package com.cappielloantonio.tempo.repository;

import android.util.Log;
import androidx.annotation.Nullable;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.db.ArtistRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.library.read.RandomSample;
import com.cappielloantonio.tempo.library.read.UserFields;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2;
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.ArtistMix;
import com.cappielloantonio.tempo.util.ArtistSongs;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class ArtistRepository {
    private final AlbumRepository albumRepository;

    public ArtistRepository() {
        this.albumRepository = new AlbumRepository();
    }

    public interface ArtistSongsCallback {
        void onSongsCollected(List<Child> songs);
    }

    public MutableLiveData<List<ArtistID3>> getStarredArtists(boolean random, int size) {
        // No initial value, as in AlbumRepository.getAlbums: an empty list before the answer hid
        // Home's outlined sections at once
        MutableLiveData<List<ArtistID3>> starredArtists = new MutableLiveData<>();

        StarredLoader.getInstance().load(starred -> {
            // A copy: the other starred sections share these lists. The starred answer already has
            // each artist's name, cover and album count, which is all the starred lists show, so no
            // getArtist request per artist. None starred is an empty list.
            // Only the synced ones, sampled after filtering (plan deviation 22).
            LocalFilter.artistsThen(starred.getArtists(), synced -> {
                List<ArtistID3> artists = synced;
                if (random) {
                    Collections.shuffle(artists);
                    artists = new ArrayList<>(artists.subList(0, Math.min(size, artists.size())));
                }

                starredArtists.setValue(artists);
                fetchMissingCovers(artists, starredArtists);
            });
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

    /**
     * Random artists, the album artists of random local albums (twice the size, so duplicates still
     * leave enough). Artists with more albums are a little more likely to be picked. Before the
     * artists and albums are synced, none.
     */
    public MutableLiveData<List<ArtistID3>> getRandomArtists(int size) {
        MutableLiveData<List<ArtistID3>> listLiveArtists = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ARTISTS) && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            if (!ready) return new ArrayList<ArtistID3>();
            List<String> ids = new ArrayList<>();
            for (AlbumRow album : new RandomSample(db.browseDao(), new Random()).albums(size * 2, lib, null, null, Collections.emptySet())) {
                if (album.getAlbumArtistId() != null && !ids.contains(album.getAlbumArtistId())) ids.add(album.getAlbumArtistId());
                if (ids.size() >= size) break;
            }
            return artistsByIds(db, ids);
        }, listLiveArtists::setValue, () -> {
        });

        return listLiveArtists;
    }

    /**
     * As {@link #getRandomArtists(int)}, from random albums the caller already has: Library's album
     * sample and artist sample share one random album list. Artists that aren't synced are left out.
     */
    public MutableLiveData<List<ArtistID3>> getArtistsOfAlbums(List<AlbumID3> albums, int size) {
        MutableLiveData<List<ArtistID3>> listLiveArtists = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ARTISTS);
        List<String> ids = sampleArtistIds(albums, size);

        library.read(() -> ready ? artistsByIds(db, ids) : new ArrayList<ArtistID3>(), listLiveArtists::setValue, () -> {
        });

        return listLiveArtists;
    }

    /** The stored artists among {@code ids}, in their order, with their stars. Blocking. */
    private static List<ArtistID3> artistsByIds(LibraryDatabase db, List<String> ids) {
        List<ArtistID3> artists = new ArrayList<>();
        for (String id : ids) {
            ArtistRow row = db.browseDao().artist(id);
            if (row != null) artists.add(LocalMapping.artist(row));
        }
        return LocalStarred.apply(artists, FavoriteRegistry.Kind.ARTIST);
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

    interface ArtistAnswer {
        /** @param artist the artist with its albums, or null when it isn't synced or the read failed. */
        void onArtist(@Nullable ArtistWithAlbumsID3 artist);
    }

    /**
     * The artist with its albums (newest first, in the active library), from the local copy only
     * (plan deviations 20, 22 and 24): an artist that isn't synced answers null. Answers once, on
     * the main thread, always after this returns.
     */
    static void fetchArtist(String id, ArtistAnswer onAnswer) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ARTISTS) && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            if (!ready || id == null) return null;
            ArtistRow row = db.browseDao().artist(id);
            if (row == null) return null;
            ArtistWithAlbumsID3 artist = LocalMapping.artistWithAlbums(row, db.browseDao().albumsOfArtist(id, lib));
            LocalStarred.apply(Collections.singletonList(artist), FavoriteRegistry.Kind.ARTIST);
            if (artist.getAlbums() != null) LocalStarred.apply(artist.getAlbums(), FavoriteRegistry.Kind.ALBUM);
            return artist;
        }, onAnswer::onArtist, () -> onAnswer.onArtist(null));
    }

    /**
     * One getArtist in the background lane, for the star of an artist the page shows from the local
     * copy: answers {@code local} with the server's star (plan deviation 23); a failure answers nothing.
     */
    public void refreshArtistFields(ArtistID3 local, Consumer<ArtistID3> onFields) {
        if (local == null || local.getId() == null) return;
        SubsonicHttpClient.runInBackground(() -> App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtist(local.getId())
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response != null && response.getArtist() != null) onFields.accept(UserFields.mergeArtist(local, response.getArtist()));
                })));
    }

    /** The artist, or null when it isn't synced or the read fails. */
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
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response == null || response.getArtistInfo2() == null) return;
                    ArtistInfo2 info = response.getArtistInfo2();
                    // Only the synced similar artists (plan deviation 22)
                    if (info.getSimilarArtists() == null || info.getSimilarArtists().isEmpty()) {
                        artistFullInfo.setValue(info);
                        return;
                    }
                    LocalFilter.artistsThen(info.getSimilarArtists(), synced -> {
                        info.setSimilarArtists(synced);
                        artistFullInfo.setValue(info);
                    });
                }));

        return artistFullInfo;
    }

    public void setRating(String id, int rating) {
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    /** As {@link #getArtistInfo(String)}, but answers nothing when the lookup fails. */
    public MutableLiveData<ArtistID3> getArtist(String id) {
        MutableLiveData<ArtistID3> artist = new MutableLiveData<>();
        fetchArtist(id, answer -> {
            if (answer != null) artist.setValue(answer);
        });
        return artist;
    }

    /** What an artist mix tells its caller (see {@link #getArtistMix}). All on the main thread. */
    public interface ArtistMixCallbacks {
        /** The song to play now. Called at most once, and before {@link #onBackfill}. */
        void onFirst(Child first);

        /** The rest of the mix, to add after {@code first}. Called once, after {@link #onFirst}; may be empty. */
        void onBackfill(Child first, List<Child> rest);

        /** No song for a mix at all. Called instead of the other two. */
        void onEmpty();
    }

    /**
     * The artist instant mix ({@link ArtistMix}), synced songs only: the first song as soon as the
     * artist's own top tracks are known, the rest once every related artist has answered.
     * {@code cachedTopSongs} and {@code cachedInfo} are what the artist page already has (synced
     * only already); null (or no top songs) sends the request.
     */
    public void getArtistMix(ArtistID3 artist, @Nullable List<Child> cachedTopSongs, @Nullable ArtistInfo2 cachedInfo, ArtistMixCallbacks callbacks) {
        new ArtistMixRequest(this, artist, cachedTopSongs, cachedInfo, callbacks).start();
    }

    public MutableLiveData<List<Child>> getInstantMix(ArtistID3 artist, int count) {
        MutableLiveData<List<Child>> instantMix = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSimilarSongs2(artist.getId(), count)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response == null || response.getSimilarSongs2() == null) return;
                    List<Child> songs = response.getSimilarSongs2().getSongs();
                    // Only the synced songs (plan deviation 22); none similar stays null
                    if (songs == null) instantMix.setValue(null);
                    else LocalFilter.songsThen(songs, instantMix::setValue);
                }));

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
     * album by album from the local copy (newest first, as the artist page lists them), in track order
     * within each, and on compilations only the artist's own tracks. Answers an empty list when the
     * artist isn't synced.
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
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<Child> fetched = response != null && response.getTopSongs() != null ? response.getTopSongs().getSongs() : null;
                    // A new list even when empty, so callers can tell the answer from the placeholder; only
                    // the synced songs (plan deviation 22)
                    LocalFilter.songsThen(fetched, topSongs::setValue);
                }));

        return topSongs;
    }
}

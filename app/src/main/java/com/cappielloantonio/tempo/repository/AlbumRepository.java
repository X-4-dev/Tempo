package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;
import android.util.Log;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.library.read.RandomSample;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.interfaces.MediaCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.AlbumInfo;
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class AlbumRepository {
    private static final String TAG = "AlbumRepository";

    public MutableLiveData<List<AlbumID3>> getAlbums(String type, int size, Integer fromYear, Integer toYear) {
        // Library's samples come from the local copy; the other lists from the server for now
        if ("random".equals(type)) return getRandomAlbums(size, fromYear, toYear);

        // No initial value, as in PlaylistRepository.getPlaylists: an empty list delivered before
        // the answer made a caller that hides a section on an empty list blank it on every refresh.
        MutableLiveData<List<AlbumID3>> listLiveAlbums = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2(type, size, 0, fromYear, toYear)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<AlbumID3> albums = albumsOf(response);
                    if (albums == null) Log.e(TAG, "getAlbums(" + type + "): no albums in the answer");
                    listLiveAlbums.setValue(albums != null ? albums : new ArrayList<>());
                }));

        return listLiveAlbums;
    }

    private static List<AlbumID3> albumsOf(SubsonicResponse response) {
        return response != null && response.getAlbumList2() != null ? response.getAlbumList2().getAlbums() : null;
    }

    public MutableLiveData<List<AlbumID3>> getStarredAlbums(boolean random, int size) {
        // No initial value, as in getAlbums: an empty list before the answer hid Home's outlined
        // sections at once
        MutableLiveData<List<AlbumID3>> starredAlbums = new MutableLiveData<>();

        StarredLoader.getInstance().load(starred -> {
            // A copy: the other starred sections share these lists. None starred is an empty list.
            List<AlbumID3> albums = starred.getAlbums() != null ? new ArrayList<>(starred.getAlbums()) : new ArrayList<>();
            if (random) {
                Collections.shuffle(albums);
                starredAlbums.setValue(albums.subList(0, Math.min(size, albums.size())));
            } else {
                starredAlbums.setValue(albums);
            }
        });

        return starredAlbums;
    }

    public void setRating(String id, int rating) {
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    /** The album's tracks; an empty list for any failure, so a caller can ask again. */
    public MutableLiveData<List<Child>> getAlbumTracks(String id) {
        MutableLiveData<List<Child>> albumTracks = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbum(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<Child> songs = songsOf(response);
                    albumTracks.setValue(songs != null ? new ArrayList<>(songs) : new ArrayList<>());
                }));

        return albumTracks;
    }

    private static List<Child> songsOf(SubsonicResponse response) {
        return response != null && response.getAlbum() != null ? response.getAlbum().getSongs() : null;
    }

    public interface AlbumsTracksCallback {
        void onSongsCollected(List<Child> songs);
    }

    /**
     * The tracks of every album in [albums], album by album in the given order (the requests run
     * in parallel and answer in any order). An album that fails to load adds nothing. Answered
     * once, on the main thread.
     */
    public void getTracksOfAlbums(List<AlbumID3> albums, AlbumsTracksCallback callback) {
        if (albums == null || albums.isEmpty()) {
            callback.onSongsCollected(new ArrayList<>());
            return;
        }

        List<List<Child>> songsPerAlbum = new ArrayList<>(Collections.nCopies(albums.size(), Collections.<Child>emptyList()));
        AtomicInteger remainingAlbums = new AtomicInteger(albums.size());

        for (int i = 0; i < albums.size(); i++) {
            final int slot = i;
            App.getSubsonicClientInstance(false)
                    .getBrowsingClient()
                    .getAlbum(albums.get(i).getId())
                    .enqueue(SubsonicCallbacks.onAnswer(response -> {
                        List<Child> songs = songsOf(response);
                        synchronized (songsPerAlbum) {
                            if (songs != null) songsPerAlbum.set(slot, songs);
                        }

                        if (remainingAlbums.decrementAndGet() == 0) {
                            List<Child> allSongs = new ArrayList<>();
                            synchronized (songsPerAlbum) {
                                for (List<Child> albumSongs : songsPerAlbum) allSongs.addAll(albumSongs);
                            }
                            callback.onSongsCollected(allSongs);
                        }
                    }));
        }
    }

    public MutableLiveData<List<AlbumID3>> getArtistAlbums(String id) {
        MutableLiveData<List<AlbumID3>> artistsAlbum = new MutableLiveData<>(new ArrayList<>());

        // The album page or the player usually asked for this artist a moment ago to open its page,
        // and that answer carries the albums.
        ArtistRepository.fetchArtist(id, artist -> {
            // Servers leave "album" out for an artist without albums. That is an answer (no
            // albums), not a failure, so the page doesn't keep asking for it.
            if (artist != null) {
                artistsAlbum.setValue(artist.getAlbums() != null ? newestFirst(artist.getAlbums()) : new ArrayList<>());
            }
        });

        return artistsAlbum;
    }

    /** A copy of the albums, newest year first; the list itself may be a remembered answer. */
    private static List<AlbumID3> newestFirst(List<AlbumID3> albums) {
        List<AlbumID3> sorted = new ArrayList<>(albums);
        sorted.sort(Comparator.comparing(AlbumID3::getYear));
        Collections.reverse(sorted);
        return sorted;
    }

    /**
     * The album with its tracks, from one getAlbum. Calls back with null when the request fails.
     */
    public void getAlbumWithSongs(String id, Consumer<AlbumWithSongsID3> onResult) {
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbum(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> onResult.accept(response != null ? response.getAlbum() : null)));
    }

    /** The album; nothing when the request fails. */
    public MutableLiveData<AlbumID3> getAlbum(String id) {
        MutableLiveData<AlbumID3> album = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbum(id)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getAlbum() != null) album.setValue(response.getAlbum());
                }));

        return album;
    }

    /** The album's notes and links; nothing when the request fails. */
    public MutableLiveData<AlbumInfo> getAlbumInfo(String id) {
        MutableLiveData<AlbumInfo> albumInfo = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbumInfo2(id)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getAlbumInfo() != null) albumInfo.setValue(response.getAlbumInfo());
                }));

        return albumInfo;
    }

    public void getInstantMix(AlbumID3 album, int count, MediaCallback callback) {
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSimilarSongs2(album.getId(), count)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<Child> songs = new ArrayList<>();
                    // Servers leave "song" out when nothing is similar; addAll(null) threw on the main thread
                    if (response != null && response.getSimilarSongs2() != null && response.getSimilarSongs2().getSongs() != null) {
                        songs.addAll(response.getSimilarSongs2().getSongs());
                    }

                    callback.onLoadMedia(songs);
                }));
    }

    /**
     * Flashback's decades (plan deviation 16), from the local copy: from the oldest to the newest
     * album year between 1900 and this year. No answer without albums, as for an empty reply.
     */
    public MutableLiveData<List<Integer>> getDecades() {
        MutableLiveData<List<Integer>> decades = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? library.libraryFilter() : null;
        int thisYear = Calendar.getInstance().get(Calendar.YEAR);

        library.read(() -> ready ? db.browseDao().yearRange(lib, thisYear) : null, range -> {
            if (range == null || range.getFirst() == null || range.getLast() == null) return;
            List<Integer> decadeList = new ArrayList<>();
            int startDecade = range.getFirst() - (range.getFirst() % 10);
            int lastDecade = range.getLast() - (range.getLast() % 10);
            while (startDecade <= lastDecade) {
                decadeList.add(startDecade);
                startDecade = startDecade + 10;
            }
            decades.setValue(decadeList);
        }, () -> {
        });

        return decades;
    }

    /** Random albums from the local copy (Library's samples); none before the albums are synced. */
    private MutableLiveData<List<AlbumID3>> getRandomAlbums(int size, Integer fromYear, Integer toYear) {
        MutableLiveData<List<AlbumID3>> listLiveAlbums = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            List<AlbumID3> albums = new ArrayList<>();
            if (!ready) return albums;
            for (AlbumRow row : new RandomSample(db.browseDao(), new Random()).albums(size, lib, fromYear, toYear, Collections.emptySet())) {
                albums.add(LocalMapping.album(row));
            }
            return LocalStarred.apply(albums, FavoriteRegistry.Kind.ALBUM);
        }, listLiveAlbums::setValue, () -> listLiveAlbums.setValue(new ArrayList<>()));

        return listLiveAlbums;
    }
}

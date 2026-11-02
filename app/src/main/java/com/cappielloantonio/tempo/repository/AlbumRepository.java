package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;
import android.util.Log;

import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.LocalArtistData;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.library.read.LocalListeningLists;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.RandomSample;
import com.cappielloantonio.tempo.library.read.UserFields;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

public class AlbumRepository {
    private static final String TAG = "AlbumRepository";

    public MutableLiveData<List<AlbumID3>> getAlbums(String type, int size, Integer fromYear, Integer toYear) {
        // Library's samples and Home's library sections come from the local copy (plan deviation 16);
        // the lists the server ranks by plays from the server
        if ("random".equals(type)) return getRandomAlbums(size, fromYear, toYear);
        if ("newest".equals(type) || "byYear".equals(type)) return getLocalAlbumList(type, size, fromYear, toYear);

        // No initial value, as in PlaylistRepository.getPlaylists: an empty list delivered before
        // the answer made a caller that hides a section on an empty list blank it on every refresh.
        MutableLiveData<List<AlbumID3>> listLiveAlbums = new MutableLiveData<>();

        if ("recent".equals(type)) {
            getRecentlyPlayedAlbums(size, listLiveAlbums);
        } else {
            fetchAlbumList(type, size, fromYear, toYear, listLiveAlbums);
        }
        return listLiveAlbums;
    }

    /**
     * From the local copy once a listening check has run, which also makes it work offline
     * (FOLLOWUPS 1.13, 2); from the server until then.
     */
    private void getRecentlyPlayedAlbums(int size, MutableLiveData<List<AlbumID3>> listLiveAlbums) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        if (db == null) {
            fetchAlbumList("recent", size, null, null, listLiveAlbums);
            return;
        }
        Integer lib = library.libraryFilter();

        library.read(() -> {
            List<AlbumID3> albums = LocalListeningLists.recentlyPlayedAlbums(db, size, lib);
            return Optional.ofNullable(albums != null ? LocalStarred.apply(albums, FavoriteRegistry.Kind.ALBUM) : null);
        }, albums -> {
            if (albums.isPresent()) listLiveAlbums.setValue(albums.get());
            else fetchAlbumList("recent", size, null, null, listLiveAlbums);
        }, () -> fetchAlbumList("recent", size, null, null, listLiveAlbums));
    }

    private void fetchAlbumList(String type, int size, Integer fromYear, Integer toYear, MutableLiveData<List<AlbumID3>> listLiveAlbums) {
        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2(type, size, 0, fromYear, toYear)
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    List<AlbumID3> albums = albumsOf(response);
                    if (albums == null) Log.e(TAG, "getAlbums(" + type + "): no albums in the answer");
                    // Only the synced albums, in the server's order (plan deviation 22)
                    LocalFilter.albumsThen(albums, listLiveAlbums::setValue);
                }));
    }

    private static List<AlbumID3> albumsOf(SubsonicResponse response) {
        return response != null && response.getAlbumList2() != null ? response.getAlbumList2().getAlbums() : null;
    }

    public MutableLiveData<List<AlbumID3>> getStarredAlbums(boolean random, int size) {
        // No initial value, as in getAlbums: an empty list before the answer hid Home's outlined
        // sections at once
        MutableLiveData<List<AlbumID3>> starredAlbums = new MutableLiveData<>();

        StarredLoader.getInstance().load(starred -> {
            if (starred == null) {
                starredAlbums.setValue(null);
                return;
            }
            // The synced ones (a new list: the other starred sections share the answer), sampled after
            // filtering so a sample isn't short of synced albums. None starred is an empty list.
            LocalFilter.albumsThen(starred.getAlbums(), albums -> {
                if (random) {
                    Collections.shuffle(albums);
                    starredAlbums.setValue(albums.subList(0, Math.min(size, albums.size())));
                } else {
                    starredAlbums.setValue(albums);
                }
            });
        });

        return starredAlbums;
    }

    public void setRating(String id, int rating) {
        LocalListening.albumRated(id, rating);
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(SubsonicCallbacks.IGNORED);
    }

    /** The album's tracks from the local copy; an empty list when it isn't synced or the read fails. */
    public MutableLiveData<List<Child>> getAlbumTracks(String id) {
        MutableLiveData<List<Child>> albumTracks = new MutableLiveData<>();
        getTracksOfAlbumIds(Collections.singletonList(id), albumTracks::setValue);
        return albumTracks;
    }

    public interface AlbumsTracksCallback {
        void onSongsCollected(List<Child> songs);
    }

    /**
     * The tracks of every album in [albums] from the local copy, album by album in the given order,
     * disc and track within. An album that isn't synced adds nothing (plan deviation 22). Answered
     * once, on the main thread.
     */
    public void getTracksOfAlbums(List<AlbumID3> albums, AlbumsTracksCallback callback) {
        List<String> ids = new ArrayList<>();
        if (albums != null) for (AlbumID3 album : albums) ids.add(album.getId());
        getTracksOfAlbumIds(ids, callback);
    }

    private static void getTracksOfAlbumIds(List<String> ids, AlbumsTracksCallback callback) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.SONGS);

        library.read(() -> {
            List<Child> songs = new ArrayList<>();
            if (!ready || ids.isEmpty()) return songs;
            // One query; songsOfAlbums answers album by album in id order, so regroup in the given order
            Map<String, List<SongRow>> byAlbum = new HashMap<>();
            for (SongRow row : db.browseDao().songsOfAlbums(new ArrayList<>(new LinkedHashSet<>(ids)))) {
                byAlbum.computeIfAbsent(row.getAlbumId(), key -> new ArrayList<>()).add(row);
            }
            for (String id : ids) {
                List<SongRow> rows = byAlbum.get(id);
                if (rows != null) for (SongRow row : rows) songs.add(LocalMapping.song(row));
            }
            return LocalStarred.apply(songs, FavoriteRegistry.Kind.SONG);
        }, callback::onSongsCollected, () -> callback.onSongsCollected(new ArrayList<>()));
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
     * The album with its tracks from the local copy, at once; null when it isn't synced or the read
     * fails. Then, in the background lane, one getAlbum whose stars, rating and play counts are
     * merged into it and answered again (plan deviation 23); a failed refresh answers nothing more.
     */
    public void getAlbumWithSongs(String id, Consumer<AlbumWithSongsID3> onResult) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS) && library.isReady(Stage.SONGS);

        library.read(() -> ready ? localAlbumWithSongs(db, id) : null, local -> {
            onResult.accept(local);
            if (local != null) refreshUserFields(local, onResult);
        }, () -> onResult.accept(null));
    }

    private static AlbumWithSongsID3 localAlbumWithSongs(LibraryDatabase db, String id) {
        AlbumRow row = id != null ? db.browseDao().album(id) : null;
        if (row == null) return null;
        AlbumWithSongsID3 album = LocalMapping.albumWithSongs(row, db.browseDao().songsOfAlbum(id), db.browseDao().genreNamesOfAlbum(id));
        LocalStarred.apply(Collections.singletonList(album), FavoriteRegistry.Kind.ALBUM);
        if (album.getSongs() != null) LocalStarred.apply(album.getSongs(), FavoriteRegistry.Kind.SONG);
        return album;
    }

    private static void refreshUserFields(AlbumWithSongsID3 local, Consumer<AlbumWithSongsID3> onResult) {
        SubsonicHttpClient.runInBackground(() -> App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbum(local.getId())
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response != null && response.getAlbum() != null) onResult.accept(UserFields.mergeAlbum(local, response.getAlbum()));
                })));
    }

    /** The album from the local copy (plan deviation 24); nothing when it isn't synced or the read fails. */
    public MutableLiveData<AlbumID3> getAlbum(String id) {
        MutableLiveData<AlbumID3> album = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);

        library.read(() -> {
            AlbumRow row = ready && id != null ? db.browseDao().album(id) : null;
            if (row == null) return null;
            return LocalStarred.apply(Collections.singletonList(LocalMapping.album(row, db.browseDao().genreNamesOfAlbum(id))), FavoriteRegistry.Kind.ALBUM).get(0);
        }, found -> {
            if (found != null) album.setValue(found);
        }, () -> {
        });

        return album;
    }

    /** The album's notes and links; null when there are none or the request fails. */
    public MutableLiveData<AlbumInfo> getAlbumInfo(String id) {
        MutableLiveData<AlbumInfo> albumInfo = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbumInfo2(id)
                .enqueue(SubsonicCallbacks.onAnswer(response -> albumInfo.setValue(response != null ? response.getAlbumInfo() : null)));

        return albumInfo;
    }

    /**
     * The album's instant mix from the synced artist data (never the server), leaning towards the
     * album's genres and years. Calls back once: an empty list when there's nothing to mix.
     */
    public void getInstantMix(AlbumID3 album, int count, MediaCallback callback) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();

        library.read(() -> db == null ? new ArrayList<Child>() : LocalStarred.apply(LocalArtistData.albumMix(db, album.getId(), count), FavoriteRegistry.Kind.SONG),
                callback::onLoadMedia, () -> callback.onLoadMedia(new ArrayList<Child>()));
    }

    /**
     * Flashback's decades (plan deviation 16), from the local copy: those from 1920 to this year
     * that have an album, oldest first. No answer without albums, as for an empty reply.
     */
    public MutableLiveData<List<Integer>> getDecades() {
        MutableLiveData<List<Integer>> decades = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? library.libraryFilter() : null;
        int thisYear = Calendar.getInstance().get(Calendar.YEAR);

        library.read(() -> ready ? db.browseDao().decadesWithMusic(lib, thisYear) : null, decadeList -> {
            if (decadeList == null || decadeList.isEmpty()) return;
            decades.setValue(decadeList);
        }, () -> {
        });

        return decades;
    }

    public interface YearAlbums {
        void onAlbums(List<AlbumID3> albums);
    }

    /**
     * Up to {@code count} random albums of {@code fromYear} to {@code toYear} from the local copy,
     * none of {@code exclude} (the decade page's albums so far), in random order; none before the
     * albums are synced. {@code onFailure} for a failed read. Answers on the main thread.
     */
    public void getRandomAlbumsOfYears(int fromYear, int toYear, int count, Set<String> exclude, YearAlbums onAlbums, Runnable onFailure) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? library.libraryFilter() : null;
        // A copy: the page adds to its set on the main thread while this reads
        Set<String> shown = new HashSet<>(exclude);

        library.read(() -> {
            List<AlbumID3> albums = new ArrayList<>();
            if (!ready) return albums;
            for (AlbumRow row : new RandomSample(db.browseDao(), new Random()).albums(count, lib, fromYear, toYear, shown)) {
                albums.add(LocalMapping.album(row));
            }
            // With their stars, as the same sample for Library and Home (code health DATA-6)
            return LocalStarred.apply(albums, FavoriteRegistry.Kind.ALBUM);
        }, onAlbums::onAlbums, onFailure);
    }

    /**
     * Recently added ("newest": newest first) or New releases ("byYear": those years, newest added
     * first) from the local copy; an empty list before the albums are synced or for a failed read.
     */
    private MutableLiveData<List<AlbumID3>> getLocalAlbumList(String type, int size, Integer fromYear, Integer toYear) {
        MutableLiveData<List<AlbumID3>> listLiveAlbums = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            List<AlbumID3> albums = new ArrayList<>();
            if (!ready) return albums;
            List<AlbumRow> rows = "newest".equals(type)
                    ? db.browseDao().newestAlbumList(lib, size)
                    : db.browseDao().albumListOfYears(lib, fromYear != null ? fromYear : Integer.MIN_VALUE, toYear != null ? toYear : Integer.MAX_VALUE, size);
            for (AlbumRow row : rows) albums.add(LocalMapping.album(row));
            return LocalStarred.apply(albums, FavoriteRegistry.Kind.ALBUM);
        }, listLiveAlbums::setValue, () -> listLiveAlbums.setValue(new ArrayList<>()));

        return listLiveAlbums;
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

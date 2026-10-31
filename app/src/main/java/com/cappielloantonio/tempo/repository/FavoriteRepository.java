package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.FavoriteDao;
import com.cappielloantonio.tempo.interfaces.StarCallback;
import com.cappielloantonio.tempo.model.Favorite;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.NetworkUtil;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class FavoriteRepository {
    private final FavoriteDao favoriteDao = AppDatabase.getInstance().favoriteDao();

    // Exactly one of the three ids is set on any call, so the caller's intent is recorded against
    // whichever one that is, under the kind that id belongs to.
    private static FavoriteRegistry.Record remember(String id, String albumId, String artistId, boolean isStarred) {
        FavoriteRegistry.Record song = FavoriteRegistry.set(FavoriteRegistry.Kind.SONG, id, isStarred);
        FavoriteRegistry.Record album = FavoriteRegistry.set(FavoriteRegistry.Kind.ALBUM, albumId, isStarred);
        FavoriteRegistry.Record artist = FavoriteRegistry.set(FavoriteRegistry.Kind.ARTIST, artistId, isStarred);
        return song != null ? song : album != null ? album : artist;
    }

    // A non 2xx lands here too, since a proxy's 401 or 429 is answered by trying again later, not by
    // dropping the decision.
    private static void retryOrWithdraw(FavoriteRegistry.Record record, StarCallback starCallback) {
        if (FavoriteRegistry.isCurrent(record)) starCallback.onError();
        else FavoriteRegistry.withdraw(record);
    }

    // Subsonic reports a refusal as a 200 whose body says failed, so the status line alone cannot
    // tell a stored star from a rejected one.
    private static boolean serverRefused(Response<ApiResponse> response) {
        return response.body() != null
                && response.body().getSubsonicResponse() != null
                && ResponseStatus.FAILED.equals(response.body().getSubsonicResponse().getStatus());
    }

    // Timestamps are the queue table's key, so two rows in one millisecond would silently drop the
    // second.
    private static long lastQueuedAt;

    /**
     * The star buttons: stars the song if the user now sees it unstarred, unstars it otherwise,
     * and records the new state on the song. Offline, or when the request fails, the change waits
     * in the retry queue (starLater).
     *
     * @return whether the song was starred and the star sent now (online), the case in which the
     *         caller downloads it for starred sync; an offline star only queues, as it always did
     */
    public boolean toggleSong(Child song) {
        boolean toStar = !FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, song.getId(), song.getStarred() != null);
        boolean sent = setStarred(song.getId(), null, null, toStar);
        song.setStarred(toStar ? new Date() : null);
        return toStar && sent;
    }

    /** As {@link #toggleSong(Child)}, for an album. */
    public boolean toggleAlbum(AlbumID3 album) {
        boolean toStar = !FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, album.getId(), album.getStarred() != null);
        boolean sent = setStarred(null, album.getId(), null, toStar);
        album.setStarred(toStar ? new Date() : null);
        return toStar && sent;
    }

    /** As {@link #toggleSong(Child)}, for an artist. */
    public boolean toggleArtist(ArtistID3 artist) {
        boolean toStar = !FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, artist.getId(), artist.getStarred() != null);
        boolean sent = setStarred(null, null, artist.getId(), toStar);
        artist.setStarred(toStar ? new Date() : null);
        return toStar && sent;
    }

    // Returns whether the change was sent (online) rather than queued.
    private boolean setStarred(String id, String albumId, String artistId, boolean toStar) {
        if (NetworkUtil.isOffline()) {
            starLater(id, albumId, artistId, toStar);
            return false;
        }

        StarCallback queueOnError = new StarCallback() {
            @Override
            public void onError() {
                starLater(id, albumId, artistId, toStar);
            }
        };

        if (toStar) {
            star(id, albumId, artistId, queueOnError);
        } else {
            unstar(id, albumId, artistId, queueOnError);
        }
        return true;
    }

    public void star(String id, String albumId, String artistId, StarCallback starCallback) {
        FavoriteRegistry.Record record = remember(id, albumId, artistId, true);
        toLocalCopy(id, albumId, artistId, true);

        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .star(id, albumId, artistId)
                .enqueue(starAnswer(record, starCallback, () -> toLocalCopy(id, albumId, artistId, false)));
    }

    public void unstar(String id, String albumId, String artistId, StarCallback starCallback) {
        FavoriteRegistry.Record record = remember(id, albumId, artistId, false);
        toLocalCopy(id, albumId, artistId, false);

        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .unstar(id, albumId, artistId)
                .enqueue(starAnswer(record, starCallback, () -> toLocalCopy(id, albumId, artistId, true)));
    }

    // Smart playlist rules and Home's starred sections read loves from the local copy
    private static void toLocalCopy(String id, String albumId, String artistId, boolean loved) {
        long now = System.currentTimeMillis();
        if (id != null) {
            LocalListening.songLoved(id, loved, now);
            toSavedSongs(id, loved ? new Date(now) : null);
        }
        if (albumId != null) LocalListening.albumLoved(albumId, loved, now);
        if (artistId != null) LocalListening.artistLoved(artistId, loved, now);
    }

    // Queues, the play history and downloads each keep their own copy of a song, which the queue
    // and Home's lists show after a restart
    private static void toSavedSongs(String id, Date starred) {
        AppDatabase database = AppDatabase.getInstance();
        DatabaseWorker.write(() -> {
            database.queueDao().setStarred(id, starred);
            database.chronologyDao().setStarred(id, starred);
            database.downloadDao().setStarred(id, starred);
        });
    }

    // A star and an unstar are answered alike; a refusal undoes the local copy's change (Home's
    // starred sections read it), unless a newer change has replaced this one
    private static Callback<ApiResponse> starAnswer(FavoriteRegistry.Record record, StarCallback starCallback, Runnable undoLocal) {
        return new Callback<ApiResponse>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                if (response.isSuccessful() && !serverRefused(response)) {
                    FavoriteRegistry.accept(record);
                    // Again on the answer: a load sent while this was on its way may have missed it.
                    StarredLoader.getInstance().invalidate();
                    starCallback.onSuccess();
                } else if (serverRefused(response)) {
                    boolean current = FavoriteRegistry.isCurrent(record);
                    FavoriteRegistry.strike(record);
                    if (current) undoLocal.run();
                    starCallback.onRefused();
                } else {
                    retryOrWithdraw(record, starCallback);
                }
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                retryOrWithdraw(record, starCallback);
            }
        };
    }

    /** The queued star changes. Blocks until the writes asked for before have landed. */
    public List<Favorite> getFavorites() {
        return DatabaseWorker.read(favoriteDao::getAll, new ArrayList<>());
    }

    public void starLater(String id, String albumId, String artistId, boolean toStar) {
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.SONG, id, toStar);
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.ALBUM, albumId, toStar);
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.ARTIST, artistId, toStar);
        remember(id, albumId, artistId, toStar);
        if (id != null) toSavedSongs(id, toStar ? new Date() : null);
        lastQueuedAt = Math.max(System.currentTimeMillis(), lastQueuedAt + 1);

        Favorite favorite = new Favorite(lastQueuedAt, id, albumId, artistId, toStar);
        DatabaseWorker.write(() -> favoriteDao.insert(favorite));
    }

    public void delete(Favorite favorite) {
        DatabaseWorker.write(() -> favoriteDao.delete(favorite));
    }
}

package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;
import androidx.annotation.NonNull;


import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.FavoriteDao;
import com.cappielloantonio.tempo.interfaces.StarCallback;
import com.cappielloantonio.tempo.model.Favorite;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.NetworkUtil;

import java.util.ArrayList;
import java.util.Map;
import java.util.HashMap;
import java.util.Date;

import retrofit2.Callback;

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
    public boolean toggleSong(@NonNull Child song) {
        boolean toStar = !FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, song.getId(), song.getStarred() != null);
        boolean sent = setStarred(song.getId(), null, null, toStar);
        song.setStarred(toStar ? new Date() : null);
        return toStar && sent;
    }

    /** As {@link #toggleSong(Child)}, for an album. */
    public boolean toggleAlbum(@NonNull AlbumID3 album) {
        boolean toStar = !FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, album.getId(), album.getStarred() != null);
        boolean sent = setStarred(null, album.getId(), null, toStar);
        album.setStarred(toStar ? new Date() : null);
        return toStar && sent;
    }

    /** As {@link #toggleSong(Child)}, for an artist. */
    public boolean toggleArtist(@NonNull ArtistID3 artist) {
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

        // The login making the change: a failure answered after a logout and another login still
        // queues it for this one (v1 review DATA-1)
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        StarCallback queueOnError = new StarCallback() {
            @Override
            public void onError() {
                starLater(id, albumId, artistId, toStar, serverId, user);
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

        // Starred lists loaded before this are out of date; starAnswer drops them again once the server answers
        StarredLoader.getInstance().invalidate();
        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .star(id, albumId, artistId)
                .enqueue(starAnswer(record, starCallback, () -> toLocalCopy(id, albumId, artistId, false)));
    }

    public void unstar(String id, String albumId, String artistId, StarCallback starCallback) {
        FavoriteRegistry.Record record = remember(id, albumId, artistId, false);
        toLocalCopy(id, albumId, artistId, false);

        // Starred lists loaded before this are out of date; starAnswer drops them again once the server answers
        StarredLoader.getInstance().invalidate();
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
        // The queues on their own lane, as ratings are: on the main lane a rewrite of their rows asked
        // for before (a reorder, a shuffle) could land after and put the old star back (v1 review DATA-4)
        DatabaseWorker.queue().write(() -> database.queueDao().setStarred(id, starred));
        // One transaction for the other two, one commit (code health LIB-P10)
        DatabaseWorker.write(() -> database.runInTransaction(() -> {
            database.chronologyDao().setStarred(id, starred);
            database.downloadDao().setStarred(id, starred);
        }));
    }

    // A star and an unstar are answered alike; a refusal undoes the local copy's change (Home's
    // starred sections read it), unless a newer change has replaced this one
    private static Callback<ApiResponse> starAnswer(FavoriteRegistry.Record record, StarCallback starCallback, Runnable undoLocal) {
        // A 200 without a Subsonic response (a proxy or captive portal) is no word from the server,
        // so the change waits to be sent again rather than counting as stored
        return SubsonicCallbacks.onAccepted(response -> {
            FavoriteRegistry.accept(record);
            // Again on the answer: a load sent while this was on its way may have missed it.
            StarredLoader.getInstance().invalidate();
            starCallback.onSuccess();
        }, () -> {
            boolean current = FavoriteRegistry.isCurrent(record);
            FavoriteRegistry.strike(record);
            if (current) undoLocal.run();
            starCallback.onRefused();
        }, () -> retryOrWithdraw(record, starCallback));
    }

    /**
     * Sends the star changes made offline (the retry queue), the latest per item, and drops the rest.
     * A change the server answers, or refuses, is dropped too: retrying a refusal would be refused
     * again (Tempus d2d8da7b). Run once at start-up (MainActivity); Home's view model did it, on the
     * main thread, blocking on the read (code health DATA-2). Only the logged-in login's changes: each
     * is sent with the account that made it (v1 review DATA-1).
     */
    public void replayQueued() {
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId == null || serverId.isEmpty() || user == null) return;
        DatabaseWorker.read(() -> favoriteDao.takeAll(serverId, user), new ArrayList<Favorite>(), queued -> {
            Map<String, Favorite> latest = new HashMap<>();
            for (Favorite favorite : queued) {
                Favorite kept = latest.get(favorite.toString());
                if (kept == null || favorite.getTimestamp() > kept.getTimestamp()) latest.put(favorite.toString(), favorite);
            }
            for (Favorite favorite : queued) {
                // The kept one for its item is this very row, or it is superseded
                if (latest.get(favorite.toString()) != favorite) delete(favorite);
            }
            for (Favorite favorite : latest.values()) {
                StarCallback dropWhenAnswered = new StarCallback() {
                    @Override
                    public void onSuccess() {
                        delete(favorite);
                    }

                    @Override
                    public void onRefused() {
                        delete(favorite);
                    }
                };
                String song = favorite.getSongId();
                String album = song == null ? favorite.getAlbumId() : null;
                String artist = song == null && album == null ? favorite.getArtistId() : null;
                if (song == null && album == null && artist == null) continue;
                if (favorite.getToStar()) star(song, album, artist, dropWhenAnswered);
                else unstar(song, album, artist, dropWhenAnswered);
            }
        });
    }

    public void starLater(@Nullable String id, String albumId, String artistId, boolean toStar) {
        starLater(id, albumId, artistId, toStar, Preferences.getServerId(), Preferences.getUser());
    }

    private void starLater(@Nullable String id, String albumId, String artistId, boolean toStar, String serverId, String user) {
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.SONG, id, toStar);
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.ALBUM, albumId, toStar);
        FavoriteRegistry.supersede(FavoriteRegistry.Kind.ARTIST, artistId, toStar);
        remember(id, albumId, artistId, toStar);
        if (id != null) toSavedSongs(id, toStar ? new Date() : null);
        lastQueuedAt = Math.max(System.currentTimeMillis(), lastQueuedAt + 1);

        // No login, nothing to send it with later (and nothing could star without one)
        if (serverId == null || serverId.isEmpty() || user == null) return;
        Favorite favorite = new Favorite(lastQueuedAt, id, albumId, artistId, toStar, serverId, user);
        DatabaseWorker.write(() -> favoriteDao.insert(favorite));
    }

    /**
     * At logout: drops the star changes that have no login (from before version 20, never claimed),
     * which the next login would otherwise claim as its own. The rest wait for their own login to come
     * back (v1 review DATA-1).
     */
    public void forgetUnowned() {
        DatabaseWorker.write(favoriteDao::deleteUnowned);
    }

    public void delete(Favorite favorite) {
        DatabaseWorker.write(() -> favoriteDao.delete(favorite));
    }
}

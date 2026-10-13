package com.cappielloantonio.tempo.repository;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.service.DownloaderManager;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Starred2;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.StarredSync;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Fetching and downloading for the offline sync of starred tracks, albums and artists (B20, Tempus
 * f854f496, ee738bc4, 47380a79). Each fetch answers once, so an observer never mistakes a
 * placeholder for the server's answer.
 */
public class StarredSyncRepository {
    private final AlbumRepository albumRepository = new AlbumRepository();
    private final ArtistRepository artistRepository = new ArtistRepository();

    /**
     * Every starred item of the kind with its songs (a track is its own song; an artist's are only
     * their own tracks, as for B9), in the server's order. An empty list when the server can't be
     * reached.
     */
    public LiveData<List<StarredSync.Group>> getGroups(StarredSync.Kind kind) {
        MutableLiveData<List<StarredSync.Group>> groups = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getStarred2()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        Starred2 starred = response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse() != null
                                ? response.body().getSubsonicResponse().getStarred2() : null;
                        if (starred == null) {
                            groups.setValue(new ArrayList<>());
                            return;
                        }

                        switch (kind) {
                            case TRACKS:
                                groups.setValue(trackGroups(starred.getSongs()));
                                break;
                            case ALBUMS:
                                albumGroups(starred.getAlbums(), groups::setValue);
                                break;
                            case ARTISTS:
                                artistGroups(starred.getArtists(), groups::setValue);
                                break;
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        groups.setValue(new ArrayList<>());
                    }
                });

        return groups;
    }

    /** Downloads the song: for a song starred while starred-track sync is on. */
    @OptIn(markerClass = UnstableApi.class)
    public void syncSong(Context context, Child song) {
        DownloadUtil.getDownloadTracker(context).download(MappingUtil.mapDownload(song), new Download(song));
    }

    /** Downloads the album's songs not downloaded yet: for an album starred while its sync is on. */
    public void syncAlbum(Context context, AlbumID3 album) {
        Context appContext = context.getApplicationContext();
        albumRepository.getTracksOfAlbums(Collections.singletonList(album), songs ->
                downloadMissing(appContext, Collections.singletonList(new StarredSync.Group(album.getName(), songs))));
    }

    /** Downloads the artist's own songs not downloaded yet: for an artist starred while its sync is on. */
    public void syncArtist(Context context, String artistId) {
        Context appContext = context.getApplicationContext();
        artistRepository.getArtistAllSongs(artistId, songs ->
                downloadMissing(appContext, Collections.singletonList(new StarredSync.Group(null, songs))));
    }

    /** Starts the download of every song of [groups] not downloaded yet; answers how many. */
    @OptIn(markerClass = UnstableApi.class)
    public static int downloadMissing(Context context, List<StarredSync.Group> groups) {
        DownloaderManager manager = DownloadUtil.getDownloadTracker(context);
        List<Child> missing = StarredSync.missing(groups, manager::isDownloaded);
        for (Child song : missing) {
            manager.download(MappingUtil.mapDownload(song), new Download(song));
        }
        return missing.size();
    }

    private static List<StarredSync.Group> trackGroups(List<Child> songs) {
        List<StarredSync.Group> groups = new ArrayList<>();
        if (songs == null) return groups;
        for (Child song : songs) {
            groups.add(new StarredSync.Group(song.getTitle(), Collections.singletonList(song)));
        }
        return groups;
    }

    private interface GroupsCallback {
        void onGroups(List<StarredSync.Group> groups);
    }

    private void albumGroups(List<AlbumID3> albums, GroupsCallback callback) {
        if (albums == null || albums.isEmpty()) {
            callback.onGroups(new ArrayList<>());
            return;
        }

        List<StarredSync.Group> groups = new ArrayList<>(Collections.nCopies(albums.size(), null));
        AtomicInteger remaining = new AtomicInteger(albums.size());
        for (int i = 0; i < albums.size(); i++) {
            final int slot = i;
            AlbumID3 album = albums.get(i);
            albumRepository.getTracksOfAlbums(Collections.singletonList(album), songs -> {
                groups.set(slot, new StarredSync.Group(album.getName(), songs));
                if (remaining.decrementAndGet() == 0) callback.onGroups(groups);
            });
        }
    }

    private void artistGroups(List<ArtistID3> artists, GroupsCallback callback) {
        if (artists == null || artists.isEmpty()) {
            callback.onGroups(new ArrayList<>());
            return;
        }

        List<StarredSync.Group> groups = new ArrayList<>(Collections.nCopies(artists.size(), null));
        AtomicInteger remaining = new AtomicInteger(artists.size());
        for (int i = 0; i < artists.size(); i++) {
            final int slot = i;
            ArtistID3 artist = artists.get(i);
            artistRepository.getArtistAllSongs(artist.getId(), songs -> {
                groups.set(slot, new StarredSync.Group(artist.getName(), songs));
                if (remaining.decrementAndGet() == 0) callback.onGroups(groups);
            });
        }
    }
}

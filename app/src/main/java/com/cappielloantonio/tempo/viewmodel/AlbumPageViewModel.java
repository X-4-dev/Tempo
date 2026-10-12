package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.interfaces.StarCallback;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.AlbumInfo;
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;

public class AlbumPageViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteRepository favoriteRepository;
    private final StarredSyncRepository starredSyncRepository;
    private String albumId;

    // One album's getAlbumInfo2 answer, kept so returning to the page draws it without asking
    // again. The repository posts nothing on failure, so a request with no answer counts as in
    // flight for this long and is then sent again, as in ArtistPageViewModel.
    private static final long ALBUM_INFO_IN_FLIGHT_MS = 30_000;
    private String albumInfoId;
    private LiveData<AlbumInfo> albumInfo;
    private long albumInfoSentAt;
    private String artistId;
    private final MutableLiveData<AlbumID3> album = new MutableLiveData<>(null);
    private LiveData<List<Child>> albumTracks;
    // The last album the page loaded, details and tracks.
    private AlbumWithSongsID3 loadedAlbum;

    public AlbumPageViewModel(@NonNull Application application) {
        super(application);

        albumRepository = new AlbumRepository();
        artistRepository = new ArtistRepository();
        favoriteRepository = new FavoriteRepository();
        starredSyncRepository = new StarredSyncRepository();
    }

    /**
     * The album's songs, loaded by setAlbum with the album's details (one getAlbum per page): every
     * call used to start a new request, so the page fetched them twice and the menu's getValue()
     * always found nothing (B11).
     */
    public LiveData<List<Child>> getAlbumSongLiveList() {
        return albumTracks;
    }

    public MutableLiveData<AlbumID3> getAlbum() {
        return album;
    }

    /**
     * Shows {@code album} and loads its details and tracks with one getAlbum. The page used to send
     * two, one for each, and both again on every redraw; returning to the album last loaded now
     * draws it from memory.
     */
    public void setAlbum(LifecycleOwner owner, AlbumID3 album) {
        String requestedId = album.getId();
        this.albumId = requestedId;
        this.artistId = album.getArtistId();
        MutableLiveData<List<Child>> songs = new MutableLiveData<>();
        this.albumTracks = songs;

        if (loadedAlbum != null && Objects.equals(loadedAlbum.getId(), requestedId)) {
            this.album.setValue(loadedAlbum);
            songs.setValue(songsOf(loadedAlbum));
            return;
        }

        // setValue, not postValue: the page observes right after this call, and a posted value
        // arrives after the observers have drawn the previous album.
        this.album.setValue(album);
        albumRepository.getAlbumWithSongs(requestedId, loaded -> {
            // An answer for an album the page has since left is dropped.
            if (!Objects.equals(this.albumId, requestedId)) return;

            if (loaded != null) {
                loadedAlbum = loaded;
                this.album.setValue(loaded);
            }
            songs.setValue(songsOf(loaded));
        });
    }

    // A copy, so a list the page reorders, as Shuffle does, is not the one kept for the next visit.
    private static List<Child> songsOf(AlbumWithSongsID3 album) {
        return album != null && album.getSongs() != null ? new ArrayList<>(album.getSongs()) : new ArrayList<>();
    }

    public void setFavorite() {
        AlbumID3 currentAlbum = album.getValue();
        if (currentAlbum == null) return;

        if (FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, currentAlbum.getId(), currentAlbum.getStarred() != null)) {
            if (NetworkUtil.isOffline()) {
                removeFavoriteOffline(currentAlbum);
            } else {
                removeFavoriteOnline(currentAlbum);
            }
        } else {
            if (NetworkUtil.isOffline()) {
                setFavoriteOffline(currentAlbum);
            } else {
                setFavoriteOnline(currentAlbum);
            }
        }
    }

    private void removeFavoriteOffline(AlbumID3 album) {
        favoriteRepository.starLater(null, album.getId(), null, false);
        album.setStarred(null);
        this.album.postValue(album);
    }

    private void removeFavoriteOnline(AlbumID3 album) {
        favoriteRepository.unstar(null, album.getId(), null, new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(null, album.getId(), null, false);
            }
        });

        album.setStarred(null);
        this.album.postValue(album);
    }

    private void setFavoriteOffline(AlbumID3 album) {
        favoriteRepository.starLater(null, album.getId(), null, true);
        album.setStarred(new Date());
        this.album.postValue(album);
    }

    private void setFavoriteOnline(AlbumID3 album) {
        favoriteRepository.star(null, album.getId(), null, new StarCallback() {
            @Override
            public void onError() {
                favoriteRepository.starLater(null, album.getId(), null, true);
            }
        });

        album.setStarred(new Date());
        this.album.postValue(album);

        if (Preferences.isStarredAlbumsSyncEnabled()) {
            starredSyncRepository.syncAlbum(getApplication(), album);
        }
    }

    public LiveData<ArtistID3> getArtist() {
        return artistRepository.getArtistInfo(artistId);
    }

    /**
     * The album's notes from getAlbumInfo2, asked for once per album. Navidrome answers it from
     * external sources, and every redraw of the page used to ask again.
     */
    public LiveData<AlbumInfo> getAlbumInfo() {
        long now = SystemClock.elapsedRealtime();
        boolean unanswered = albumInfo != null && albumInfo.getValue() == null;

        if (albumInfo == null || !Objects.equals(albumInfoId, albumId)
                || (unanswered && now - albumInfoSentAt >= ALBUM_INFO_IN_FLIGHT_MS)) {
            albumInfoId = albumId;
            albumInfo = albumRepository.getAlbumInfo(albumId);
            albumInfoSentAt = now;
        }

        return albumInfo;
    }
}

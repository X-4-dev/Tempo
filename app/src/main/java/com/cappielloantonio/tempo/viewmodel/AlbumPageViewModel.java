package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteToggle;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.AlbumInfo;
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.KeyedRequest;

import java.util.ArrayList;
import java.util.List;

public class AlbumPageViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteToggle favoriteToggle;
    private String albumId;

    // One album's getAlbumInfo2 answer, kept so returning to the page draws it without asking again.
    // Notes are optional: null ("none", or couldn't load) is kept too, or every redraw of an album
    // without notes asked again. Another album asks afresh.
    private final KeyedRequest<AlbumInfo> albumInfo = new KeyedRequest<>(answer -> true);
    // AudioMuse's "Sounds like" albums, kept per album; a read that failed (null) is asked again
    private final KeyedRequest<List<AlbumID3>> soundsLike = new KeyedRequest<>();
    private String artistId;
    private final MutableLiveData<AlbumID3> album = new MutableLiveData<>(null);
    private LiveData<List<Child>> albumTracks;
    // The album the page loaded, details and tracks.
    private AlbumWithSongsID3 loadedAlbum;

    public AlbumPageViewModel(@NonNull Application application) {
        this(application, AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().favoriteToggle());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    AlbumPageViewModel(@NonNull Application application, AlbumRepository albumRepository, ArtistRepository artistRepository, FavoriteToggle favoriteToggle) {
        super(application);

        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.favoriteToggle = favoriteToggle;
    }

    /**
     * The album's songs, loaded by setAlbum with the album's details (one getAlbum per page): every
     * call used to start a new request, so the page fetched them twice and the menu's getValue()
     * always found nothing (B11).
     */
    @Nullable
    public LiveData<List<Child>> getAlbumSongLiveList() {
        return albumTracks;
    }

    @NonNull
    public MutableLiveData<AlbumID3> getAlbum() {
        return album;
    }

    /**
     * Shows {@code album} and loads its details and tracks with one getAlbum. The page used to send
     * two, one for each, and both again on every redraw; the page's view model belongs to the page
     * (code health VM-4), so a redraw, Back or a rotation, draws the album from memory.
     */
    public void setAlbum(@NonNull AlbumID3 album) {
        this.albumId = album.getId();
        this.artistId = album.getArtistId();
        MutableLiveData<List<Child>> songs = new MutableLiveData<>();
        this.albumTracks = songs;

        if (loadedAlbum != null) {
            this.album.setValue(loadedAlbum);
            songs.setValue(songsOf(loadedAlbum));
            return;
        }

        // setValue, not postValue: the page observes right after this call, and a posted value
        // arrives after the observers have drawn the previous album.
        this.album.setValue(album);
        albumRepository.getAlbumWithSongs(album.getId(), loaded -> {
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

        favoriteToggle.album(getApplication(), currentAlbum);
        album.postValue(currentAlbum);
    }

    @NonNull
    public LiveData<ArtistID3> getArtist() {
        return artistRepository.getArtistInfo(artistId);
    }

    /**
     * The album's notes from getAlbumInfo2, asked for once per album. Navidrome answers it from
     * external sources, and every redraw of the page used to ask again.
     */
    @NonNull
    public LiveData<AlbumInfo> getAlbumInfo() {
        String id = albumId;
        return albumInfo.get(id, () -> albumRepository.getAlbumInfo(id));
    }

    /** AudioMuse's "Sounds like" albums for this album, from the local copy (spec 2026-11-09 T7), read once per album. */
    @NonNull
    public LiveData<List<AlbumID3>> getSoundsLikeAlbums() {
        String id = albumId;
        return soundsLike.get(id, () -> albumRepository.getSoundsLikeAlbums(id));
    }
}

package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.Preferences;

@UnstableApi
public class SongBottomSheetViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteRepository favoriteRepository;
    private final SharingRepository sharingRepository;
    private final StarredSyncRepository starredSyncRepository;

    private Child song;

    public SongBottomSheetViewModel(@NonNull Application application) {
        this(application, AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().favorites(), AppContainer.get().sharing(), AppContainer.get().starredSync());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    SongBottomSheetViewModel(@NonNull Application application, AlbumRepository albumRepository, ArtistRepository artistRepository, FavoriteRepository favoriteRepository, SharingRepository sharingRepository, StarredSyncRepository starredSyncRepository) {
        super(application);

        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.favoriteRepository = favoriteRepository;
        this.sharingRepository = sharingRepository;
        this.starredSyncRepository = starredSyncRepository;
    }

    public Child getSong() {
        return song;
    }

    public void setSong(Child song) {
        this.song = song;
    }

    public void setFavorite(Context context) {
        if (favoriteRepository.toggleSong(song) && Preferences.isStarredSyncEnabled()) {
            starredSyncRepository.syncSong(context, song);
        }
    }

    public LiveData<AlbumID3> getAlbum() {
        return albumRepository.getAlbum(song.getAlbumId());
    }

    /**
     * The artist, for Go to artist; null when it can't be read (getArtist answered nothing then, and
     * the sheet waited for good with no message).
     */
    public LiveData<ArtistID3> getArtist() {
        return artistRepository.getArtistInfo(song.getArtistId());
    }

    public MutableLiveData<Share> shareTrack() {
        return sharingRepository.createShare(song.getId(), song.getTitle(), null);
    }
}

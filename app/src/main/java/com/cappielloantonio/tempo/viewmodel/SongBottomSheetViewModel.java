package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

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
import com.cappielloantonio.tempo.repository.FavoriteToggle;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Share;

@UnstableApi
public class SongBottomSheetViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteToggle favoriteToggle;
    private final SharingRepository sharingRepository;

    private Child song;

    public SongBottomSheetViewModel(@NonNull Application application) {
        this(application, AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().favoriteToggle(), AppContainer.get().sharing());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    SongBottomSheetViewModel(@NonNull Application application, AlbumRepository albumRepository, ArtistRepository artistRepository, FavoriteToggle favoriteToggle, SharingRepository sharingRepository) {
        super(application);

        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.favoriteToggle = favoriteToggle;
        this.sharingRepository = sharingRepository;
    }

    @Nullable
    public Child getSong() {
        return song;
    }

    public void setSong(Child song) {
        this.song = song;
    }

    public void setFavorite(@NonNull Context context) {
        favoriteToggle.song(context, song);
    }

    @NonNull
    public LiveData<AlbumID3> getAlbum() {
        return albumRepository.getAlbum(song.getAlbumId());
    }

    /**
     * The artist, for Go to artist; null when it can't be read (getArtist answered nothing then, and
     * the sheet waited for good with no message).
     */
    @NonNull
    public LiveData<ArtistID3> getArtist() {
        return artistRepository.getArtistInfo(song.getArtistId());
    }

    @NonNull
    public MutableLiveData<Share> shareTrack() {
        return sharingRepository.createShare(song.getId(), song.getTitle(), null);
    }
}

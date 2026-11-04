package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.KeyedRequest;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.List;

public class AlbumBottomSheetViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final FavoriteRepository favoriteRepository;
    private final SharingRepository sharingRepository;
    private final StarredSyncRepository starredSyncRepository;

    private AlbumID3 album;
    // One getAlbum shared by the whole menu, which reads the tracks twice when it opens and again on
    // every button. A failed request answers with an empty list, which is asked for again rather
    // than kept, or the buttons would do nothing for this album until another album's menu opened.
    private final KeyedRequest<List<Child>> albumTracks = new KeyedRequest<>(
            tracks -> tracks != null && !tracks.isEmpty());

    public AlbumBottomSheetViewModel(@NonNull Application application) {
        this(application, AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().favorites(), AppContainer.get().sharing(), AppContainer.get().starredSync());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    AlbumBottomSheetViewModel(@NonNull Application application, AlbumRepository albumRepository, ArtistRepository artistRepository, FavoriteRepository favoriteRepository, SharingRepository sharingRepository, StarredSyncRepository starredSyncRepository) {
        super(application);

        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.favoriteRepository = favoriteRepository;
        this.sharingRepository = sharingRepository;
        this.starredSyncRepository = starredSyncRepository;
    }

    public AlbumID3 getAlbum() {
        return album;
    }

    public void setAlbum(AlbumID3 album) {
        this.album = album;
    }

    /**
     * The artist, for Go to artist; null when it can't be read (getArtist answered nothing then, and
     * the sheet waited for good with no message).
     */
    public LiveData<ArtistID3> getArtist() {
        return artistRepository.getArtistInfo(album.getArtistId());
    }

    public LiveData<List<Child>> getAlbumTracks() {
        String id = album.getId();
        return albumTracks.get(id, () -> albumRepository.getAlbumTracks(id));
    }

    public void setFavorite(Context context) {
        if (favoriteRepository.toggleAlbum(album) && Preferences.isStarredAlbumsSyncEnabled()) {
            starredSyncRepository.syncAlbum(context, album);
        }
    }

    public MutableLiveData<Share> shareAlbum() {
        return sharingRepository.createShare(album.getId(), album.getName(), null);
    }
}

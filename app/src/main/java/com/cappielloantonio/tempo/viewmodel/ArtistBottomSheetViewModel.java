package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Preferences;

public class ArtistBottomSheetViewModel extends AndroidViewModel {
    private final ArtistRepository artistRepository;
    private final FavoriteRepository favoriteRepository;
    private final StarredSyncRepository starredSyncRepository;

    private ArtistID3 artist;

    public ArtistBottomSheetViewModel(@NonNull Application application) {
        this(application, AppContainer.get().artists(), AppContainer.get().favorites(), AppContainer.get().starredSync());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    ArtistBottomSheetViewModel(@NonNull Application application, ArtistRepository artistRepository, FavoriteRepository favoriteRepository, StarredSyncRepository starredSyncRepository) {
        super(application);

        this.artistRepository = artistRepository;
        this.favoriteRepository = favoriteRepository;
        this.starredSyncRepository = starredSyncRepository;
    }

    public ArtistID3 getArtist() {
        return artist;
    }

    public void setArtist(ArtistID3 artist) {
        this.artist = artist;
    }

    public void setFavorite(Context context) {
        if (favoriteRepository.toggleArtist(artist) && Preferences.isStarredArtistsSyncEnabled()) {
            starredSyncRepository.syncArtist(context, artist.getId());
        }
    }
}

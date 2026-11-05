package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.FavoriteToggle;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;

public class ArtistBottomSheetViewModel extends AndroidViewModel {
    private final ArtistRepository artistRepository;
    private final FavoriteToggle favoriteToggle;

    private ArtistID3 artist;

    public ArtistBottomSheetViewModel(@NonNull Application application) {
        this(application, AppContainer.get().artists(), AppContainer.get().favoriteToggle());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    ArtistBottomSheetViewModel(@NonNull Application application, ArtistRepository artistRepository, FavoriteToggle favoriteToggle) {
        super(application);

        this.artistRepository = artistRepository;
        this.favoriteToggle = favoriteToggle;
    }

    @Nullable
    public ArtistID3 getArtist() {
        return artist;
    }

    public void setArtist(ArtistID3 artist) {
        this.artist = artist;
    }

    public void setFavorite(@NonNull Context context) {
        favoriteToggle.artist(context, artist);
    }
}

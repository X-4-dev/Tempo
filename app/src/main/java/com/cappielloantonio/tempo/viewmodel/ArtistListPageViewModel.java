package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;

import java.util.ArrayList;
import java.util.List;

public class ArtistListPageViewModel extends AndroidViewModel {
    private final ArtistRepository artistRepository;

    public String title;

    private MutableLiveData<List<ArtistID3>> artistList;

    public ArtistListPageViewModel(@NonNull Application application) {
        this(application, AppContainer.get().artists());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    ArtistListPageViewModel(@NonNull Application application, ArtistRepository artistRepository) {
        super(application);

        this.artistRepository = artistRepository;
    }

    @NonNull
    public LiveData<List<ArtistID3>> getArtistList(LifecycleOwner owner) {
        artistList = new MutableLiveData<>(new ArrayList<>());

        switch (title) {
            case Constants.ARTIST_STARRED:
                artistList = artistRepository.getStarredArtists(false, -1);
                break;
        }

        return artistList;
    }
}

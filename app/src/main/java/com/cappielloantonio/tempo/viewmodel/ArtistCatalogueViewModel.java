package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.IndexID3;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.List;

public class ArtistCatalogueViewModel extends AndroidViewModel {
    private final MutableLiveData<List<ArtistID3>> artistList = new MutableLiveData<>(new ArrayList<>());

    public ArtistCatalogueViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<List<ArtistID3>> getArtistList() {
        return artistList;
    }

    public void loadArtists() {
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtists()
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response == null || response.getArtists() == null) return;

                    // An empty library has no "index", and an index can come without "artist": both threw
                    List<ArtistID3> artists = new ArrayList<>();
                    if (response.getArtists().getIndices() != null) {
                        for (IndexID3 index : response.getArtists().getIndices()) {
                            if (index.getArtists() != null) artists.addAll(index.getArtists());
                        }
                    }

                    artistList.setValue(artists);
                }));
    }
}

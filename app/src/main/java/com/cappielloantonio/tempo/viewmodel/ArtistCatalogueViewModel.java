package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.paging.PagingData;
import androidx.paging.PagingSource;

import com.cappielloantonio.tempo.library.read.ArtistPagingSources;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;

import kotlinx.coroutines.CoroutineScope;

/** The artist catalogue: pages of artists by name or at random (plan Task 3.9; searching it is the unified search's). */
public class ArtistCatalogueViewModel extends CatalogueViewModel<ArtistID3> {
    public ArtistCatalogueViewModel(@NonNull Application application, @NonNull SavedStateHandle saved) {
        super(application, saved, Constants.ARTIST_ORDER_BY_NAME, Constants.ARTIST_ORDER_BY_RANDOM);
    }

    @NonNull
    public LiveData<PagingData<ArtistID3>> getArtists() {
        return pages();
    }

    @Override
    LiveData<PagingData<ArtistID3>> pages(String sort, long seed, CoroutineScope scope) {
        return ArtistPagingSources.artists(sort, seed, scope);
    }

    @Override
    PagingSource<Integer, ?> sourceFor(String sort, long seed) {
        return ArtistPagingSources.sourceFor(sort, seed);
    }
}

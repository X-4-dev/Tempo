package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.paging.PagingData;
import androidx.paging.PagingSource;

import com.cappielloantonio.tempo.library.read.AlbumPagingSources;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.util.Constants;

import kotlinx.coroutines.CoroutineScope;

/**
 * The album catalogue: pages of albums in the chosen order (plan Task 3.8; searching it is the unified
 * search's). Each sort gives new pages; choosing Random again reshuffles.
 */
public class AlbumCatalogueViewModel extends CatalogueViewModel<AlbumID3> {
    public AlbumCatalogueViewModel(@NonNull Application application, @NonNull SavedStateHandle saved) {
        super(application, saved, Constants.ALBUM_ORDER_BY_NAME, Constants.ALBUM_ORDER_BY_RANDOM);
    }

    @NonNull
    public LiveData<PagingData<AlbumID3>> getAlbums() {
        return pages();
    }

    @Override
    LiveData<PagingData<AlbumID3>> pages(String sort, long seed, CoroutineScope scope) {
        return AlbumPagingSources.albums(sort, seed, scope);
    }

    @Override
    PagingSource<Integer, ?> sourceFor(String sort, long seed) {
        return AlbumPagingSources.sourceFor(sort, seed);
    }
}

package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import androidx.lifecycle.ViewModelKt;
import androidx.paging.PagingData;
import androidx.paging.PagingSource;

import com.cappielloantonio.tempo.library.read.AlbumPagingSources;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.util.Constants;

import java.util.Objects;
import java.util.Random;

/**
 * The album catalogue: pages of albums in the chosen order, searched by name (plan Task 3.8). Each
 * sort or search gives new pages; choosing Random again reshuffles.
 */
public class AlbumCatalogueViewModel extends AndroidViewModel {
    private static final class State {
        final String sort;
        @Nullable final String query;
        final long seed;

        State(String sort, @Nullable String query, long seed) {
            this.sort = sort;
            this.query = query;
            this.seed = seed;
        }
    }

    private final Random random = new Random();
    private final MutableLiveData<State> state = new MutableLiveData<>(new State(Constants.ALBUM_ORDER_BY_NAME, null, newSeed()));
    private final LiveData<PagingData<AlbumID3>> albums = Transformations.switchMap(state,
            current -> AlbumPagingSources.albums(current.sort, current.query, current.seed, ViewModelKt.getViewModelScope(this)));

    public AlbumCatalogueViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<PagingData<AlbumID3>> getAlbums() {
        return albums;
    }

    public String getSort() {
        return current().sort;
    }

    // The chosen order's name, for the Sort button when the page is drawn again (the order itself is in state)
    public CharSequence sortLabel;

    public void setSort(String order) {
        State current = current();
        // Random again is a new shuffle; another sort keeps its seed for nothing
        state.setValue(new State(order, current.query, Constants.ALBUM_ORDER_BY_RANDOM.equals(order) ? newSeed() : current.seed));
    }

    public void setQuery(@Nullable String text) {
        State current = current();
        String query = text == null || text.trim().isEmpty() ? null : text;
        if (Objects.equals(query, current.query)) return;
        state.setValue(new State(current.sort, query, current.seed));
    }

    @VisibleForTesting
    PagingSource<Integer, ?> newSourceForTesting() {
        State current = current();
        return AlbumPagingSources.sourceFor(current.sort, current.query, current.seed);
    }

    @VisibleForTesting
    long seedForTesting() {
        return current().seed;
    }

    private State current() {
        return Objects.requireNonNull(state.getValue());
    }

    /** In [1, 2147483646], as the random order needs. */
    private long newSeed() {
        return 1 + random.nextInt(2_147_483_646);
    }
}

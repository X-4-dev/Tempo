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

import com.cappielloantonio.tempo.library.db.ArtistRow;
import com.cappielloantonio.tempo.library.read.ArtistPagingSources;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;

import java.util.Objects;
import java.util.Random;

/** The artist catalogue: pages of artists by name or at random, searched by name (plan Task 3.9). */
public class ArtistCatalogueViewModel extends AndroidViewModel {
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
    private final MutableLiveData<State> state = new MutableLiveData<>(new State(Constants.ARTIST_ORDER_BY_NAME, null, newSeed()));
    private final LiveData<PagingData<ArtistID3>> artists = Transformations.switchMap(state,
            current -> ArtistPagingSources.artists(current.sort, current.query, current.seed, ViewModelKt.getViewModelScope(this)));

    public ArtistCatalogueViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<PagingData<ArtistID3>> getArtists() {
        return artists;
    }

    public String getSort() {
        return current().sort;
    }

    // The chosen order's name, for the Sort button when the page is drawn again (the order itself is in state)
    public CharSequence sortLabel;

    public void setSort(String order) {
        State current = current();
        state.setValue(new State(order, current.query, Constants.ARTIST_ORDER_BY_RANDOM.equals(order) ? newSeed() : current.seed));
    }

    public void setQuery(@Nullable String text) {
        State current = current();
        String query = text == null || text.trim().isEmpty() ? null : text;
        if (Objects.equals(query, current.query)) return;
        state.setValue(new State(current.sort, query, current.seed));
    }

    @VisibleForTesting
    PagingSource<Integer, ArtistRow> newSourceForTesting() {
        State current = current();
        return ArtistPagingSources.sourceFor(current.sort, current.query, current.seed);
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

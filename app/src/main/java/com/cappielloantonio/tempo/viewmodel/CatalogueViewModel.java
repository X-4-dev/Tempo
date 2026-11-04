package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import androidx.lifecycle.ViewModelKt;
import androidx.paging.PagingData;
import androidx.paging.PagingSource;

import java.util.Objects;
import java.util.Random;

import kotlinx.coroutines.CoroutineScope;

/**
 * A catalogue page: pages of items in the chosen order (code health VM-7: the album and artist
 * catalogues were twins). Each sort gives new pages; choosing Random again reshuffles.
 */
abstract class CatalogueViewModel<T> extends AndroidViewModel {
    private static final class State {
        final String sort;
        final long seed;

        State(String sort, long seed) {
            this.sort = sort;
            this.seed = seed;
        }
    }

    private final String randomOrder;
    private final Random random = new Random();
    private final MutableLiveData<State> state;
    private final LiveData<PagingData<T>> pages;

    // The chosen order's name, for the Sort button when the page is drawn again (the order itself is in state)
    public CharSequence sortLabel;

    CatalogueViewModel(@NonNull Application application, String firstOrder, String randomOrder) {
        super(application);
        this.randomOrder = randomOrder;
        state = new MutableLiveData<>(new State(firstOrder, newSeed()));
        pages = Transformations.switchMap(state, current -> pages(current.sort, current.seed, ViewModelKt.getViewModelScope(this)));
    }

    /** The pages in this order; {@code seed} is the random order's. */
    abstract LiveData<PagingData<T>> pages(String sort, long seed, CoroutineScope scope);

    /** A new source of the pages in this order. */
    abstract PagingSource<Integer, ?> sourceFor(String sort, long seed);

    LiveData<PagingData<T>> pages() {
        return pages;
    }

    public String getSort() {
        return current().sort;
    }

    public void setSort(String order) {
        State current = current();
        // Random again is a new shuffle; another sort keeps its seed for nothing
        state.setValue(new State(order, randomOrder.equals(order) ? newSeed() : current.seed));
    }

    @VisibleForTesting
    PagingSource<Integer, ?> newSourceForTesting() {
        State current = current();
        return sourceFor(current.sort, current.seed);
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

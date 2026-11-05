package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;
import androidx.lifecycle.Transformations;
import androidx.lifecycle.ViewModelKt;
import androidx.paging.PagingData;
import androidx.paging.PagingSource;

import java.util.Objects;
import java.util.Random;

import kotlinx.coroutines.CoroutineScope;

/**
 * A catalogue page: pages of items in the chosen order (code health VM-7: the album and artist
 * catalogues were twins). Each sort gives new pages; choosing Random again reshuffles. The order,
 * its seed and its name are kept in the {@link SavedStateHandle}, so they outlive the process (VM-4).
 */
abstract class CatalogueViewModel<T> extends AndroidViewModel {
    private static final String KEY_SORT = "catalogue_sort";
    private static final String KEY_SEED = "catalogue_seed";
    private static final String KEY_SORT_LABEL = "catalogue_sort_label";

    private static final class State {
        final String sort;
        final long seed;

        State(String sort, long seed) {
            this.sort = sort;
            this.seed = seed;
        }
    }

    private final SavedStateHandle saved;
    private final String randomOrder;
    private final Random random = new Random();
    private final MutableLiveData<State> state;
    private final LiveData<PagingData<T>> pages;

    CatalogueViewModel(@NonNull Application application, @NonNull SavedStateHandle saved, String firstOrder, String randomOrder) {
        super(application);
        this.saved = saved;
        this.randomOrder = randomOrder;
        String sort = saved.get(KEY_SORT);
        Long seed = saved.get(KEY_SEED);
        state = new MutableLiveData<>(new State(sort != null ? sort : firstOrder, seed != null ? seed : newSeed()));
        remember(current());
        pages = Transformations.switchMap(state, current -> pages(current.sort, current.seed, ViewModelKt.getViewModelScope(this)));
    }

    /** The pages in this order; {@code seed} is the random order's. */
    abstract LiveData<PagingData<T>> pages(String sort, long seed, CoroutineScope scope);

    /** A new source of the pages in this order. */
    abstract PagingSource<Integer, ?> sourceFor(String sort, long seed);

    LiveData<PagingData<T>> pages() {
        return pages;
    }

    @NonNull
    public String getSort() {
        return current().sort;
    }

    public void setSort(String order) {
        State current = current();
        // Random again is a new shuffle; another sort keeps its seed for nothing
        State next = new State(order, randomOrder.equals(order) ? newSeed() : current.seed);
        remember(next);
        state.setValue(next);
    }

    private void remember(State current) {
        saved.set(KEY_SORT, current.sort);
        saved.set(KEY_SEED, current.seed);
    }

    /** The chosen order's name, for the Sort button when the page is drawn again; null before one is chosen. */
    @Nullable
    public CharSequence getSortLabel() {
        return saved.get(KEY_SORT_LABEL);
    }

    public void setSortLabel(@NonNull CharSequence label) {
        saved.set(KEY_SORT_LABEL, label.toString());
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

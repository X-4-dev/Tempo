package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.model.RecentSearch;
import com.cappielloantonio.tempo.repository.SearchingRepository;
import com.cappielloantonio.tempo.subsonic.models.SearchResult3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import retrofit2.Call;

public class SearchViewModel extends AndroidViewModel {
    private static final String TAG = "SearchViewModel";

    /**
     * The shortest query sent to the server, for suggestions and for a search. On a large library
     * a two-letter query ran past the server's 60 s ("lo", "th") and held up the ones after it.
     */
    public static final int MIN_QUERY_LENGTH = 3;

    /** Where the results page stands, so it never sits blank: waiting, results, none, or failed. */
    public enum SearchState {IDLE, SEARCHING, RESULTS, NO_RESULTS, FAILED}

    private String query = "";

    private final SearchingRepository searchingRepository;

    private final MutableLiveData<SearchState> searchState = new MutableLiveData<>(SearchState.IDLE);
    private final MutableLiveData<SearchResult3> searchResult = new MutableLiveData<>();
    // The requests in flight; a newer one cancels the older, so a late answer can't replace it
    private Call<?> searchCall;
    private Call<?> suggestionCall;

    public SearchViewModel(@NonNull Application application) {
        super(application);

        searchingRepository = new SearchingRepository();
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;

        if (!query.isEmpty()) {
            insertNewSearch(query);
        }
    }

    public static boolean isQueryLongEnough(String query) {
        return query != null && query.trim().length() >= MIN_QUERY_LENGTH;
    }

    public LiveData<SearchState> getSearchState() {
        return searchState;
    }

    /** The last search's result; meaningful while the state is RESULTS. */
    public LiveData<SearchResult3> getSearchResult() {
        return searchResult;
    }

    /** Searches for {@code query}, replacing any search still waiting for its answer. */
    public void search(String query) {
        if (searchCall != null) searchCall.cancel();

        searchState.setValue(SearchState.SEARCHING);
        searchCall = searchingRepository.search3(query, result -> {
            searchResult.setValue(result);
            searchState.setValue(isEmpty(result) ? SearchState.NO_RESULTS : SearchState.RESULTS);
        }, () -> searchState.setValue(SearchState.FAILED));
    }

    private static boolean isEmpty(SearchResult3 result) {
        return (result.getArtists() == null || result.getArtists().isEmpty())
                && (result.getAlbums() == null || result.getAlbums().isEmpty())
                && (result.getSongs() == null || result.getSongs().isEmpty());
    }

    /** Suggestions for {@code query}, cancelling those still being fetched for older text. */
    public void suggest(String query, Consumer<List<String>> onSuggestions) {
        cancelSuggestions();
        suggestionCall = searchingRepository.getSuggestions(query, onSuggestions);
    }

    public void cancelSuggestions() {
        if (suggestionCall != null) suggestionCall.cancel();
        suggestionCall = null;
    }

    @Override
    protected void onCleared() {
        if (searchCall != null) searchCall.cancel();
        cancelSuggestions();
    }

    public void insertNewSearch(String search) {
        searchingRepository.insert(new RecentSearch(search));
    }

    public void deleteRecentSearch(String search) {
        searchingRepository.delete(new RecentSearch(search));
    }

    public List<String> getRecentSearchSuggestion() {
        ArrayList<String> suggestions = new ArrayList<>();
        suggestions.addAll(searchingRepository.getRecentSearchSuggestion());

        return suggestions;
    }
}

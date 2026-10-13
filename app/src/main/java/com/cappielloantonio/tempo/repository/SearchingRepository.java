package com.cappielloantonio.tempo.repository;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.RecentSearchDao;
import com.cappielloantonio.tempo.model.RecentSearch;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SearchResult3;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;

import retrofit2.Call;

public class SearchingRepository {
    private final RecentSearchDao recentSearchDao = AppDatabase.getInstance().recentSearchDao();

    /**
     * The results page's search: {@code onResult} with the result (an empty one for a reply
     * without it), or {@code onFailure} for no reply, an HTTP error or the server's refusal. A
     * search used to answer nothing then, so the page stayed blank. Returns the request, for the
     * caller to cancel when a newer search replaces it; a cancelled one answers nothing.
     */
    public Call<ApiResponse> search3(String query, Consumer<SearchResult3> onResult, Runnable onFailure) {
        Call<ApiResponse> call = App.getSubsonicClientInstance(false)
                .getSearchingClient()
                .search3(query, 20, 20, 20);

        call.enqueue(SubsonicCallbacks.onReply(response -> {
            if (call.isCanceled()) return;
            if (response == null || ResponseStatus.FAILED.equals(response.getStatus())) {
                onFailure.run();
            } else {
                onResult.accept(response.getSearchResult3() != null ? response.getSearchResult3() : new SearchResult3());
            }
        }, () -> {
            if (!call.isCanceled()) onFailure.run();
        }));

        return call;
    }

    /**
     * Artist, album and song names matching {@code query}, each once, for the search box; nothing
     * when the request fails. Returns the request, for the caller to cancel when the text changes:
     * on a large library a short query keeps the server busy for a minute, and requests left
     * running for older text held the connections the newer ones needed.
     */
    public Call<ApiResponse> getSuggestions(String query, Consumer<List<String>> onSuggestions) {
        Call<ApiResponse> call = App.getSubsonicClientInstance(false)
                .getSearchingClient()
                .search3(query, 5, 5, 5);

        call.enqueue(SubsonicCallbacks.onReply(response -> {
                    if (call.isCanceled() || response == null || response.getSearchResult3() == null) return;

                    List<String> newSuggestions = new ArrayList<>();
                    if (response.getSearchResult3().getArtists() != null) {
                        for (ArtistID3 artistID3 : response.getSearchResult3().getArtists()) {
                            newSuggestions.add(artistID3.getName());
                        }
                    }

                    if (response.getSearchResult3().getAlbums() != null) {
                        for (AlbumID3 albumID3 : response.getSearchResult3().getAlbums()) {
                            newSuggestions.add(albumID3.getName());
                        }
                    }

                    if (response.getSearchResult3().getSongs() != null) {
                        for (Child song : response.getSearchResult3().getSongs()) {
                            newSuggestions.add(song.getTitle());
                        }
                    }

                    onSuggestions.accept(new ArrayList<>(new LinkedHashSet<>(newSuggestions)));
                }));

        return call;
    }

    public void insert(RecentSearch recentSearch) {
        DatabaseWorker.write(() -> recentSearchDao.insert(recentSearch));
    }

    public void delete(RecentSearch recentSearch) {
        DatabaseWorker.write(() -> recentSearchDao.delete(recentSearch));
    }

    public List<String> getRecentSearchSuggestion() {
        return DatabaseWorker.read(recentSearchDao::getRecent, new ArrayList<>());
    }
}

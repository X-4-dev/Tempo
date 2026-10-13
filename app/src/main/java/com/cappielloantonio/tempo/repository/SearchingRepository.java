package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.RecentSearchDao;
import com.cappielloantonio.tempo.model.RecentSearch;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.SearchResult3;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public class SearchingRepository {
    private final RecentSearchDao recentSearchDao = AppDatabase.getInstance().recentSearchDao();

    public MutableLiveData<SearchResult3> search3(String query) {
        MutableLiveData<SearchResult3> result = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getSearchingClient()
                .search3(query, 20, 20, 20)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null) result.setValue(response.getSearchResult3());
                }));

        return result;
    }

    public MutableLiveData<List<String>> getSuggestions(String query) {
        MutableLiveData<List<String>> suggestions = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getSearchingClient()
                .search3(query, 5, 5, 5)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response == null || response.getSearchResult3() == null) return;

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

                    suggestions.setValue(new ArrayList<>(new LinkedHashSet<>(newSuggestions)));
                }));

        return suggestions;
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

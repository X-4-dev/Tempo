package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.database.dao.RecentSearchDao;

import java.util.ArrayList;
import java.util.List;

/**
 * The searched words the app kept before the unified search, which keeps its recent list in the
 * preferences (search.RecentItems) and brings these over once. The search itself is search.LocalSearch.
 */
public class SearchingRepository {
    private final RecentSearchDao recentSearchDao = AppDatabase.getInstance().recentSearchDao();

    /** The old list, newest first. Blocks until the writes asked for before have landed. */
    @NonNull
    public List<String> getRecentSearchSuggestion() {
        return DatabaseWorker.read(recentSearchDao::getRecent, new ArrayList<>());
    }
}

package com.cappielloantonio.tempo.ui.search;

import android.content.Context;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.ui.dialog.SearchLabels;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One filter that is on, as its chip shows it and as the filters without it. */
public final class FilterPart {
    private final int kind;
    private final String value;

    private static final int STARRED = 0, DOWNLOADED = 1, RATED = 2, NEVER_PLAYED = 3, GENRE = 4, YEARS = 5, RELEASE = 6;
    // The year range's ends, for its chip
    private Integer yearFrom, yearTo;

    private FilterPart(int kind, String value) {
        this.kind = kind;
        this.value = value;
    }

    public static List<FilterPart> of(SearchFilters filters) {
        List<FilterPart> parts = new ArrayList<>();
        if (filters.getStarred()) parts.add(new FilterPart(STARRED, ""));
        if (filters.getDownloaded()) parts.add(new FilterPart(DOWNLOADED, ""));
        if (filters.getRatedFourPlus()) parts.add(new FilterPart(RATED, ""));
        if (filters.getNeverPlayed()) parts.add(new FilterPart(NEVER_PLAYED, ""));
        List<String> genres = new ArrayList<>(filters.getGenres());
        Collections.sort(genres, String.CASE_INSENSITIVE_ORDER);
        for (String genre : genres) parts.add(new FilterPart(GENRE, genre));
        if (filters.hasYears()) {
            FilterPart years = new FilterPart(YEARS, "");
            years.yearFrom = filters.getYearFrom();
            years.yearTo = filters.getYearTo();
            parts.add(years);
        }
        List<String> types = new ArrayList<>(filters.getReleaseTypes());
        Collections.sort(types);
        for (String type : types) parts.add(new FilterPart(RELEASE, type));
        return parts;
    }

    public String label(Context context) {
        switch (kind) {
            case STARRED:
                return context.getString(R.string.search_filter_starred);
            case DOWNLOADED:
                return context.getString(R.string.search_filter_downloaded);
            case RATED:
                return context.getString(R.string.search_filter_rated);
            case NEVER_PLAYED:
                return context.getString(R.string.search_filter_never_played);
            case GENRE:
                return context.getString(R.string.search_filter_genre, value);
            case YEARS:
                return SearchLabels.years(context, yearFrom, yearTo);
            default:
                return SearchLabels.releaseType(context, value);
        }
    }

    public SearchFilters without(SearchFilters filters) {
        Set<String> genres = new HashSet<>(filters.getGenres());
        Set<String> types = new HashSet<>(filters.getReleaseTypes());
        if (kind == GENRE) genres.remove(value);
        if (kind == RELEASE) types.remove(value);
        boolean keepYears = kind != YEARS;
        return new SearchFilters(filters.getStarred() && kind != STARRED, filters.getDownloaded() && kind != DOWNLOADED,
                filters.getRatedFourPlus() && kind != RATED, filters.getNeverPlayed() && kind != NEVER_PLAYED, genres,
                keepYears ? filters.getYearFrom() : null, keepYears ? filters.getYearTo() : null, types);
    }
}

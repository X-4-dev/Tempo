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

    private static final int STARRED = 0, DOWNLOADED = 1, RATED = 2, NEVER_PLAYED = 3, GENRE = 4, YEARS = 5, RELEASE = 6,
            MOOD = 7, VOCALS = 8, BPM = 9, INSTRUMENT = 10;
    // The year or BPM range's ends, for its chip
    private Integer from, to;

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
            years.from = filters.getYearFrom();
            years.to = filters.getYearTo();
            parts.add(years);
        }
        List<String> types = new ArrayList<>(filters.getReleaseTypes());
        Collections.sort(types);
        for (String type : types) parts.add(new FilterPart(RELEASE, type));
        List<String> moods = new ArrayList<>(filters.getMoods());
        Collections.sort(moods);
        for (String mood : moods) parts.add(new FilterPart(MOOD, mood));
        List<String> instruments = new ArrayList<>(filters.getInstruments());
        Collections.sort(instruments);
        for (String value : instruments) parts.add(new FilterPart(INSTRUMENT, value));
        List<String> vocals = new ArrayList<>(filters.getVocals());
        Collections.sort(vocals);
        for (String value : vocals) parts.add(new FilterPart(VOCALS, value));
        if (filters.hasBpm()) {
            FilterPart bpm = new FilterPart(BPM, "");
            bpm.from = filters.getBpmFrom();
            bpm.to = filters.getBpmTo();
            parts.add(bpm);
        }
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
                return SearchLabels.years(context, from, to);
            case MOOD:
                return SearchLabels.mood(value);
            case INSTRUMENT:
                return SearchLabels.instrument(value);
            case VOCALS:
                return SearchLabels.vocals(context, value);
            case BPM:
                return SearchLabels.bpm(context, from, to);
            default:
                return SearchLabels.releaseType(context, value);
        }
    }

    /** The filters with this one off, every other kept (the with… copies keep the rest). */
    public SearchFilters without(SearchFilters filters) {
        switch (kind) {
            case STARRED:
                return filters.withStarred(false);
            case DOWNLOADED:
                return filters.withDownloaded(false);
            case RATED:
                return filters.withRatedFourPlus(false);
            case NEVER_PLAYED:
                return filters.withNeverPlayed(false);
            case GENRE:
                return filters.withGenres(minus(filters.getGenres()));
            case YEARS:
                return filters.withYearsAsTyped(null, null);
            case MOOD:
                return filters.withMoods(minus(filters.getMoods()));
            case INSTRUMENT:
                return filters.withInstruments(minus(filters.getInstruments()));
            case VOCALS:
                return filters.withVocals(minus(filters.getVocals()));
            case BPM:
                return filters.withBpmAsTyped(null, null);
            default:
                return filters.withReleaseTypes(minus(filters.getReleaseTypes()));
        }
    }

    private Set<String> minus(Set<String> values) {
        Set<String> left = new HashSet<>(values);
        left.remove(value);
        return left;
    }
}

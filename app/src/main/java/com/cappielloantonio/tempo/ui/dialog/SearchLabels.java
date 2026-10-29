package com.cappielloantonio.tempo.ui.dialog;

import android.content.Context;

import androidx.annotation.StringRes;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.search.SearchSort;

/** The unified search's words for its choices, shared by the search page and its sheets. */
public final class SearchLabels {
    private SearchLabels() {
    }

    /** "70s" for 1970. */
    public static String decade(Context context, int decade) {
        return context.getString(R.string.search_filter_decade, decade % 100);
    }

    /** A release type as the sync stores it ("ep") as the sheet shows it ("EP"); an unknown one as it is. */
    public static String releaseType(Context context, String type) {
        switch (type) {
            case "album":
                return context.getString(R.string.search_release_album);
            case "ep":
                return context.getString(R.string.search_release_ep);
            case "single":
                return context.getString(R.string.search_release_single);
            case "compilation":
                return context.getString(R.string.search_release_compilation);
            case "live":
                return context.getString(R.string.search_release_live);
            default:
                return type;
        }
    }

    @StringRes
    public static int sort(SearchSort sort) {
        switch (sort) {
            case NAME:
                return R.string.search_sort_name;
            case YEAR:
                return R.string.search_sort_year;
            case MOST_PLAYED:
                return R.string.search_sort_most_played;
            case RECENTLY_ADDED:
                return R.string.search_sort_recently_added;
            default:
                return R.string.search_sort_best_match;
        }
    }
}

package com.cappielloantonio.tempo.ui.dialog;

import android.content.Context;

import androidx.annotation.StringRes;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.search.SearchSort;

/** The unified search's words for its choices, shared by the search page and its sheets. */
public final class SearchLabels {
    private SearchLabels() {
    }

    /** A year range's chip: "1970–1989", "From 1970" or "Up to 1989" (one year: "1975"). */
    public static String years(Context context, Integer from, Integer to) {
        if (from != null && to != null) {
            return from.equals(to) ? String.valueOf(from) : context.getString(R.string.search_filter_years, from, to);
        }
        if (from != null) return context.getString(R.string.search_filter_year_from, from);
        return context.getString(R.string.search_filter_year_to, to);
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

    /** A mood as the sync stores it ("happy") as the chips show it ("Happy"). */
    public static String mood(String value) {
        if (value.isEmpty()) return value;
        return value.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + value.substring(1);
    }

    /**
     * A BPM range's chip, from its stored ends: "90–120 BPM", "Up to 89 BPM" or "121 BPM and up" (one
     * value: "100 BPM"), so the presets (none, 89) and (121, none) read as they were picked.
     */
    /**
     * An instrument as the sync stores it ("electric guitar") as the chips show it: the server's spelling
     * once the sheet has read it ("Electric Guitar"), else each word capitalised.
     */
    public static String instrument(String value) {
        String label = com.cappielloantonio.tempo.smartplaylist.SmartSuggestions.instrumentLabel(value);
        if (label != null) return label;
        StringBuilder out = new StringBuilder(value.length());
        boolean start = true;
        for (char c : value.toCharArray()) {
            out.append(start ? Character.toUpperCase(c) : c);
            start = c == ' ' || c == '-';
        }
        return out.toString();
    }

    public static String bpm(Context context, Integer from, Integer to) {
        if (from != null && to != null) {
            return from.equals(to) ? context.getString(R.string.search_filter_bpm_one, from) : context.getString(R.string.search_filter_bpm, from, to);
        }
        if (from != null) return context.getString(R.string.search_filter_bpm_from, from);
        return context.getString(R.string.search_filter_bpm_to, to);
    }

    /** A vocals value, stored lower-cased ("female") or as sent ("Female"), as the sheet shows it; an unknown one as it is. */
    public static String vocals(Context context, String value) {
        switch (value.toLowerCase(java.util.Locale.ROOT)) {
            case "female":
                return context.getString(R.string.search_vocals_female);
            case "male":
                return context.getString(R.string.search_vocals_male);
            case "instrumental":
                return context.getString(R.string.search_vocals_instrumental);
            default:
                return value;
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
            case ALBUM_ORDER:
                return R.string.search_sort_album_order;
            default:
                return R.string.search_sort_best_match;
        }
    }
}

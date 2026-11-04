package com.cappielloantonio.tempo.repository;

import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.List;
import java.util.stream.Collectors;

/** Ratings: the minimum-rating filter on what plays (code health ARCH-3). */
public final class RatingRepository {
    private RatingRepository() {
    }

    /** Drops, in place, the songs rated below the "minimum star rating" setting; unrated songs stay. */
    public static void filterByMinimum(List<Child> toFilter) {
        if (toFilter == null || toFilter.isEmpty()) return;

        List<Child> filtered = toFilter
                .stream()
                .filter(child -> (child.getUserRating() != null && child.getUserRating() >= Preferences.getMinStarRatingAccepted()) || (child.getUserRating() == null))
                .collect(Collectors.toList());

        toFilter.clear();

        toFilter.addAll(filtered);
    }
}

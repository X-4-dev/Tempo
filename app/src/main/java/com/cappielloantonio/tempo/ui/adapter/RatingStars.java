package com.cappielloantonio.tempo.ui.adapter;

import android.widget.ImageView;

/**
 * A row's five rating stars (song rows, the player queue). Each star's image is the
 * {@code ic_rating_star} level-list, so showing a rating sets levels: it used to load one of two
 * drawables for each of the five stars on every bind (code health UI-A10).
 */
final class RatingStars {
    private RatingStars() {
    }

    /** Fills the first {@code rating} stars and outlines the rest. */
    static void show(int rating, ImageView... stars) {
        for (int i = 0; i < stars.length; i++) stars[i].setImageLevel(rating > i ? 1 : 0);
    }
}

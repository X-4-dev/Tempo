package com.cappielloantonio.tempo.repository;

import androidx.annotation.Nullable;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.RatingRegistry;

import java.util.List;
import java.util.stream.Collectors;

/** Ratings: rating an item, and the minimum-rating filter on what plays (code health ARCH-3, VM-7). */
public class RatingRepository {
    /** What is rated. */
    public enum Kind { SONG, ALBUM, ARTIST }

    /**
     * Rates the item on the server, nobody waiting for the answer. A song's or album's rating also
     * goes to the local copy at once (an artist's has nowhere to go there). The copies a song keeps
     * elsewhere follow once the server has it: nothing later would put them right after a refusal.
     */
    public void rate(Kind kind, String id, int rating) {
        if (kind == Kind.SONG) LocalListening.songRated(id, rating);
        else if (kind == Kind.ALBUM) LocalListening.albumRated(id, rating);

        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(SubsonicCallbacks.onAccepted(response -> {
                    if (kind == Kind.SONG) accepted(id, rating);
                }, () -> {
                }, () -> {
                }));
    }

    // Queues, the play history and downloads each keep their own copy of a song, which their rows
    // show. A rating of 0 clears it.
    private static void accepted(String id, int rating) {
        RatingRegistry.set(id, rating);
        Integer kept = rating > 0 ? rating : null;
        AppDatabase database = AppDatabase.getInstance();
        // On the queues' lane, so a rewrite of their rows asked for before this can't overwrite it
        DatabaseWorker.queue().write(() -> database.queueDao().setUserRating(id, kept));
        DatabaseWorker.write(() -> database.runInTransaction(() -> {
            database.chronologyDao().setUserRating(id, kept);
            database.downloadDao().setUserRating(id, kept);
        }));
    }

    /** Drops, in place, the songs rated below the "minimum star rating" setting; unrated songs stay. */
    public static void filterByMinimum(@Nullable List<Child> toFilter) {
        if (toFilter == null || toFilter.isEmpty()) return;

        List<Child> filtered = toFilter
                .stream()
                .filter(child -> (child.getUserRating() != null && child.getUserRating() >= Preferences.getMinStarRatingAccepted()) || (child.getUserRating() == null))
                .collect(Collectors.toList());

        toFilter.clear();

        toFilter.addAll(filtered);
    }
}

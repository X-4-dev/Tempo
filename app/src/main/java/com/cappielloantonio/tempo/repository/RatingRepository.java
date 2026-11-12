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

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Ratings: rating a song, and the minimum-rating filter on what plays (code health ARCH-3, VM-7).
 * Only songs are rated in the app (album and artist rating, never offered, went 2026-11-07).
 */
public class RatingRepository {
    /**
     * Rates the song on the server, nobody waiting for the answer, and in the local copy at once. The
     * copies a song keeps elsewhere follow once the server has it: nothing later would put them right
     * after a refusal.
     */
    public void rateSong(String id, int rating) {
        LocalListening.songRated(id, rating);

        App.getSubsonicClientInstance(false)
                .getMediaAnnotationClient()
                .setRating(id, rating)
                .enqueue(SubsonicCallbacks.onAccepted(response -> {
                    accepted(id, rating);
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

    /** A new list of the songs {@link #filterByMinimum} keeps: for an answer that may be shared. */
    public static List<Child> withMinimum(@Nullable List<Child> songs) {
        List<Child> kept = songs == null ? new ArrayList<>() : new ArrayList<>(songs);
        filterByMinimum(kept);
        return kept;
    }

    /** Drops, in place, the songs rated below the "minimum star rating" setting; unrated songs stay. */
    public static void filterByMinimum(@Nullable List<Child> toFilter) {
        if (toFilter == null || toFilter.isEmpty()) return;

        List<Child> filtered = toFilter
                .stream()
                .filter(RatingRepository::meetsMinimum)
                .collect(Collectors.toList());

        toFilter.clear();

        toFilter.addAll(filtered);
    }

    /**
     * Whether the song may play under the "minimum star rating" setting: unrated, or rated at least
     * that. By its rating as it stands now: one given in this session counts, though the list was
     * read before it.
     */
    public static boolean meetsMinimum(Child child) {
        Integer rating = RatingRegistry.resolve(child.getId(), child.getUserRating());
        return rating == null || rating >= Preferences.getMinStarRatingAccepted();
    }

    /** A list to play from a tapped song: {@link #songs} from {@link #position}. */
    public static final class Tapped {
        public final List<Child> songs;
        public final int position;

        Tapped(List<Child> songs, int position) {
            this.songs = songs;
            this.position = position;
        }
    }

    /**
     * A list played from the song tapped at {@code position} (owner, 2026-11-11: a played list goes
     * through the minimum rating): the songs {@link #filterByMinimum} keeps, and the tapped one
     * whatever its rating, as the user asked for it by name.
     */
    public static Tapped aroundTapped(List<Child> songs, int position) {
        List<Child> kept = new ArrayList<>();
        int at = 0;
        for (int i = 0; i < songs.size(); i++) {
            Child song = songs.get(i);
            if (i == position) at = kept.size();
            if (i == position || meetsMinimum(song)) kept.add(song);
        }
        return new Tapped(kept, at);
    }
}

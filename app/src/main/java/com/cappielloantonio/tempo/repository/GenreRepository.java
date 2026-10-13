package com.cappielloantonio.tempo.repository;

import android.os.SystemClock;

import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.SharedAnswer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class GenreRepository {
    /*
     * getGenres answers every genre (618, with counts, on a 1.4 million song library: seconds under
     * load), and Library's sample, the genre page and the genre filter each asked for it. One answer
     * now serves them for ten minutes; a genre's counts change only as music is added.
     */
    private static final long GENRES_KEPT_MS = 10 * 60 * 1000;
    private static final SharedAnswer<List<Genre>> allGenres = new SharedAnswer<>(GENRES_KEPT_MS, SystemClock::elapsedRealtime);

    @VisibleForTesting
    static void forgetGenres() {
        allGenres.forget();
    }

    /** All genres sorted by name, or {@code size} random ones; nothing when the request fails. */
    public MutableLiveData<List<Genre>> getGenres(boolean random, int size) {
        MutableLiveData<List<Genre>> genres = new MutableLiveData<>();

        allGenres.get(App.getSubsonicClientInstance(false), GenreRepository::fetchGenres, all -> {
            if (all == null) return;
            if (all.isEmpty()) {
                genres.setValue(Collections.emptyList());
                return;
            }

            // A copy: the answer is shared
            List<Genre> genreList = new ArrayList<>(all);
            if (random) {
                Collections.shuffle(genreList);
            }

            if (size != -1) {
                genres.setValue(genreList.subList(0, Math.min(size, genreList.size())));
            } else {
                // A genre without a name (an untagged one, on some servers) threw in the sort
                genres.setValue(genreList.stream().sorted(Comparator.comparing(Genre::getGenre, Comparator.nullsLast(Comparator.naturalOrder()))).collect(Collectors.toList()));
            }
        });

        return genres;
    }

    // Every genre, an empty list for a reply without any, or null when the request fails
    private static void fetchGenres(Consumer<List<Genre>> onAnswer) {
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getGenres()
                .enqueue(SubsonicCallbacks.onAnswer(response -> {
                    if (response == null || response.getGenres() == null) {
                        onAnswer.accept(null);
                        return;
                    }
                    List<Genre> genreList = response.getGenres().getGenres();
                    onAnswer.accept(genreList != null ? genreList : Collections.emptyList());
                }));
    }
}

package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

public class GenreRepository {
    public MutableLiveData<List<Genre>> getGenres(boolean random, int size) {
        MutableLiveData<List<Genre>> genres = new MutableLiveData<>();

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getGenres()
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response == null || response.getGenres() == null) return;

                    List<Genre> genreList = response.getGenres().getGenres();
                    if (genreList == null || genreList.isEmpty()) {
                        genres.setValue(Collections.emptyList());
                        return;
                    }

                    if (random) {
                        Collections.shuffle(genreList);
                    }

                    if (size != -1) {
                        genres.setValue(genreList.subList(0, Math.min(size, genreList.size())));
                    } else {
                        // A genre without a name (an untagged one, on some servers) threw in the sort
                        genres.setValue(genreList.stream().sorted(Comparator.comparing(Genre::getGenre, Comparator.nullsLast(Comparator.naturalOrder()))).collect(Collectors.toList()));
                    }
                }));

        return genres;
    }
}

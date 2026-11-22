package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.GenreNodeRow;
import com.cappielloantonio.tempo.library.db.GenreRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.subsonic.models.Genre;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class GenreRepository {
    /**
     * All genres sorted by name, or {@code size} random ones, from the local copy (never the
     * server: plan deviation 20). Before the genres are synced, none; null when the read fails.
     * Once the library has sound genres, the random sample is the Library page's tiles instead: every
     * family with songs, most songs first, no shuffle and no cut (owner 2026-11-22, spec §5.4).
     */
    @NonNull
    public MutableLiveData<List<Genre>> getGenres(boolean random, int size) {
        return LocalQuery.load((db, lib) -> {
            List<Genre> genreList = new ArrayList<>();
            if (random && db.browseDao().soundGenres()) {
                List<GenreRow> families = db.browseDao().familyGenres(lib);
                // A tree without families (never sent so) keeps the old sample
                if (!families.isEmpty()) {
                    for (GenreRow row : families) genreList.add(LocalMapping.genre(row));
                    return genreList;
                }
            }
            for (GenreRow row : db.browseDao().genres(lib)) genreList.add(LocalMapping.genre(row));
            if (random) Collections.shuffle(genreList);
            return size != -1 ? new ArrayList<>(genreList.subList(0, Math.min(size, genreList.size()))) : genreList;
        }, new ArrayList<>(), Stage.GENRES);
    }

    /**
     * AudioMuse's genre tree for the "See all" page (owner 2026-11-22, board 4); empty until the
     * library has switched to sound genres, which keeps the page's tiles.
     */
    @NonNull
    public MutableLiveData<List<GenreNodeRow>> getGenreTree() {
        return LocalQuery.load((db, lib) -> db.browseDao().soundGenres() ? db.browseDao().genreTree() : new ArrayList<>(),
                new ArrayList<>(), Stage.GENRES);
    }
}

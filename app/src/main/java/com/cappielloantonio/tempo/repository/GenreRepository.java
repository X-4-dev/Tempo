package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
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
     */
    @NonNull
    public MutableLiveData<List<Genre>> getGenres(boolean random, int size) {
        return LocalQuery.load((db, lib) -> {
            List<Genre> genreList = new ArrayList<>();
            for (GenreRow row : db.browseDao().genres(lib)) genreList.add(LocalMapping.genre(row));
            if (random) Collections.shuffle(genreList);
            return size != -1 ? new ArrayList<>(genreList.subList(0, Math.min(size, genreList.size()))) : genreList;
        }, new ArrayList<>(), Stage.GENRES);
    }
}

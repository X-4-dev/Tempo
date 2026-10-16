package com.cappielloantonio.tempo.repository;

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
     * server: plan deviation 20). Before the genres are synced, none; nothing when the read fails.
     */
    public MutableLiveData<List<Genre>> getGenres(boolean random, int size) {
        MutableLiveData<List<Genre>> genres = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.GENRES);
        Integer lib = ready ? library.libraryFilter() : null;

        library.read(() -> {
            List<Genre> genreList = new ArrayList<>();
            if (!ready) return genreList;
            for (GenreRow row : db.browseDao().genres(lib)) genreList.add(LocalMapping.genre(row));
            return genreList;
        }, genreList -> {
            if (random) {
                Collections.shuffle(genreList);
            }
            genres.setValue(size != -1 ? new ArrayList<>(genreList.subList(0, Math.min(size, genreList.size()))) : genreList);
        }, () -> {
        });

        return genres;
    }
}

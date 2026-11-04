package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.repository.GenreRepository;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.util.MusicFolderScope;

import java.util.List;

public class GenreCatalogueViewModel extends AndroidViewModel {
    private final GenreRepository genreRepository;
    private final MusicFolderScope musicFolder = new MusicFolderScope();
    private LiveData<List<Genre>> genres;

    public GenreCatalogueViewModel(@NonNull Application application) {
        this(application, AppContainer.get().genres());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    GenreCatalogueViewModel(@NonNull Application application, GenreRepository genreRepository) {
        super(application);

        this.genreRepository = genreRepository;
    }

    public void loadGenreList() {
        // Read by music library, and this outlives the page: another one chosen since reads them again
        boolean otherLibrary = musicFolder.changed();
        if (genres == null || otherLibrary) {
            genres = genreRepository.getGenres(false, -1);
        }
    }

    @NonNull
    public LiveData<List<Genre>> getGenreList() {
        return genres;
    }
}

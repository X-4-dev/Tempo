package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.repository.GenreRepository;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.util.MusicFolderScope;

import com.cappielloantonio.tempo.library.db.GenreNodeRow;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GenreCatalogueViewModel extends AndroidViewModel {
    private final GenreRepository genreRepository;
    private final MusicFolderScope musicFolder = new MusicFolderScope();
    private LiveData<List<Genre>> genres;
    // AudioMuse's genre tree once the library has sound genres, else empty (owner 2026-11-22, board 4)
    private LiveData<List<GenreNodeRow>> tree;
    // The genres opened on the tree, lower-cased; kept across rotation
    private final Set<String> openGenres = new HashSet<>();

    public GenreCatalogueViewModel(@NonNull Application application) {
        this(application, AppContainer.get().genres());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    GenreCatalogueViewModel(@NonNull Application application, GenreRepository genreRepository) {
        super(application);

        this.genreRepository = genreRepository;
    }

    // The library's content version the genres were read at (LocalLibrary.contentVersion)
    private int readAt = -1;

    public void loadGenreList() {
        // Read by music library, and this outlives the page: another one chosen since reads them again
        boolean otherLibrary = musicFolder.changed();
        // So does a sync that has ended since (new genres, other counts), and a read that failed:
        // the list read first, or its failure, stayed until the app was restarted, as the artist
        // browser's did (v1 review VM-6)
        int version = LocalLibrary.contentVersion();
        boolean failed = genres != null && genres.isInitialized() && genres.getValue() == null;
        if (genres == null || otherLibrary || failed || version != readAt) {
            readAt = version;
            genres = genreRepository.getGenres(false, -1);
            tree = genreRepository.getGenreTree();
        }
    }

    @NonNull
    public LiveData<List<Genre>> getGenreList() {
        return genres;
    }

    @NonNull
    public LiveData<List<GenreNodeRow>> getGenreTree() {
        return tree;
    }

    /** The genres opened on the tree, lower-cased. */
    @NonNull
    public Set<String> openGenres() {
        return openGenres;
    }

    /** Opens genre {@code key} (lower-cased) on the tree, or closes it. */
    public void toggleGenre(String key) {
        if (!openGenres.remove(key)) openGenres.add(key);
    }
}

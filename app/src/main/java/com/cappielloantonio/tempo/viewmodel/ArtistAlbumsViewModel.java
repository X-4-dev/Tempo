package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.ArtistIndex;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.subsonic.models.Child;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** An artist's albums page (UI refresh §3d), from the local copy. */
public class ArtistAlbumsViewModel extends AndroidViewModel {
    public ArtistAlbumsViewModel(@NonNull Application application) {
        super(application);
    }

    /** The artist's albums in the active library, newest first; none without a local copy. */
    public LiveData<List<AlbumRow>> getAlbums(String artistId) {
        MutableLiveData<List<AlbumRow>> albums = new MutableLiveData<>();
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        Integer lib = library.libraryFilter();

        library.read(() -> db != null ? db.browseDao().albumsOfArtist(artistId, lib) : Collections.<AlbumRow>emptyList(),
                albums::setValue, () -> albums.setValue(Collections.emptyList()));
        return albums;
    }

    /** Every song of the artist, album by album, oldest album first; empty when there are none. */
    public void getSongs(String artistId, Consumer<List<Child>> onSongs) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        Integer lib = library.libraryFilter();

        library.read(() -> {
            List<Child> songs = new ArrayList<>();
            if (db == null) return songs;
            for (SongRow row : ArtistIndex.artistSongs(db, artistId, lib)) songs.add(LocalMapping.song(row));
            return songs;
        }, onSongs, () -> onSongs.accept(Collections.emptyList()));
    }

    /** The span of the albums' years ("1955–1965", one year "1961"), ignoring unknown years; "" without any. */
    public static String years(List<AlbumRow> albums) {
        int first = Integer.MAX_VALUE;
        int last = 0;
        for (AlbumRow album : albums) {
            if (album.getMaxYear() <= 0) continue;
            first = Math.min(first, album.getMaxYear());
            last = Math.max(last, album.getMaxYear());
        }
        if (last == 0) return "";
        return first == last ? Integer.toString(first) : first + "–" + last;
    }
}

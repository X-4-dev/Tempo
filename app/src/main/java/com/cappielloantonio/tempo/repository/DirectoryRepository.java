package com.cappielloantonio.tempo.repository;

import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.Stage;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.LibraryRow;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;

import java.util.ArrayList;
import java.util.List;

/**
 * The music libraries, from the local copy only. The folder view this served was replaced by the
 * artist browser (UI refresh §3); nothing is asked of the server.
 */
public class DirectoryRepository {
    private static final String TAG = "DirectoryRepository";

    /** The music libraries with synced albums (plan deviation 25); none before the albums are synced. */
    public MutableLiveData<List<MusicFolder>> getMusicFolders() {
        MutableLiveData<List<MusicFolder>> liveMusicFolders = new MutableLiveData<>();

        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        boolean ready = db != null && library.isReady(Stage.ALBUMS);

        library.read(() -> {
            List<MusicFolder> folders = new ArrayList<>();
            if (!ready) return folders;
            for (LibraryRow row : db.browseDao().syncedLibraries()) folders.add(new MusicFolder(String.valueOf(row.getId()), row.getName()));
            return folders;
        }, liveMusicFolders::setValue, () -> {
        });

        return liveMusicFolders;
    }
}

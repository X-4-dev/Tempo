package com.cappielloantonio.tempo.repository;

import androidx.annotation.NonNull;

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

    /** The music libraries with synced albums (plan deviation 25); none before the albums are synced, null for a failed read. */
    @NonNull
    public MutableLiveData<List<MusicFolder>> getMusicFolders() {
        return LocalQuery.load((db, lib) -> {
            List<MusicFolder> folders = new ArrayList<>();
            for (LibraryRow row : db.browseDao().syncedLibraries()) folders.add(new MusicFolder(String.valueOf(row.getId()), row.getName()));
            return folders;
        }, new ArrayList<>(), Stage.ALBUMS);
    }
}

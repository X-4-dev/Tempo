package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.db.LibraryRow;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;

import java.util.ArrayList;
import java.util.List;

public class SettingViewModel extends AndroidViewModel {
    private static final String TAG = "SettingViewModel";

    private final DirectoryRepository directoryRepository;

    private final MutableLiveData<List<MusicFolder>> musicFolders = new MutableLiveData<>(null);

    public SettingViewModel(@NonNull Application application) {
        this(application, AppContainer.get().directories());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    SettingViewModel(@NonNull Application application, DirectoryRepository directoryRepository) {
        super(application);

        this.directoryRepository = directoryRepository;
    }

    /** The music libraries with synced albums, from the local copy (plan deviation 25); the server isn't asked. */
    @NonNull
    public LiveData<List<MusicFolder>> getMusicFolders(LifecycleOwner owner) {
        if (musicFolders.getValue() == null) {
            LibraryDatabase db = LocalLibrary.get().database();
            if (db == null) {
                musicFolders.setValue(new ArrayList<>());
            } else {
                LocalLibrary.get().read(() -> db.browseDao().syncedLibraries(), libraries -> {
                    List<MusicFolder> folders = new ArrayList<>();
                    for (LibraryRow library : libraries) folders.add(new MusicFolder(String.valueOf(library.getId()), library.getName()));
                    musicFolders.setValue(folders);
                }, () -> musicFolders.setValue(new ArrayList<>()));
            }
        }

        return musicFolders;
    }
}

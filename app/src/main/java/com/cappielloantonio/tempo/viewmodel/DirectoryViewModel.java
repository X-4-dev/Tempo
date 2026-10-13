package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.subsonic.models.Directory;
import com.cappielloantonio.tempo.util.KeyedRequest;

public class DirectoryViewModel extends AndroidViewModel {
    private final DirectoryRepository directoryRepository;
    private final KeyedRequest<Directory> musicDirectory = new KeyedRequest<>(SystemClock::elapsedRealtime);

    public DirectoryViewModel(@NonNull Application application) {
        super(application);

        directoryRepository = new DirectoryRepository();
    }

    /**
     * The directory, one request per directory: the page and its Download action share it. Each
     * call used to send its own getMusicDirectory, so Download fetched the folder the page already
     * showed. Keyed, since a subfolder's page shares this view model with its parent's.
     */
    public LiveData<Directory> loadMusicDirectory(String id) {
        return musicDirectory.get(id, () -> directoryRepository.getMusicDirectory(id));
    }
}

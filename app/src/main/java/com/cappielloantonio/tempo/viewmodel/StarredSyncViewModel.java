package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.util.StarredSync;

import java.util.List;

public class StarredSyncViewModel extends AndroidViewModel {
    private final StarredSyncRepository starredSyncRepository;

    public StarredSyncViewModel(@NonNull Application application) {
        super(application);

        starredSyncRepository = new StarredSyncRepository();
    }

    /** The starred items of the kind with their songs, fetched anew on each call. */
    public LiveData<List<StarredSync.Group>> getGroups(StarredSync.Kind kind) {
        return starredSyncRepository.getGroups(kind);
    }
}

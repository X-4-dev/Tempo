package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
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
        this(application, AppContainer.get().starredSync());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    StarredSyncViewModel(@NonNull Application application, StarredSyncRepository starredSyncRepository) {
        super(application);

        this.starredSyncRepository = starredSyncRepository;
    }

    /** The starred items of the kind with their songs, fetched anew on each call. */
    @NonNull
    public LiveData<List<StarredSync.Group>> getGroups(StarredSync.Kind kind) {
        return starredSyncRepository.getGroups(kind);
    }
}

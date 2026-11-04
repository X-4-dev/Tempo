package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.Playlist;

import java.util.List;

public class PlaylistCatalogueViewModel extends AndroidViewModel {
    private final PlaylistRepository playlistRepository;

    private String type;

    private final MutableLiveData<List<Playlist>> playlistList = new MutableLiveData<>(null);

    public PlaylistCatalogueViewModel(@NonNull Application application) {
        this(application, AppContainer.get().playlists());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    PlaylistCatalogueViewModel(@NonNull Application application, PlaylistRepository playlistRepository) {
        super(application);

        this.playlistRepository = playlistRepository;
    }

    @NonNull
    public LiveData<List<Playlist>> getPlaylistList(LifecycleOwner owner) {
        if (playlistList.getValue() == null) {
            playlistRepository.getOrdinaryPlaylists(false, -1, false).observe(owner, playlistList::postValue);
        }

        return playlistList;
    }

    public void setType(String type) {
        this.type = type;
    }

    @Nullable
    public String getType() {
        return type;
    }

    private Integer seenPlaylistsVersion;

    /** Refetches the playlists after a create/rename/delete; the first call only records the current version. */
    public void onPlaylistsChanged(LifecycleOwner owner, Integer version) {
        if (seenPlaylistsVersion != null && !seenPlaylistsVersion.equals(version)) {
            playlistRepository.getOrdinaryPlaylists(false, -1, false).observe(owner, playlistList::postValue);
        }
        seenPlaylistsVersion = version;
    }
}

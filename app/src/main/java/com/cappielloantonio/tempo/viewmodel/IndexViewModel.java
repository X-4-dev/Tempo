package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.repository.MusicIndexCache;
import com.cappielloantonio.tempo.subsonic.models.Indexes;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;

public class IndexViewModel extends AndroidViewModel {
    private MusicFolder musicFolder;

    public IndexViewModel(@NonNull Application application) {
        super(application);
    }

    /** The kept index at once, checked with the server (MusicIndexCache). */
    public LiveData<Indexes> getIndexes(String musicFolderId) {
        return MusicIndexCache.getInstance().get(musicFolderId);
    }

    public String getMusicFolderName() {
        return musicFolder != null ? musicFolder.getName() : "";
    }

    public void setMusicFolder(MusicFolder musicFolder) {
        this.musicFolder = musicFolder;
    }
}

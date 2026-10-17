package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.subsonic.models.Indexes;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;

public class IndexViewModel extends AndroidViewModel {
    private MusicFolder musicFolder;

    public IndexViewModel(@NonNull Application application) {
        super(application);
    }

    /** The music folder's index, from the local copy (plan deviation 26). */
    public LiveData<Indexes> getIndexes(String musicFolderId) {
        return new DirectoryRepository().getIndexes(musicFolderId, null);
    }

    public String getMusicFolderName() {
        return musicFolder != null ? musicFolder.getName() : "";
    }

    public void setMusicFolder(MusicFolder musicFolder) {
        this.musicFolder = musicFolder;
    }
}

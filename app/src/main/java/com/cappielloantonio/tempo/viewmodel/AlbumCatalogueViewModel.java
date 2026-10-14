package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.interfaces.MediaCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;

import java.util.ArrayList;
import java.util.List;

public class AlbumCatalogueViewModel extends AndroidViewModel {
    private final MutableLiveData<List<AlbumID3>> albumList = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(true);

    private int page = 0;
    private Status status = Status.STOPPED;

    public AlbumCatalogueViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<List<AlbumID3>> getAlbumList() {
        return albumList;
    }

    public LiveData<Boolean> getLoadingStatus() {
        return loading;
    }

    public void loadAlbums() {
        page = 0;
        status = Status.RUNNING;
        albumList.setValue(new ArrayList<>());
        loadAlbums(500);
    }

    public void stopLoading() {
        status = Status.STOPPED;
    }

    private void loadAlbums(int size) {
        retrieveAlbums(new MediaCallback() {
            @Override
            public void onError(Exception exception) {
                // The list ends with the albums loaded so far; the spinner and the disabled sort
                // button used to stay until the page was reopened
                status = Status.STOPPED;
                loading.setValue(false);
            }

            @Override
            public void onLoadMedia(List<?> media) {
                if (status == Status.STOPPED) {
                    loading.setValue(false);
                    return;
                }

                List<AlbumID3> liveAlbum = albumList.getValue();

                liveAlbum.addAll((List<AlbumID3>) media);
                albumList.setValue(liveAlbum);

                if (media.size() == size) {
                    loadAlbums(size);
                    loading.setValue(true);
                } else {
                    status = Status.STOPPED;
                    loading.setValue(false);
                }
            }
        }, size, size * page++);
    }


    private void retrieveAlbums(MediaCallback callback, int size, int offset) {
        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2("alphabeticalByName", size, offset, null, null)
                .enqueue(SubsonicCallbacks.onReply(response -> {
                    if (response != null && response.getAlbumList2() != null && response.getAlbumList2().getAlbums() != null) {
                        callback.onLoadMedia(new ArrayList<>(response.getAlbumList2().getAlbums()));
                    } else {
                        callback.onError(new Exception("No album list in the reply"));
                    }
                }, failure -> callback.onError(new Exception(failure.getMessage()))));
    }

    private enum Status {
        RUNNING,
        STOPPED
    }
}
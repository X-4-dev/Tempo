package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.DownloadRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Section;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class AlbumListPageViewModel extends AndroidViewModel {
    private final AlbumRepository albumRepository;
    private final DownloadRepository downloadRepository;

    public String title;
    public ArtistID3 artist;

    private MutableLiveData<List<AlbumID3>> albumList;

    public int maxNumber = 500;

    public AlbumListPageViewModel(@NonNull Application application) {
        this(application, AppContainer.get().albums(), AppContainer.get().downloads());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    AlbumListPageViewModel(@NonNull Application application, AlbumRepository albumRepository, DownloadRepository downloadRepository) {
        super(application);

        this.albumRepository = albumRepository;
        this.downloadRepository = downloadRepository;
    }

    @NonNull
    public LiveData<List<AlbumID3>> getAlbumList() {
        albumList = new MutableLiveData<>(new ArrayList<>());

        switch (title) {
            case Constants.ALBUM_RECENTLY_PLAYED:
                albumList = following(albumRepository.getAlbums("recent", maxNumber, null, null));
                break;
            case Constants.ALBUM_MOST_PLAYED:
                albumList = following(albumRepository.getAlbums("frequent", maxNumber, null, null));
                break;
            case Constants.ALBUM_RECENTLY_ADDED:
                albumList = following(albumRepository.getAlbums("newest", maxNumber, null, null));
                break;
            case Constants.ALBUM_STARRED:
                albumList = albumRepository.getStarredAlbums(false, -1);
                break;
            case Constants.ALBUM_NEW_RELEASES:
                int currentYear = Calendar.getInstance().get(Calendar.YEAR);
                // All of this year's releases, newest first (B16: Home shows the first 20 and links
                // here, so this page no longer stops at the same 20); albums without a date last
                // Already newest first (sorted with the read, off the main thread); null when it
                // couldn't load, which the page says (DATA-1)
                albumList = following(albumRepository.getAlbums("byYear", maxNumber, currentYear, currentYear));
                break;
        }

        return albumList;
    }

    // An empty list until the answer comes
    private static MutableLiveData<List<AlbumID3>> following(LiveData<List<AlbumID3>> request) {
        Section<List<AlbumID3>> list = new Section<>();
        list.setValue(new ArrayList<>());
        list.show(request, list::setValue);
        return list;
    }
}

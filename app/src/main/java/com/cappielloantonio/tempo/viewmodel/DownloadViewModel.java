package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.SoundGenres;
import com.cappielloantonio.tempo.model.DownloadStack;
import com.cappielloantonio.tempo.model.SongColumns;
import com.cappielloantonio.tempo.repository.DownloadRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.Section;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

public class DownloadViewModel extends AndroidViewModel {
    private final DownloadRepository downloadRepository;

    private final Section<List<Child>> downloadedTrackSample = new Section<>();
    private final MutableLiveData<ArrayList<DownloadStack>> viewStack = new MutableLiveData<>(null);

    public DownloadViewModel(@NonNull Application application) {
        this(application, AppContainer.get().downloads());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    DownloadViewModel(@NonNull Application application, DownloadRepository downloadRepository) {
        super(application);

        this.downloadRepository = downloadRepository;

        initViewStack(new DownloadStack(Preferences.getDefaultDownloadViewType(), null));
    }

    @NonNull
    public LiveData<List<Child>> getDownloadedTracks() {
        // Each download row's song (a row is not a Child since DATA-2); one small object per row
        downloadedTrackSample.show(downloadRepository.getLiveDownload(), downloads -> {
            List<Child> songs = downloads != null ? SongColumns.toChildren(downloads) : null;
            downloadedTrackSample.setValue(songs);
            if (songs != null) loadSoundGenres(songs);
        });
        return downloadedTrackSample;
    }

    // Each download's main sound genre by song id, for the genre groups (spec 2026-11-22 §5.4); empty
    // before the library switched, and for songs not in it (their file genre groups them)
    private Map<String, String> soundGenres = Collections.emptyMap();

    /** The songs' main sound genres read from the library; the rows are worked out again once they're in. */
    private void loadSoundGenres(List<Child> songs) {
        LibraryDatabase db = LocalLibrary.get().database();
        if (db == null || !LocalLibrary.get().soundGenres()) return;
        List<String> ids = songs.stream().map(Child::getId).collect(Collectors.toList());
        LocalLibrary.get().read(() -> SoundGenres.mainGenres(db, ids), genres -> {
            // Only for the downloads still shown, and only when they change the groups
            if (downloadedTrackSample.getValue() != songs || genres.equals(soundGenres)) return;
            soundGenres = genres;
            rows = null;
            downloadedTrackSample.setValue(new ArrayList<>(songs));
        }, () -> {});
    }

    // The last rows worked out, and for which downloads and level
    private DownloadRows rows;
    private List<Child> rowsSongs;

    /**
     * The rows of the level shown over {@code songs} (code health UI-D: the adapter grouped and counted
     * them): an artist opened shows its albums, any other group its songs, the first level its grouping.
     * Worked out again only when the downloads or the level change (a rotation, a pick, the header
     * asking again reuse them).
     */
    @NonNull
    public DownloadRows rows(@NonNull DownloadStack level, List<Child> songs) {
        String shown = Constants.DOWNLOAD_TYPE_ARTIST.equals(level.getId()) ? Constants.DOWNLOAD_TYPE_ALBUM : Constants.DOWNLOAD_TYPE_TRACK;
        DownloadRows next = rows;
        if (next == null || songs != rowsSongs || !Objects.equals(next.filterKey, level.getId()) || !Objects.equals(next.filterValue, level.getView())) {
            next = DownloadRows.of(shown, level.getId(), level.getView(), songs, soundGenres);
            rows = next;
            rowsSongs = songs;
        }
        return next;
    }

    @NonNull
    public LiveData<ArrayList<DownloadStack>> getViewStack() {
        return viewStack;
    }

    public void initViewStack(DownloadStack level) {
        ArrayList<DownloadStack> stack = new ArrayList<>();
        stack.add(level);
        viewStack.setValue(stack);
    }

    public void pushViewStack(DownloadStack level) {
        ArrayList<DownloadStack> current = viewStack.getValue();
        ArrayList<DownloadStack> stack = current != null ? new ArrayList<>(current) : new ArrayList<>();
        stack.add(level);
        viewStack.setValue(stack);
    }

    public void popViewStack() {
        ArrayList<DownloadStack> current = viewStack.getValue();
        // A second tap on go back lands before the button hides: the top level stays (v1 review VM-8)
        if (current == null || current.size() <= 1) return;
        ArrayList<DownloadStack> stack = new ArrayList<>(current);
        stack.remove(stack.size() - 1);
        viewStack.setValue(stack);
    }
}

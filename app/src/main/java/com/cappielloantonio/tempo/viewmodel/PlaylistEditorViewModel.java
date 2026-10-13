package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.Share;

import java.util.ArrayList;
import java.util.List;

public class PlaylistEditorViewModel extends AndroidViewModel {
    private static final String TAG = "PlaylistEditorViewModel";

    private final PlaylistRepository playlistRepository;
    private final SharingRepository sharingRepository;

    private ArrayList<Child> songsToAdd;
    private Playlist toEdit;

    private MutableLiveData<List<Child>> songLiveList = new MutableLiveData<>();

    public PlaylistEditorViewModel(@NonNull Application application) {
        super(application);

        playlistRepository = new PlaylistRepository();
        sharingRepository = new SharingRepository();
    }

    /** Creates a playlist with the songs to add, public or private as chosen in the editor (B10). */
    public void createPlaylist(String name, boolean isPublic) {
        List<String> ids = new ArrayList<>();
        for (Child song : songsToAdd) ids.add(song.getId());
        playlistRepository.createPlaylist(name, ids, isPublic);
    }

    /**
     * Saves the edited name and songs. The visibility changes only when the editor's Public switch
     * was changed (B10); otherwise it is left as it is.
     */
    public void updatePlaylist(String name, boolean isPublic) {
        Playlist edited = toEdit;
        boolean wasPublic = Boolean.TRUE.equals(edited.isUniversal());
        Boolean publicParam = isPublic != wasPublic ? Boolean.valueOf(isPublic) : PlaylistRepository.keepVisibility(edited.isUniversal());
        // The editor is given the same Playlist instance the calling list/page shows; keep its name
        // and visibility current so editing it again doesn't pre-fill (and save back) the old ones
        playlistRepository.renameAndReplaceSongs(edited.getId(), name, publicParam, getPlaylistSongIds(), () -> {
            edited.setName(name);
            edited.setUniversal(isPublic);
        });
    }

    public void deletePlaylist() {
        if (toEdit != null) playlistRepository.deletePlaylist(toEdit.getId());
    }

    public ArrayList<Child> getSongsToAdd() {
        return songsToAdd;
    }

    public void setSongsToAdd(ArrayList<Child> songs) {
        this.songsToAdd = songs;
    }

    public Playlist getPlaylistToEdit() {
        return toEdit;
    }

    public void setPlaylistToEdit(Playlist playlist) {
        this.toEdit = playlist;

        if (playlist != null) {
            this.songLiveList = playlistRepository.getPlaylistSongs(toEdit.getId());
        } else {
            this.songLiveList = new MutableLiveData<>();
        }
    }

    public LiveData<List<Child>> getPlaylistSongLiveList() {
        return songLiveList;
    }

    public void removeFromPlaylistSongLiveList(int position) {
        List<Child> songs = songLiveList.getValue();
        // A swipe before the songs loaded, or on a row the list no longer has, threw
        if (songs == null || position < 0 || position >= songs.size()) return;
        songs.remove(position);
        songLiveList.postValue(songs);
    }

    public void orderPlaylistSongLiveListAfterSwap(List<Child> songs) {
        songLiveList.postValue(songs);
    }

    /** @return the edited song ids, or null if the playlist's songs never loaded (so they must not be overwritten) */
    private ArrayList<String> getPlaylistSongIds() {
        List<Child> songs = songLiveList.getValue();
        if (songs == null) return null;

        ArrayList<String> ids = new ArrayList<>();

        if (!songs.isEmpty()) {
            for (Child song : songs) {
                ids.add(song.getId());
            }
        }

        return ids;
    }

    public MutableLiveData<Share> sharePlaylist() {
        return sharingRepository.createShare(toEdit.getId(), toEdit.getName(), null);
    }
}

package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.repository.ShownPlaylist;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.PlaylistOrder;

import java.util.ArrayList;
import java.util.List;

public class PlaylistEditorViewModel extends AndroidViewModel {
    private static final String TAG = "PlaylistEditorViewModel";

    private final PlaylistRepository playlistRepository;
    private final SharingRepository sharingRepository;

    private ArrayList<Child> songsToAdd;
    private Playlist toEdit;

    // The playlist as the server has it, and its synced songs, which the editor shows (plan deviation 22)
    private LiveData<ShownPlaylist> shown;
    private MediatorLiveData<List<Child>> songLiveList = new MediatorLiveData<>();

    public PlaylistEditorViewModel(@NonNull Application application) {
        this(application, AppContainer.get().playlists(), AppContainer.get().sharing());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    PlaylistEditorViewModel(@NonNull Application application, PlaylistRepository playlistRepository, SharingRepository sharingRepository) {
        super(application);

        this.playlistRepository = playlistRepository;
        this.sharingRepository = sharingRepository;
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

    @Nullable
    public ArrayList<Child> getSongsToAdd() {
        return songsToAdd;
    }

    public void setSongsToAdd(ArrayList<Child> songs) {
        this.songsToAdd = songs;
    }

    @Nullable
    public Playlist getPlaylistToEdit() {
        return toEdit;
    }

    /**
     * The editor shown again after a rotation (v1 review VM-2 / COMP-3): when it is the playlist
     * already being edited, the edited songs and the instance the calling page shows are kept;
     * setting it again threw the removals and the new order away and asked the server again.
     */
    public void keepEditing(@NonNull Playlist playlist) {
        if (toEdit != null && toEdit.getId() != null && toEdit.getId().equals(playlist.getId())) return;
        setPlaylistToEdit(playlist);
    }

    public void setPlaylistToEdit(@Nullable Playlist playlist) {
        this.toEdit = playlist;

        MediatorLiveData<List<Child>> songs = new MediatorLiveData<>();
        this.songLiveList = songs;
        if (playlist != null) {
            LiveData<ShownPlaylist> loading = playlistRepository.getShownPlaylistSongs(toEdit.getId());
            this.shown = loading;
            // A copy the editor can change: remove and reorder act on the shown songs. Songs that
            // couldn't be loaded stay unset, so nothing can be saved over the playlist
            songs.addSource(loading, playlistShown -> {
                if (playlistShown != null) songs.setValue(new ArrayList<>(playlistShown.getSongs()));
            });
        } else {
            this.shown = null;
        }
    }

    @NonNull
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

    /**
     * @return the song ids to save: the edited ones, with the songs the editor hid (not synced) in
     * their places (PlaylistOrder); or null if the playlist's songs never loaded (so they must not
     * be overwritten)
     */
    private ArrayList<String> getPlaylistSongIds() {
        List<Child> songs = songLiveList.getValue();
        ShownPlaylist playlistShown = shown != null ? shown.getValue() : null;
        if (songs == null || playlistShown == null) return null;

        List<String> all = new ArrayList<>();
        for (Child song : playlistShown.getAll()) all.add(song.getId());
        List<String> edited = new ArrayList<>();
        for (Child song : songs) edited.add(song.getId());

        return new ArrayList<>(PlaylistOrder.merge(all, playlistShown.hiddenIndexes(), edited));
    }

    @NonNull
    public MutableLiveData<Share> sharePlaylist() {
        return sharingRepository.createShare(toEdit.getId(), toEdit.getName(), null);
    }
}

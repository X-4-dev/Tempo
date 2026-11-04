package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.PlaylistSongIds;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public class PlaylistChooserViewModel extends AndroidViewModel {
    private final PlaylistRepository playlistRepository;

    private final MutableLiveData<List<Playlist>> playlists = new MutableLiveData<>(null);
    private ArrayList<Child> toAdd = new ArrayList<>();

    public PlaylistChooserViewModel(@NonNull Application application) {
        this(application, AppContainer.get().playlists());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    PlaylistChooserViewModel(@NonNull Application application, PlaylistRepository playlistRepository) {
        super(application);

        this.playlistRepository = playlistRepository;
    }

    @NonNull
    public LiveData<List<Playlist>> getPlaylistList(LifecycleOwner owner) {
        playlistRepository.getOrdinaryPlaylists(false, -1, true).observe(owner, playlists::postValue);
        return playlists;
    }

    /**
     * Adds the songs to the playlist; unless duplicates are allowed in Settings, songs already in
     * it are left out (Tempus e1d63a9e, 1c2f1aa0). Never changes the playlist's visibility: an
     * earlier Tempus version set it from a switch on this dialog, so adding a song to a private
     * playlist could publish it.
     */
    public void addSongsToPlaylist(Playlist playlist) {
        if (NetworkUtil.isOffline()) {
            Toast.makeText(getApplication(), R.string.playlist_chooser_dialog_toast_add_failure, Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> songIds = toAdd.stream().map(Child::getId).collect(Collectors.toList());

        if (Preferences.allowPlaylistDuplicates()) {
            playlistRepository.addSongsToPlaylist(playlist.getId(), playlist.isUniversal(), songIds);
            return;
        }

        // Not tied to the dialog: it closes as soon as a playlist is picked
        LiveDataUtils.observeAnswer(playlistRepository.getPlaylistSongs(playlist.getId()), playlistSongs -> {
            if (playlistSongs == null) {
                // Without the playlist's songs the duplicates can't be told, so nothing is added
                Toast.makeText(getApplication(), R.string.playlist_chooser_dialog_toast_add_failure, Toast.LENGTH_SHORT).show();
                return;
            }
            List<String> existing = playlistSongs.stream().map(Child::getId).collect(Collectors.toList());
            List<String> fresh = PlaylistSongIds.withoutDuplicates(songIds, existing);
            if (fresh.isEmpty()) {
                Toast.makeText(getApplication(), R.string.playlist_chooser_dialog_toast_all_skipped, Toast.LENGTH_SHORT).show();
            } else {
                playlistRepository.addSongsToPlaylist(playlist.getId(), playlist.isUniversal(), fresh);
            }
        });
    }

    /**
     * Makes the songs the playlist's whole contents, in order and duplicates included (a queue
     * saved as it is), keeping its name and visibility.
     */
    public void replaceSongsOfPlaylist(Playlist playlist) {
        if (NetworkUtil.isOffline()) {
            Toast.makeText(getApplication(), R.string.playlist_chooser_dialog_toast_add_failure, Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<String> songIds = toAdd.stream().map(Child::getId).collect(Collectors.toCollection(ArrayList::new));
        playlistRepository.renameAndReplaceSongs(playlist.getId(), null, PlaylistRepository.keepVisibility(playlist.isUniversal()), songIds, null);
    }

    public void setSongsToAdd(ArrayList<Child> songs) {
        toAdd = songs != null ? songs : new ArrayList<>();
    }

    @NonNull
    public ArrayList<Child> getSongsToAdd() {
        return toAdd;
    }
}

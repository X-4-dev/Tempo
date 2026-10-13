package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.PlaylistSongsCache;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;

import java.util.ArrayList;
import java.util.List;

public class PlaylistPageViewModel extends AndroidViewModel {
    private final PlaylistRepository playlistRepository;

    private Playlist playlist;
    private MutableLiveData<List<Child>> songLiveList;
    // Set while a removal is with the server: indexes on the page are stale until it answers
    private boolean removing;
    // Set once the page shows the server's songs, not the ones kept from a last visit
    private boolean current;
    private boolean isOffline;

    public PlaylistPageViewModel(@NonNull Application application) {
        super(application);

        playlistRepository = new PlaylistRepository();
    }

    /**
     * The songs fetched by the last {@link #setPlaylist}. Every observer on the page shares this
     * one fetch: a separate request per observer downloaded a large playlist several times over,
     * and when one of them failed the Play buttons stayed disabled beside a filled song list.
     */
    public LiveData<List<Child>> getPlaylistSongLiveList() {
        return songLiveList;
    }

    public Playlist getPlaylist() {
        return playlist;
    }

    /**
     * Sets the playlist and starts fetching its songs, once each time the page is created. The
     * songs kept from the last visit show first (a large playlist took the server seconds), then
     * the server's.
     */
    public void setPlaylist(Playlist playlist) {
        this.playlist = playlist;
        current = false;
        songLiveList = playlistRepository.getPlaylistSongsKeptFirst(playlist.getId(), () -> {
            if (this.playlist == playlist) current = true;
        });
    }

    /**
     * The position of {@code song} in the whole playlist, or -1 if it can't be told. The page may
     * show a filtered list, so the row's position is not the playlist index: look for this very
     * song object, or else a song id that appears only once. Not while the page shows the songs
     * kept from a last visit: the playlist may have changed since, and a removal goes by position.
     */
    public int indexInPlaylist(Child song) {
        List<Child> songs = songLiveList != null ? songLiveList.getValue() : null;
        if (songs == null || song == null || removing || !current) return -1;

        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i) == song) return i;
        }

        int found = -1;
        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i).getId().equals(song.getId())) {
                if (found != -1) return -1;
                found = i;
            }
        }
        return found;
    }

    /** Removes the song at {@code index} of the playlist, then from the page's list (B8). */
    public void removeSong(int index, Runnable onRemoved) {
        if (removing) return;
        removing = true;
        Playlist removingFrom = playlist;
        playlistRepository.removeSongFromPlaylist(removingFrom.getId(), removingFrom.isUniversal(), index, removed -> {
            removing = false;
            if (!removed) return;
            List<Child> songs = songLiveList.getValue();
            if (removingFrom == playlist && songs != null && index < songs.size()) {
                List<Child> updated = new ArrayList<>(songs);
                updated.remove(index);
                songLiveList.setValue(updated);
                removingFrom.setSongCount(updated.size());
                // So the next visit doesn't first show the song again
                PlaylistSongsCache.write(removingFrom.getId(), updated);
            }
            if (onRemoved != null) onRemoved.run();
        });
    }

    public LiveData<Boolean> isPinned(LifecycleOwner owner) {
        MutableLiveData<Boolean> isPinnedLive = new MutableLiveData<>();

        playlistRepository.getPinnedPlaylists().observe(owner, playlists -> {
            isPinnedLive.postValue(playlists.stream().anyMatch(obj -> obj.getId().equals(playlist.getId())));
        });

        return isPinnedLive;
    }

    public void setPinned(boolean isNowPinned) {
        if (isNowPinned) {
            playlistRepository.insert(playlist);
        } else {
            playlistRepository.delete(playlist);
        }
    }
}

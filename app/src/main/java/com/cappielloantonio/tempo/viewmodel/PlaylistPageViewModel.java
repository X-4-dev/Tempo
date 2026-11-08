package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.PlaylistSongsCache;
import com.cappielloantonio.tempo.repository.ShownPlaylist;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import androidx.lifecycle.Transformations;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public class PlaylistPageViewModel extends AndroidViewModel {
    private final PlaylistRepository playlistRepository;

    private Playlist playlist;
    // The playlist as shown: its synced songs, with their places in the server's list
    private MutableLiveData<ShownPlaylist> shown;
    private MediatorLiveData<List<Child>> songLiveList = new MediatorLiveData<>();
    // Set while a removal is with the server: indexes on the page are stale until it answers
    private boolean removing;
    // Set once the page shows the server's songs, not the ones kept from a last visit
    private boolean current;
    // Set when the server's songs didn't come: the ones shown (kept from a last visit) are all there are
    private boolean failed;
    // The Download waiting for the server's songs, and the list it waits on (whenSongsCurrent)
    @Nullable
    private Observer<List<Child>> waitingForCurrent;
    @Nullable
    private LiveData<List<Child>> waitingOn;
    private boolean isOffline;

    public PlaylistPageViewModel(@NonNull Application application) {
        this(application, AppContainer.get().playlists());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    PlaylistPageViewModel(@NonNull Application application, PlaylistRepository playlistRepository) {
        super(application);

        this.playlistRepository = playlistRepository;
    }

    /**
     * The songs fetched by the last {@link #setPlaylist}: the synced ones (plan deviation 22). Every
     * observer on the page shares this one fetch: a separate request per observer downloaded a large
     * playlist several times over, and when one of them failed the Play buttons stayed disabled
     * beside a filled song list.
     */
    @NonNull
    public LiveData<List<Child>> getPlaylistSongLiveList() {
        return songLiveList;
    }

    /**
     * Calls {@code onSongs} once with the playlist's songs as the server has them: at once when the
     * page shows them, otherwise when they arrive (the songs kept from a last visit may be stale).
     * For the Download action, which observed the list on every tap and downloaded the playlist
     * again on every later update: the server's answer, each removal (v1 review FRAG-4, VM-4). A
     * second tap while the first still waits takes its place: one download. If the server's songs
     * don't come (offline), the shown ones are taken, as before the fix; with none shown, nothing.
     */
    public void whenSongsCurrent(@NonNull LifecycleOwner owner, @NonNull Consumer<List<Child>> onSongs) {
        LiveData<List<Child>> songs = songLiveList;
        if ((current || failed) && songs.getValue() != null) {
            onSongs.accept(songs.getValue());
            return;
        }
        if (waitingOn != null && waitingForCurrent != null) waitingOn.removeObserver(waitingForCurrent);
        Observer<List<Child>> waiting = new Observer<List<Child>>() {
            @Override
            public void onChanged(List<Child> value) {
                if (!(current || failed) || value == null || songs != songLiveList) return;
                songs.removeObserver(this);
                waitingForCurrent = null;
                waitingOn = null;
                onSongs.accept(value);
            }
        };
        waitingForCurrent = waiting;
        waitingOn = songs;
        songs.observe(owner, waiting);
        // This model outlives the page: a wait whose page went first lets go of it (the callback holds the page)
        owner.getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onDestroy(@NonNull LifecycleOwner destroyed) {
                if (waitingForCurrent != waiting) return;
                waitingForCurrent = null;
                waitingOn = null;
            }
        });
    }

    @Nullable
    public Playlist getPlaylist() {
        return playlist;
    }

    /**
     * Whether the song sheet may offer to remove songs: not from a smart playlist, whose rules pick its
     * songs, nor from one the server marks read-only (another user's, a synced file), which refuses it.
     * A pinned playlist from the database has no read-only flag kept, so only the smart check applies.
     */
    public boolean songsEditable() {
        return playlist != null && !Boolean.TRUE.equals(playlist.getReadonly()) && !SmartPlaylistRepository.get().isSmart(playlist);
    }

    /**
     * Sets the playlist and starts fetching its songs, once each time the page is created. The
     * songs kept from the last visit show first (a large playlist took the server seconds), then
     * the server's.
     */
    public void setPlaylist(@NonNull Playlist playlist) {
        // This model is the activity's: another playlist must not show the last one's songs (with
        // Play on) until its own arrive. The same one, set again when its page is made again, keeps them.
        boolean another = this.playlist == null || !Objects.equals(this.playlist.getId(), playlist.getId());
        this.playlist = playlist;
        current = false;
        failed = false;
        if (shown != null) songLiveList.removeSource(shown);
        // A list of its own, with no value yet: the page (observing after this) shows it loading.
        // Setting null cleared the last songs but read as "Couldn't load these songs", Play off, for
        // the 20 s a large playlist took the server during a sync (emulator, 2026-11-03)
        if (another) songLiveList = new MediatorLiveData<>();
        shown = playlistRepository.getShownPlaylistSongsKeptFirst(playlist.getId(), () -> {
            if (this.playlist == playlist) current = true;
        }, () -> {
            if (this.playlist != playlist) return;
            failed = true;
            // A Download waiting with the kept songs on screen takes them: no later value will wake it
            Observer<List<Child>> waiting = waitingForCurrent;
            if (waiting != null && waitingOn == songLiveList) waiting.onChanged(songLiveList.getValue());
        });
        MediatorLiveData<List<Child>> into = songLiveList;
        into.addSource(shown, playlistShown -> {
            // Before the list goes out: the page reads them as it arrives (shownSeconds). The
            // Playlist it was opened with can be older than these songs
            if (playlistShown != null && playlistShown.getServerSeconds() != null) {
                playlist.setDuration(playlistShown.getServerSeconds());
                playlist.setSongCount(playlistShown.getAll().size());
            }
            into.setValue(playlistShown != null ? playlistShown.getSongs() : null);
        });
    }

    /**
     * The position of {@code song} in the whole playlist on the server, or -1 if it can't be told.
     * The page shows the synced songs only, so the row's position is not the playlist index: look
     * for this very song object, or else a song id that appears only once, and take its index in
     * the server's list. Not while the page shows the songs kept from a last visit: the playlist
     * may have changed since, and a removal goes by position.
     */
    public int indexInPlaylist(@Nullable Child song) {
        ShownPlaylist playlistShown = shown != null ? shown.getValue() : null;
        if (playlistShown == null || song == null || removing || !current) return -1;
        List<Child> songs = playlistShown.getSongs();

        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i) == song) return playlistShown.getServerIndexes()[i];
        }

        int found = -1;
        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i).getId().equals(song.getId())) {
                if (found != -1) return -1;
                found = i;
            }
        }
        return found != -1 ? playlistShown.getServerIndexes()[found] : -1;
    }

    /** Removes the song at {@code index} of the playlist on the server, then from the page's list (B8). */
    public void removeSong(int index, @Nullable Runnable onRemoved) {
        if (removing) return;
        removing = true;
        Playlist removingFrom = playlist;
        MutableLiveData<ShownPlaylist> removingShown = shown;
        playlistRepository.removeSongFromPlaylist(removingFrom.getId(), removingFrom.isUniversal(), index, removed -> {
            removing = false;
            if (!removed) return;
            ShownPlaylist playlistShown = removingShown.getValue();
            if (removingFrom == playlist && playlistShown != null && index < playlistShown.getAll().size()) {
                Integer gone = playlistShown.getAll().get(index).getDuration();
                ShownPlaylist updated = playlistShown.without(index);
                // Before the list goes out: the page reads them as it arrives (shownSeconds). The
                // server's count, hidden songs included: its length includes them too
                removingFrom.setSongCount(updated.getAll().size());
                removingFrom.setDuration(Math.max(0, removingFrom.getDuration() - (gone != null ? gone : 0)));
                removingShown.setValue(updated);
                // So the next visit doesn't first show the song again
                PlaylistSongsCache.write(removingFrom.getId(), updated.getAll());
            }
            if (onRemoved != null) onRemoved.run();
        });
    }

    /**
     * The length the page shows for {@code songs}. The playlist's own when they are all its songs,
     * the number its row shows: the server adds up exact lengths, and each song only carries whole
     * seconds, so the songs' sum came to 16 minutes less on 2,000 songs (Y2). When some aren't shown,
     * what is shown is what is added up.
     */
    public long shownSeconds(@NonNull List<Child> songs) {
        if (playlist != null && songs.size() == playlist.getSongCount()) return playlist.getDuration();
        long seconds = 0;
        for (Child song : songs) seconds += song.getDuration() != null ? song.getDuration() : 0;
        return seconds;
    }

    @NonNull
    public LiveData<Boolean> isPinned() {
        return Transformations.map(playlistRepository.getPinnedPlaylists(),
                playlists -> playlists.stream().anyMatch(obj -> obj.getId().equals(playlist.getId())));
    }

    public void setPinned(boolean isNowPinned) {
        if (isNowPinned) {
            playlistRepository.insert(playlist);
        } else {
            playlistRepository.delete(playlist);
        }
    }
}

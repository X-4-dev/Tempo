package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.repository.GenreRepository;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.Indexes;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public class LibraryViewModel extends AndroidViewModel {
    private static final String TAG = "LibraryViewModel";

    private final DirectoryRepository directoryRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final GenreRepository genreRepository;
    private final PlaylistRepository playlistRepository;

    private final MutableLiveData<List<MusicFolder>> musicFolders = new MutableLiveData<>(null);
    private final MutableLiveData<Indexes> indexes = new MutableLiveData<>(null);
    private final MutableLiveData<List<Playlist>> playlistSample = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> sampleAlbum = new MutableLiveData<>(null);
    private final MutableLiveData<List<ArtistID3>> sampleArtist = new MutableLiveData<>(null);
    private final MutableLiveData<List<Genre>> sampleGenres = new MutableLiveData<>(null);

    private String cachedMusicFolderId = Preferences.getActiveMusicFolderId();
    private int musicFolderGeneration = 0;

    // A request counts as in flight until it answers or this long has passed. The repositories stay
    // silent when a request fails, so without the limit a failed prefetch would block the page's
    // own request for the rest of the session.
    private static final long IN_FLIGHT_TIMEOUT_MS = 30_000;
    private final LongSupplier clock;
    private final Map<LiveData<?>, Long> inFlight = new HashMap<>();

    public LibraryViewModel(@NonNull Application application) {
        this(application, SystemClock::elapsedRealtime);
    }

    LibraryViewModel(@NonNull Application application, LongSupplier clock) {
        super(application);
        this.clock = clock;

        directoryRepository = new DirectoryRepository();
        albumRepository = new AlbumRepository();
        artistRepository = new ArtistRepository();
        genreRepository = new GenreRepository();
        playlistRepository = new PlaylistRepository();
    }

    /**
     * Same reasoning as HomeViewModel. Genres, playlists and the folder list take no folder id, so
     * they stay.
     */
    public boolean clearCacheIfMusicFolderChanged() {
        String activeMusicFolderId = Preferences.getActiveMusicFolderId();
        if (Objects.equals(activeMusicFolderId, cachedMusicFolderId)) return false;

        cachedMusicFolderId = activeMusicFolderId;
        musicFolderGeneration++;

        sampleAlbum.setValue(null);
        sampleArtist.setValue(null);
        // An answer still on its way belongs to the old folder and is dropped, so ask again.
        inFlight.remove(sampleAlbum);
        inFlight.remove(sampleArtist);

        return true;
    }

    /**
     * Same reasoning as HomeViewModel.reloadIfMusicFolderChanged.
     */
    public void reloadIfMusicFolderChanged(LifecycleOwner owner) {
        if (!clearCacheIfMusicFolderChanged()) return;

        refreshAlbumSample(owner);
        refreshArtistSample(owner);
    }

    /**
     * Same reasoning as HomeViewModel.setIfCurrentGeneration.
     */
    private <T> Observer<T> setIfCurrentGeneration(MutableLiveData<T> target) {
        int generation = musicFolderGeneration;

        return value -> {
            if (generation == musicFolderGeneration) target.setValue(value);
        };
    }

    /**
     * Loads the samples before the Library page is first opened, so it draws them from memory
     * instead of waiting on the network. The page doesn't send them again while they're in flight.
     *
     * @return false when skipped, so the caller doesn't ask for the samples itself either
     */
    public boolean prefetch(LifecycleOwner owner) {
        // Skipped when it would spend data the user may never need, or could only fail. The page
        // then loads its samples when opened, as it always did.
        if (Preferences.isDataSavingMode() || NetworkUtil.isOffline()) return false;

        if (Preferences.isMusicDirectorySectionVisible()) getMusicFolders(owner);
        getAlbumSample(owner);
        getArtistSample(owner);
        getGenreSample(owner);
        getPlaylistSample(owner);
        return true;
    }

    /**
     * Sends the request unless the target already has a value or an earlier request for it is
     * still in flight.
     */
    private <T> void requestIfNeeded(MutableLiveData<T> target, LifecycleOwner owner, Supplier<LiveData<T>> request, Observer<T> onAnswer) {
        if (target.getValue() != null) return;

        long now = clock.getAsLong();
        Long sentAt = inFlight.get(target);
        if (sentAt != null && now - sentAt < IN_FLIGHT_TIMEOUT_MS) return;

        inFlight.put(target, now);
        request.get().observe(owner, value -> {
            inFlight.remove(target, now);
            onAnswer.onChanged(value);
        });
    }

    public LiveData<List<MusicFolder>> getMusicFolders(LifecycleOwner owner) {
        requestIfNeeded(musicFolders, owner, directoryRepository::getMusicFolders, musicFolders::postValue);
        return musicFolders;
    }

    public LiveData<Indexes> getIndexes(LifecycleOwner owner) {
        if (indexes.getValue() == null) {
            directoryRepository.getIndexes("0", null).observe(owner, indexes::postValue);
        }

        return indexes;
    }

    public LiveData<List<AlbumID3>> getAlbumSample(LifecycleOwner owner) {
        requestIfNeeded(sampleAlbum, owner, () -> albumRepository.getAlbums("random", 10, null, null), setIfCurrentGeneration(sampleAlbum));
        return sampleAlbum;
    }

    public LiveData<List<ArtistID3>> getArtistSample(LifecycleOwner owner) {
        requestIfNeeded(sampleArtist, owner, () -> artistRepository.getRandomArtists(10), setIfCurrentGeneration(sampleArtist));
        return sampleArtist;
    }

    public LiveData<List<Genre>> getGenreSample(LifecycleOwner owner) {
        requestIfNeeded(sampleGenres, owner, () -> genreRepository.getGenres(true, 15), sampleGenres::postValue);
        return sampleGenres;
    }

    public LiveData<List<Playlist>> getPlaylistSample(LifecycleOwner owner) {
        requestIfNeeded(playlistSample, owner, () -> playlistRepository.getPlaylists(true, 10), playlistSample::postValue);
        return playlistSample;
    }

    /**
     * A refresh that comes back empty, as a failed one does, leaves the current sample on screen
     * instead of hiding its section.
     */
    private static <T> Observer<List<T>> unlessEmpty(Observer<List<T>> set) {
        return value -> {
            if (value != null && !value.isEmpty()) set.onChanged(value);
        };
    }

    public void refreshAlbumSample(LifecycleOwner owner) {
        albumRepository.getAlbums("random", 10, null, null).observe(owner, unlessEmpty(setIfCurrentGeneration(sampleAlbum)));
    }

    public void refreshArtistSample(LifecycleOwner owner) {
        artistRepository.getRandomArtists(10).observe(owner, unlessEmpty(setIfCurrentGeneration(sampleArtist)));
    }

    public void refreshGenreSample(LifecycleOwner owner) {
        genreRepository.getGenres(true, 15).observe(owner, sampleGenres::postValue);
    }

    public void refreshPlaylistSample(LifecycleOwner owner) {
        playlistRepository.getPlaylists(true, 10).observe(owner, playlistSample::postValue);
    }

    private Integer seenPlaylistsVersion;

    /** Refetches the playlists after a create/rename/delete; the first call only records the current version. */
    public void onPlaylistsChanged(LifecycleOwner owner, Integer version) {
        if (seenPlaylistsVersion != null && !seenPlaylistsVersion.equals(version)) {
            refreshPlaylistSample(owner);
        }
        seenPlaylistsVersion = version;
    }
}

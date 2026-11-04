package com.cappielloantonio.tempo.viewmodel;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryCounts;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.DirectoryRepository;
import com.cappielloantonio.tempo.repository.GenreRepository;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MusicFolderScope;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.RequestGate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public class LibraryViewModel extends AndroidViewModel {
    private static final String TAG = "LibraryViewModel";

    private final DirectoryRepository directoryRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final GenreRepository genreRepository;
    private final PlaylistRepository playlistRepository;
    private final SharingRepository sharingRepository;

    private final MutableLiveData<List<MusicFolder>> musicFolders = new MutableLiveData<>();
    private final MutableLiveData<List<Playlist>> playlistSample = new MutableLiveData<>();
    private final MutableLiveData<List<AlbumID3>> sampleAlbum = new MutableLiveData<>();
    private final MutableLiveData<List<ArtistID3>> sampleArtist = new MutableLiveData<>();
    private final MutableLiveData<List<Genre>> sampleGenres = new MutableLiveData<>();
    private final MutableLiveData<LibraryCounts> libraryCounts = new MutableLiveData<>();
    private final MutableLiveData<List<Share>> shares = new MutableLiveData<>();

    private final MusicFolderScope musicFolder = new MusicFolderScope();

    // Keyed by the LiveData each request fills, so a prefetch in flight stops the page's own read.
    private final RequestGate requests;
    // The key of the random album list both samples come from
    private final Object randomAlbums = new Object();
    static final int SAMPLE_SIZE = 10;

    public LibraryViewModel(@NonNull Application application) {
        this(application, SystemClock::elapsedRealtime, AppContainer.get().directories(), AppContainer.get().albums(), AppContainer.get().artists(),
                AppContainer.get().genres(), AppContainer.get().playlists(), AppContainer.get().sharing());
    }

    /** With its clock and repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    LibraryViewModel(@NonNull Application application, LongSupplier clock, DirectoryRepository directoryRepository, AlbumRepository albumRepository,
                     ArtistRepository artistRepository, GenreRepository genreRepository, PlaylistRepository playlistRepository, SharingRepository sharingRepository) {
        super(application);
        requests = new RequestGate(clock);

        this.directoryRepository = directoryRepository;
        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.genreRepository = genreRepository;
        this.playlistRepository = playlistRepository;
        this.sharingRepository = sharingRepository;
    }

    /**
     * Same reasoning as HomeViewModel. Playlists and the folder list take no folder id, so they stay;
     * genres are read by music library, so the next ask reads them again.
     */
    public boolean clearCacheIfMusicFolderChanged() {
        if (!musicFolder.changed()) return false;

        // Read again on the next ask; what they show stays until the new answer replaces it (null
        // is "couldn't load", which hides a section)
        samplesStale = true;
        genresStale = true;
        requests.forget(sampleGenres);
        // An answer still on its way belongs to the old folder and is dropped, so ask again.
        requests.forget(randomAlbums);

        return true;
    }

    /**
     * Same reasoning as HomeViewModel.reloadIfMusicFolderChanged. {@code refetch} is false when no
     * section shown uses the random albums: they are then asked for when one is shown again.
     */
    public void reloadIfMusicFolderChanged(LifecycleOwner owner, boolean refetch) {
        if (!clearCacheIfMusicFolderChanged()) return;

        // The artist card's counts are per library: read once as the page opens, they stayed the old one's
        if (libraryCounts.hasObservers()) getLibraryCounts(owner);
        if (refetch) requestRandomAlbums(owner);
    }

    /**
     * Asks for the playlist sample before the Library page is first opened, so it draws from memory
     * instead of waiting on the network; the page doesn't ask again while it's in flight. Only the
     * playlists: the other samples read the local copy when the page opens (owner, 2026-10-17).
     */
    public void prefetch(LifecycleOwner owner) {
        // Skipped when it would spend data the user may never need, or could only fail. The page
        // then asks when opened.
        if (Preferences.isDataSavingMode() || NetworkUtil.isOffline()) return;
        // Nor for a section hidden with Reorganize
        if (!LibraryRearrangementViewModel.isShown(Constants.LIBRARY_SECTOR_PLAYLISTS)) return;

        // Behind every request someone is waiting on (SubsonicHttpClient.runInBackground)
        SubsonicHttpClient.runInBackground(() -> getPlaylistSample(owner));
    }

    /**
     * Sends the request unless the target already has a value or an earlier request for it is
     * still in flight.
     */
    // The album and artist samples were read under a music library left since
    private boolean samplesStale;
    // The same for the genres, which a section on show asks for again
    private boolean genresStale;

    private <T> void requestIfNeeded(MutableLiveData<T> target, LifecycleOwner owner, Supplier<LiveData<T>> request, Observer<T> onAnswer) {
        if (target.getValue() != null) return;
        send(target, request, onAnswer);
    }

    private <T> void send(MutableLiveData<T> target, Supplier<LiveData<T>> request, Observer<T> onAnswer) {
        Long sentAt = requests.trySend(target);
        if (sentAt == null) return;

        // Observed until it answers, not with the view: an answer dropped with a view destroyed first
        // would leave the request in flight for good, and the section never asked for again
        LiveDataUtils.observeAnswer(request.get(), value -> {
            requests.answered(target, sentAt);
            onAnswer.onChanged(value);
        });
    }

    @NonNull
    public LiveData<List<MusicFolder>> getMusicFolders(LifecycleOwner owner) {
        requestIfNeeded(musicFolders, owner, directoryRepository::getMusicFolders, musicFolders::postValue);
        return musicFolders;
    }

    /**
     * The active library's album artists and albums, for the artist browser's card (UI refresh
     * §3a), from the local copy; read again on each call, since a sync may have added some.
     */
    @NonNull
    public LiveData<LibraryCounts> getLibraryCounts(LifecycleOwner owner) {
        LocalLibrary library = LocalLibrary.get();
        LibraryDatabase db = library.database();
        Integer lib = library.libraryFilter();
        library.read(() -> db != null
                        ? new LibraryCounts(db.browseDao().artistCount(lib), db.browseDao().albumCount(lib), 0)
                        : new LibraryCounts(0, 0, 0),
                libraryCounts::setValue, () -> libraryCounts.setValue(new LibraryCounts(0, 0, 0)));
        return libraryCounts;
    }

    @NonNull
    public LiveData<List<AlbumID3>> getAlbumSample(LifecycleOwner owner) {
        requestRandomAlbums(owner);
        return sampleAlbum;
    }

    @NonNull
    public LiveData<List<ArtistID3>> getArtistSample(LifecycleOwner owner) {
        requestRandomAlbums(owner);
        return sampleArtist;
    }

    /*
     * The album and artist samples come from one random album list: its first ten albums are the
     * album sample, and the artists of the other ten (then of the first) the artist sample, so the
     * two rows don't repeat each other. They were two random album requests sent at the same moment.
     */
    private void requestRandomAlbums(LifecycleOwner owner) {
        if (!samplesStale && sampleAlbum.getValue() != null && sampleArtist.getValue() != null) return;

        Long sentAt = requests.trySend(randomAlbums);
        if (sentAt == null) return;
        samplesStale = false;

        // Taken now, so an answer for a library left meanwhile is dropped
        Observer<List<AlbumID3>> setAlbums = musicFolder.setIfCurrent(sampleAlbum);
        Observer<List<ArtistID3>> setArtists = musicFolder.setIfCurrent(sampleArtist);
        // Answered once the artists are in too: the album sample alone left the artist sample to be
        // asked for again, with another random album list
        // Observed until answered, as in requestIfNeeded
        LiveDataUtils.observeAnswer(albumRepository.getAlbums("random", SAMPLE_SIZE * 2, null, null), albums ->
                showSamples(owner, albums, setAlbums, artists -> {
                    requests.answered(randomAlbums, sentAt);
                    setArtists.onChanged(artists);
                }));
    }

    private void showSamples(LifecycleOwner owner, List<AlbumID3> albums, Observer<List<AlbumID3>> setAlbums, Observer<List<ArtistID3>> setArtists) {
        if (albums == null) {
            // Couldn't read the albums, so no artists either: both answer null (asked again next time)
            setAlbums.onChanged(null);
            setArtists.onChanged(null);
            return;
        }
        int split = Math.min(SAMPLE_SIZE, albums.size());
        setAlbums.onChanged(new ArrayList<>(albums.subList(0, split)));

        List<AlbumID3> forArtists = new ArrayList<>(albums.subList(split, albums.size()));
        forArtists.addAll(albums.subList(0, split));
        LiveDataUtils.observeAnswer(artistRepository.getArtistsOfAlbums(forArtists, SAMPLE_SIZE), setArtists::onChanged);
    }

    @NonNull
    public LiveData<List<Genre>> getGenreSample(LifecycleOwner owner) {
        // What's shown stays until the new library's answer replaces it, and an answer still on its
        // way for the library left is dropped
        if (genresStale || sampleGenres.getValue() == null) {
            genresStale = false;
            send(sampleGenres, () -> genreRepository.getGenres(true, 15), musicFolder.setIfCurrent(sampleGenres));
        }
        return sampleGenres;
    }

    @NonNull
    public LiveData<List<Playlist>> getPlaylistSample(LifecycleOwner owner) {
        requestIfNeeded(playlistSample, owner, () -> playlistRepository.getOrdinaryPlaylists(true, 10, false), playlistSample::postValue);
        return playlistSample;
    }

    public void refreshAlbumSample(LifecycleOwner owner) {
        albumRepository.getAlbums("random", 10, null, null).observe(owner, musicFolder.setIfCurrent(sampleAlbum));
    }

    public void refreshArtistSample(LifecycleOwner owner) {
        artistRepository.getRandomArtists(10).observe(owner, musicFolder.setIfCurrent(sampleArtist));
    }

    public void refreshGenreSample(LifecycleOwner owner) {
        genreRepository.getGenres(true, 15).observe(owner, musicFolder.setIfCurrent(sampleGenres));
    }

    public void refreshPlaylistSample(LifecycleOwner owner) {
        playlistRepository.getOrdinaryPlaylists(true, 10, false).observe(owner, playlistSample::postValue);
    }

    // getShares starts with an empty placeholder, which hid the section until the answer on every
    // resume; only the answer is taken
    @NonNull
    public LiveData<List<Share>> getShares(LifecycleOwner owner) {
        if (shares.getValue() == null) {
            LiveDataUtils.observeAnswer(sharingRepository.getShares(), owner, shares::postValue);
        }

        return shares;
    }

    public void refreshShares(LifecycleOwner owner) {
        LiveDataUtils.observeAnswer(sharingRepository.getShares(), owner, shares::postValue);
    }

    /**
     * As {@link #refreshShares(LifecycleOwner)}, for a change that has just been made on the server:
     * the screen that asked may be gone by then (a closed sheet or dialog), and the list still follows.
     */
    public void refreshShares() {
        LiveDataUtils.observeAnswer(sharingRepository.getShares(), shares::postValue);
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

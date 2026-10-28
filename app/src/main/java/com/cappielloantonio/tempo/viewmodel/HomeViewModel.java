package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.cappielloantonio.tempo.interfaces.StarCallback;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.Favorite;
import com.cappielloantonio.tempo.model.HomeSector;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.ChronologyRepository;
import com.cappielloantonio.tempo.repository.FavoriteRepository;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.SharingRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MusicFolderScope;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.SamplePages;
import com.cappielloantonio.tempo.util.StarredSync;
import com.google.common.reflect.TypeToken;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class HomeViewModel extends AndroidViewModel {
    private static final String TAG = "HomeViewModel";

    private final SongRepository songRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final ChronologyRepository chronologyRepository;
    private final FavoriteRepository favoriteRepository;
    private final PlaylistRepository playlistRepository;
    private final SharingRepository sharingRepository;
    private final StarredSyncRepository starredSyncRepository;

    private final EnumMap<StarredSync.Kind, LiveData<List<StarredSync.Group>>> starredToSync = new EnumMap<>(StarredSync.Kind.class);

    private final MutableLiveData<List<Child>> dicoverSongSample = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> newReleasedAlbum = new MutableLiveData<>(null);
    private final MutableLiveData<List<Child>> starredTracksSample = new MutableLiveData<>(null);
    private final MutableLiveData<List<ArtistID3>> starredArtistsSample = new MutableLiveData<>(null);
    private final MutableLiveData<List<ArtistID3>> bestOfArtists = new MutableLiveData<>(null);
    private final MutableLiveData<List<Child>> starredTracks = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> starredAlbums = new MutableLiveData<>(null);
    private final MutableLiveData<List<ArtistID3>> starredArtists = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> mostPlayedAlbumSample = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> recentlyPlayedAlbumSample = new MutableLiveData<>(null);
    private final MutableLiveData<List<Integer>> years = new MutableLiveData<>(null);
    private final MutableLiveData<List<AlbumID3>> recentlyAddedAlbumSample = new MutableLiveData<>(null);
    // The listening checks' changes already shown (LocalListening.lovesChanges, playsChanges)
    private long lovesSeen = versionOf(LocalListening.lovesChanges());
    private long playsSeen = versionOf(LocalListening.playsChanges());

    private final MutableLiveData<List<Chronology>> thisGridTopSong = new MutableLiveData<>(null);
    // Home shows the server's playlists that are pinned here: the latest server answer, filtered by
    // the pins in Room, which are followed for as long as Home observes this
    private final MediatorLiveData<List<Playlist>> pinnedPlaylists = new MediatorLiveData<>();
    private boolean followingPins;
    private List<Playlist> serverPlaylists;
    private List<Playlist> pins;
    private final MutableLiveData<List<Share>> shares = new MutableLiveData<>(null);

    private List<HomeSector> sectors;

    private final MusicFolderScope musicFolder = new MusicFolderScope();

    public HomeViewModel(@NonNull Application application) {
        super(application);

        setHomeSectorList();

        songRepository = new SongRepository();
        albumRepository = new AlbumRepository();
        artistRepository = new ArtistRepository();
        chronologyRepository = new ChronologyRepository();
        favoriteRepository = new FavoriteRepository();
        playlistRepository = new PlaylistRepository();
        sharingRepository = new SharingRepository();
        starredSyncRepository = new StarredSyncRepository();

        setOfflineFavorite();
    }

    public LiveData<List<Child>> getDiscoverSongSample(LifecycleOwner owner) {
        if (dicoverSongSample.getValue() == null) {
            songRepository.getRandomSample(10, null, null).observe(owner, musicFolder.setIfCurrent(dicoverSongSample));
        }

        return dicoverSongSample;
    }

    public LiveData<List<Child>> getRandomShuffleSample() {
        return songRepository.getRandomSample(100, null, null);
    }

    public LiveData<List<Chronology>> getChronologySample(LifecycleOwner owner) {
        // A new view shows last week, as its menu label does
        chronologyPeriod = 0;
        topSongsPage = 0;
        samplePages.reset(PAGES_TOP_SONGS);
        loadTopSongs(owner);
        return thisGridTopSong;
    }

    // The top songs' query for the period shown. Room answers it again on every play, so the
    // previous period's query is dropped: it used to overwrite the period just chosen.
    private LiveData<List<Chronology>> topSongsSource;
    // Only songs in the local copy (plan deviation 22). The library's readers may finish in any
    // order, so only the newest answer's list is kept.
    private int topSongsAnswer;
    private final Observer<List<Chronology>> topSongsObserver = chronologies -> {
        int answer = ++topSongsAnswer;
        if (chronologies == null) thisGridTopSong.postValue(null);
        else LocalFilter.songsThen(chronologies, songs -> {
            if (answer != topSongsAnswer) return;
            thisGridTopSong.postValue(this.samplePages.page(PAGES_TOP_SONGS, this.topSongsPage, songs));
            // A list too short for the page starts over at the first: the next play's answer keeps it there
            this.topSongsPage = this.samplePages.current(PAGES_TOP_SONGS);
        });
    };

    private void followTopSongs(LifecycleOwner owner, LiveData<List<Chronology>> source) {
        if (topSongsSource != null) topSongsSource.removeObserver(topSongsObserver);
        topSongsSource = source;
        source.observe(owner, topSongsObserver);
    }

    public LiveData<List<AlbumID3>> getRecentlyReleasedAlbums(LifecycleOwner owner) {
        if (newReleasedAlbum.getValue() == null) {
            fetchRecentlyReleasedAlbums(owner, 0);
        }

        return newReleasedAlbum;
    }

    private void fetchRecentlyReleasedAlbums(LifecycleOwner owner, int page) {
        if (page == 0) samplePages.reset(PAGES_NEW_RELEASES);
        int request = newPageRequest(PAGES_NEW_RELEASES);
        int currentYear = Calendar.getInstance().get(Calendar.YEAR);
        Observer<List<AlbumID3>> setIfCurrent = musicFolder.setIfCurrent(newReleasedAlbum);

        albumRepository.getAlbums("byYear", 500, currentYear, currentYear).observe(owner, albums -> {
            if (albums != null && isLatestPageRequest(PAGES_NEW_RELEASES, request)) {
                List<AlbumID3> sorted = new ArrayList<>(albums);
                sorted.sort(Comparator.comparing(AlbumID3::getCreated, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
                setIfCurrent.onChanged(samplePages.page(PAGES_NEW_RELEASES, page, sorted));
            }
        });
    }

    public LiveData<List<Child>> getStarredTracksSample(LifecycleOwner owner) {
        if (starredTracksSample.getValue() == null) {
            songRepository.getStarredSongs(true, 10).observe(owner, starredTracksSample::postValue);
        }

        return starredTracksSample;
    }

    public LiveData<List<ArtistID3>> getStarredArtistsSample(LifecycleOwner owner) {
        if (starredArtistsSample.getValue() == null) {
            artistRepository.getStarredArtists(true, 10).observe(owner, starredArtistsSample::postValue);
        }

        return starredArtistsSample;
    }

    public LiveData<List<ArtistID3>> getBestOfArtists(LifecycleOwner owner) {
        if (bestOfArtists.getValue() == null) {
            artistRepository.getStarredArtists(true, 20).observe(owner, bestOfArtists::postValue);
        }

        return bestOfArtists;
    }

    public LiveData<List<Child>> getStarredTracks(LifecycleOwner owner) {
        if (starredTracks.getValue() == null) {
            songRepository.getStarredSongs(true, 20).observe(owner, starredTracks::postValue);
        }

        return starredTracks;
    }

    public LiveData<List<AlbumID3>> getStarredAlbums(LifecycleOwner owner) {
        if (starredAlbums.getValue() == null) {
            albumRepository.getStarredAlbums(true, 20).observe(owner, starredAlbums::postValue);
        }

        return starredAlbums;
    }

    public LiveData<List<ArtistID3>> getStarredArtists(LifecycleOwner owner) {
        if (starredArtists.getValue() == null) {
            artistRepository.getStarredArtists(true, 20).observe(owner, starredArtists::postValue);
        }

        return starredArtists;
    }

    public LiveData<List<Integer>> getYearList(LifecycleOwner owner) {
        if (years.getValue() == null) {
            albumRepository.getDecades().observe(owner, musicFolder.setIfCurrent(years));
        }

        return years;
    }

    public LiveData<List<AlbumID3>> getMostPlayedAlbums(LifecycleOwner owner) {
        if (mostPlayedAlbumSample.getValue() == null) {
            albumRepository.getAlbums("frequent", 20, null, null).observe(owner, musicFolder.setIfCurrent(mostPlayedAlbumSample));
        }

        return mostPlayedAlbumSample;
    }

    public LiveData<List<AlbumID3>> getMostRecentlyAddedAlbums(LifecycleOwner owner) {
        if (recentlyAddedAlbumSample.getValue() == null) {
            albumRepository.getAlbums("newest", 20, null, null).observe(owner, musicFolder.setIfCurrent(recentlyAddedAlbumSample));
        }

        return recentlyAddedAlbumSample;
    }

    public LiveData<List<AlbumID3>> getRecentlyPlayedAlbumList(LifecycleOwner owner) {
        if (recentlyPlayedAlbumSample.getValue() == null) {
            albumRepository.getAlbums("recent", 20, null, null).observe(owner, musicFolder.setIfCurrent(recentlyPlayedAlbumSample));
        }

        return recentlyPlayedAlbumSample;
    }

    /**
     * The artist's top songs, from a new request on every call: what Home's artist radio and Best of
     * play. Both used to share one LiveData per kind, so every earlier tap's observer started the
     * queue again on the next answer.
     */
    public LiveData<List<Child>> getArtistTopSongs(ArtistID3 artist) {
        return artistRepository.getTopSongs(artist.getId(), 10);
    }

    /**
     * The pinned playlists, asking the server for its playlists again. Each call used to add another
     * Room observer inside the answer, each keeping its own old server list, so every refresh left
     * one more pair behind; now one Room source and the latest answer.
     */
    public LiveData<List<Playlist>> getPinnedPlaylists(LifecycleOwner owner) {
        if (!followingPins) {
            followingPins = true;
            // No value until both are known (an empty one hid the section's outline at once); a
            // refresh keeps the section on screen
            pinnedPlaylists.addSource(playlistRepository.getPinnedPlaylists(), local -> {
                pins = local;
                showPinnedPlaylists();
            });
        }

        LiveDataUtils.observeAnswer(playlistRepository.getPlaylists(false, -1), owner, remote -> {
            serverPlaylists = remote;
            showPinnedPlaylists();
        });

        return pinnedPlaylists;
    }

    /** The pinned playlists from a new getPlaylists, not the answer shared for 30 s. */
    public void refreshPinnedPlaylists(LifecycleOwner owner) {
        PlaylistRepository.forgetPlaylists();
        getPinnedPlaylists(owner);
    }

    private void showPinnedPlaylists() {
        if (serverPlaylists == null || pins == null) return;

        Set<String> pinned = new HashSet<>();
        for (Playlist pin : pins) pinned.add(pin.getId());
        pinnedPlaylists.setValue(serverPlaylists.stream()
                .filter(playlist -> pinned.contains(playlist.getId()))
                .collect(Collectors.toList()));
    }

    // getShares starts with an empty placeholder, which hid the section until the answer on every
    // resume; only the answer is taken
    public LiveData<List<Share>> getShares(LifecycleOwner owner) {
        if (shares.getValue() == null) {
            LiveDataUtils.observeAnswer(sharingRepository.getShares(), owner, shares::postValue);
        }

        return shares;
    }

    /**
     * Starred items of the kind with their songs, for the Home sync cards (B20). Kept for the
     * session, since an artist takes a request per album; an empty answer (also what a failed
     * fetch gives) is fetched again next time.
     */
    public LiveData<List<StarredSync.Group>> getStarredToSync(StarredSync.Kind kind) {
        LiveData<List<StarredSync.Group>> groups = starredToSync.get(kind);
        if (groups == null || (groups.getValue() != null && groups.getValue().isEmpty())) {
            groups = starredSyncRepository.getGroups(kind);
            starredToSync.put(kind, groups);
        }
        return groups;
    }

    // The top songs' period on screen (0 last week, 1 last month, 2 last year), for a refresh
    private int chronologyPeriod = 0;

    // The top songs' page on screen, moved on by a long-press (SamplePages)
    private int topSongsPage = 0;

    /** The top songs again for the period shown: songs synced since then now pass the filter. */
    public void refreshTopSongs(LifecycleOwner owner) {
        changeChronologyPeriod(owner, chronologyPeriod);
    }

    public void changeChronologyPeriod(LifecycleOwner owner, int period) {
        chronologyPeriod = period;
        topSongsPage = 0;
        samplePages.reset(PAGES_TOP_SONGS);
        loadTopSongs(owner);
    }

    public int getChronologyPeriod() {
        return chronologyPeriod;
    }

    private void loadTopSongs(LifecycleOwner owner) {
        long[] range = chronologyRange(chronologyPeriod);
        followTopSongs(owner, chronologyRepository.getChronology(Preferences.getServerId(), range[0], range[1], SamplePages.size(topSongsPage)));
    }

    /** The plays counted for a period (0 last week, 1 last month, 2 last year): now, and back then. */
    public static long[] chronologyRange(int period) {
        Calendar cal = Calendar.getInstance();
        int currentWeek = cal.get(Calendar.WEEK_OF_YEAR);

        long start = 0;
        long end = 0;

        if (period == 0) {
            start = cal.getTimeInMillis();
            cal.set(Calendar.WEEK_OF_YEAR, currentWeek - 1);
            end = cal.getTimeInMillis();
        } else if (period == 1) {
            start = cal.getTimeInMillis();
            cal.set(Calendar.WEEK_OF_YEAR, currentWeek - 4);
            end = cal.getTimeInMillis();
        } else if (period == 2) {
            start = cal.getTimeInMillis();
            cal.set(Calendar.WEEK_OF_YEAR, currentWeek - 52);
            end = cal.getTimeInMillis();
        }

        return new long[]{start, end};
    }

    /**
     * The cached samples were fetched under whichever library was active then, so they go stale
     * when it changes. Clearing them lets the getters' null guards refetch on the next view
     * creation, and every observer of these treats null as "hide this section".
     *
     * Returns whether the library actually changed, so the caller can decide whether the screen it
     * is on needs refetching now as well.
     *
     * Starred data stays by choice, not because it cannot be filtered: getStarred2 does take
     * musicFolderId. getPlaylists does not, and scoping one hand built collection but not the other
     * would behave differently for no reason a user can see.
     */
    public boolean clearCacheIfMusicFolderChanged() {
        if (!musicFolder.changed()) return false;

        dicoverSongSample.setValue(null);
        newReleasedAlbum.setValue(null);
        mostPlayedAlbumSample.setValue(null);
        recentlyPlayedAlbumSample.setValue(null);
        recentlyAddedAlbumSample.setValue(null);
        years.setValue(null);

        return true;
    }

    /**
     * The same staleness, for a screen already on display that will not create its views again.
     * Clearing alone would leave it blank until the user navigated away and back, so this clears
     * and then refetches into the same LiveData the screen is already observing.
     */
    public void reloadIfMusicFolderChanged(LifecycleOwner owner) {
        if (!clearCacheIfMusicFolderChanged()) return;

        // Guarded the same way the init methods in HomeTabMusicFragment are, so reload asks for a
        // sector exactly when that sector was set up. The predicate reports the opposite of its
        // name: true means the sector is hidden (left out of the saved list, or unticked in it).
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_DISCOVERY)) refreshDiscoverySongSample(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_NEW_RELEASES)) refreshRecentlyReleasedAlbums(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_MOST_PLAYED)) refreshMostPlayedAlbums(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_LAST_PLAYED)) refreshRecentlyPlayedAlbumList(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_RECENTLY_ADDED)) refreshMostRecentlyAddedAlbums(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_FLASHBACK)) refreshYearList(owner);
    }

    private static long versionOf(LiveData<Long> changes) {
        return changes.getValue() != null ? changes.getValue() : 0;
    }

    /**
     * Whether a listening check changed the local copy's loves since this was last asked
     * ({@link LocalListening#lovesChanges}): Home's starred sections read it, and show what was cached.
     */
    public boolean lovesChanged(long version) {
        if (version <= lovesSeen) return false;
        lovesSeen = version;
        return true;
    }

    /** As {@link #lovesChanged}, for which albums were played last ({@link LocalListening#playsChanges}). */
    public boolean playsChanged(long version) {
        if (version <= playsSeen) return false;
        playsSeen = version;
        return true;
    }

    /** The sections built from loves, read again after a listening check changed them (FOLLOWUPS 1.13, 2). */
    public void reloadLoves(LifecycleOwner owner) {
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_MADE_FOR_YOU)) refreshSimilarSongSample(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_BEST_OF)) refreshBestOfArtist(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_RADIO_STATION)) refreshRadioArtistSample(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_TRACKS)) refreshStarredTracks(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_ALBUMS)) refreshStarredAlbums(owner);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_ARTISTS)) refreshStarredArtists(owner);
    }

    /** Recently played, read again after a listening check changed it. */
    public void reloadPlays(LifecycleOwner owner) {
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_LAST_PLAYED)) refreshRecentlyPlayedAlbumList(owner);
    }

    public void refreshDiscoverySongSample(LifecycleOwner owner) {
        songRepository.getRandomSample(10, null, null).observe(owner, musicFolder.setIfCurrent(dicoverSongSample));
    }

    public void refreshSimilarSongSample(LifecycleOwner owner) {
        songRepository.getStarredSongs(true, 10).observe(owner, starredTracksSample::postValue);
    }

    public void refreshRadioArtistSample(LifecycleOwner owner) {
        artistRepository.getStarredArtists(true, 10).observe(owner, starredArtistsSample::postValue);
    }

    public void refreshBestOfArtist(LifecycleOwner owner) {
        artistRepository.getStarredArtists(true, 20).observe(owner, bestOfArtists::postValue);
    }

    public void refreshStarredTracks(LifecycleOwner owner) {
        songRepository.getStarredSongs(true, 20).observe(owner, starredTracks::postValue);
    }

    public void refreshStarredAlbums(LifecycleOwner owner) {
        albumRepository.getStarredAlbums(true, 20).observe(owner, starredAlbums::postValue);
    }

    public void refreshStarredArtists(LifecycleOwner owner) {
        artistRepository.getStarredArtists(true, 20).observe(owner, starredArtists::postValue);
    }

    public void refreshMostPlayedAlbums(LifecycleOwner owner) {
        showAlbumPage(owner, "frequent", 0, mostPlayedAlbumSample);
    }

    public void refreshMostRecentlyAddedAlbums(LifecycleOwner owner) {
        showAlbumPage(owner, "newest", 0, recentlyAddedAlbumSample);
    }

    public void refreshRecentlyPlayedAlbumList(LifecycleOwner owner) {
        showAlbumPage(owner, "recent", 0, recentlyPlayedAlbumSample);
    }

    public void refreshRecentlyReleasedAlbums(LifecycleOwner owner) {
        fetchRecentlyReleasedAlbums(owner, 0);
    }

    // A long-press on a ranked section's title: its next 20 (SamplePages)
    private final SamplePages samplePages = new SamplePages();
    private static final String PAGES_NEW_RELEASES = "new releases";
    private static final String PAGES_TOP_SONGS = "top songs";

    public void showNextMostPlayedAlbums(LifecycleOwner owner) {
        showAlbumPage(owner, "frequent", samplePages.next("frequent"), mostPlayedAlbumSample);
    }

    public void showNextRecentlyAddedAlbums(LifecycleOwner owner) {
        showAlbumPage(owner, "newest", samplePages.next("newest"), recentlyAddedAlbumSample);
    }

    public void showNextRecentlyPlayedAlbums(LifecycleOwner owner) {
        showAlbumPage(owner, "recent", samplePages.next("recent"), recentlyPlayedAlbumSample);
    }

    public void showNextNewReleases(LifecycleOwner owner) {
        fetchRecentlyReleasedAlbums(owner, samplePages.next(PAGES_NEW_RELEASES));
    }

    public void showNextTopSongs(LifecycleOwner owner) {
        topSongsPage = samplePages.next(PAGES_TOP_SONGS);
        loadTopSongs(owner);
    }

    /** One page of a ranked album list: every page up to it is asked for, the last one shown. */
    private void showAlbumPage(LifecycleOwner owner, String type, int page, MutableLiveData<List<AlbumID3>> sample) {
        if (page == 0) samplePages.reset(type);
        int request = newPageRequest(type);
        Observer<List<AlbumID3>> setIfCurrent = musicFolder.setIfCurrent(sample);
        albumRepository.getAlbums(type, SamplePages.size(page), null, null).observe(owner, albums -> {
            if (isLatestPageRequest(type, request)) setIfCurrent.onChanged(samplePages.page(type, page, albums));
        });
    }

    // Quick long-presses ask for several pages at once and the answers may come in any order: only
    // the last one asked for is shown, or an older page would overwrite it (and reset its place)
    private final HashMap<String, Integer> pageRequests = new HashMap<>();

    private int newPageRequest(String section) {
        int request = pageRequests.getOrDefault(section, 0) + 1;
        pageRequests.put(section, request);
        return request;
    }

    private boolean isLatestPageRequest(String section, int request) {
        return pageRequests.getOrDefault(section, 0) == request;
    }

    public void refreshYearList(LifecycleOwner owner) {
        albumRepository.getDecades().observe(owner, musicFolder.setIfCurrent(years));
    }

    public void refreshShares(LifecycleOwner owner) {
        LiveDataUtils.observeAnswer(sharingRepository.getShares(), owner, shares::postValue);
    }

    private void setHomeSectorList() {
        if (Preferences.getHomeSectorList() != null && !Preferences.getHomeSectorList().equals("null")) {
            sectors = new Gson().fromJson(
                    Preferences.getHomeSectorList(),
                    new TypeToken<List<HomeSector>>() {
                    }.getType()
            );
        }
    }

    public List<HomeSector> getHomeSectorList() {
        return sectors;
    }

    /**
     * @return true when the section is hidden: left out of the arrangement, or unticked in it (an
     * unticked section was hidden from view but still asked the server for its content)
     */
    public boolean checkHomeSectorVisibility(String sectorId) {
        return sectors != null && sectors.stream().noneMatch(sector -> sector.getId().equals(sectorId) && sector.isVisible());
    }

    public void setOfflineFavorite() {
        ArrayList<Favorite> favorites = getFavorites();
        ArrayList<Favorite> favoritesToSave = getFavoritesToSave(favorites);
        ArrayList<Favorite> favoritesToDelete = getFavoritesToDelete(favorites, favoritesToSave);

        manageFavoriteToSave(favoritesToSave);
        manageFavoriteToDelete(favoritesToDelete);
    }

    private ArrayList<Favorite> getFavorites() {
        return new ArrayList<>(favoriteRepository.getFavorites());
    }

    private ArrayList<Favorite> getFavoritesToSave(ArrayList<Favorite> favorites) {
        HashMap<String, Favorite> filteredMap = new HashMap<>();

        for (Favorite favorite : favorites) {
            String key = favorite.toString();

            if (!filteredMap.containsKey(key) || favorite.getTimestamp() > filteredMap.get(key).getTimestamp()) {
                filteredMap.put(key, favorite);
            }
        }

        return new ArrayList<>(filteredMap.values());
    }

    private ArrayList<Favorite> getFavoritesToDelete(ArrayList<Favorite> favorites, ArrayList<Favorite> favoritesToSave) {
        ArrayList<Favorite> favoritesToDelete = new ArrayList<>();

        for (Favorite favorite : favorites) {
            if (!favoritesToSave.contains(favorite)) {
                favoritesToDelete.add(favorite);
            }
        }

        return favoritesToDelete;
    }

    private void manageFavoriteToSave(ArrayList<Favorite> favoritesToSave) {
        for (Favorite favorite : favoritesToSave) {
            if (favorite.getToStar()) {
                favoriteToStar(favorite);
            } else {
                favoriteToUnstar(favorite);
            }
        }
    }

    private void manageFavoriteToDelete(ArrayList<Favorite> favoritesToDelete) {
        for (Favorite favorite : favoritesToDelete) {
            favoriteRepository.delete(favorite);
        }
    }

    // A refused change is dropped as well: retrying it would be refused again (Tempus d2d8da7b)
    private StarCallback dropWhenAnswered(Favorite favorite) {
        return new StarCallback() {
            @Override
            public void onSuccess() {
                favoriteRepository.delete(favorite);
            }

            @Override
            public void onRefused() {
                favoriteRepository.delete(favorite);
            }
        };
    }

    private void favoriteToStar(Favorite favorite) {
        if (favorite.getSongId() != null) {
            favoriteRepository.star(favorite.getSongId(), null, null, dropWhenAnswered(favorite));
        } else if (favorite.getAlbumId() != null) {
            favoriteRepository.star(null, favorite.getAlbumId(), null, dropWhenAnswered(favorite));
        } else if (favorite.getArtistId() != null) {
            favoriteRepository.star(null, null, favorite.getArtistId(), dropWhenAnswered(favorite));
        }
    }

    private void favoriteToUnstar(Favorite favorite) {
        if (favorite.getSongId() != null) {
            favoriteRepository.unstar(favorite.getSongId(), null, null, dropWhenAnswered(favorite));
        } else if (favorite.getAlbumId() != null) {
            favoriteRepository.unstar(null, favorite.getAlbumId(), null, dropWhenAnswered(favorite));
        } else if (favorite.getArtistId() != null) {
            favoriteRepository.unstar(null, null, favorite.getArtistId(), dropWhenAnswered(favorite));
        }
    }

    private Integer seenPlaylistsVersion;

    /** Refetches the playlists after a create/rename/delete; the first call only records the current version. */
    public void onPlaylistsChanged(LifecycleOwner owner, Integer version) {
        if (seenPlaylistsVersion != null && !seenPlaylistsVersion.equals(version)) {
            getPinnedPlaylists(owner);
        }
        seenPlaylistsVersion = version;
    }
}

package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.Observer;

import com.cappielloantonio.tempo.interfaces.StarCallback;
import com.cappielloantonio.tempo.library.read.LocalFilter;
import com.cappielloantonio.tempo.model.Chronology;
import com.cappielloantonio.tempo.model.SongColumns;
import com.cappielloantonio.tempo.model.Favorite;
import com.cappielloantonio.tempo.model.HomeSector;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.repository.ArtistRepository;
import com.cappielloantonio.tempo.repository.ChronologyRepository;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.SongRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MusicFolderScope;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.SamplePages;
import com.cappielloantonio.tempo.util.StarredSync;
import com.cappielloantonio.tempo.util.Section;
import com.google.common.reflect.TypeToken;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class HomeViewModel extends AndroidViewModel {
    private final SongRepository songRepository;
    private final AlbumRepository albumRepository;
    private final ArtistRepository artistRepository;
    private final ChronologyRepository chronologyRepository;
    private final PlaylistRepository playlistRepository;
    private final StarredSyncRepository starredSyncRepository;

    private final EnumMap<StarredSync.Kind, LiveData<List<StarredSync.Group>>> starredToSync = new EnumMap<>(StarredSync.Kind.class);

    private final Section<List<Child>> dicoverSongSample;
    private final Section<List<AlbumID3>> newReleasedAlbum;
    private final Section<List<Child>> starredTracksSample;
    private final Section<List<ArtistID3>> starredArtistsSample;
    private final Section<List<ArtistID3>> bestOfArtists;
    private final Section<List<Child>> starredTracks;
    private final Section<List<AlbumID3>> starredAlbums;
    private final Section<List<ArtistID3>> starredArtists;
    private final Section<List<AlbumID3>> mostPlayedAlbumSample;
    private final Section<List<AlbumID3>> recentlyPlayedAlbumSample;
    private final Section<List<Integer>> years;
    private final Section<List<AlbumID3>> recentlyAddedAlbumSample;
    // The listening checks' changes already shown (LocalListening.lovesChanges, playsChanges)
    private long lovesSeen = versionOf(LocalListening.lovesChanges());
    private long playsSeen = versionOf(LocalListening.playsChanges());

    private final Section<List<Child>> thisGridTopSong = new Section<>();
    // Home shows the server's playlists that are pinned here: the latest server answer, filtered by
    // the pins in Room, which are followed for as long as Home observes this
    private final MediatorLiveData<List<Playlist>> pinnedPlaylists = new MediatorLiveData<>();
    private int pinsAsked;
    private boolean followingPins;
    private List<Playlist> serverPlaylists;
    // The server couldn't be asked yet (offline): the pins show as Room has them meanwhile (VM-3)
    private boolean serverUnknown;
    private List<Playlist> pins;

    private List<HomeSector> sectors;

    private final MusicFolderScope musicFolder = new MusicFolderScope();

    public HomeViewModel(@NonNull Application application) {
        this(application, AppContainer.get().songs(), AppContainer.get().albums(), AppContainer.get().artists(), AppContainer.get().chronology(), AppContainer.get().playlists(), AppContainer.get().starredSync());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    HomeViewModel(@NonNull Application application, SongRepository songRepository, AlbumRepository albumRepository, ArtistRepository artistRepository, ChronologyRepository chronologyRepository, PlaylistRepository playlistRepository, StarredSyncRepository starredSyncRepository) {
        super(application);

        setHomeSectorList();

        this.songRepository = songRepository;
        this.albumRepository = albumRepository;
        this.artistRepository = artistRepository;
        this.chronologyRepository = chronologyRepository;
        this.playlistRepository = playlistRepository;
        this.starredSyncRepository = starredSyncRepository;

        dicoverSongSample = new Section<>(() -> songRepository.getRandomSample(10, null, null), musicFolder);
        newReleasedAlbum = new Section<>(musicFolder);
        starredTracksSample = new Section<>(() -> songRepository.getStarredSongs(true, 10));
        starredArtistsSample = new Section<>(() -> artistRepository.getArtistMixArtists(10));
        bestOfArtists = new Section<>(() -> artistRepository.getStarredArtists(true, 20));
        starredTracks = new Section<>(() -> songRepository.getStarredSongs(true, 20));
        starredAlbums = new Section<>(() -> albumRepository.getStarredAlbums(true, 20));
        starredArtists = new Section<>(() -> artistRepository.getStarredArtists(true, 20));
        mostPlayedAlbumSample = new Section<>(() -> albumRepository.getAlbums("frequent", 20, null, null), musicFolder);
        recentlyPlayedAlbumSample = new Section<>(() -> albumRepository.getAlbums("recent", 20, null, null), musicFolder);
        recentlyAddedAlbumSample = new Section<>(() -> albumRepository.getAlbums("newest", 20, null, null), musicFolder);
        years = new Section<>(albumRepository::getDecades, musicFolder);
    }

    @NonNull
    public LiveData<List<Child>> getDiscoverSongSample() {
        return dicoverSongSample.ask();
    }

    @NonNull
    public LiveData<List<Child>> getRandomShuffleSample() {
        return songRepository.getRandomSample(100, null, null);
    }

    @NonNull
    public LiveData<List<Child>> getChronologySample() {
        // A new view shows last week, as its menu label does
        chronologyPeriod = 0;
        topSongsPage = 0;
        samplePages.reset(PAGES_TOP_SONGS);
        loadTopSongs();
        return thisGridTopSong;
    }

    // Only songs in the local copy (plan deviation 22). The library's readers may finish in any
    // order, so only the newest answer's list is kept.
    private int topSongsAnswer;
    private final Observer<List<Chronology>> topSongsObserver = chronologies -> {
        int answer = ++topSongsAnswer;
        if (chronologies == null) thisGridTopSong.postValue(null);
        else LocalFilter.songsThen(SongColumns.toChildren(chronologies), songs -> {
            if (answer != topSongsAnswer) return;
            thisGridTopSong.postValue(this.samplePages.page(PAGES_TOP_SONGS, this.topSongsPage, songs));
            // A list too short for the page starts over at the first: the next play's answer keeps it there
            this.topSongsPage = this.samplePages.current(PAGES_TOP_SONGS);
        });
    };

    @NonNull
    public LiveData<List<AlbumID3>> getRecentlyReleasedAlbums() {
        if (newReleasedAlbum.needed()) fetchRecentlyReleasedAlbums(0);

        return newReleasedAlbum;
    }

    private void fetchRecentlyReleasedAlbums(int page) {
        if (page == 0) samplePages.reset(PAGES_NEW_RELEASES);
        int currentYear = Calendar.getInstance().get(Calendar.YEAR);
        Observer<List<AlbumID3>> setIfCurrent = newReleasedAlbum.setter();

        // Already newest first (sorted with the read, off the main thread). A failed read answers
        // null, which is passed on (page() keeps it): the section hides instead of loading for good
        newReleasedAlbum.show(albumRepository.getAlbums("byYear", 500, currentYear, currentYear),
                albums -> setIfCurrent.onChanged(samplePages.page(PAGES_NEW_RELEASES, page, albums)));
    }

    @NonNull
    public LiveData<List<Child>> getStarredTracksSample() {
        return starredTracksSample.ask();
    }

    @NonNull
    public LiveData<List<ArtistID3>> getStarredArtistsSample() {
        return starredArtistsSample.ask();
    }

    @NonNull
    public LiveData<List<ArtistID3>> getBestOfArtists() {
        return bestOfArtists.ask();
    }

    @NonNull
    public LiveData<List<Child>> getStarredTracks() {
        return starredTracks.ask();
    }

    @NonNull
    public LiveData<List<AlbumID3>> getStarredAlbums() {
        return starredAlbums.ask();
    }

    @NonNull
    public LiveData<List<ArtistID3>> getStarredArtists() {
        return starredArtists.ask();
    }

    @NonNull
    public LiveData<List<Integer>> getYearList() {
        return years.ask();
    }

    @NonNull
    public LiveData<List<AlbumID3>> getMostPlayedAlbums() {
        return mostPlayedAlbumSample.ask();
    }

    @NonNull
    public LiveData<List<AlbumID3>> getMostRecentlyAddedAlbums() {
        return recentlyAddedAlbumSample.ask();
    }

    @NonNull
    public LiveData<List<AlbumID3>> getRecentlyPlayedAlbumList() {
        return recentlyPlayedAlbumSample.ask();
    }

    /**
     * The artist's top songs, from a new request on every call: what Home's artist radio and Best of
     * play. Both used to share one LiveData per kind, so every earlier tap's observer started the
     * queue again on the next answer.
     */
    @NonNull
    public LiveData<List<Child>> getArtistTopSongs(@NonNull ArtistID3 artist) {
        return artistRepository.getTopSongs(artist.getId(), 10);
    }

    /**
     * The pinned playlists, asking the server for its playlists again. Each call used to add another
     * Room observer inside the answer, each keeping its own old server list, so every refresh left
     * one more pair behind; now one Room source and the latest answer.
     */
    @NonNull
    public LiveData<List<Playlist>> getPinnedPlaylists() {
        if (!followingPins) {
            followingPins = true;
            // No value until both are known (an empty one hid the section's outline at once); a
            // refresh keeps the section on screen
            pinnedPlaylists.addSource(playlistRepository.getPinnedPlaylists(), local -> {
                pins = local;
                showPinnedPlaylists();
            });
        }

        int asked = ++pinsAsked;
        LiveDataUtils.observeAnswer(playlistRepository.getPlaylists(false, -1), remote -> {
            if (asked != pinsAsked) return; // An older request answered last (v1 review VM-9)
            // A failure keeps the last answer: read as "no playlists", it emptied the section offline
            // or on a refresh during a network drop, though Room still had the pins (v1 review VM-3)
            if (remote != null) serverPlaylists = remote;
            else serverUnknown = true;
            showPinnedPlaylists();
        });

        return pinnedPlaylists;
    }

    /** The pinned playlists from a new getPlaylists, not the answer shared for 30 s. */
    public void refreshPinnedPlaylists() {
        PlaylistRepository.forgetPlaylists();
        getPinnedPlaylists();
    }

    private void showPinnedPlaylists() {
        if (pins == null) return;
        if (serverPlaylists == null) {
            if (serverUnknown) pinnedPlaylists.setValue(new ArrayList<>(pins));
            return;
        }

        Set<String> pinned = new HashSet<>();
        for (Playlist pin : pins) pinned.add(pin.getId());
        pinnedPlaylists.setValue(serverPlaylists.stream()
                .filter(playlist -> pinned.contains(playlist.getId()))
                .collect(Collectors.toList()));
    }

    /**
     * Starred items of the kind with their songs, for the Home sync cards (B20). Kept for the
     * session, since an artist takes a request per album; an empty answer (also what a failed
     * fetch gives) is fetched again next time.
     */
    @NonNull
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
    public void refreshTopSongs() {
        changeChronologyPeriod(chronologyPeriod);
    }

    public void changeChronologyPeriod(int period) {
        chronologyPeriod = period;
        topSongsPage = 0;
        samplePages.reset(PAGES_TOP_SONGS);
        loadTopSongs();
    }

    /** The rank of the first top song shown: 1, or on from the pages before it (SamplePages). */
    public int getTopSongsFirstRank() {
        return SamplePages.PAGE * samplePages.current(PAGES_TOP_SONGS) + 1;
    }

    public int getChronologyPeriod() {
        return chronologyPeriod;
    }

    private void loadTopSongs() {
        long[] range = chronologyRange(chronologyPeriod);
        // The query for the period shown. Room answers it again on every play, so the previous
        // period's query goes: it used to overwrite the period just chosen.
        thisGridTopSong.show(chronologyRepository.getChronology(Preferences.getServerId(), range[0], range[1], SamplePages.size(topSongsPage)), topSongsObserver);
    }

    /** The plays counted for a period (0 last week, 1 last month, 2 last year): now, and back then. */
    @NonNull
    public static long[] chronologyRange(int period) {
        return chronologyRange(period, Calendar.getInstance());
    }

    /**
     * As {@link #chronologyRange(int)}, back from {@code now}. Weeks are taken off the date: the week
     * number was set to "this week's minus n" instead, and in the last days of December that belong
     * to week 1 of the next year (the year field still the old one) that landed a year too far back,
     * so "last week" counted the whole year's plays.
     */
    @NonNull
    static long[] chronologyRange(int period, Calendar now) {
        Calendar cal = (Calendar) now.clone();
        int weeks = period == 0 ? 1 : period == 1 ? 4 : period == 2 ? 52 : -1;
        if (weeks < 0) return new long[]{0, 0};
        cal.add(Calendar.WEEK_OF_YEAR, -weeks);
        // No upper end: the list is answered again on every play, and with "until the moment it was
        // asked for" the play that set it off was never counted until the page was opened again
        return new long[]{Long.MAX_VALUE, cal.getTimeInMillis()};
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

        // Read again on the next ask; what they show stays until the new answer replaces it (null
        // is "couldn't load", which hides a section)
        dicoverSongSample.markStale();
        newReleasedAlbum.markStale();
        mostPlayedAlbumSample.markStale();
        recentlyPlayedAlbumSample.markStale();
        recentlyAddedAlbumSample.markStale();
        years.markStale();

        return true;
    }

    /**
     * The same staleness, for a screen already on display that will not create its views again.
     * Clearing alone would leave it blank until the user navigated away and back, so this clears
     * and then refetches into the same LiveData the screen is already observing.
     */
    public void reloadIfMusicFolderChanged() {
        if (!clearCacheIfMusicFolderChanged()) return;

        // Guarded the same way the sections' set-up in HomeTabMusicFragment (sectionTable) are, so reload asks for a
        // sector exactly when that sector was set up. The predicate reports the opposite of its
        // name: true means the sector is hidden (left out of the saved list, or unticked in it).
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_DISCOVERY)) reload(dicoverSongSample, this::refreshDiscoverySongSample);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_NEW_RELEASES)) reload(newReleasedAlbum, this::refreshRecentlyReleasedAlbums);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_MOST_PLAYED)) reload(mostPlayedAlbumSample, this::refreshMostPlayedAlbums);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_LAST_PLAYED)) reload(recentlyPlayedAlbumSample, this::refreshRecentlyPlayedAlbumList);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_RECENTLY_ADDED)) reload(recentlyAddedAlbumSample, this::refreshMostRecentlyAddedAlbums);
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_FLASHBACK)) reload(years, this::refreshYearList);
    }

    // A section read again in place is no longer stale: the next visit doesn't read it a second time
    private void reload(Section<?> section, Runnable refresh) {
        section.clearStale();
        refresh.run();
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
    public void reloadLoves() {
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_MADE_FOR_YOU)) refreshSimilarSongSample();
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_BEST_OF)) refreshBestOfArtist();
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_ARTIST_MIXES)) refreshArtistMixesSample();
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_TRACKS)) refreshStarredTracks();
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_ALBUMS)) refreshStarredAlbums();
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_ARTISTS)) refreshStarredArtists();
    }

    /** Recently played, read again after a listening check changed it. */
    public void reloadPlays() {
        if (!checkHomeSectorVisibility(Constants.HOME_SECTOR_LAST_PLAYED)) refreshRecentlyPlayedAlbumList();
    }

    public void refreshDiscoverySongSample() {
        dicoverSongSample.refresh();
    }

    public void refreshSimilarSongSample() {
        starredTracksSample.refresh();
    }

    public void refreshArtistMixesSample() {
        starredArtistsSample.refresh();
    }

    public void refreshBestOfArtist() {
        bestOfArtists.refresh();
    }

    public void refreshStarredTracks() {
        starredTracks.refresh();
    }

    public void refreshStarredAlbums() {
        starredAlbums.refresh();
    }

    public void refreshStarredArtists() {
        starredArtists.refresh();
    }

    public void refreshMostPlayedAlbums() {
        showAlbumPage("frequent", 0, mostPlayedAlbumSample);
    }

    public void refreshMostRecentlyAddedAlbums() {
        showAlbumPage("newest", 0, recentlyAddedAlbumSample);
    }

    public void refreshRecentlyPlayedAlbumList() {
        showAlbumPage("recent", 0, recentlyPlayedAlbumSample);
    }

    public void refreshRecentlyReleasedAlbums() {
        fetchRecentlyReleasedAlbums(0);
    }

    // A long-press on a ranked section's title: its next 20 (SamplePages)
    private final SamplePages samplePages = new SamplePages();
    private static final String PAGES_NEW_RELEASES = "new releases";
    private static final String PAGES_TOP_SONGS = "top songs";

    public void showNextMostPlayedAlbums() {
        showAlbumPage("frequent", samplePages.next("frequent"), mostPlayedAlbumSample);
    }

    public void showNextRecentlyAddedAlbums() {
        showAlbumPage("newest", samplePages.next("newest"), recentlyAddedAlbumSample);
    }

    public void showNextRecentlyPlayedAlbums() {
        showAlbumPage("recent", samplePages.next("recent"), recentlyPlayedAlbumSample);
    }

    public void showNextNewReleases() {
        fetchRecentlyReleasedAlbums(samplePages.next(PAGES_NEW_RELEASES));
    }

    public void showNextTopSongs() {
        topSongsPage = samplePages.next(PAGES_TOP_SONGS);
        loadTopSongs();
    }

    /** One page of a ranked album list: every page up to it is asked for, the last one shown. */
    private void showAlbumPage(String type, int page, Section<List<AlbumID3>> sample) {
        if (page == 0) samplePages.reset(type);
        Observer<List<AlbumID3>> setIfCurrent = sample.setter();
        // Quick long-presses ask for several pages at once and the answers may come in any order: the
        // section follows the last one asked for, or an older page would overwrite it (and reset its place)
        sample.show(albumRepository.getAlbums(type, SamplePages.size(page), null, null),
                albums -> setIfCurrent.onChanged(samplePages.page(type, page, albums)));
    }

    public void refreshYearList() {
        years.refresh();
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

    @Nullable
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

    private Integer seenPlaylistsVersion;

    /** Refetches the playlists after a create/rename/delete; the first call only records the current version. */
    public void onPlaylistsChanged(@Nullable Integer version) {
        if (seenPlaylistsVersion != null && !seenPlaylistsVersion.equals(version)) {
            getPinnedPlaylists();
        }
        seenPlaylistsVersion = version;
    }
}

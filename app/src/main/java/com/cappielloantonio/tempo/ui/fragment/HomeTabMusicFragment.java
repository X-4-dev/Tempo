package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import com.bumptech.glide.Priority;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SnapHelper;
import androidx.viewpager2.widget.ViewPager2;

import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.LocalListening;
import com.cappielloantonio.tempo.databinding.FragmentHomeTabMusicBinding;
import com.cappielloantonio.tempo.databinding.LayoutHomeSyncStarredBinding;
import com.cappielloantonio.tempo.helper.recyclerview.CustomLinearSnapHelper;
import com.cappielloantonio.tempo.helper.recyclerview.FittedColumnsLayoutManager;
import com.cappielloantonio.tempo.helper.recyclerview.DotsIndicatorDecoration;
import com.cappielloantonio.tempo.helper.recyclerview.OutlineFrames;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.model.HomeSector;
import com.cappielloantonio.tempo.glide.CoverPriority;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.service.DownloaderManager;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.AlbumAdapter;
import com.cappielloantonio.tempo.ui.adapter.AlbumHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.DiscoverSongAdapter;
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.ShareHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.SimilarTrackAdapter;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.YearAdapter;
import com.cappielloantonio.tempo.ui.dialog.HomeRearrangementDialog;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.dialog.PlaylistActions;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.IntentUtil;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.StarredSync;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.HomeViewModel;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.google.android.material.snackbar.Snackbar;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@UnstableApi
public class HomeTabMusicFragment extends Fragment implements ClickCallback {
    private static final String TAG = "HomeFragment";

    private FragmentHomeTabMusicBinding bind;
    private MainActivity activity;
    private HomeViewModel homeViewModel;
    private MainViewModel mainViewModel;

    private DiscoverSongAdapter discoverSongAdapter;
    private SimilarTrackAdapter similarMusicAdapter;
    private ArtistAdapter radioArtistAdapter;
    private ArtistAdapter bestOfArtistAdapter;
    private SongHorizontalAdapter starredSongAdapter;
    private SongHorizontalAdapter topSongAdapter;
    private AlbumHorizontalAdapter starredAlbumAdapter;
    private ArtistHorizontalAdapter starredArtistAdapter;
    private AlbumAdapter recentlyAddedAlbumAdapter;
    private AlbumAdapter recentlyPlayedAlbumAdapter;
    private AlbumAdapter mostPlayedAlbumAdapter;
    private AlbumAdapter newReleasesAlbumAdapter;
    private YearAdapter yearAdapter;
    private PlaylistHorizontalAdapter playlistHorizontalAdapter;
    private ShareHorizontalAdapter shareHorizontalAdapter;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentHomeTabMusicBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        homeViewModel = new ViewModelProvider(requireActivity()).get(HomeViewModel.class);
        mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);

        homeViewModel.clearCacheIfMusicFolderChanged();

        init();

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initSyncStarredView();
        initSectionsInArrangedOrder();
        initHomeReorganizer();
        initMusicFolderChangeListener();
        initListeningChangeListener();

        reorder();
    }

    @Override
    public void onStart() {
        super.onStart();

        initializeMediaBrowser();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshSharesView();
    }

    @Override
    public void onStop() {
        releaseMediaBrowser();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        handler.removeCallbacksAndMessages(null);
        bind = null;
    }

    private void init() {
        bind.discoveryTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshDiscoverySongSample(getViewLifecycleOwner());
            return true;
        });

        bind.discoveryTextViewClickable.setOnClickListener(v -> {
            LiveDataUtils.observeAnswer(homeViewModel.getRandomShuffleSample(), getViewLifecycleOwner(), songs -> playFromStart(songs,
                    new QueueSource(QueueSource.Type.SONG_LIST, "random", getString(R.string.home_title_discovery_shuffle_all_button))));
        });

        bind.similarTracksTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshSimilarSongSample(getViewLifecycleOwner());
            return true;
        });

        bind.radioArtistTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshRadioArtistSample(getViewLifecycleOwner());
            return true;
        });

        bind.bestOfArtistTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshBestOfArtist(getViewLifecycleOwner());
            return true;
        });

        bind.starredTracksTextViewClickable.setOnClickListener(v -> openList(R.id.action_homeFragment_to_songListPageFragment, Constants.MEDIA_STARRED));
        bind.starredAlbumsTextViewClickable.setOnClickListener(v -> openList(R.id.action_homeFragment_to_albumListPageFragment, Constants.ALBUM_STARRED));
        bind.starredArtistsTextViewClickable.setOnClickListener(v -> openList(R.id.action_homeFragment_to_artistListPageFragment, Constants.ARTIST_STARRED));
        // B16: every album released this year, newest first
        bind.newReleasesTextViewClickable.setOnClickListener(v -> openList(R.id.action_homeFragment_to_albumListPageFragment, Constants.ALBUM_NEW_RELEASES));
        bind.recentlyAddedAlbumsTextViewClickable.setOnClickListener(v -> openList(R.id.action_homeFragment_to_albumListPageFragment, Constants.ALBUM_RECENTLY_ADDED));
        bind.recentlyPlayedAlbumsTextViewClickable.setOnClickListener(v -> openList(R.id.action_homeFragment_to_albumListPageFragment, Constants.ALBUM_RECENTLY_PLAYED));
        bind.mostPlayedAlbumsTextViewClickable.setOnClickListener(v -> openList(R.id.action_homeFragment_to_albumListPageFragment, Constants.ALBUM_MOST_PLAYED));
        bind.gridTracksTextViewClickable.setOnClickListener(v -> {
            // Your top songs in full, for the period shown (UI polish, 2026-10-28)
            Bundle bundle = new Bundle();
            bundle.putString(Constants.MEDIA_CHRONOLOGY, Constants.MEDIA_CHRONOLOGY);
            bundle.putInt(Constants.CHRONOLOGY_PERIOD, homeViewModel.getChronologyPeriod());
            NavigationUtil.navigate(activity.navController, R.id.action_homeFragment_to_songListPageFragment, bundle);
        });

        bind.starredTracksTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshStarredTracks(getViewLifecycleOwner());
            return true;
        });

        bind.starredAlbumsTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshStarredAlbums(getViewLifecycleOwner());
            return true;
        });

        bind.starredArtistsTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshStarredArtists(getViewLifecycleOwner());
            return true;
        });

        bind.recentlyPlayedAlbumsTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.showNextRecentlyPlayedAlbums(getViewLifecycleOwner());
            return true;
        });

        bind.mostPlayedAlbumsTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.showNextMostPlayedAlbums(getViewLifecycleOwner());
            return true;
        });

        bind.recentlyAddedAlbumsTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.showNextRecentlyAddedAlbums(getViewLifecycleOwner());
            return true;
        });

        bind.sharesTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshShares(getViewLifecycleOwner());
            return true;
        });

        bind.newReleasesTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.showNextNewReleases(getViewLifecycleOwner());
            return true;
        });

        bind.flashbackTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshYearList(getViewLifecycleOwner());
            return true;
        });

        bind.gridTracksTextView.setOnLongClickListener(v -> {
            homeViewModel.showNextTopSongs(getViewLifecycleOwner());
            return true;
        });

        bind.pinnedPlaylistsTextView.setOnLongClickListener(v -> {
            homeViewModel.refreshPinnedPlaylists(getViewLifecycleOwner());
            return true;
        });

        bind.gridTracksPreTextView.setOnClickListener(view -> showPopupMenu(view, R.menu.filter_top_songs_popup_menu));
    }

    private void initSyncStarredView() {
        initSyncStarredCard(bind.homeSyncStarredTracks, StarredSync.Kind.TRACKS, Preferences.isStarredSyncEnabled(),
                R.string.home_sync_starred_title, R.string.home_sync_starred_subtitle, R.plurals.home_sync_starred_songs_count);
        initSyncStarredCard(bind.homeSyncStarredAlbums, StarredSync.Kind.ALBUMS, Preferences.isStarredAlbumsSyncEnabled(),
                R.string.home_sync_starred_albums_title, R.string.home_sync_starred_albums_subtitle, R.plurals.home_sync_starred_albums_count);
        initSyncStarredCard(bind.homeSyncStarredArtists, StarredSync.Kind.ARTISTS, Preferences.isStarredArtistsSyncEnabled(),
                R.string.home_sync_starred_artists_title, R.string.home_sync_starred_artists_subtitle, R.plurals.home_sync_starred_artists_count);
    }

    // One card per kind (B20 adds albums and artists, Tempus 6a16159c and 47380a79), shown while
    // starred items still have songs to download: up to three names, then how many
    private void initSyncStarredCard(LayoutHomeSyncStarredBinding card, StarredSync.Kind kind, boolean enabled, int title, int subtitle, int countPlural) {
        card.syncStarredTitle.setText(title);
        card.syncStarredSubtitle.setText(subtitle);
        card.syncStarredCancel.setOnClickListener(v -> card.getRoot().setVisibility(View.GONE));

        if (!enabled) return;

        homeViewModel.getStarredToSync(kind).observe(getViewLifecycleOwner(), groups -> {
            DownloaderManager manager = DownloadUtil.getDownloadTracker(requireContext());
            List<String> names = StarredSync.namesNeedingSync(groups, manager::isDownloaded);

            if (names.isEmpty()) {
                card.getRoot().setVisibility(View.GONE);
                return;
            }

            card.syncStarredToSync.setText(StarredSync.sample(names, 3) + "\n" + getResources().getQuantityString(countPlural, names.size(), names.size()));
            card.syncStarredDownload.setOnClickListener(v -> {
                int started = StarredSyncRepository.downloadMissing(requireContext(), groups);
                if (started > 0) {
                    Toast.makeText(requireContext(), getResources().getQuantityString(R.plurals.songs_download_started, started, started), Toast.LENGTH_SHORT).show();
                }
                card.getRoot().setVisibility(View.GONE);
            });
            card.getRoot().setVisibility(View.VISIBLE);
        });
    }

    /**
     * Each section asks for its content as it is set up, so they are set up in the order the user
     * arranged them: the first on screen asks first. A hidden section sets nothing up.
     */
    private void initSectionsInArrangedOrder() {
        Map<String, Runnable> sections = new LinkedHashMap<>();
        sections.put(Constants.HOME_SECTOR_DISCOVERY, this::initDiscoverSongSlideView);
        sections.put(Constants.HOME_SECTOR_MADE_FOR_YOU, this::initSimilarSongView);
        sections.put(Constants.HOME_SECTOR_RADIO_STATION, this::initArtistRadio);
        sections.put(Constants.HOME_SECTOR_BEST_OF, this::initArtistBestOf);
        sections.put(Constants.HOME_SECTOR_STARRED_TRACKS, this::initStarredTracksView);
        sections.put(Constants.HOME_SECTOR_STARRED_ALBUMS, this::initStarredAlbumsView);
        sections.put(Constants.HOME_SECTOR_STARRED_ARTISTS, this::initStarredArtistsView);
        sections.put(Constants.HOME_SECTOR_MOST_PLAYED, this::initMostPlayedAlbumView);
        sections.put(Constants.HOME_SECTOR_LAST_PLAYED, this::initRecentPlayedAlbumView);
        sections.put(Constants.HOME_SECTOR_NEW_RELEASES, this::initNewReleasesView);
        sections.put(Constants.HOME_SECTOR_FLASHBACK, this::initYearSongView);
        sections.put(Constants.HOME_SECTOR_RECENTLY_ADDED, this::initRecentAddedAlbumView);
        sections.put(Constants.HOME_SECTOR_TOP_SONGS, this::initTopSongsView);
        sections.put(Constants.HOME_SECTOR_PINNED_PLAYLISTS, this::initPinnedPlaylistsView);
        sections.put(Constants.HOME_SECTOR_SHARED, this::initSharesView);

        if (homeViewModel.getHomeSectorList() != null) {
            for (HomeSector sector : homeViewModel.getHomeSectorList()) {
                Runnable init = sections.remove(sector.getId());
                if (init != null) init.run();
            }
        }
        // Not arranged yet (the default layout), or new since
        for (Runnable init : sections.values()) init.run();
    }

    private void initDiscoverSongSlideView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_DISCOVERY)) return;

        bind.discoverSongViewPager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);

        discoverSongAdapter = new DiscoverSongAdapter(this);
        bind.discoverSongViewPager.setAdapter(discoverSongAdapter);
        bind.discoverSongViewPager.setOffscreenPageLimit(1);
        // The pager's own list holds the pages
        RecyclerView discoverPages = (RecyclerView) bind.discoverSongViewPager.getChildAt(0);
        OutlineFrames.frame(bind.homeDiscoverSector, discoverPages, R.layout.item_home_discover_song, Constants.HOME_SECTOR_DISCOVERY, 1);
        homeViewModel.getDiscoverSongSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), songs -> {
            MusicUtil.ratingFilter(songs);
            if (OutlineFrames.show(bind.homeDiscoverSector, discoverPages, Constants.HOME_SECTOR_DISCOVERY, songs, 1)) discoverSongAdapter.setItems(songs);
        });

        setSlideViewOffset(bind.discoverSongViewPager, 20, 16);
    }

    private void initSimilarSongView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_MADE_FOR_YOU)) return;

        bind.similarTracksRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.similarTracksRecyclerView.setHasFixedSize(true);

        similarMusicAdapter = new SimilarTrackAdapter(this);
        bind.similarTracksRecyclerView.setAdapter(similarMusicAdapter);
        OutlineFrames.frame(bind.homeSimilarTracksSector, bind.similarTracksRecyclerView, R.layout.item_home_similar_track, Constants.HOME_SECTOR_MADE_FOR_YOU, 0);
        homeViewModel.getStarredTracksSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), songs -> {
            MusicUtil.ratingFilter(songs);
            if (OutlineFrames.show(bind.homeSimilarTracksSector, bind.similarTracksRecyclerView, Constants.HOME_SECTOR_MADE_FOR_YOU, songs, 1)) similarMusicAdapter.setItems(songs);
        });

        CustomLinearSnapHelper similarSongSnapHelper = new CustomLinearSnapHelper();
        similarSongSnapHelper.attachToRecyclerView(bind.similarTracksRecyclerView);
    }

    private void initArtistBestOf() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_BEST_OF)) return;

        bind.bestOfArtistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.bestOfArtistRecyclerView.setHasFixedSize(true);

        bestOfArtistAdapter = new ArtistAdapter(this, false, true);
        bind.bestOfArtistRecyclerView.setAdapter(bestOfArtistAdapter);
        OutlineFrames.frame(bind.homeBestOfArtistSector, bind.bestOfArtistRecyclerView, R.layout.item_library_artist, Constants.HOME_SECTOR_BEST_OF, 0);
        homeViewModel.getBestOfArtists(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), artists -> {
            if (OutlineFrames.show(bind.homeBestOfArtistSector, bind.bestOfArtistRecyclerView, Constants.HOME_SECTOR_BEST_OF, artists, 1)) bestOfArtistAdapter.setItems(artists);
        });

        CustomLinearSnapHelper artistBestOfSnapHelper = new CustomLinearSnapHelper();
        artistBestOfSnapHelper.attachToRecyclerView(bind.bestOfArtistRecyclerView);
    }

    private void initArtistRadio() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_RADIO_STATION)) return;

        bind.radioArtistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.radioArtistRecyclerView.setHasFixedSize(true);

        radioArtistAdapter = new ArtistAdapter(this, true, false);
        bind.radioArtistRecyclerView.setAdapter(radioArtistAdapter);
        OutlineFrames.frame(bind.homeRadioArtistSector, bind.radioArtistRecyclerView, R.layout.item_library_artist, Constants.HOME_SECTOR_RADIO_STATION, 0);
        homeViewModel.getStarredArtistsSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), artists -> {
            if (!OutlineFrames.show(bind.homeRadioArtistSector, bind.radioArtistRecyclerView, Constants.HOME_SECTOR_RADIO_STATION, artists, 1)) return;

            radioArtistAdapter.setItems(artists);
        });

        CustomLinearSnapHelper artistRadioSnapHelper = new CustomLinearSnapHelper();
        artistRadioSnapHelper.attachToRecyclerView(bind.radioArtistRecyclerView);
    }

    private void initTopSongsView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_TOP_SONGS)) return;

        bind.topSongsRecyclerView.setHasFixedSize(true);

        // Its taps say where they came from, so they play the "Your top songs" queue
        ClickCallback home = this;
        topSongAdapter = new SongHorizontalAdapter(new ClickCallback() {
            @Override
            public void onMediaClick(Bundle bundle) {
                bundle.putBoolean(Constants.MEDIA_CHRONOLOGY, true);
                home.onMediaClick(bundle);
            }

            @Override
            public void onMediaLongClick(Bundle bundle) {
                home.onMediaLongClick(bundle);
            }
        }, true, false, null);
        bind.topSongsRecyclerView.setAdapter(topSongAdapter);
        OutlineFrames.frame(bind.homeGridTracksSector, bind.topSongsRecyclerView, R.layout.item_horizontal_track, Constants.HOME_SECTOR_TOP_SONGS, 0);
        homeViewModel.getChronologySample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), chronologies -> {
            OutlineFrames.show(bind.homeGridTracksSector, bind.topSongsRecyclerView, Constants.HOME_SECTOR_TOP_SONGS, chronologies, gridRows(chronologies, 5));
            if (chronologies == null || chronologies.isEmpty()) return;

            setPagedGrid(bind.topSongsRecyclerView, chronologies.size(), 5);
            List<Child> topSongs = chronologies.stream()
                    .map(cronologia -> (Child) cronologia)
                    .collect(Collectors.toList());

            topSongAdapter.setItems(topSongs);
        });

        SnapHelper topTrackSnapHelper = new PagerSnapHelper();
        topTrackSnapHelper.attachToRecyclerView(bind.topSongsRecyclerView);
        addDotsIndicator(bind.topSongsRecyclerView);
    }

    private void initStarredTracksView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_TRACKS)) return;

        bind.starredTracksRecyclerView.setHasFixedSize(true);

        starredSongAdapter = new SongHorizontalAdapter(this, true, false, null);
        bind.starredTracksRecyclerView.setAdapter(starredSongAdapter);
        OutlineFrames.frame(bind.starredTracksSector, bind.starredTracksRecyclerView, R.layout.item_horizontal_track, Constants.HOME_SECTOR_STARRED_TRACKS, 0);
        homeViewModel.getStarredTracks(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), songs -> {
            if (!OutlineFrames.show(bind.starredTracksSector, bind.starredTracksRecyclerView, Constants.HOME_SECTOR_STARRED_TRACKS, songs, gridRows(songs, 5))) return;

            setPagedGrid(bind.starredTracksRecyclerView, songs.size(), 5);
            starredSongAdapter.setItems(songs);
        });

        SnapHelper starredTrackSnapHelper = new PagerSnapHelper();
        starredTrackSnapHelper.attachToRecyclerView(bind.starredTracksRecyclerView);
        addDotsIndicator(bind.starredTracksRecyclerView);
    }

    private void initStarredAlbumsView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_ALBUMS)) return;

        bind.starredAlbumsRecyclerView.setHasFixedSize(true);

        starredAlbumAdapter = new AlbumHorizontalAdapter(this, false);
        bind.starredAlbumsRecyclerView.setAdapter(starredAlbumAdapter);
        OutlineFrames.frame(bind.starredAlbumsSector, bind.starredAlbumsRecyclerView, R.layout.item_horizontal_album, Constants.HOME_SECTOR_STARRED_ALBUMS, 0);
        homeViewModel.getStarredAlbums(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), albums -> {
            if (!OutlineFrames.show(bind.starredAlbumsSector, bind.starredAlbumsRecyclerView, Constants.HOME_SECTOR_STARRED_ALBUMS, albums, gridRows(albums, 5))) return;

            setPagedGrid(bind.starredAlbumsRecyclerView, albums.size(), 5);
            starredAlbumAdapter.setItems(albums);
        });

        SnapHelper starredAlbumSnapHelper = new PagerSnapHelper();
        starredAlbumSnapHelper.attachToRecyclerView(bind.starredAlbumsRecyclerView);
        addDotsIndicator(bind.starredAlbumsRecyclerView);
    }

    private void initStarredArtistsView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_STARRED_ARTISTS)) return;

        bind.starredArtistsRecyclerView.setHasFixedSize(true);

        starredArtistAdapter = new ArtistHorizontalAdapter(this);
        bind.starredArtistsRecyclerView.setAdapter(starredArtistAdapter);
        OutlineFrames.frame(bind.starredArtistsSector, bind.starredArtistsRecyclerView, R.layout.item_horizontal_artist, Constants.HOME_SECTOR_STARRED_ARTISTS, 0);
        homeViewModel.getStarredArtists(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), artists -> {
            if (!OutlineFrames.show(bind.starredArtistsSector, bind.starredArtistsRecyclerView, Constants.HOME_SECTOR_STARRED_ARTISTS, artists, gridRows(artists, 5))) return;

            setPagedGrid(bind.starredArtistsRecyclerView, artists.size(), 5);
            starredArtistAdapter.setItems(artists);
        });

        SnapHelper starredArtistSnapHelper = new PagerSnapHelper();
        starredArtistSnapHelper.attachToRecyclerView(bind.starredArtistsRecyclerView);
        addDotsIndicator(bind.starredArtistsRecyclerView);
    }

    private void initNewReleasesView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_NEW_RELEASES)) return;

        bind.newReleasesRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.newReleasesRecyclerView.setHasFixedSize(true);

        newReleasesAlbumAdapter = new AlbumAdapter(this);
        bind.newReleasesRecyclerView.setAdapter(newReleasesAlbumAdapter);
        OutlineFrames.frame(bind.homeNewReleasesSector, bind.newReleasesRecyclerView, R.layout.item_library_album, Constants.HOME_SECTOR_NEW_RELEASES, 1);
        homeViewModel.getRecentlyReleasedAlbums(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), albums -> {
            if (OutlineFrames.show(bind.homeNewReleasesSector, bind.newReleasesRecyclerView, Constants.HOME_SECTOR_NEW_RELEASES, albums, 1)) newReleasesAlbumAdapter.setItems(albums);
        });

        CustomLinearSnapHelper newReleasesSnapHelper = new CustomLinearSnapHelper();
        newReleasesSnapHelper.attachToRecyclerView(bind.newReleasesRecyclerView);
    }

    private void initYearSongView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_FLASHBACK)) return;

        bind.yearsRecyclerView.setLayoutManager(new FittedColumnsLayoutManager(requireContext(), 1, 2));
        bind.yearsRecyclerView.setHasFixedSize(true);

        yearAdapter = new YearAdapter(this);
        bind.yearsRecyclerView.setAdapter(yearAdapter);
        OutlineFrames.frame(bind.homeFlashbackSector, bind.yearsRecyclerView, R.layout.item_home_year, Constants.HOME_SECTOR_FLASHBACK, 1);
        homeViewModel.getYearList(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), years -> {
            if (OutlineFrames.show(bind.homeFlashbackSector, bind.yearsRecyclerView, Constants.HOME_SECTOR_FLASHBACK, years, 1)) yearAdapter.setItems(years);
        });

        FittedColumnsLayoutManager.StartSnapHelper yearSnapHelper = new FittedColumnsLayoutManager.StartSnapHelper();
        yearSnapHelper.attachToRecyclerView(bind.yearsRecyclerView);
    }

    private void initMostPlayedAlbumView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_MOST_PLAYED)) return;

        bind.mostPlayedAlbumsRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.mostPlayedAlbumsRecyclerView.setHasFixedSize(true);

        mostPlayedAlbumAdapter = new AlbumAdapter(this);
        bind.mostPlayedAlbumsRecyclerView.setAdapter(mostPlayedAlbumAdapter);
        OutlineFrames.frame(bind.homeMostPlayedAlbumsSector, bind.mostPlayedAlbumsRecyclerView, R.layout.item_library_album, Constants.HOME_SECTOR_MOST_PLAYED, 0);
        homeViewModel.getMostPlayedAlbums(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), albums -> {
            if (OutlineFrames.show(bind.homeMostPlayedAlbumsSector, bind.mostPlayedAlbumsRecyclerView, Constants.HOME_SECTOR_MOST_PLAYED, albums, 1)) mostPlayedAlbumAdapter.setItems(albums);
        });

        CustomLinearSnapHelper mostPlayedAlbumSnapHelper = new CustomLinearSnapHelper();
        mostPlayedAlbumSnapHelper.attachToRecyclerView(bind.mostPlayedAlbumsRecyclerView);
    }

    private void initRecentPlayedAlbumView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_LAST_PLAYED)) return;

        bind.recentlyPlayedAlbumsRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.recentlyPlayedAlbumsRecyclerView.setHasFixedSize(true);

        recentlyPlayedAlbumAdapter = new AlbumAdapter(this);
        bind.recentlyPlayedAlbumsRecyclerView.setAdapter(recentlyPlayedAlbumAdapter);
        OutlineFrames.frame(bind.homeRecentlyPlayedAlbumsSector, bind.recentlyPlayedAlbumsRecyclerView, R.layout.item_library_album, Constants.HOME_SECTOR_LAST_PLAYED, 0);
        homeViewModel.getRecentlyPlayedAlbumList(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), albums -> {
            if (OutlineFrames.show(bind.homeRecentlyPlayedAlbumsSector, bind.recentlyPlayedAlbumsRecyclerView, Constants.HOME_SECTOR_LAST_PLAYED, albums, 1)) recentlyPlayedAlbumAdapter.setItems(albums);
        });

        CustomLinearSnapHelper recentPlayedAlbumSnapHelper = new CustomLinearSnapHelper();
        recentPlayedAlbumSnapHelper.attachToRecyclerView(bind.recentlyPlayedAlbumsRecyclerView);
    }

    private void initRecentAddedAlbumView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_RECENTLY_ADDED)) return;

        bind.recentlyAddedAlbumsRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.recentlyAddedAlbumsRecyclerView.setHasFixedSize(true);

        recentlyAddedAlbumAdapter = new AlbumAdapter(this);
        bind.recentlyAddedAlbumsRecyclerView.setAdapter(recentlyAddedAlbumAdapter);
        OutlineFrames.frame(bind.homeRecentlyAddedAlbumsSector, bind.recentlyAddedAlbumsRecyclerView, R.layout.item_library_album, Constants.HOME_SECTOR_RECENTLY_ADDED, 1);
        homeViewModel.getMostRecentlyAddedAlbums(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), albums -> {
            if (OutlineFrames.show(bind.homeRecentlyAddedAlbumsSector, bind.recentlyAddedAlbumsRecyclerView, Constants.HOME_SECTOR_RECENTLY_ADDED, albums, 1)) recentlyAddedAlbumAdapter.setItems(albums);
        });

        CustomLinearSnapHelper recentAddedAlbumSnapHelper = new CustomLinearSnapHelper();
        recentAddedAlbumSnapHelper.attachToRecyclerView(bind.recentlyAddedAlbumsRecyclerView);
    }

    private void initPinnedPlaylistsView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_PINNED_PLAYLISTS)) return;

        bind.pinnedPlaylistsRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.pinnedPlaylistsRecyclerView.setHasFixedSize(true);

        playlistHorizontalAdapter = new PlaylistHorizontalAdapter(this);
        bind.pinnedPlaylistsRecyclerView.setAdapter(playlistHorizontalAdapter);
        PlaylistRepository.getPlaylistsChanged().observe(getViewLifecycleOwner(), version -> homeViewModel.onPlaylistsChanged(getViewLifecycleOwner(), version));
        OutlineFrames.frame(bind.pinnedPlaylistsSector, bind.pinnedPlaylistsRecyclerView, R.layout.item_horizontal_playlist, Constants.HOME_SECTOR_PINNED_PLAYLISTS, 0);
        homeViewModel.getPinnedPlaylists(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), playlists -> {
            if (OutlineFrames.show(bind.pinnedPlaylistsSector, bind.pinnedPlaylistsRecyclerView, Constants.HOME_SECTOR_PINNED_PLAYLISTS, playlists, playlists != null ? playlists.size() : 0)) playlistHorizontalAdapter.setItems(playlists);
        });
    }

    private void initSharesView() {
        if (homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_SHARED)) return;

        bind.sharesRecyclerView.setHasFixedSize(true);

        shareHorizontalAdapter = new ShareHorizontalAdapter(this);
        bind.sharesRecyclerView.setAdapter(shareHorizontalAdapter);
        if (Preferences.isSharingEnabled()) {
            OutlineFrames.frame(bind.sharesSector, bind.sharesRecyclerView, R.layout.item_horizontal_share, Constants.HOME_SECTOR_SHARED, 0);
            homeViewModel.getShares(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), shares -> {
                if (!OutlineFrames.show(bind.sharesSector, bind.sharesRecyclerView, Constants.HOME_SECTOR_SHARED, shares, gridRows(shares, 10))) return;

                setPagedGrid(bind.sharesRecyclerView, shares.size(), 10);
                shareHorizontalAdapter.setItems(shares);
            });
        }

        SnapHelper starredTrackSnapHelper = new PagerSnapHelper();
        starredTrackSnapHelper.attachToRecyclerView(bind.sharesRecyclerView);
        addDotsIndicator(bind.sharesRecyclerView);
    }

    private void initMusicFolderChangeListener() {
        mainViewModel.getActiveMusicFolderId().observe(getViewLifecycleOwner(), musicFolderId ->
                homeViewModel.reloadIfMusicFolderChanged(getViewLifecycleOwner()));
    }

    // A listening check that found new loves or plays: the sections built from them read the local copy
    // again, each kind apart (new plays mustn't reshuffle the starred rows)
    private void initListeningChangeListener() {
        LocalListening.lovesChanges().observe(getViewLifecycleOwner(), version -> {
            if (homeViewModel.lovesChanged(version)) homeViewModel.reloadLoves(getViewLifecycleOwner());
        });
        LocalListening.playsChanges().observe(getViewLifecycleOwner(), version -> {
            if (homeViewModel.playsChanged(version)) homeViewModel.reloadPlays(getViewLifecycleOwner());
        });
    }

    private void initHomeReorganizer() {
        handler.postDelayed(() -> {
            if (bind != null) bind.homeSectorRearrangementButton.setVisibility(View.VISIBLE);
        }, 5000);

        bind.homeSectorRearrangementButton.setOnClickListener(v -> {
            HomeRearrangementDialog dialog = new HomeRearrangementDialog();
            dialog.show(requireActivity().getSupportFragmentManager(), null);
        });
    }

    private void refreshSharesView() {
        handler.postDelayed(() -> {
            // A hidden Shares section asked the server again on every return to Home
            if (getView() != null && bind != null && Preferences.isSharingEnabled()
                    && !homeViewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_SHARED)) {
                homeViewModel.refreshShares(getViewLifecycleOwner());
            }
        }, 100);
    }

    private void openList(int action, String kind) {
        Bundle bundle = new Bundle();
        bundle.putString(kind, kind);
        NavigationUtil.navigate(activity.navController, action, bundle);
    }

    // The paged horizontal grids: up to maxRows rows, as many as the items fill
    private void setPagedGrid(RecyclerView recyclerView, int itemCount, int maxRows) {
        recyclerView.setLayoutManager(new GridLayoutManager(requireContext(), UIUtil.getSpanCount(itemCount, maxRows), GridLayoutManager.HORIZONTAL, false));
    }

    // The rows setPagedGrid gives these items, for their section's outline next time
    private static int gridRows(@Nullable List<?> items, int maxRows) {
        return items != null ? UIUtil.getSpanCount(items.size(), maxRows) : 0;
    }

    private void addDotsIndicator(RecyclerView recyclerView) {
        int radius = getResources().getDimensionPixelSize(R.dimen.radius);
        int color = requireContext().getResources().getColor(R.color.titleTextColor, null);
        recyclerView.addItemDecoration(new DotsIndicatorDecoration(
                radius, radius * 4, getResources().getDimensionPixelSize(R.dimen.dots_height), color, color));
    }

    private void setSlideViewOffset(ViewPager2 viewPager, float pageOffset, float pageMargin) {
        viewPager.setPageTransformer((page, position) -> {
            float myOffset = position * -(2 * pageOffset + pageMargin);
            if (viewPager.getOrientation() == ViewPager2.ORIENTATION_HORIZONTAL) {
                if (ViewCompat.getLayoutDirection(viewPager) == ViewCompat.LAYOUT_DIRECTION_RTL) {
                    page.setTranslationX(-myOffset);
                } else {
                    page.setTranslationX(myOffset);
                }
            } else {
                page.setTranslationY(myOffset);
            }
        });
    }

    public void reorder() {
        if (bind != null && homeViewModel.getHomeSectorList() != null) {
            bind.homeLinearLayoutContainer.removeAllViews();

            // The starred-sync cards are not sectors but live in the same container: put them back
            // on top (they show and hide themselves). They used to vanish once Home was rearranged.
            bind.homeLinearLayoutContainer.addView(bind.homeSyncStarredTracks.getRoot());
            bind.homeLinearLayoutContainer.addView(bind.homeSyncStarredAlbums.getRoot());
            bind.homeLinearLayoutContainer.addView(bind.homeSyncStarredArtists.getRoot());

            for (HomeSector sector : homeViewModel.getHomeSectorList()) {
                if (!sector.isVisible()) continue;

                switch (sector.getId()) {
                    case Constants.HOME_SECTOR_DISCOVERY:
                        bind.homeLinearLayoutContainer.addView(bind.homeDiscoverSector);
                        break;
                    case Constants.HOME_SECTOR_MADE_FOR_YOU:
                        bind.homeLinearLayoutContainer.addView(bind.homeSimilarTracksSector);
                        break;
                    case Constants.HOME_SECTOR_BEST_OF:
                        bind.homeLinearLayoutContainer.addView(bind.homeBestOfArtistSector);
                        break;
                    case Constants.HOME_SECTOR_RADIO_STATION:
                        bind.homeLinearLayoutContainer.addView(bind.homeRadioArtistSector);
                        break;
                    case Constants.HOME_SECTOR_TOP_SONGS:
                        bind.homeLinearLayoutContainer.addView(bind.homeGridTracksSector);
                        break;
                    case Constants.HOME_SECTOR_STARRED_TRACKS:
                        bind.homeLinearLayoutContainer.addView(bind.starredTracksSector);
                        break;
                    case Constants.HOME_SECTOR_STARRED_ALBUMS:
                        bind.homeLinearLayoutContainer.addView(bind.starredAlbumsSector);
                        break;
                    case Constants.HOME_SECTOR_STARRED_ARTISTS:
                        bind.homeLinearLayoutContainer.addView(bind.starredArtistsSector);
                        break;
                    case Constants.HOME_SECTOR_NEW_RELEASES:
                        bind.homeLinearLayoutContainer.addView(bind.homeNewReleasesSector);
                        break;
                    case Constants.HOME_SECTOR_FLASHBACK:
                        bind.homeLinearLayoutContainer.addView(bind.homeFlashbackSector);
                        break;
                    case Constants.HOME_SECTOR_MOST_PLAYED:
                        bind.homeLinearLayoutContainer.addView(bind.homeMostPlayedAlbumsSector);
                        break;
                    case Constants.HOME_SECTOR_LAST_PLAYED:
                        bind.homeLinearLayoutContainer.addView(bind.homeRecentlyPlayedAlbumsSector);
                        break;
                    case Constants.HOME_SECTOR_RECENTLY_ADDED:
                        bind.homeLinearLayoutContainer.addView(bind.homeRecentlyAddedAlbumsSector);
                        break;
                    case Constants.HOME_SECTOR_PINNED_PLAYLISTS:
                        bind.homeLinearLayoutContainer.addView(bind.pinnedPlaylistsSector);
                        break;
                    case Constants.HOME_SECTOR_SHARED:
                        bind.homeLinearLayoutContainer.addView(bind.sharesSector);
                        break;
                }
            }

            bind.homeLinearLayoutContainer.addView(bind.homeSectorRearrangementButton);
        }

        markFirstScreenCovers();
    }

    // Enough to fill a phone's first screen of Home
    private static final int FIRST_SCREEN_SECTIONS = 2;

    /** The covers of the first sections on screen load before those further down (CoverPriority). */
    private void markFirstScreenCovers() {
        List<String> shown = new ArrayList<>();
        if (homeViewModel.getHomeSectorList() != null) {
            for (HomeSector sector : homeViewModel.getHomeSectorList()) {
                if (sector.isVisible()) shown.add(sector.getId());
            }
        } else {
            // The layout's own order
            shown.add(Constants.HOME_SECTOR_DISCOVERY);
            shown.add(Constants.HOME_SECTOR_MADE_FOR_YOU);
        }

        for (int i = 0; i < shown.size(); i++) {
            Priority priority = i < FIRST_SCREEN_SECTIONS ? Priority.HIGH : Priority.NORMAL;
            for (RecyclerView.Adapter<?> adapter : adaptersOf(shown.get(i))) {
                if (adapter != null) CoverPriority.set(adapter, priority);
            }
        }
    }

    private List<RecyclerView.Adapter<?>> adaptersOf(String sectorId) {
        switch (sectorId) {
            case Constants.HOME_SECTOR_DISCOVERY:
                return Collections.singletonList(discoverSongAdapter);
            case Constants.HOME_SECTOR_MADE_FOR_YOU:
                return Collections.singletonList(similarMusicAdapter);
            case Constants.HOME_SECTOR_BEST_OF:
                return Collections.singletonList(bestOfArtistAdapter);
            case Constants.HOME_SECTOR_RADIO_STATION:
                return Collections.singletonList(radioArtistAdapter);
            case Constants.HOME_SECTOR_TOP_SONGS:
                return Collections.singletonList(topSongAdapter);
            case Constants.HOME_SECTOR_STARRED_TRACKS:
                return Collections.singletonList(starredSongAdapter);
            case Constants.HOME_SECTOR_STARRED_ALBUMS:
                return Collections.singletonList(starredAlbumAdapter);
            case Constants.HOME_SECTOR_STARRED_ARTISTS:
                return Collections.singletonList(starredArtistAdapter);
            case Constants.HOME_SECTOR_NEW_RELEASES:
                return Collections.singletonList(newReleasesAlbumAdapter);
            case Constants.HOME_SECTOR_MOST_PLAYED:
                return Collections.singletonList(mostPlayedAlbumAdapter);
            case Constants.HOME_SECTOR_LAST_PLAYED:
                return Collections.singletonList(recentlyPlayedAlbumAdapter);
            case Constants.HOME_SECTOR_RECENTLY_ADDED:
                return Collections.singletonList(recentlyAddedAlbumAdapter);
            case Constants.HOME_SECTOR_PINNED_PLAYLISTS:
                return Collections.singletonList(playlistHorizontalAdapter);
            case Constants.HOME_SECTOR_SHARED:
                return Collections.singletonList(shareHorizontalAdapter);
            default:
                // Flashback's decades have no covers
                return Collections.emptyList();
        }
    }

    private void showPopupMenu(View view, int menuResource) {
        PopupMenu popup = new PopupMenu(requireContext(), view);
        popup.getMenuInflater().inflate(menuResource, popup.getMenu());

        popup.setOnMenuItemClickListener(menuItem -> {
            if (menuItem.getItemId() == R.id.menu_last_week_name) {
                homeViewModel.changeChronologyPeriod(getViewLifecycleOwner(), 0);
                bind.gridTracksPreTextView.setText(getString(R.string.home_title_last_week));
                return true;
            } else if (menuItem.getItemId() == R.id.menu_last_month_name) {
                homeViewModel.changeChronologyPeriod(getViewLifecycleOwner(), 1);
                bind.gridTracksPreTextView.setText(getString(R.string.home_title_last_month));
                return true;
            } else if (menuItem.getItemId() == R.id.menu_last_year_name) {
                homeViewModel.changeChronologyPeriod(getViewLifecycleOwner(), 2);
                bind.gridTracksPreTextView.setText(getString(R.string.home_title_last_year));
                return true;
            }

            return false;
        });

        popup.show();
    }

    private void refreshPlaylistView() {
        handler.postDelayed(() -> {
            if (getView() != null && bind != null && homeViewModel != null)
                homeViewModel.getPinnedPlaylists(getViewLifecycleOwner());
        }, 100);
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseMediaBrowser() {
        MediaManager.release(mediaBrowserListenableFuture);
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        if (bundle.containsKey(Constants.MEDIA_MIX)) {
            Child track = bundle.getParcelable(Constants.TRACK_OBJECT);
            activity.setBottomSheetInPeek(true);

            // The similar songs can arrive after the user has left Home, so the mix goes
            // through the activity's browser rather than this fragment's.
            if (track != null) {
                Context appContext = requireContext().getApplicationContext();
                Toast.makeText(appContext, R.string.song_bottom_sheet_instant_mix_generating, Toast.LENGTH_SHORT).show();
                MediaManager.startInstantMix(activity.getMediaBrowserListenableFuture(), track, 20, () ->
                        Toast.makeText(appContext, R.string.song_bottom_sheet_instant_mix_empty, Toast.LENGTH_SHORT).show());
            }
        } else if (bundle.containsKey(Constants.MEDIA_CHRONOLOGY)) {
            List<Child> media = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
            MediaManager.startQueue(mediaBrowserListenableFuture, media, bundle.getInt(Constants.ITEM_POSITION),
                    new QueueSource(QueueSource.Type.SONG_LIST, "top_songs", getString(R.string.home_title_top_songs)));
            activity.setBottomSheetInPeek(true);
        } else {
            List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
            int position = bundle.getInt(Constants.ITEM_POSITION);
            MediaManager.startQueue(mediaBrowserListenableFuture, tracks, position, QueueSource.tappedSong(tracks.get(position)));
            activity.setBottomSheetInPeek(true);
        }
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }

    @Override
    public void onAlbumClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.albumPageFragment, bundle);
    }

    @Override
    public void onAlbumLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.albumBottomSheetDialog, bundle);
    }

    @Override
    public void onArtistClick(Bundle bundle) {
        if (bundle.containsKey(Constants.MEDIA_MIX) && bundle.getBoolean(Constants.MEDIA_MIX)) {
            Snackbar.make(requireView(), R.string.artist_adapter_radio_station_starting, Snackbar.LENGTH_LONG)
                    .setAnchorView(activity.bind.playerBottomSheet)
                    .show();

            playArtistTopSongs(bundle.getParcelable(Constants.ARTIST_OBJECT));
        } else if (bundle.containsKey(Constants.MEDIA_BEST_OF) && bundle.getBoolean(Constants.MEDIA_BEST_OF)) {
            playArtistTopSongs(bundle.getParcelable(Constants.ARTIST_OBJECT));
        } else {
            NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
        }
    }

    // Artist radio and Best of both play the artist's top songs, one request and one start per tap
    private void playArtistTopSongs(ArtistID3 artist) {
        if (artist == null || mediaBrowserListenableFuture == null) return;

        LiveDataUtils.observeAnswer(homeViewModel.getArtistTopSongs(artist), getViewLifecycleOwner(), songs -> playFromStart(songs,
                new QueueSource(QueueSource.Type.ARTIST_TOP, artist.getId(), getString(R.string.queue_name_artist_top, artist.getName()))));
    }

    private void playFromStart(List<Child> songs, QueueSource source) {
        if (songs == null) return;

        MusicUtil.ratingFilter(songs);
        if (!songs.isEmpty()) {
            MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, source);
            activity.setBottomSheetInPeek(true);
        }
    }

    @Override
    public void onArtistLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.artistBottomSheetDialog, bundle);
    }

    @Override
    public void onYearClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songListPageFragment, bundle);
    }

    @Override
    public void onShareClick(Bundle bundle) {
        // Plays here: the share's link opens Tempo anyway (MainActivity.openShareLink)
        Share share = bundle.getParcelable(Constants.SHARE_OBJECT);
        if (share == null) return;
        if (share.getEntries() != null && !share.getEntries().isEmpty()) activity.playShare(share);
        else IntentUtil.openUrl(requireContext(), share.getUrl());
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.playlistPageFragment, bundle);
    }

    @Override
    public void onPlaylistLongClick(Bundle bundle) {
        // A smart playlist opens its rules instead (smart playlists spec §2)
        SmartPlaylistActions.onLongPress(this, bundle, () -> {
            Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
            if (playlist != null) PlaylistActions.showMenu(this, playlist, this::refreshPlaylistView);
        });
    }

    @Override
    public void onShareLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.shareBottomSheetDialog, bundle);
    }
}

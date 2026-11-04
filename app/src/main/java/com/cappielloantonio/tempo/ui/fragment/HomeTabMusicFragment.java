package com.cappielloantonio.tempo.ui.fragment;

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
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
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
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.repository.StarredSyncRepository;
import com.cappielloantonio.tempo.service.DownloaderManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.AlbumAdapter;
import com.cappielloantonio.tempo.ui.adapter.AlbumHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.DiscoverSongAdapter;
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.SimilarTrackAdapter;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.YearAdapter;
import com.cappielloantonio.tempo.ui.dialog.HomeRearrangementDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.StarredSync;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.HomeViewModel;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import com.cappielloantonio.tempo.ui.adapter.BindingListAdapter;
import java.util.function.Consumer;
import androidx.annotation.LayoutRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.LifecycleOwner;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@UnstableApi
public class HomeTabMusicFragment extends Fragment {
    private static final String TAG = "HomeFragment";

    private FragmentHomeTabMusicBinding bind;
    private MainActivity activity;
    private HomeViewModel homeViewModel;
    private MainViewModel mainViewModel;


    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private HomeClickRouter clicks;
    // The sections' table, in the order the user arranged them
    private HomeArrangement arrangement;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentHomeTabMusicBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        homeViewModel = new ViewModelProvider(requireActivity()).get(HomeViewModel.class);
        mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);
        clicks = new HomeClickRouter(this, homeViewModel, () -> mediaBrowserListenableFuture);
        arrangement = new HomeArrangement(homeViewModel::getHomeSectorList);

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
    public void onDestroyView() {
        super.onDestroyView();
        handler.removeCallbacksAndMessages(null);
        // The sections hold the views' panels and adapters: nothing of the old view stays reachable
        arrangement.clear();
        bind = null;
    }

    private void init() {
        bind.discoveryTextViewRefreshable.setOnLongClickListener(v -> {
            homeViewModel.refreshDiscoverySongSample(getViewLifecycleOwner());
            return true;
        });

        bind.discoveryTextViewClickable.setOnClickListener(v -> {
            LiveDataUtils.observeAnswer(homeViewModel.getRandomShuffleSample(), getViewLifecycleOwner(), songs -> clicks.playFromStart(songs,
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

    // The paged grids' rows of items
    private static final int GRID_ROWS = 5;

    /**
     * Home's sections, one row each: its id, its panel, and its set-up. Most are a carousel or a paged
     * grid ({@link #carousel}, {@link #pagedGrid}); Discover, Your top songs, Flashback and Pinned
     * playlists set up their own. They replace fourteen init methods and three switches over the ids.
     * The four album carousels share one pool of rows: each has its own AlbumAdapter, but all of the
     * same kind with the same taps (the fragment's), which a shared pool needs (BindingListAdapter.itemAt).
     * (Initial prefetch counts don't apply: Home's lists sit in a scroll view, not in a RecyclerView.)
     */
    private List<HomeSection> sectionTable() {
        LifecycleOwner owner = getViewLifecycleOwner();
        RecyclerView.RecycledViewPool albumRows = new RecyclerView.RecycledViewPool();
        return Arrays.asList(
                new HomeSection(Constants.HOME_SECTOR_DISCOVERY, bind.homeDiscoverSector, this::initDiscoverSongSlideView),
                new HomeSection(Constants.HOME_SECTOR_MADE_FOR_YOU, bind.homeSimilarTracksSector, () -> carousel(
                        Constants.HOME_SECTOR_MADE_FOR_YOU, bind.homeSimilarTracksSector, bind.similarTracksRecyclerView,
                        R.layout.item_home_similar_track, 0, null, new SimilarTrackAdapter(clicks),
                        homeViewModel.getStarredTracksSample(owner), MusicUtil::ratingFilter)),
                new HomeSection(Constants.HOME_SECTOR_RADIO_STATION, bind.homeRadioArtistSector, () -> carousel(
                        Constants.HOME_SECTOR_RADIO_STATION, bind.homeRadioArtistSector, bind.radioArtistRecyclerView,
                        R.layout.item_library_artist, 0, null, new ArtistAdapter(clicks, true, false),
                        homeViewModel.getStarredArtistsSample(owner), null)),
                new HomeSection(Constants.HOME_SECTOR_BEST_OF, bind.homeBestOfArtistSector, () -> carousel(
                        Constants.HOME_SECTOR_BEST_OF, bind.homeBestOfArtistSector, bind.bestOfArtistRecyclerView,
                        R.layout.item_library_artist, 0, null, new ArtistAdapter(clicks, false, true),
                        homeViewModel.getBestOfArtists(owner), null)),
                new HomeSection(Constants.HOME_SECTOR_STARRED_TRACKS, bind.starredTracksSector, () -> {
                    SongHorizontalAdapter adapter = new SongHorizontalAdapter(clicks, true, false, null);
                    return pagedGrid(Constants.HOME_SECTOR_STARRED_TRACKS, bind.starredTracksSector, bind.starredTracksRecyclerView,
                            R.layout.item_horizontal_track, adapter, homeViewModel.getStarredTracks(owner), adapter::setItems);
                }),
                new HomeSection(Constants.HOME_SECTOR_STARRED_ALBUMS, bind.starredAlbumsSector, () -> {
                    AlbumHorizontalAdapter adapter = new AlbumHorizontalAdapter(clicks, false);
                    return pagedGrid(Constants.HOME_SECTOR_STARRED_ALBUMS, bind.starredAlbumsSector, bind.starredAlbumsRecyclerView,
                            R.layout.item_horizontal_album, adapter, homeViewModel.getStarredAlbums(owner), adapter::setItems);
                }),
                new HomeSection(Constants.HOME_SECTOR_STARRED_ARTISTS, bind.starredArtistsSector, () -> {
                    ArtistHorizontalAdapter adapter = new ArtistHorizontalAdapter(clicks);
                    return pagedGrid(Constants.HOME_SECTOR_STARRED_ARTISTS, bind.starredArtistsSector, bind.starredArtistsRecyclerView,
                            R.layout.item_horizontal_artist, adapter, homeViewModel.getStarredArtists(owner), adapter::setItems);
                }),
                new HomeSection(Constants.HOME_SECTOR_MOST_PLAYED, bind.homeMostPlayedAlbumsSector, () -> carousel(
                        Constants.HOME_SECTOR_MOST_PLAYED, bind.homeMostPlayedAlbumsSector, bind.mostPlayedAlbumsRecyclerView,
                        R.layout.item_library_album, 0, albumRows, new AlbumAdapter(clicks),
                        homeViewModel.getMostPlayedAlbums(owner), null)),
                new HomeSection(Constants.HOME_SECTOR_LAST_PLAYED, bind.homeRecentlyPlayedAlbumsSector, () -> carousel(
                        Constants.HOME_SECTOR_LAST_PLAYED, bind.homeRecentlyPlayedAlbumsSector, bind.recentlyPlayedAlbumsRecyclerView,
                        R.layout.item_library_album, 0, albumRows, new AlbumAdapter(clicks),
                        homeViewModel.getRecentlyPlayedAlbumList(owner), null)),
                new HomeSection(Constants.HOME_SECTOR_NEW_RELEASES, bind.homeNewReleasesSector, () -> carousel(
                        Constants.HOME_SECTOR_NEW_RELEASES, bind.homeNewReleasesSector, bind.newReleasesRecyclerView,
                        R.layout.item_library_album, 1, albumRows, new AlbumAdapter(clicks),
                        homeViewModel.getRecentlyReleasedAlbums(owner), null)),
                new HomeSection(Constants.HOME_SECTOR_FLASHBACK, bind.homeFlashbackSector, this::initYearSongView),
                new HomeSection(Constants.HOME_SECTOR_RECENTLY_ADDED, bind.homeRecentlyAddedAlbumsSector, () -> carousel(
                        Constants.HOME_SECTOR_RECENTLY_ADDED, bind.homeRecentlyAddedAlbumsSector, bind.recentlyAddedAlbumsRecyclerView,
                        R.layout.item_library_album, 1, albumRows, new AlbumAdapter(clicks),
                        homeViewModel.getMostRecentlyAddedAlbums(owner), null)),
                new HomeSection(Constants.HOME_SECTOR_TOP_SONGS, bind.homeGridTracksSector, this::initTopSongsView),
                new HomeSection(Constants.HOME_SECTOR_PINNED_PLAYLISTS, bind.pinnedPlaylistsSector, this::initPinnedPlaylistsView)
        );
    }

    @Nullable
    private HomeSection section(String id) {
        return arrangement.section(id);
    }

    /**
     * Each section asks for its content as it is set up, so they are set up in the order the user
     * arranged them: the first on screen asks first. A hidden section sets nothing up.
     */
    private void initSectionsInArrangedOrder() {
        arrangement.setUp(sectionTable(), homeViewModel::checkHomeSectorVisibility);
    }

    /**
     * A carousel: one row of items scrolled sideways, snapped to an item, filled when its content
     * comes (and hidden if there is none). {@code filter} (if any) trims the items first.
     */
    private <T> RecyclerView.Adapter<?> carousel(String id, View panel, RecyclerView list, @LayoutRes int itemLayout, int framedRows,
                                                 @Nullable RecyclerView.RecycledViewPool pool, BindingListAdapter<T, ?> adapter,
                                                 LiveData<List<T>> content, @Nullable Consumer<List<T>> filter) {
        list.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        list.setHasFixedSize(true);
        if (pool != null) list.setRecycledViewPool(pool);
        list.setAdapter(adapter);
        OutlineFrames.frame(panel, list, itemLayout, id, framedRows);
        content.observe(getViewLifecycleOwner(), items -> {
            if (filter != null && items != null) filter.accept(items);
            if (OutlineFrames.show(panel, list, id, items, 1)) adapter.setItems(items);
        });
        new CustomLinearSnapHelper().attachToRecyclerView(list);
        return adapter;
    }

    /**
     * A paged grid: up to {@link #GRID_ROWS} rows paged sideways, with dots, filled when its content
     * comes (and hidden if there is none) by {@code show}.
     */
    private <T> RecyclerView.Adapter<?> pagedGrid(String id, View panel, RecyclerView list, @LayoutRes int itemLayout,
                                                  RecyclerView.Adapter<?> adapter, LiveData<List<T>> content, Consumer<List<T>> show) {
        list.setHasFixedSize(true);
        list.setAdapter(adapter);
        OutlineFrames.frame(panel, list, itemLayout, id, 0);
        content.observe(getViewLifecycleOwner(), items -> {
            if (!OutlineFrames.show(panel, list, id, items, gridRows(items, GRID_ROWS))) return;
            // No items: the section is hidden, and its grid is left as it was (Top songs never set one then)
            if (!items.isEmpty()) setPagedGrid(list, items.size(), GRID_ROWS);
            show.accept(items);
        });
        new PagerSnapHelper().attachToRecyclerView(list);
        addDotsIndicator(list);
        return adapter;
    }

    private RecyclerView.Adapter<?> initDiscoverSongSlideView() {
        bind.discoverSongViewPager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);

        DiscoverSongAdapter adapter = new DiscoverSongAdapter(clicks);
        bind.discoverSongViewPager.setAdapter(adapter);
        bind.discoverSongViewPager.setOffscreenPageLimit(1);
        // The pager's own list holds the pages
        RecyclerView discoverPages = (RecyclerView) bind.discoverSongViewPager.getChildAt(0);
        OutlineFrames.frame(bind.homeDiscoverSector, discoverPages, R.layout.item_home_discover_song, Constants.HOME_SECTOR_DISCOVERY, 1);
        homeViewModel.getDiscoverSongSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), songs -> {
            MusicUtil.ratingFilter(songs);
            if (OutlineFrames.show(bind.homeDiscoverSector, discoverPages, Constants.HOME_SECTOR_DISCOVERY, songs, 1)) adapter.setItems(songs);
        });

        setSlideViewOffset(bind.discoverSongViewPager, 20, 16);
        return adapter;
    }

    // A paged grid whose rows are numbered (a ranking, owner 2026-10-31), its taps playing "Your top songs"
    private RecyclerView.Adapter<?> initTopSongsView() {
        ClickCallback home = clicks;
        SongHorizontalAdapter adapter = new SongHorizontalAdapter(new ClickCallback() {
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
        adapter.setShowRanks(true);
        return pagedGrid(Constants.HOME_SECTOR_TOP_SONGS, bind.homeGridTracksSector, bind.topSongsRecyclerView,
                R.layout.item_horizontal_track, adapter, homeViewModel.getChronologySample(getViewLifecycleOwner()), chronologies -> {
                    if (chronologies.isEmpty()) return;
                    List<Child> topSongs = chronologies.stream().map(played -> (Child) played).collect(Collectors.toList());
                    adapter.setFirstRank(homeViewModel.getTopSongsFirstRank());
                    adapter.setItems(topSongs);
                });
    }

    private RecyclerView.Adapter<?> initYearSongView() {
        bind.yearsRecyclerView.setLayoutManager(new FittedColumnsLayoutManager(requireContext(), 1, 2));
        bind.yearsRecyclerView.setHasFixedSize(true);

        YearAdapter adapter = new YearAdapter(clicks);
        bind.yearsRecyclerView.setAdapter(adapter);
        OutlineFrames.frame(bind.homeFlashbackSector, bind.yearsRecyclerView, R.layout.item_home_year, Constants.HOME_SECTOR_FLASHBACK, 1);
        homeViewModel.getYearList(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), years -> {
            if (OutlineFrames.show(bind.homeFlashbackSector, bind.yearsRecyclerView, Constants.HOME_SECTOR_FLASHBACK, years, 1)) adapter.setItems(years);
        });

        new FittedColumnsLayoutManager.StartSnapHelper().attachToRecyclerView(bind.yearsRecyclerView);
        return adapter;
    }

    private RecyclerView.Adapter<?> initPinnedPlaylistsView() {
        bind.pinnedPlaylistsRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.pinnedPlaylistsRecyclerView.setHasFixedSize(true);

        PlaylistHorizontalAdapter adapter = new PlaylistHorizontalAdapter(clicks);
        bind.pinnedPlaylistsRecyclerView.setAdapter(adapter);
        PlaylistRepository.getPlaylistsChanged().observe(getViewLifecycleOwner(), version -> homeViewModel.onPlaylistsChanged(getViewLifecycleOwner(), version));
        OutlineFrames.frame(bind.pinnedPlaylistsSector, bind.pinnedPlaylistsRecyclerView, R.layout.item_horizontal_playlist, Constants.HOME_SECTOR_PINNED_PLAYLISTS, 0);
        homeViewModel.getPinnedPlaylists(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), playlists -> {
            if (OutlineFrames.show(bind.pinnedPlaylistsSector, bind.pinnedPlaylistsRecyclerView, Constants.HOME_SECTOR_PINNED_PLAYLISTS, playlists, playlists != null ? playlists.size() : 0)) adapter.setItems(playlists);
        });
        return adapter;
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
        if (bind == null) return;
        arrangement.layOut(bind.homeLinearLayoutContainer, Arrays.asList(bind.homeSyncStarredTracks.getRoot(),
                bind.homeSyncStarredAlbums.getRoot(), bind.homeSyncStarredArtists.getRoot()), bind.homeSectorRearrangementButton);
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

    /** Where Home's taps go (the sections' adapters are given it). */
    ClickCallback clicks() {
        return clicks;
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = PlayerConnection.browser(this);
    }
}

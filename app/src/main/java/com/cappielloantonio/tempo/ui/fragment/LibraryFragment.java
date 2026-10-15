package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.os.Handler;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Priority;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentLibraryBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.helper.recyclerview.CustomLinearSnapHelper;
import com.cappielloantonio.tempo.helper.recyclerview.OutlineFrames;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.interfaces.PlaylistCallback;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.AlbumAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistAdapter;
import com.cappielloantonio.tempo.ui.adapter.GenreAdapter;
import com.cappielloantonio.tempo.ui.adapter.MusicFolderAdapter;
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.dialog.PlaylistEditorDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.google.android.material.appbar.MaterialToolbar;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

@UnstableApi
public class LibraryFragment extends Fragment implements ClickCallback {
    private static final String TAG = "LibraryFragment";

    // Keys for the rows each section showed last time (OutlineFrames)
    private static final String SECTION_FOLDERS = "LIBRARY_FOLDERS";
    private static final String SECTION_ALBUMS = "LIBRARY_ALBUMS";
    private static final String SECTION_ARTISTS = "LIBRARY_ARTISTS";
    private static final String SECTION_GENRES = "LIBRARY_GENRES";
    private static final String SECTION_PLAYLISTS = "LIBRARY_PLAYLISTS";

    private FragmentLibraryBinding bind;
    private MainActivity activity;
    private LibraryViewModel libraryViewModel;
    private MainViewModel mainViewModel;

    private MusicFolderAdapter musicFolderAdapter;
    private AlbumAdapter albumAdapter;
    private ArtistAdapter artistAdapter;
    private GenreAdapter genreAdapter;
    private PlaylistHorizontalAdapter playlistHorizontalAdapter;

    private MaterialToolbar materialToolbar;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentLibraryBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        libraryViewModel = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);

        libraryViewModel.clearCacheIfMusicFolderChanged();
        // A prefetch still waiting behind Home's requests is now what this page waits on
        SubsonicHttpClient.promoteBackground();

        init();

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initAppBar();
        initMusicFolderView();
        initAlbumView();
        initArtistView();
        initGenreView();
        initPlaylistView();
        initMusicFolderChangeListener();
    }

    @Override
    public void onStart() {
        super.onStart();
        activity.setBottomNavigationBarVisibility(true);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshPlaylistView();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    // B15: a library chosen from the toolbar refetches this screen's library scoped sections
    private void initMusicFolderChangeListener() {
        mainViewModel.getActiveMusicFolderId().observe(getViewLifecycleOwner(), musicFolderId ->
                libraryViewModel.reloadIfMusicFolderChanged(getViewLifecycleOwner()));
    }

    private void init() {
        bind.albumCatalogueTextViewClickable.setOnClickListener(v -> NavigationUtil.navigate(activity.navController, R.id.action_libraryFragment_to_albumCatalogueFragment));
        bind.artistCatalogueTextViewClickable.setOnClickListener(v -> NavigationUtil.navigate(activity.navController, R.id.action_libraryFragment_to_artistCatalogueFragment));
        bind.genreCatalogueTextViewClickable.setOnClickListener(v -> NavigationUtil.navigate(activity.navController, R.id.action_libraryFragment_to_genreCatalogueFragment));
        bind.playlistCatalogueTextViewClickable.setOnClickListener(v -> {
            Bundle bundle = new Bundle();
            bundle.putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL);
            NavigationUtil.navigate(activity.navController, R.id.action_libraryFragment_to_playlistCatalogueFragment, bundle);
        });

        bind.albumCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshAlbumSample(getViewLifecycleOwner());
            return true;
        });
        bind.artistCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshArtistSample(getViewLifecycleOwner());
            return true;
        });
        bind.genreCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshGenreSample(getViewLifecycleOwner());
            return true;
        });
        bind.playlistCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshPlaylistSample(getViewLifecycleOwner());
            return true;
        });
    }

    private void initAppBar() {
        materialToolbar = bind.getRoot().findViewById(R.id.toolbar);

        activity.setSupportActionBar(materialToolbar);
        Objects.requireNonNull(materialToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    private void initMusicFolderView() {
        if (!Preferences.isMusicDirectorySectionVisible()) {
            bind.libraryMusicFolderSector.setVisibility(View.GONE);
            return;
        }

        bind.musicFolderRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.musicFolderRecyclerView.setHasFixedSize(true);

        musicFolderAdapter = new MusicFolderAdapter(this);
        bind.musicFolderRecyclerView.setAdapter(musicFolderAdapter);
        OutlineFrames.frame(bind.libraryMusicFolderSector, bind.musicFolderRecyclerView, R.layout.item_library_music_folder, SECTION_FOLDERS, 1);
        libraryViewModel.getMusicFolders(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), musicFolders -> {
            if (OutlineFrames.show(bind.libraryMusicFolderSector, bind.musicFolderRecyclerView, SECTION_FOLDERS, musicFolders, musicFolders != null ? musicFolders.size() : 0)) musicFolderAdapter.setItems(musicFolders);
        });
    }

    private void initAlbumView() {
        bind.albumRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.albumRecyclerView.setHasFixedSize(true);

        albumAdapter = new AlbumAdapter(this);
        bind.albumRecyclerView.setAdapter(albumAdapter);
        OutlineFrames.frame(bind.libraryAlbumSector, bind.albumRecyclerView, R.layout.item_library_album, SECTION_ALBUMS, 1);
        libraryViewModel.getAlbumSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), albums -> {
            if (OutlineFrames.show(bind.libraryAlbumSector, bind.albumRecyclerView, SECTION_ALBUMS, albums, 1)) albumAdapter.setItems(albums);
        });

        CustomLinearSnapHelper albumSnapHelper = new CustomLinearSnapHelper();
        albumSnapHelper.attachToRecyclerView(bind.albumRecyclerView);
    }

    private void initArtistView() {
        bind.artistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.artistRecyclerView.setHasFixedSize(true);

        artistAdapter = new ArtistAdapter(this, false, false);
        bind.artistRecyclerView.setAdapter(artistAdapter);
        OutlineFrames.frame(bind.libraryArtistSector, bind.artistRecyclerView, R.layout.item_library_artist, SECTION_ARTISTS, 1);
        libraryViewModel.getArtistSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), artists -> {
            if (OutlineFrames.show(bind.libraryArtistSector, bind.artistRecyclerView, SECTION_ARTISTS, artists, 1)) artistAdapter.setItems(artists);
        });

        CustomLinearSnapHelper artistSnapHelper = new CustomLinearSnapHelper();
        artistSnapHelper.attachToRecyclerView(bind.artistRecyclerView);
    }

    private void initGenreView() {
        bind.genreRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 3, GridLayoutManager.HORIZONTAL, false));
        bind.genreRecyclerView.setHasFixedSize(true);

        genreAdapter = new GenreAdapter(this);
        bind.genreRecyclerView.setAdapter(genreAdapter);

        OutlineFrames.frame(bind.libraryGenresSector, bind.genreRecyclerView, R.layout.item_library_genre, SECTION_GENRES, 3);
        libraryViewModel.getGenreSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), genres -> {
            if (OutlineFrames.show(bind.libraryGenresSector, bind.genreRecyclerView, SECTION_GENRES, genres, genres != null ? Math.min(3, genres.size()) : 0)) genreAdapter.setItems(genres);
        });

        CustomLinearSnapHelper genreSnapHelper = new CustomLinearSnapHelper();
        genreSnapHelper.attachToRecyclerView(bind.genreRecyclerView);
    }

    private void initPlaylistView() {
        bind.playlistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.playlistRecyclerView.setHasFixedSize(true);

        playlistHorizontalAdapter = new PlaylistHorizontalAdapter(this);
        bind.playlistRecyclerView.setAdapter(playlistHorizontalAdapter);
        PlaylistRepository.getPlaylistsChanged().observe(getViewLifecycleOwner(), version -> libraryViewModel.onPlaylistsChanged(getViewLifecycleOwner(), version));
        OutlineFrames.frame(bind.libraryPlaylistSector, bind.playlistRecyclerView, R.layout.item_horizontal_playlist, SECTION_PLAYLISTS, 0);
        libraryViewModel.getPlaylistSample(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), playlists -> {
            if (OutlineFrames.show(bind.libraryPlaylistSector, bind.playlistRecyclerView, SECTION_PLAYLISTS, playlists, playlists != null ? playlists.size() : 0)) playlistHorizontalAdapter.setItems(playlists);
        });
    }

    private void refreshPlaylistView() {
        final Handler handler = new Handler();

        final Runnable runnable = () -> {
            if (getView() != null && bind != null && libraryViewModel != null)
                libraryViewModel.refreshPlaylistSample(getViewLifecycleOwner());
        };

        handler.postDelayed(runnable, 100);
    }

    /**
     * Loads the Library samples and the covers the page shows first, so the first visit draws from
     * memory. Covers load at low priority, behind any image the current page is waiting for.
     */
    public static void prefetch(FragmentActivity activity) {
        LibraryViewModel viewModel = new ViewModelProvider(activity).get(LibraryViewModel.class);
        // Skipped when saving data or offline. Asking for the samples below would send them anyway.
        if (!viewModel.prefetch(activity)) return;

        // The album and artist tiles are 172dp square (item_library_album, item_library_artist).
        int size = Math.round(172 * activity.getResources().getDisplayMetrics().density);

        preloadCovers(activity, viewModel.getAlbumSample(activity), AlbumID3::getCoverArtId, CustomGlideRequest.ResourceType.Album, size);
        preloadCovers(activity, viewModel.getArtistSample(activity), ArtistID3::getCoverArtId, CustomGlideRequest.ResourceType.Artist, size);
    }

    // Enough to fill the first screen of a horizontal list on a phone or tablet.
    private static final int PRELOADED_COVERS = 4;

    private static <T> void preloadCovers(FragmentActivity activity, LiveData<List<T>> sample, Function<T, String> coverArtId, CustomGlideRequest.ResourceType type, int size) {

        // Keeps watching until enough covers are on their way, in case a sample comes up short.
        sample.observe(activity, new Observer<List<T>>() {
            private int preloaded = 0;

            @Override
            public void onChanged(List<T> items) {
                if (items == null) return;

                for (; preloaded < Math.min(items.size(), PRELOADED_COVERS); preloaded++) {
                    CustomGlideRequest.Builder
                            .from(activity, coverArtId.apply(items.get(preloaded)), type)
                            .build()
                            .priority(Priority.LOW)
                            .preload(size, size);
                }

                if (preloaded == PRELOADED_COVERS) sample.removeObserver(this);
            }
        });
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
        NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
    }

    @Override
    public void onArtistLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.artistBottomSheetDialog, bundle);
    }

    @Override
    public void onGenreClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songListPageFragment, bundle);
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.playlistPageFragment, bundle);
    }

    @Override
    public void onPlaylistLongClick(Bundle bundle) {
        PlaylistEditorDialog dialog = new PlaylistEditorDialog(new PlaylistCallback() {
            @Override
            public void onDismiss() {
                refreshPlaylistView();
            }
        });

        dialog.setArguments(bundle);
        dialog.show(activity.getSupportFragmentManager(), null);
    }

    @Override
    public void onMusicFolderClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.indexFragment, bundle);
    }
}

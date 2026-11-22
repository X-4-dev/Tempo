package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.AppContainer;

import android.os.Bundle;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentLibraryBinding;
import com.cappielloantonio.tempo.helper.recyclerview.CustomLinearSnapHelper;
import com.cappielloantonio.tempo.helper.recyclerview.DotsIndicatorDecoration;
import com.cappielloantonio.tempo.helper.recyclerview.FittedColumnsLayoutManager;
import com.cappielloantonio.tempo.helper.recyclerview.OutlineFrames;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.library.db.LibraryCounts;
import com.cappielloantonio.tempo.library.read.ArtistIndex;
import com.cappielloantonio.tempo.model.HomeSector;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.adapter.AlbumAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistAdapter;
import com.cappielloantonio.tempo.ui.adapter.GenreAdapter;
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.ShareHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.SmartPlaylistAdapter;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.smartplaylist.GeneratorStore;
import com.cappielloantonio.tempo.smartplaylist.SmartListItem;
import com.cappielloantonio.tempo.smartplaylist.SmartLists;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.ui.dialog.LibraryRearrangementDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Initials;
import com.cappielloantonio.tempo.util.IntentUtil;
import com.cappielloantonio.tempo.util.MusicFolderUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.util.Pastels;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.LibraryRearrangementViewModel;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.MaterialColors;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@UnstableApi
public class LibraryFragment extends Fragment implements Navigates, SmartPlaylistAdapter.Listener {
    @NonNull
    @Override
    public Fragment navigatingFrom() {
        return this;
    }

    /** Rows the Smart playlists section shows; the rest are behind "See all", as Playlists' sample. */
    private static final int SMART_PLAYLIST_ROWS = 10;

    private static final String TAG = "LibraryFragment";

    // Keys for the rows each section showed last time (OutlineFrames)
    private static final String SECTION_ALBUMS = "LIBRARY_ALBUMS";
    private static final String SECTION_ARTISTS = "LIBRARY_ARTISTS";
    private static final String SECTION_GENRES = "LIBRARY_GENRES";
    private static final String SECTION_PLAYLISTS = "LIBRARY_PLAYLISTS";
    private static final String SECTION_SHARES = "LIBRARY_SHARES";
    // The rows the Shares grid pages through, as on Home
    private static final int SHARE_ROWS = 10;
    // The artist browser card's counts last time, shown until the library answers
    static final String LAST_ARTIST_COUNT = "LIBRARY_ARTIST_COUNT";
    static final String LAST_ALBUM_COUNT = "LIBRARY_ALBUM_COUNT";

    private FragmentLibraryBinding bind;
    private PlayerHost host;
    private LibraryViewModel libraryViewModel;
    private MainViewModel mainViewModel;

    private AlbumAdapter albumAdapter;
    private ArtistAdapter artistAdapter;
    private GenreAdapter genreAdapter;
    private PlaylistHorizontalAdapter playlistHorizontalAdapter;
    private ShareHorizontalAdapter shareHorizontalAdapter;

    private MaterialToolbar materialToolbar;

    private LibraryCounts libraryCounts;
    private List<MusicFolder> musicFolders;

    // The sections as arranged with Reorganize, and those set up so far (each asks for its content)
    private List<HomeSector> arrangement;
    private final Set<String> setUp = new HashSet<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        host = PlayerHost.of(this);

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
        arrangement = LibraryRearrangementViewModel.arrangement(requireActivity().getApplication());
        initShownSections();
        initMusicFolderChangeListener();
        initLibraryReorganizer();

        reorder();
    }

    @Override
    public void onStart() {
        super.onStart();
        host.setBottomNavigationBarVisibility(true);
        host.setBottomSheetVisibility(true);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (setUp.contains(Constants.LIBRARY_SECTOR_BLEND) || setUp.contains(Constants.LIBRARY_SECTOR_ASK)) {
            offerSonic();
            // The list read at sign-in can miss AudioMuse's engines: read it again, once for both (at most once a minute)
            MediaActions.refreshSonicOffers(this::offerSonic);
        }
        if (setUp.contains(Constants.LIBRARY_SECTOR_PLAYLISTS)) refreshPlaylistView();
        // Asks again when the list is older than 30 s: a change made in another app shows on return
        if (setUp.contains(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS)) SmartPlaylistRepository.get().list();
        if (setUp.contains(Constants.LIBRARY_SECTOR_SHARES)) refreshSharesView();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        setUp.clear();
        bind = null;
    }

    // B15: a library chosen from the toolbar refetches this screen's library scoped sections
    private void initMusicFolderChangeListener() {
        mainViewModel.getActiveMusicFolderId().observe(getViewLifecycleOwner(), musicFolderId -> {
            libraryViewModel.reloadIfMusicFolderChanged(usesRandomAlbums());
            // A library chosen with the page open: a hidden section stays unread
            if (setUp.contains(Constants.LIBRARY_SECTOR_GENRES)) libraryViewModel.getGenreSample();
        });
    }

    // The artist card's avatars, and the album and artist rows, come from the random albums
    private boolean usesRandomAlbums() {
        return setUp.contains(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY)
                || setUp.contains(Constants.LIBRARY_SECTOR_ALBUMS)
                || setUp.contains(Constants.LIBRARY_SECTOR_ARTISTS);
    }

    /**
     * Sets up the sections shown, in their arranged order, so the first on screen asks first. A
     * hidden one sets nothing up and asks for nothing; it is set up once it is shown again.
     */
    private void initShownSections() {
        Map<String, Runnable> sections = new HashMap<>();
        sections.put(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, this::initArtistsEntry);
        sections.put(Constants.LIBRARY_SECTOR_BLEND, this::initBlendEntry);
        sections.put(Constants.LIBRARY_SECTOR_ASK, this::initAskEntry);
        sections.put(Constants.LIBRARY_SECTOR_ALBUMS, this::initAlbumView);
        sections.put(Constants.LIBRARY_SECTOR_ARTISTS, this::initArtistView);
        sections.put(Constants.LIBRARY_SECTOR_GENRES, this::initGenreView);
        sections.put(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS, this::initSmartPlaylistView);
        sections.put(Constants.LIBRARY_SECTOR_PLAYLISTS, this::initPlaylistView);
        sections.put(Constants.LIBRARY_SECTOR_SHARES, this::initSharesView);

        for (HomeSector sector : arrangement) {
            Runnable init = sections.get(sector.getId());
            if (init != null && sector.isVisible() && setUp.add(sector.getId())) init.run();
        }
    }

    private void init() {
        bind.albumCatalogueTextViewClickable.setOnClickListener(v -> NavigationUtil.navigate(LibraryFragment.this, R.id.action_libraryFragment_to_albumCatalogueFragment, null));
        bind.artistCatalogueTextViewClickable.setOnClickListener(v -> NavigationUtil.navigate(LibraryFragment.this, R.id.action_libraryFragment_to_artistCatalogueFragment, null));
        bind.genreCatalogueTextViewClickable.setOnClickListener(v -> NavigationUtil.navigate(LibraryFragment.this, R.id.action_libraryFragment_to_genreCatalogueFragment, null));
        bind.playlistCatalogueTextViewClickable.setOnClickListener(v -> {
            Bundle bundle = new Bundle();
            bundle.putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL);
            NavigationUtil.navigate(LibraryFragment.this, R.id.action_libraryFragment_to_playlistCatalogueFragment, bundle);
        });

        bind.albumCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshAlbumSample();
            return true;
        });
        bind.artistCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshArtistSample();
            return true;
        });
        bind.genreCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            // Sound genres' tiles are the families, most songs first: nothing to shuffle (owner 2026-11-22)
            if (com.cappielloantonio.tempo.library.LocalLibrary.soundGenresNow()) return false;
            libraryViewModel.refreshGenreSample();
            return true;
        });
        bind.playlistCatalogueSampleTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshPlaylistSample();
            return true;
        });
        bind.sharesTextViewRefreshable.setOnLongClickListener(view -> {
            libraryViewModel.refreshShares();
            return true;
        });
    }

    private void initAppBar() {
        materialToolbar = bind.getRoot().findViewById(R.id.toolbar);

        PageChrome.tabBar(this, materialToolbar);
    }

    /**
     * The Blend's section (spec 2026-11-09 T5; its own in Reorganize, owner 2026-11-11): a card into the
     * Blend page, shown while AudioMuse's Song Alchemy can be used (offered, online).
     */
    private void initBlendEntry() {
        bind.libraryBlendCard.setOnClickListener(v -> NavigationUtil.navigate(this, R.id.action_libraryFragment_to_blendFragment, null));
        offerBlend();
    }

    private void offerBlend() {
        if (bind == null) return;
        bind.libraryBlendSector.setVisibility(MediaActions.blendAvailable() ? View.VISIBLE : View.GONE);
    }

    /**
     * Ask's section (spec 2026-11-09 T6, plan 5, board 1): a card into the Ask page, under the Blend by
     * default, shown while either of AudioMuse's text engines can be used (offered, online).
     */
    private void initAskEntry() {
        bind.libraryAskCard.setOnClickListener(v -> NavigationUtil.navigate(this, R.id.action_libraryFragment_to_askFragment, null));
        offerAsk();
    }

    private void offerAsk() {
        if (bind == null) return;
        bind.libraryAskSector.setVisibility(MediaActions.askAvailable() ? View.VISIBLE : View.GONE);
    }

    /** The Blend and Ask sections, checked again: each only when it's set up. */
    private void offerSonic() {
        if (setUp.contains(Constants.LIBRARY_SECTOR_BLEND)) offerBlend();
        if (setUp.contains(Constants.LIBRARY_SECTOR_ASK)) offerAsk();
    }

    /**
     * The way into the artist browser (UI refresh §3a), where Music folders was: a filter button,
     * and a card with a few artists, the counts and letter shortcuts. The setting that hid the
     * folders hides it.
     */
    private void initArtistsEntry() {
        if (!Preferences.isMusicDirectorySectionVisible()) {
            bind.libraryMusicFolderSector.setVisibility(View.GONE);
            return;
        }

        bind.libraryArtistsCard.setOnClickListener(v -> openArtists(null, false));

        int target = getResources().getDimensionPixelSize(R.dimen.touch_target);
        int letterColor = MaterialColors.getColor(bind.libraryLettersRow, androidx.appcompat.R.attr.colorPrimary);
        for (String letter : ArtistIndex.LETTERS) {
            TextView view = new TextView(requireContext(), null, 0, R.style.TextCaption);
            view.setText(letter);
            view.setTextColor(letterColor);
            view.setGravity(Gravity.CENTER);
            view.setBackgroundResource(R.drawable.bg_letter_circle);
            view.setLayoutParams(new LinearLayout.LayoutParams(target, target));
            view.setOnClickListener(v -> openArtists(letter, false));
            bind.libraryLettersRow.addView(view);
        }

        // Counting a large library takes a moment: until it answers, the card shows last time's counts,
        // rather than appearing late and pushing the page down
        int lastArtists = Preferences.getSectionRows(LAST_ARTIST_COUNT, 0);
        if (lastArtists > 0) {
            libraryCounts = new LibraryCounts(lastArtists, Preferences.getSectionRows(LAST_ALBUM_COUNT, 0), 0);
            bind.libraryMusicFolderSector.setVisibility(View.VISIBLE);
            showArtistsCaption();
        }

        libraryViewModel.getLibraryCounts().observe(getViewLifecycleOwner(), counts -> {
            if (bind == null) return;
            libraryCounts = counts;
            Preferences.setSectionRows(LAST_ARTIST_COUNT, counts.getArtists());
            Preferences.setSectionRows(LAST_ALBUM_COUNT, counts.getAlbums());
            bind.libraryMusicFolderSector.setVisibility(counts.getArtists() > 0 ? View.VISIBLE : View.GONE);
            showArtistsCaption();
        });
        libraryViewModel.getMusicFolders().observe(getViewLifecycleOwner(), folders -> {
            musicFolders = folders;
            showArtistsCaption();
        });
        libraryViewModel.getArtistSample().observe(getViewLifecycleOwner(), this::showArtistAvatars);
    }

    /**
     * "N artists · M albums", naming the active library when there is a choice of them. Each count
     * keeps its number and word together, so a long line (Greek) wraps at a "·", not inside a count.
     */
    private void showArtistsCaption() {
        if (bind == null || libraryCounts == null) return;

        String caption = unbroken(getResources().getQuantityString(R.plurals.artist_count, libraryCounts.getArtists(), libraryCounts.getArtists()))
                + "\u00A0· " + unbroken(getResources().getQuantityString(R.plurals.album_count, libraryCounts.getAlbums(), libraryCounts.getAlbums()));
        String activeId = Preferences.getActiveMusicFolderId();
        if (musicFolders != null && musicFolders.size() > 1 && activeId != null) {
            String name = MusicFolderUtil.resolveMusicFolderName(musicFolders, activeId);
            if (name != null) caption += "\u00A0· " + name;
        }
        bind.libraryArtistsCaption.setText(caption);
    }

    private static String unbroken(String text) {
        return text.replace(' ', '\u00A0');
    }

    /** Up to three overlapping round photos from the artist sample, pastel initials for those without. */
    private void showArtistAvatars(List<ArtistID3> artists) {
        if (bind == null) return;
        bind.libraryArtistsAvatars.removeAllViews();
        if (artists == null) return;

        int size = getResources().getDimensionPixelSize(R.dimen.library_artist_avatar);
        int step = getResources().getDimensionPixelSize(R.dimen.spacing_xl);
        for (int i = 0; i < Math.min(3, artists.size()); i++) {
            ArtistID3 artist = artists.get(i);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(size, size);
            params.setMarginStart(i * step);

            if (artist.getCoverArtId() != null) {
                ImageView photo = new ImageView(requireContext());
                CustomGlideRequest.Builder.from(requireContext(), artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist).round().build().into(photo);
                bind.libraryArtistsAvatars.addView(photo, params);
            } else {
                TextView initials = new TextView(requireContext(), null, 0, R.style.TextCaption);
                GradientDrawable oval = new GradientDrawable();
                oval.setShape(GradientDrawable.OVAL);
                oval.setColor(Pastels.background(requireContext(), artist.getName()));
                initials.setBackground(oval);
                initials.setTextColor(Pastels.ink(requireContext()));
                initials.setGravity(Gravity.CENTER);
                initials.setText(Initials.of(artist.getName()));
                bind.libraryArtistsAvatars.addView(initials, params);
            }
        }
    }

    private void openArtists(@Nullable String letter, boolean focusFilter) {
        Bundle bundle = new Bundle();
        if (letter != null) bundle.putString(Constants.ARTIST_INDEX_LETTER, letter);
        bundle.putBoolean(Constants.ARTIST_INDEX_FOCUS_FILTER, focusFilter);
        NavigationUtil.navigate(LibraryFragment.this, R.id.action_libraryFragment_to_artistIndexFragment, bundle);
    }

    private void initAlbumView() {
        bind.albumRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.albumRecyclerView.setHasFixedSize(true);

        albumAdapter = new AlbumAdapter(this);
        bind.albumRecyclerView.setAdapter(albumAdapter);
        OutlineFrames.frame(bind.libraryAlbumSector, bind.albumRecyclerView, R.layout.item_library_album, SECTION_ALBUMS, 1);
        libraryViewModel.getAlbumSample().observe(getViewLifecycleOwner(), albums -> {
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
        libraryViewModel.getArtistSample().observe(getViewLifecycleOwner(), artists -> {
            if (OutlineFrames.show(bind.libraryArtistSector, bind.artistRecyclerView, SECTION_ARTISTS, artists, 1)) artistAdapter.setItems(artists);
        });

        CustomLinearSnapHelper artistSnapHelper = new CustomLinearSnapHelper();
        artistSnapHelper.attachToRecyclerView(bind.artistRecyclerView);
    }

    private void initGenreView() {
        bind.genreRecyclerView.setLayoutManager(new FittedColumnsLayoutManager(requireContext(), 3, 2));
        bind.genreRecyclerView.setHasFixedSize(true);

        genreAdapter = new GenreAdapter(this);
        bind.genreRecyclerView.setAdapter(genreAdapter);

        OutlineFrames.frame(bind.libraryGenresSector, bind.genreRecyclerView, R.layout.item_library_genre, SECTION_GENRES, 3);
        libraryViewModel.getGenreSample().observe(getViewLifecycleOwner(), genres -> {
            if (OutlineFrames.show(bind.libraryGenresSector, bind.genreRecyclerView, SECTION_GENRES, genres, genres != null ? Math.min(3, genres.size()) : 0)) genreAdapter.setItems(genres);
        });

        FittedColumnsLayoutManager.StartSnapHelper genreSnapHelper = new FittedColumnsLayoutManager.StartSnapHelper();
        genreSnapHelper.attachToRecyclerView(bind.genreRecyclerView);
    }

    private void initPlaylistView() {
        bind.playlistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.playlistRecyclerView.setHasFixedSize(true);

        playlistHorizontalAdapter = new PlaylistHorizontalAdapter(this);
        bind.playlistRecyclerView.setAdapter(playlistHorizontalAdapter);
        PlaylistRepository.getPlaylistsChanged().observe(getViewLifecycleOwner(), version -> libraryViewModel.onPlaylistsChanged(version));
        OutlineFrames.frame(bind.libraryPlaylistSector, bind.playlistRecyclerView, R.layout.item_horizontal_playlist, SECTION_PLAYLISTS, 0);
        libraryViewModel.getPlaylistSample().observe(getViewLifecycleOwner(), playlists -> {
            if (OutlineFrames.show(bind.libraryPlaylistSector, bind.playlistRecyclerView, SECTION_PLAYLISTS, playlists, playlists != null ? playlists.size() : 0)) playlistHorizontalAdapter.setItems(playlists);
        });
    }

    /** The user's shares, moved from Home (owner, 2026-10-30): a paged grid of up to ten rows, as there. */
    private void initSharesView() {
        bind.sharesRecyclerView.setHasFixedSize(true);

        shareHorizontalAdapter = new ShareHorizontalAdapter(this);
        bind.sharesRecyclerView.setAdapter(shareHorizontalAdapter);
        if (Preferences.isSharingEnabled()) {
            OutlineFrames.frame(bind.librarySharesSector, bind.sharesRecyclerView, R.layout.item_horizontal_share, SECTION_SHARES, 0);
            libraryViewModel.getShares().observe(getViewLifecycleOwner(), shares -> {
                int rows = shares != null ? UIUtil.getSpanCount(shares.size(), SHARE_ROWS) : 0;
                if (!OutlineFrames.show(bind.librarySharesSector, bind.sharesRecyclerView, SECTION_SHARES, shares, rows)) return;

                bind.sharesRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), rows, GridLayoutManager.HORIZONTAL, false));
                shareHorizontalAdapter.setItems(shares);
            });
        }

        new PagerSnapHelper().attachToRecyclerView(bind.sharesRecyclerView);
        bind.sharesRecyclerView.addItemDecoration(DotsIndicatorDecoration.forPages(requireContext()));
    }

    private void refreshSharesView() {
        if (getView() != null && bind != null && Preferences.isSharingEnabled())
            libraryViewModel.refreshSharesOnReturn();
    }

    /** Smart playlists (smart playlists spec §1): the first rows by name, "+" for a new one, "See all". */
    private void initSmartPlaylistView() {
        SmartPlaylistAdapter adapter = new SmartPlaylistAdapter(this);
        bind.smartPlaylistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.smartPlaylistRecyclerView.setAdapter(adapter);
        bind.smartPlaylistAdd.setOnClickListener(v -> NavigationUtil.navigate(this, R.id.smartPlaylistBuilderFragment, null));
        bind.smartPlaylistSeeAll.setOnClickListener(v -> NavigationUtil.navigate(this, R.id.smartPlaylistsFragment, null));

        SmartLists.live(GeneratorStore.get().live(), AppContainer.get().queues().getQueuesLive(), SmartPlaylistRepository.get().list())
                .observe(getViewLifecycleOwner(), shown -> {
                    if (bind == null) return;
                    List<SmartListItem> items = shown.getItems();
                    adapter.setItems(items.subList(0, Math.min(items.size(), SMART_PLAYLIST_ROWS)));
                    Integer message = shown.getServerFailed() ? Integer.valueOf(R.string.smart_section_failed)
                            : items.isEmpty() ? Integer.valueOf(R.string.smart_section_empty) : null;
                    bind.smartPlaylistMessage.setVisibility(message != null ? View.VISIBLE : View.GONE);
                    if (message != null) bind.smartPlaylistMessage.setText(message);
                });
    }

    @Override
    public void onSmartItemClick(SmartListItem item) {
        SmartPlaylistActions.tap(this, item);
    }

    @Override
    public void onSmartItemLongClick(SmartListItem item) {
        SmartPlaylistActions.longPress(this, item);
    }

    @Override
    public void onSmartItemMore(SmartListItem item, View anchor) {
        SmartPlaylistActions.showMenu(this, anchor, item);
    }

    // Unlike Home's, the new arrangement shows as soon as it is saved
    private void initLibraryReorganizer() {
        bind.librarySectorRearrangementButton.setOnClickListener(v ->
                new LibraryRearrangementDialog().show(getChildFragmentManager(), null));
        getChildFragmentManager().setFragmentResultListener(LibraryRearrangementDialog.RESULT, getViewLifecycleOwner(), (key, result) -> {
            arrangement = LibraryRearrangementViewModel.arrangement(requireActivity().getApplication());
            initShownSections();
            reorder();
        });
    }

    /** The sections in the order chosen with Reorganize, those unticked left out, the button last. */
    private void reorder() {
        if (bind == null) return;

        bind.libraryLinearLayoutContainer.removeAllViews();
        for (HomeSector sector : arrangement) {
            if (!sector.isVisible()) continue;

            switch (sector.getId()) {
                case Constants.LIBRARY_SECTOR_ARTISTS_ENTRY:
                    bind.libraryLinearLayoutContainer.addView(bind.libraryMusicFolderSector);
                    break;
                case Constants.LIBRARY_SECTOR_BLEND:
                    bind.libraryLinearLayoutContainer.addView(bind.libraryBlendSector);
                    break;
                case Constants.LIBRARY_SECTOR_ASK:
                    bind.libraryLinearLayoutContainer.addView(bind.libraryAskSector);
                    break;
                case Constants.LIBRARY_SECTOR_ALBUMS:
                    bind.libraryLinearLayoutContainer.addView(bind.libraryAlbumSector);
                    break;
                case Constants.LIBRARY_SECTOR_ARTISTS:
                    bind.libraryLinearLayoutContainer.addView(bind.libraryArtistSector);
                    break;
                case Constants.LIBRARY_SECTOR_GENRES:
                    bind.libraryLinearLayoutContainer.addView(bind.libraryGenresSector);
                    break;
                case Constants.LIBRARY_SECTOR_SMART_PLAYLISTS:
                    bind.libraryLinearLayoutContainer.addView(bind.librarySmartPlaylistSector);
                    break;
                case Constants.LIBRARY_SECTOR_PLAYLISTS:
                    bind.libraryLinearLayoutContainer.addView(bind.libraryPlaylistSector);
                    break;
                case Constants.LIBRARY_SECTOR_SHARES:
                    bind.libraryLinearLayoutContainer.addView(bind.librarySharesSector);
                    break;
            }
        }
        bind.libraryLinearLayoutContainer.addView(bind.librarySectorRearrangementButton);
    }

    // On resume, when the view is there: no 100 ms wait (UI-B8). An edit made here is seen through
    // PlaylistRepository.getPlaylistsChanged.
    private void refreshPlaylistView() {
        if (getView() != null && bind != null && libraryViewModel != null)
            libraryViewModel.refreshPlaylistSample();
    }

    /**
     * Asks for the playlist sample, the page's one server request, so the first visit draws it from
     * memory. The other samples read the local copy when the page opens (owner, 2026-10-17).
     */
    public static void prefetch(FragmentActivity activity) {
        new ViewModelProvider(activity).get(LibraryViewModel.class).prefetch();
    }

    @Override
    public void onShareClick(Bundle bundle) {
        // Plays here: the share's link opens Tempo anyway (MainActivity.openShareLink)
        Share share = bundle.getParcelable(Constants.SHARE_OBJECT);
        if (share == null) return;
        if (share.getEntries() != null && !share.getEntries().isEmpty()) host.playShare(share);
        else IntentUtil.openUrl(requireContext(), share.getUrl());
    }

    @Override
    public void onShareLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.shareBottomSheetDialog, bundle);
    }
}

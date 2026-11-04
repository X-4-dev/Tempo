package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentSearchBinding;
import com.cappielloantonio.tempo.search.ScopeStore;
import com.cappielloantonio.tempo.search.RecentItem;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchScope;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.dialog.GenreMixMenu;
import com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.ui.dialog.PlaylistActions;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.ui.search.FilterPart;
import com.cappielloantonio.tempo.ui.search.SearchRenderer;
import com.cappielloantonio.tempo.ui.search.SearchRowBinders;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Status;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;
import java.util.Objects;

/**
 * The unified search (2026-10-29, boards 2–6): one page for every search in the app. Opened from a
 * tab's search bar it looks everywhere; opened from a page it looks inside that page (a scope chip
 * the user can remove). Words, a kind, filters and an order make a {@link SearchSpec}, run on the
 * local copy as the words are typed.
 */
@UnstableApi
public class SearchFragment extends Fragment implements SearchRowBinders.Actions {
    private FragmentSearchBinding bind;
    private MainActivity activity;
    private SearchViewModel viewModel;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    // The result list, one per view (code health UI-D: the list, its rows, and the plays left the page)
    @Nullable
    private SearchRenderer renderer;
    @Nullable
    private List<SearchType> shownTypes;
    // The text the view model has, so a change made in code isn't sent back as typing
    private boolean settingText = false;

    /** Opens the search from [from]: inside [scope] when given, on [type] when given. */
    public static void open(Fragment from, @Nullable SearchScope scope, @Nullable SearchType type) {
        Bundle args = new Bundle();
        // A long list waits in a file: the arguments are saved state, which Android keeps under 1 MB
        SearchScope slim = ScopeStore.slim(from.requireContext(), scope);
        if (slim != null) args.putSerializable(Constants.SEARCH_SCOPE, slim);
        if (type != null) args.putString(Constants.SEARCH_TYPE, type.name());
        NavigationUtil.navigate(from, R.id.searchFragment, args);
    }

    /** Opens the search on [preset] (a kind and filters), with the filter sheet open when [openFilters]. */
    public static void open(Fragment from, SearchSpec preset, boolean openFilters) {
        Bundle args = new Bundle();
        args.putSerializable(Constants.SEARCH_PRESET, preset);
        args.putBoolean(Constants.SEARCH_OPEN_FILTERS, openFilters);
        NavigationUtil.navigate(from, R.id.searchFragment, args);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        bind = FragmentSearchBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(SearchViewModel.class);

        Bundle args = getArguments() != null ? getArguments() : new Bundle();
        SearchScope scope = (SearchScope) args.getSerializable(Constants.SEARCH_SCOPE);
        String typeName = args.getString(Constants.SEARCH_TYPE);
        SearchSpec preset = (SearchSpec) args.getSerializable(Constants.SEARCH_PRESET);
        boolean fresh = savedInstanceState == null;
        viewModel.start(scope, typeName != null ? SearchType.valueOf(typeName) : null, preset);

        renderer = new SearchRenderer(this, bind.searchResults, viewModel, this, new SearchRowBinders(this, viewModel, this),
                this::openFilters, this::hideKeyboard);
        initBar();
        if (fresh && preset == null) focusInput();
        if (fresh && args.getBoolean(Constants.SEARCH_OPEN_FILTERS)) bind.getRoot().post(this::openFilters);
        return bind.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel.getSpec().observe(getViewLifecycleOwner(), this::showSpec);
        viewModel.getStatus().observe(getViewLifecycleOwner(), status -> render());
        viewModel.getResults().observe(getViewLifecycleOwner(), results -> render());
        viewModel.getRecents().observe(getViewLifecycleOwner(), recents -> renderStartPage());
        viewModel.getTopGenres().observe(getViewLifecycleOwner(), genres -> renderStartPage());
    }

    // Only the start page shows the recents and top genres: results rebuilt for a song just remembered
    // went back to their top
    private void renderStartPage() {
        if (viewModel.getStatus().getValue() == Status.START) render();
    }

    @Override
    public void onStart() {
        super.onStart();
        mediaBrowserListenableFuture = PlayerConnection.browser(this);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // A page opened from the results keeps this one on the back stack: the list lets go of its
        // adapters, so they no longer hold the old list and its views
        if (renderer != null) renderer.release();
        renderer = null;
        bind = null;
        shownTypes = null;
    }

    // ---- The bar and the chips ----

    private void initBar() {
        bind.searchBack.setOnClickListener(v -> {
            hideKeyboard();
            activity.navController.navigateUp();
        });
        bind.searchClear.setOnClickListener(v -> {
            bind.searchInput.setText("");
            focusInput();
        });
        bind.searchScopeChip.setOnCloseIconClickListener(v -> viewModel.clearScope());
        bind.searchFiltersChip.setOnClickListener(v -> openFilters());

        bind.searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                bind.searchClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                if (!settingText) viewModel.setText(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        bind.searchInput.setOnEditorActionListener((v, actionId, event) -> {
            // A hardware Enter calls this for its key down and again for its key up
            if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            viewModel.searchNow(bind.searchInput.getText().toString());
            hideKeyboard();
            return true;
        });
    }

    /** The bar and chips follow the search: its words, scope, kind and filters. */
    private void showSpec(SearchSpec spec) {
        if (bind == null) return;
        if (!spec.getText().equals(bind.searchInput.getText().toString())) {
            settingText = true;
            bind.searchInput.setText(spec.getText());
            bind.searchInput.setSelection(spec.getText().length());
            settingText = false;
        }

        SearchScope scope = spec.getScope();
        bind.searchScopeChip.setVisibility(scope != null ? View.VISIBLE : View.GONE);
        if (scope != null) {
            bind.searchScopeChip.setText(scope.getTitle());
            bind.searchScopeChip.setCloseIconContentDescription(getString(R.string.search_scope_remove, scope.getTitle()));
            bind.searchScopeChip.setChipIconResource(scope.getKind() == SearchScope.Kind.DOWNLOADS ? R.drawable.ic_download : R.drawable.ic_search);
            bind.searchScopeChip.setChipIconVisible(true);
        }
        bind.searchInput.setHint(scope != null && scope.getKind() == SearchScope.Kind.DOWNLOADS ? R.string.search_bar_hint_downloads : R.string.search_bar_hint);

        showTypeChips(spec);
        showFilterChips(spec.getFilters());
    }

    private void showTypeChips(SearchSpec spec) {
        List<SearchType> types = spec.types();
        ChipGroup group = bind.searchTypeChips;
        if (!types.equals(shownTypes)) {
            shownTypes = types;
            group.setOnCheckedStateChangeListener(null);
            group.removeAllViews();
            for (SearchType type : types) {
                Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_search_type, group, false);
                chip.setId(View.generateViewId());
                chip.setTag(type);
                chip.setText(typeLabel(type));
                group.addView(chip);
            }
            // A single kind (inside an album) needs no choice
            group.setVisibility(types.size() > 1 ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            Chip chip = (Chip) group.getChildAt(i);
            if (chip.getTag() == spec.getType() && !chip.isChecked()) chip.setChecked(true);
        }
        group.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.isEmpty()) return;
            Chip checked = g.findViewById(ids.get(0));
            if (checked != null) viewModel.setType((SearchType) checked.getTag());
        });

        int count = spec.getFilters().count();
        bind.searchFiltersChip.setText(count > 0 ? getString(R.string.search_filters_count, count) : getString(R.string.search_filters));
        bind.searchFiltersChip.setChipBackgroundColor(android.content.res.ColorStateList.valueOf(MaterialColors.getColor(bind.searchFiltersChip,
                count > 0 ? com.google.android.material.R.attr.colorSecondaryContainer : com.google.android.material.R.attr.colorSurface)));
    }

    /** One removable chip per filter on (board 4). */
    private void showFilterChips(SearchFilters filters) {
        ChipGroup group = bind.searchActiveFilters;
        group.removeAllViews();
        for (FilterPart part : FilterPart.of(filters)) {
            Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_search_active_filter, group, false);
            String label = part.label(requireContext());
            chip.setText(label);
            chip.setCloseIconContentDescription(getString(R.string.search_filter_remove, label));
            chip.setOnCloseIconClickListener(v -> viewModel.setFilters(part.without(viewModel.current().getFilters())));
            chip.setOnClickListener(v -> openFilters());
            group.addView(chip);
        }
        bind.searchActiveFiltersScroll.setVisibility(filters.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String typeLabel(SearchType type) {
        switch (type) {
            case SONGS:
                return getString(R.string.search_type_songs);
            case ALBUMS:
                return getString(R.string.search_type_albums);
            case ARTISTS:
                return getString(R.string.search_type_artists);
            case PLAYLISTS:
                return getString(R.string.search_type_playlists);
            case GENRES:
                return getString(R.string.search_type_genres);
            default:
                return getString(R.string.search_type_all);
        }
    }

    @Override
    public void openFilters() {
        if (bind == null || getChildFragmentManager().findFragmentByTag(SearchFilterSheet.TAG) != null) return;
        hideKeyboard();
        new SearchFilterSheet().show(getChildFragmentManager(), SearchFilterSheet.TAG);
    }

    // ---- The list ----

    private void render() {
        if (bind == null) return;
        bind.searchProgress.setVisibility(viewModel.getStatus().getValue() == Status.SEARCHING ? View.VISIBLE : View.INVISIBLE);
        if (renderer != null) renderer.render();
    }

    // ---- Plays (the view model's: UI-D) ----

    // The browser while the page has a view: a play whose songs come later starts nothing once it's gone
    @Nullable
    private ListenableFuture<MediaBrowser> browser() {
        return bind != null ? mediaBrowserListenableFuture : null;
    }

    private void showPlayer() {
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void playFound(boolean shuffle) {
        viewModel.playFound(this::browser, shuffle, getString(R.string.search_type_songs), this::showPlayer);
    }

    @Override
    public void playArtist(ArtistID3 artist) {
        viewModel.playArtist(this::browser, artist, this::showPlayer);
    }

    @Override
    public void playAlbum(AlbumID3 album) {
        viewModel.playAlbum(this::browser, album, this::showPlayer);
    }

    @Override
    public void playSong(Child song) {
        viewModel.playSong(this::browser, song, this::showPlayer);
    }

    // ---- Opening things ----

    private static Bundle bundle(String key, android.os.Parcelable value) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(key, value);
        return bundle;
    }

    @Override
    public void openRecent(RecentItem item) {
        switch (item.getKind()) {
            case QUERY:
                viewModel.searchNow(item.getId());
                hideKeyboard();
                break;
            case ARTIST: {
                ArtistID3 artist = new ArtistID3();
                artist.setId(item.getId());
                artist.setName(item.getTitle());
                artist.setCoverArtId(item.getCoverArt());
                onArtistClick(bundle(Constants.ARTIST_OBJECT, artist));
                break;
            }
            case ALBUM: {
                AlbumID3 album = new AlbumID3();
                album.setId(item.getId());
                album.setName(item.getTitle());
                album.setArtist(item.getSubtitle());
                album.setCoverArtId(item.getCoverArt());
                onAlbumClick(bundle(Constants.ALBUM_OBJECT, album));
                break;
            }
            case PLAYLIST: {
                Playlist playlist = new Playlist(item.getId());
                playlist.setName(item.getTitle());
                playlist.setCoverArtId(item.getCoverArt());
                onPlaylistClick(bundle(Constants.PLAYLIST_OBJECT, playlist));
                break;
            }
            case GENRE: {
                Genre genre = new Genre();
                genre.setGenre(item.getId());
                Bundle bundle = bundle(Constants.GENRE_OBJECT, genre);
                bundle.putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE);
                onGenreClick(bundle);
                break;
            }
            case SONG:
                // The song as the local copy has it now
                viewModel.playRecentSong(this::browser, item.getId(), this::showPlayer);
                break;
        }
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
        viewModel.playTapped(this::browser, tracks, bundle.getInt(Constants.ITEM_POSITION), this::showPlayer);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }

    @Override
    public void onAlbumClick(Bundle bundle) {
        AlbumID3 album = bundle.getParcelable(Constants.ALBUM_OBJECT);
        if (album != null && album.getId() != null) {
            viewModel.remember(new RecentItem(RecentItem.Kind.ALBUM, album.getId(), Objects.toString(album.getName(), ""), album.getArtist(), album.getCoverArtId()));
        }
        hideKeyboard();
        NavigationUtil.navigate(this, R.id.albumPageFragment, bundle);
    }

    @Override
    public void onAlbumLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.albumBottomSheetDialog, bundle);
    }

    @Override
    public void onArtistClick(Bundle bundle) {
        ArtistID3 artist = bundle.getParcelable(Constants.ARTIST_OBJECT);
        if (artist != null && artist.getId() != null) {
            viewModel.remember(new RecentItem(RecentItem.Kind.ARTIST, artist.getId(), Objects.toString(artist.getName(), ""), null, artist.getCoverArtId()));
        }
        hideKeyboard();
        NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
    }

    @Override
    public void onArtistLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.artistBottomSheetDialog, bundle);
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
        if (playlist != null) {
            viewModel.remember(new RecentItem(RecentItem.Kind.PLAYLIST, playlist.getId(), Objects.toString(playlist.getName(), ""), null, playlist.getCoverArtId()));
        }
        hideKeyboard();
        bundle.putBoolean("is_offline", false);
        NavigationUtil.navigate(this, R.id.playlistPageFragment, bundle);
    }

    @Override
    public void onPlaylistLongClick(Bundle bundle) {
        hideKeyboard();
        // A smart playlist opens its rules instead (smart playlists spec §2)
        SmartPlaylistActions.onLongPress(this, bundle, () -> {
            Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
            if (playlist != null) PlaylistActions.showMenu(this, playlist);
        });
    }

    @Override
    public void onGenreClick(Bundle bundle) {
        Genre genre = bundle.getParcelable(Constants.GENRE_OBJECT);
        if (genre != null && genre.getGenre() != null) {
            viewModel.remember(new RecentItem(RecentItem.Kind.GENRE, genre.getGenre(), genre.getGenre(), null, null));
        }
        hideKeyboard();
        NavigationUtil.navigate(this, R.id.songListPageFragment, bundle);
    }

    @Override
    public void onGenreLongClick(Bundle bundle) {
        GenreMixMenu.show(this, bundle);
    }

    // ---- Keyboard ----

    private void focusInput() {
        bind.searchInput.requestFocus();
        bind.searchInput.post(() -> {
            if (bind == null) return;
            InputMethodManager keyboard = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            keyboard.showSoftInput(bind.searchInput, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private void hideKeyboard() {
        if (bind == null) return;
        UIUtil.hideKeyboard(bind.searchInput);
        bind.searchInput.clearFocus();
    }
}

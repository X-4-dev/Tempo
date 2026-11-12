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
import androidx.navigation.fragment.NavHostFragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentSearchBinding;
import com.cappielloantonio.tempo.search.ScopeStore;
import com.cappielloantonio.tempo.search.RecentItem;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchMode;
import com.cappielloantonio.tempo.search.SearchScope;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet;
import com.cappielloantonio.tempo.AppContainer;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil;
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
 * local copy as the words are typed. Where the server offers it, the words can instead describe a
 * sound for AudioMuse, searched on submit (By sound, spec 2026-11-09 T4, plan 3).
 */
@UnstableApi
public class SearchFragment extends Fragment implements SearchRowBinders.Actions {
    @NonNull
    @Override
    public Fragment navigatingFrom() {
        return this;
    }

    private FragmentSearchBinding bind;
    private PlayerHost host;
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
        host = PlayerHost.of(this);
        bind = FragmentSearchBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(SearchViewModel.class);

        Bundle args = getArguments() != null ? getArguments() : new Bundle();
        SearchScope scope = (SearchScope) args.getSerializable(Constants.SEARCH_SCOPE);
        String typeName = args.getString(Constants.SEARCH_TYPE);
        SearchSpec preset = (SearchSpec) args.getSerializable(Constants.SEARCH_PRESET);
        // The first opening only: savedInstanceState is null too when the page comes back from the back
        // stack, so the keyboard (and a filter sheet asked for) came back on every Back (v1 review FRAG-5).
        // The view model is gone after process death, the saved state isn't
        boolean first = viewModel.start(scope, typeName != null ? SearchType.valueOf(typeName) : null, preset);
        boolean fresh = first && savedInstanceState == null;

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
        viewModel.getMode().observe(getViewLifecycleOwner(), mode -> showMode());
        // The not-in-library count needs no observer of its own: it is always set just before the answer it goes with
    }

    @Override
    public void onResume() {
        super.onResume();
        offerSound();
        // The list read at sign-in can miss AudioMuse's engines (Navidrome's first poll, an engine back
        // since): read it again, at most once a minute, when the switch would be hidden for want of it
        if (!OpenSubsonicExtensionsUtil.isAudioMuseTextAvailable() && !NetworkUtil.isOffline()) {
            AppContainer.get().system().refreshExtensions(this::offerSound);
        }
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
            NavHostFragment.findNavController(SearchFragment.this).navigateUp();
        });
        bind.searchClear.setOnClickListener(v -> {
            bind.searchInput.setText("");
            focusInput();
        });
        bind.searchScopeChip.setOnCloseIconClickListener(v -> viewModel.clearScope());
        bind.searchFiltersChip.setOnClickListener(v -> openFilters());
        bind.searchMode.addOnButtonCheckedListener((group, id, checked) -> {
            if (checked) viewModel.setMode(id == R.id.search_mode_sound ? SearchMode.SOUND : SearchMode.WORDS);
        });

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
        showHint(spec);

        showTypeChips(spec);
        showFilterChips(spec.getFilters());
        offerSound();
    }

    private void showHint(SearchSpec spec) {
        SearchScope scope = spec.getScope();
        bind.searchInput.setHint(viewModel.isSound() ? R.string.search_bar_hint_sound
                : scope != null && scope.getKind() == SearchScope.Kind.DOWNLOADS ? R.string.search_bar_hint_downloads : R.string.search_bar_hint);
        // Describe's sentence stops where Ask's does; a word search has no limit
        bind.searchInput.setFilters(viewModel.isSound()
                ? new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(com.cappielloantonio.tempo.sonic.SonicRepository.PROMPT_MAX)}
                : new android.text.InputFilter[0]);
    }

    // ---- By sound (plan 3) ----

    /**
     * Shows the Search / Describe switch while AudioMuse can be asked: either text engine advertised
     * (CLAP or the LLM, plan 5: never hidden for the LLM alone), the phone online and the search not
     * inside a page. When it can't, Describe goes back to Search.
     */
    private void offerSound() {
        if (bind == null) return;
        boolean offered = OpenSubsonicExtensionsUtil.isAudioMuseTextAvailable() && !NetworkUtil.isOffline() && viewModel.current().getScope() == null;
        bind.searchMode.setVisibility(offered ? View.VISIBLE : View.GONE);
        if (!offered && viewModel.isSound()) viewModel.setMode(SearchMode.WORDS);
    }

    /** The switch, the hint and the kind chips follow the mode; By sound shows songs only. */
    private void showMode() {
        if (bind == null) return;
        int checked = viewModel.isSound() ? R.id.search_mode_sound : R.id.search_mode_words;
        if (bind.searchMode.getCheckedButtonId() != checked) bind.searchMode.check(checked);
        SearchSpec spec = viewModel.current();
        showHint(spec);
        showTypeChips(spec);
        render();
    }

    @Override
    public void saveFound() {
        List<Child> songs = viewModel.shownSongs();
        if (bind == null || songs.isEmpty()) return;
        // The words are the suggested name (plan 5, board 8)
        PlaylistChooserDialog.open(requireActivity().getSupportFragmentManager(), songs, null, viewModel.shownName());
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
        }
        // A single kind (inside an album) needs no choice; By sound finds songs only
        group.setVisibility(types.size() > 1 && !viewModel.isSound() ? View.VISIBLE : View.GONE);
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

    // The browser while the page has a view: for a play that starts at once
    @Nullable
    private ListenableFuture<MediaBrowser> browser() {
        return bind != null ? mediaBrowserListenableFuture : null;
    }

    private void showPlayer() {
        host.showMiniPlayer();
    }

    // A play whose songs are read first: they can come after the screen turned, so the view model is
    // handed MediaActions.Later's browser and mini player, worked out then, not this page's
    @Nullable
    private MediaActions.Later later() {
        return bind != null ? MediaActions.later(requireActivity()) : null;
    }

    @Override
    public void playFound(boolean shuffle) {
        MediaActions.Later later = later();
        if (later != null) viewModel.playFound(later::browser, shuffle, getString(R.string.search_type_songs), later::showMiniPlayer);
    }

    @Override
    public void playArtist(ArtistID3 artist) {
        MediaActions.Later later = later();
        if (later != null) viewModel.playArtist(later::browser, artist, later::showMiniPlayer);
    }

    @Override
    public void playAlbum(AlbumID3 album) {
        MediaActions.Later later = later();
        if (later != null) viewModel.playAlbum(later::browser, album, later::showMiniPlayer);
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
            case SONG: {
                // The song as the local copy has it now
                MediaActions.Later later = later();
                if (later != null) viewModel.playRecentSong(later::browser, item.getId(), later::showMiniPlayer);
                break;
            }
        }
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
        viewModel.playTapped(this::browser, tracks, bundle.getInt(Constants.ITEM_POSITION), this::showPlayer);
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
    public void onArtistClick(Bundle bundle) {
        ArtistID3 artist = bundle.getParcelable(Constants.ARTIST_OBJECT);
        if (artist != null && artist.getId() != null) {
            viewModel.remember(new RecentItem(RecentItem.Kind.ARTIST, artist.getId(), Objects.toString(artist.getName(), ""), null, artist.getCoverArtId()));
        }
        hideKeyboard();
        NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
    }

    @Override
    public void onPlaylistClick(Bundle bundle) {
        Playlist playlist = bundle.getParcelable(Constants.PLAYLIST_OBJECT);
        if (playlist != null) {
            viewModel.remember(new RecentItem(RecentItem.Kind.PLAYLIST, playlist.getId(), Objects.toString(playlist.getName(), ""), null, playlist.getCoverArtId()));
        }
        hideKeyboard();
        NavigationUtil.navigate(this, R.id.playlistPageFragment, bundle);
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

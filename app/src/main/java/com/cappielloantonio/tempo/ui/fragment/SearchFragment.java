package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentSearchBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.SongRow;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.search.Overview;
import com.cappielloantonio.tempo.search.ScopeStore;
import com.cappielloantonio.tempo.search.RecentItem;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchScope;
import com.cappielloantonio.tempo.search.SearchSort;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.AlbumHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.GenreCatalogueAdapter;
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.SearchRowsAdapter;
import com.cappielloantonio.tempo.ui.adapter.SearchRowsAdapter.Row;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.ui.dialog.GenreMixMenu;
import com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet;
import com.cappielloantonio.tempo.ui.dialog.SearchLabels;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.ui.dialog.PlaylistActions;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Results;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Status;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.RelativeCornerSize;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The unified search (2026-10-29, boards 2–6): one page for every search in the app. Opened from a
 * tab's search bar it looks everywhere; opened from a page it looks inside that page (a scope chip
 * the user can remove). Words, a kind, filters and an order make a {@link SearchSpec}, run on the
 * local copy as the words are typed.
 */
@UnstableApi
public class SearchFragment extends Fragment implements ClickCallback {
    /** Recent items on the start page. */
    private static final int START_RECENTS = 5;

    private FragmentSearchBinding bind;
    private MainActivity activity;
    private SearchViewModel viewModel;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private SongHorizontalAdapter songAdapter;
    private AlbumHorizontalAdapter albumRowAdapter;
    private AlbumHorizontalAdapter albumGridAdapter;
    private ArtistHorizontalAdapter artistAdapter;
    private PlaylistHorizontalAdapter playlistAdapter;
    private GenreCatalogueAdapter genreAdapter;
    private ConcatAdapter concat;

    @Nullable
    private Results shown;
    @Nullable
    private List<SearchType> shownTypes;
    // The state the list shows (null: nothing yet, or cleared for a search under way)
    @Nullable
    private Status rendered;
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

        initLists();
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
        viewModel.getRecents().observe(getViewLifecycleOwner(), recents -> render());
        viewModel.getTopGenres().observe(getViewLifecycleOwner(), genres -> render());
    }

    @Override
    public void onStart() {
        super.onStart();
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    @Override
    public void onStop() {
        MediaManager.release(mediaBrowserListenableFuture);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // The adapters outlive the view (a page opened from the results keeps this one on the back
        // stack): detached, they no longer hold the old list and its views
        if (bind != null) bind.searchResults.setAdapter(null);
        releaseParts();
        bind = null;
        shown = null;
        shownTypes = null;
        rendered = null;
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

    private void openFilters() {
        if (bind == null || getChildFragmentManager().findFragmentByTag(SearchFilterSheet.TAG) != null) return;
        hideKeyboard();
        new SearchFilterSheet().show(getChildFragmentManager(), SearchFilterSheet.TAG);
    }

    // ---- The list ----

    private void initLists() {
        songAdapter = new SongHorizontalAdapter(this, true, false, null);
        albumRowAdapter = new AlbumHorizontalAdapter(this, false);
        albumGridAdapter = new AlbumHorizontalAdapter(this, false, true);
        artistAdapter = new ArtistHorizontalAdapter(this);
        playlistAdapter = new PlaylistHorizontalAdapter(this);
        genreAdapter = new GenreCatalogueAdapter(this);

        GridLayoutManager layout = new GridLayoutManager(requireContext(), 2);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                if (concat == null || position >= concat.getItemCount()) return 2;
                RecyclerView.Adapter<?> adapter = concat.getWrappedAdapterAndPosition(position).first;
                return adapter == albumGridAdapter || adapter == genreAdapter ? 1 : 2;
            }
        });
        bind.searchResults.setLayoutManager(layout);
        // Each section (a header and its rows, or one kind's rows under its summary) on a panel, as
        // Home's sections; the top result and the hint and widen cards are panels of their own
        // (panel consistency, 2026-10-29)
        bind.searchResults.addItemDecoration(new PanelDecoration(requireContext(),
                getResources().getDimensionPixelSize(R.dimen.spacing_sm), getResources().getDimensionPixelSize(R.dimen.spacing_md),
                getResources().getDimensionPixelSize(R.dimen.spacing_lg)) {
            @Override
            protected int[] panels(@NonNull RecyclerView parent) {
                int count = concat != null ? concat.getItemCount() : 0;
                int[] panels = new int[count];
                int panel = -1;
                int current = -1;
                for (int i = 0; i < count; i++) {
                    android.util.Pair<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>, Integer> at = concat.getWrappedAdapterAndPosition(i);
                    int row = at.first instanceof SearchRowsAdapter ? at.first.getItemViewType(at.second) : 0;
                    if (row == R.layout.item_search_header) {
                        current = ++panel;
                    } else if (row == R.layout.item_search_top_result || row == R.layout.item_search_summary
                            || row == R.layout.item_search_status || row == R.layout.item_search_widen) {
                        current = -1;
                    } else if (current < 0) {
                        current = ++panel;
                    }
                    panels[i] = current;
                }
                return panels;
            }
        });
        bind.searchResults.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard();
            }

            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy > 0 && layout.findLastVisibleItemPosition() >= layout.getItemCount() - 12) viewModel.loadMore();
            }
        });
    }

    /** Builds the list for where the search stands. */
    private void render() {
        if (bind == null) return;
        Status status = viewModel.getStatus().getValue();
        Results results = viewModel.getResults().getValue();
        SearchSpec spec = viewModel.current();
        bind.searchProgress.setVisibility(status == Status.SEARCHING ? View.VISIBLE : View.INVISIBLE);
        if (status == null) return;
        if (status == Status.SEARCHING) {
            // Results or the start page stay until the answer replaces them; a hint or "no results"
            // would say something about words no longer in the box
            if (rendered != Status.RESULTS && rendered != Status.START && rendered != null) {
                showParts(new ArrayList<>());
                rendered = null;
            }
            return;
        }
        rendered = status;

        // A further page of the same list: only the rows change, so the scroll position stays
        if (status == Status.RESULTS && results != null && shown != null && results.overview == null && shown.overview == null
                && results.spec.equals(shown.spec) && results.items.size() > shown.items.size()) {
            shown = results;
            setKindItems(results);
            return;
        }
        shown = status == Status.RESULTS ? results : null;

        List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts = new ArrayList<>();
        switch (status) {
            case START:
                startPage(parts);
                break;
            case HINT:
                parts.add(SearchRowsAdapter.of(statusRow(getString(R.string.search_hint_songs), getString(R.string.search_filters), this::openFilters)));
                break;
            case NOT_SYNCED:
                parts.add(SearchRowsAdapter.of(statusRow(getString(R.string.search_not_synced), null, null)));
                break;
            case FAILED:
                parts.add(SearchRowsAdapter.of(statusRow(getString(R.string.search_status_failed), null, null)));
                break;
            case NO_RESULTS:
                noResults(parts, spec);
                break;
            case RESULTS:
                if (results != null && results.overview != null) overview(parts, results.overview);
                else if (results != null) kindList(parts, results);
                widen(parts, spec);
                break;
        }
        showParts(parts);
    }

    /**
     * Shows [parts] in a new ConcatAdapter. The old one lets go of its parts first: a ConcatAdapter
     * observes its parts until they are removed, and the result adapters live as long as the page, so
     * every search would otherwise leave one more observer (and ConcatAdapter) on each of them.
     */
    private void showParts(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts) {
        ConcatAdapter old = concat;
        concat = new ConcatAdapter(parts);
        bind.searchResults.setAdapter(concat);
        // Once off the list, so its removals redraw nothing
        release(old);
    }

    private void releaseParts() {
        release(concat);
        concat = null;
    }

    private static void release(@Nullable ConcatAdapter adapter) {
        if (adapter == null) return;
        for (RecyclerView.Adapter<? extends RecyclerView.ViewHolder> part : new ArrayList<>(adapter.getAdapters())) adapter.removeAdapter(part);
    }

    private void startPage(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts) {
        List<RecentItem> recents = viewModel.getRecents().getValue();
        List<Row> rows = new ArrayList<>();
        if (recents != null && !recents.isEmpty()) {
            rows.add(header(getString(R.string.search_recent), getString(R.string.search_recent_clear), viewModel::forgetAll));
            // The newest few, so Browse stays on the first screen
            for (RecentItem item : recents.subList(0, Math.min(START_RECENTS, recents.size()))) rows.add(new Row(R.layout.item_search_recent, view -> bindRecent(view, item)));
        }
        rows.add(header(getString(R.string.search_browse), null, null));
        rows.add(new Row(R.layout.item_search_browse, this::bindBrowse));
        parts.add(new SearchRowsAdapter(rows));
    }

    private void noResults(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts, SearchSpec spec) {
        String words = spec.getText().trim();
        if (!spec.getFilters().isEmpty()) {
            parts.add(SearchRowsAdapter.of(statusRow(getString(R.string.search_no_results_filtered), getString(R.string.search_clear_filters),
                    () -> viewModel.setFilters(new SearchFilters()))));
        } else {
            parts.add(SearchRowsAdapter.of(statusRow(words.isEmpty() ? getString(R.string.search_no_results_filtered)
                    : getString(R.string.search_status_no_results, words), null, null)));
        }
        widen(parts, spec);
    }

    /** "All" (board 3): the top result, then each kind found with its See all. */
    private void overview(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts, Overview overview) {
        if (overview.top != null) parts.add(SearchRowsAdapter.of(new Row(R.layout.item_search_top_result, view -> bindTop(view, overview.top))));
        if (overview.artists.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(sectionHeader(R.string.search_title_artist, overview.artists.getTotal(), overview.artists.getItems().size(), SearchType.ARTISTS)));
            artistAdapter.setItems(overview.artists.getItems());
            parts.add(artistAdapter);
        }
        if (overview.albums.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(sectionHeader(R.string.search_title_album, overview.albums.getTotal(), overview.albums.getItems().size(), SearchType.ALBUMS)));
            albumRowAdapter.setItems(overview.albums.getItems());
            parts.add(albumRowAdapter);
        }
        if (overview.songs.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(sectionHeader(R.string.search_title_song, overview.songs.getTotal(), overview.songs.getItems().size(), SearchType.SONGS)));
            songAdapter.setItems(overview.songs.getItems());
            parts.add(songAdapter);
        }
        if (overview.playlists.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(sectionHeader(R.string.search_title_playlist, overview.playlists.getTotal(), overview.playlists.getItems().size(), SearchType.PLAYLISTS)));
            playlistAdapter.setItems(overview.playlists.getItems());
            parts.add(playlistAdapter);
        }
        if (overview.genres.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(sectionHeader(R.string.search_title_genre, overview.genres.getTotal(), overview.genres.getItems().size(), SearchType.GENRES)));
            genreAdapter.setItems(overview.genres.getItems());
            parts.add(genreAdapter);
        }
    }

    /** One kind (board 4): how many and in what order, Shuffle and Play all for songs, then the rows. */
    private void kindList(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts, Results results) {
        parts.add(SearchRowsAdapter.of(new Row(R.layout.item_search_summary, view -> bindSummary(view, results))));
        setKindItems(results);
        parts.add(kindAdapter(results.spec.getType()));
    }

    private RecyclerView.Adapter<? extends RecyclerView.ViewHolder> kindAdapter(SearchType type) {
        switch (type) {
            case SONGS:
                return songAdapter;
            case ALBUMS:
                return albumGridAdapter;
            case ARTISTS:
                return artistAdapter;
            case PLAYLISTS:
                return playlistAdapter;
            default:
                return genreAdapter;
        }
    }

    @SuppressWarnings("unchecked")
    private void setKindItems(Results results) {
        List<?> items = results.items;
        switch (results.spec.getType()) {
            case SONGS:
                songAdapter.setItems((List<Child>) items);
                break;
            case ALBUMS:
                albumGridAdapter.setItems((List<AlbumID3>) items);
                break;
            case ARTISTS:
                artistAdapter.setItems((List<ArtistID3>) items);
                break;
            case PLAYLISTS:
                playlistAdapter.setItems((List<Playlist>) items);
                break;
            case GENRES:
                genreAdapter.setItems((List<Genre>) items);
                break;
            default:
                break;
        }
    }

    /** Inside a page: the same words in the whole library (board 6). */
    private void widen(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts, SearchSpec spec) {
        if (spec.getScope() == null) return;
        String words = spec.getText().trim();
        parts.add(SearchRowsAdapter.of(new Row(R.layout.item_search_widen, view -> {
            ((TextView) view.findViewById(R.id.search_widen_text)).setText(words.isEmpty()
                    ? getString(R.string.search_widen_no_words) : getString(R.string.search_widen, words));
            view.setOnClickListener(v -> viewModel.clearScope());
        })));
    }

    // ---- Rows ----

    private Row header(String title, @Nullable String action, @Nullable Runnable onAction) {
        return new Row(R.layout.item_search_header, view -> {
            ((TextView) view.findViewById(R.id.search_header_title)).setText(title);
            MaterialButton button = view.findViewById(R.id.search_header_action);
            button.setVisibility(action != null ? View.VISIBLE : View.GONE);
            button.setText(action);
            button.setOnClickListener(v -> {
                if (onAction != null) onAction.run();
            });
        });
    }

    private Row sectionHeader(int title, int total, int shownCount, SearchType type) {
        return header(getString(title), total > shownCount ? getString(R.string.search_see_all) : null, () -> viewModel.setType(type));
    }

    private Row statusRow(String text, @Nullable String action, @Nullable Runnable onAction) {
        return new Row(R.layout.item_search_status, view -> {
            ((TextView) view.findViewById(R.id.search_status_text)).setText(text);
            MaterialButton button = view.findViewById(R.id.search_status_action);
            button.setVisibility(action != null ? View.VISIBLE : View.GONE);
            button.setText(action);
            button.setOnClickListener(v -> {
                if (onAction != null) onAction.run();
            });
        });
    }

    private void bindSummary(View view, Results results) {
        SearchSpec spec = results.spec;
        MaterialButton sort = view.findViewById(R.id.search_summary_sort);
        sort.setText(getString(R.string.search_summary, countLabel(spec.getType(), results.total), sortLabel(spec.effectiveSort())));
        boolean sortable = spec.getType() == SearchType.SONGS || spec.getType() == SearchType.ALBUMS || spec.getType() == SearchType.ARTISTS;
        sort.setEnabled(sortable);
        sort.setIconResource(sortable ? R.drawable.ic_arrow_down : 0);
        sort.setOnClickListener(v -> showSortMenu(v, spec));

        boolean songs = spec.getType() == SearchType.SONGS && results.total > 0;
        View shuffle = view.findViewById(R.id.search_summary_shuffle);
        View play = view.findViewById(R.id.search_summary_play);
        shuffle.setVisibility(songs ? View.VISIBLE : View.GONE);
        play.setVisibility(songs ? View.VISIBLE : View.GONE);
        shuffle.setOnClickListener(v -> playFound(true));
        play.setOnClickListener(v -> playFound(false));
    }

    private void showSortMenu(View anchor, SearchSpec spec) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        List<SearchSort> sorts = spec.sorts();
        for (int i = 0; i < sorts.size(); i++) menu.getMenu().add(Menu.NONE, i, Menu.NONE, sortLabel(sorts.get(i)));
        menu.setOnMenuItemClickListener(item -> {
            viewModel.setSort(sorts.get(item.getItemId()));
            return true;
        });
        menu.show();
    }

    private void playFound(boolean shuffle) {
        SearchSpec spec = viewModel.current();
        viewModel.songsToPlay(songs -> {
            if (songs.isEmpty()) return;
            List<Child> queue = new ArrayList<>(songs);
            if (shuffle) Collections.shuffle(queue);
            String name = !spec.getText().trim().isEmpty() ? spec.getText().trim()
                    : spec.getScope() != null ? spec.getScope().getTitle() : getString(R.string.search_type_songs);
            MediaManager.startQueue(mediaBrowserListenableFuture, queue, 0, new QueueSource(QueueSource.Type.SONG_LIST, null, name));
            activity.setBottomSheetInPeek(true);
        });
    }

    private void bindTop(View view, Object top) {
        ShapeableImageView cover = view.findViewById(R.id.search_top_cover);
        TextView title = view.findViewById(R.id.search_top_title);
        TextView subtitle = view.findViewById(R.id.search_top_subtitle);
        MaterialButton play = view.findViewById(R.id.search_top_play);
        play.setVisibility(View.VISIBLE);
        if (top instanceof ArtistID3) {
            ArtistID3 artist = (ArtistID3) top;
            shape(cover, true);
            load(cover, artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist);
            title.setText(artist.getName());
            subtitle.setText(artist.getAlbumCount() > 0 ? getString(R.string.search_summary, getString(R.string.search_recent_artist),
                    getResources().getQuantityString(R.plurals.search_count_albums, artist.getAlbumCount(), artist.getAlbumCount())) : getString(R.string.search_recent_artist));
            view.setOnClickListener(v -> onArtistClick(bundle(Constants.ARTIST_OBJECT, artist)));
            play.setContentDescription(getString(R.string.search_top_play, artist.getName()));
            play.setOnClickListener(v -> playScope(SearchScope.artist(Objects.toString(artist.getName(), ""), artist.getId()), true));
        } else if (top instanceof AlbumID3) {
            AlbumID3 album = (AlbumID3) top;
            shape(cover, false);
            load(cover, album.getCoverArtId(), CustomGlideRequest.ResourceType.Album);
            title.setText(album.getName());
            subtitle.setText(getString(R.string.search_recent_album, Objects.toString(album.getArtist(), "")));
            view.setOnClickListener(v -> onAlbumClick(bundle(Constants.ALBUM_OBJECT, album)));
            play.setContentDescription(getString(R.string.search_top_play, album.getName()));
            play.setOnClickListener(v -> playAlbum(album));
        } else if (top instanceof Playlist) {
            Playlist playlist = (Playlist) top;
            shape(cover, false);
            load(cover, playlist.getCoverArtId(), CustomGlideRequest.ResourceType.Playlist);
            title.setText(playlist.getName());
            subtitle.setText(getResources().getQuantityString(R.plurals.search_count_songs, playlist.getSongCount(), playlist.getSongCount()));
            view.setOnClickListener(v -> onPlaylistClick(bundle(Constants.PLAYLIST_OBJECT, playlist)));
            // A playlist plays from its own page, which knows its order and which songs it can play
            play.setVisibility(View.GONE);
        } else if (top instanceof Child) {
            Child song = (Child) top;
            shape(cover, false);
            load(cover, song.getCoverArtId(), CustomGlideRequest.ResourceType.Song);
            title.setText(song.getTitle());
            subtitle.setText(getString(R.string.search_recent_song, Objects.toString(song.getArtist(), "")));
            view.setOnClickListener(v -> playSong(song));
            play.setContentDescription(getString(R.string.search_top_play, song.getTitle()));
            play.setOnClickListener(v -> playSong(song));
        }
    }

    private void bindRecent(View view, RecentItem item) {
        ShapeableImageView cover = view.findViewById(R.id.search_recent_cover);
        TextView title = view.findViewById(R.id.search_recent_title);
        TextView subtitle = view.findViewById(R.id.search_recent_subtitle);
        ImageButton remove = view.findViewById(R.id.search_recent_remove);
        title.setText(item.getTitle());
        cover.setImageDrawable(null);
        cover.setPadding(0, 0, 0, 0);

        switch (item.getKind()) {
            case QUERY:
                shape(cover, true);
                icon(cover, R.drawable.ic_history);
                subtitle.setText(R.string.search_recent_search);
                break;
            case ARTIST:
                shape(cover, true);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Artist);
                subtitle.setText(R.string.search_recent_artist);
                break;
            case ALBUM:
                shape(cover, false);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Album);
                subtitle.setText(getString(R.string.search_recent_album, Objects.toString(item.getSubtitle(), "")));
                break;
            case SONG:
                shape(cover, false);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Song);
                subtitle.setText(getString(R.string.search_recent_song, Objects.toString(item.getSubtitle(), "")));
                break;
            case PLAYLIST:
                shape(cover, false);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Playlist);
                subtitle.setText(R.string.search_recent_playlist);
                break;
            case GENRE:
                shape(cover, false);
                icon(cover, R.drawable.ic_filter_list);
                subtitle.setText(R.string.search_recent_genre);
                break;
        }
        remove.setContentDescription(getString(R.string.search_recent_remove, item.getTitle()));
        remove.setOnClickListener(v -> viewModel.forget(item));
        view.setOnClickListener(v -> openRecent(item));
    }

    private void bindBrowse(View view) {
        view.findViewById(R.id.search_browse_starred).setOnClickListener(v ->
                viewModel.apply(new SearchSpec("", SearchType.SONGS, new SearchFilters(true, false, false, false, Collections.emptySet(), null, null, Collections.emptySet()), SearchSort.BEST_MATCH, null)));
        view.findViewById(R.id.search_browse_downloaded).setOnClickListener(v ->
                viewModel.apply(new SearchSpec("", SearchType.SONGS, new SearchFilters(false, true, false, false, Collections.emptySet(), null, null, Collections.emptySet()), SearchSort.BEST_MATCH, null)));
        view.findViewById(R.id.search_browse_added).setOnClickListener(v ->
                viewModel.apply(new SearchSpec("", SearchType.ALBUMS, new SearchFilters(), SearchSort.RECENTLY_ADDED, null)));
        view.findViewById(R.id.search_browse_years).setOnClickListener(v -> openFilters());

        ChipGroup genres = view.findViewById(R.id.search_browse_genres);
        genres.removeAllViews();
        List<String> top = viewModel.getTopGenres().getValue();
        if (top != null) {
            for (String genre : top) {
                Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_search_type, genres, false);
                chip.setCheckable(false);
                chip.setText(genre);
                chip.setOnClickListener(v -> viewModel.apply(new SearchSpec("", SearchType.SONGS,
                        new SearchFilters(false, false, false, false, Collections.singleton(genre), null, null, Collections.emptySet()), SearchSort.BEST_MATCH, null)));
                genres.addView(chip);
            }
        }
        Chip all = (Chip) getLayoutInflater().inflate(R.layout.chip_search_type, genres, false);
        all.setCheckable(false);
        all.setText(R.string.search_browse_all_genres);
        all.setOnClickListener(v -> viewModel.setType(SearchType.GENRES));
        genres.addView(all);
    }

    // The cover's shape (round for artists and searches), its empty background drawn in the same shape
    private void shape(ShapeableImageView view, boolean round) {
        float corner = getResources().getDimension(R.dimen.spacing_sm);
        ShapeAppearanceModel model = round
                ? ShapeAppearanceModel.builder().setAllCornerSizes(new RelativeCornerSize(0.5f)).build()
                : ShapeAppearanceModel.builder().setAllCorners(com.google.android.material.shape.CornerFamily.ROUNDED, corner).build();
        view.setShapeAppearanceModel(model);
        MaterialShapeDrawable background = new MaterialShapeDrawable(model);
        background.setFillColor(android.content.res.ColorStateList.valueOf(MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurfaceContainerHigh)));
        view.setBackground(background);
    }

    private void load(ShapeableImageView view, @Nullable String coverArt, CustomGlideRequest.ResourceType type) {
        CustomGlideRequest.Builder.from(requireContext(), coverArt, type).build().into(view);
    }

    private void icon(ShapeableImageView view, int drawable) {
        int pad = getResources().getDimensionPixelSize(R.dimen.spacing_md);
        view.setPadding(pad, pad, pad, pad);
        view.setImageResource(drawable);
        view.setImageTintList(android.content.res.ColorStateList.valueOf(MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant)));
    }

    private String countLabel(SearchType type, int total) {
        switch (type) {
            case ALBUMS:
                return getResources().getQuantityString(R.plurals.search_count_albums, total, total);
            case ARTISTS:
                return getResources().getQuantityString(R.plurals.search_count_artists, total, total);
            case PLAYLISTS:
                return getResources().getQuantityString(R.plurals.search_count_playlists, total, total);
            case GENRES:
                return getResources().getQuantityString(R.plurals.search_count_genres, total, total);
            default:
                return getResources().getQuantityString(R.plurals.search_count_songs, total, total);
        }
    }

    private String sortLabel(SearchSort sort) {
        return getString(SearchLabels.sort(sort));
    }

    private static Bundle bundle(String key, android.os.Parcelable value) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(key, value);
        return bundle;
    }

    // ---- Opening things ----

    private void openRecent(RecentItem item) {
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
                LocalLibrary.get().read(() -> {
                    List<SongRow> rows = LocalLibrary.get().database() != null
                            ? LocalLibrary.get().database().browseDao().songsByIds(Collections.singletonList(item.getId())) : Collections.emptyList();
                    return rows.isEmpty() ? null : LocalMapping.song(rows.get(0));
                }, song -> {
                    if (song != null && bind != null) playSong(song);
                }, () -> { });
                break;
        }
    }

    private void playSong(Child song) {
        viewModel.remember(new RecentItem(RecentItem.Kind.SONG, song.getId(), Objects.toString(song.getTitle(), ""), song.getArtist(), song.getCoverArtId()));
        MediaManager.startQueue(mediaBrowserListenableFuture, song, QueueSource.tappedSong(song));
        activity.setBottomSheetInPeek(true);
    }

    private void playAlbum(AlbumID3 album) {
        LocalLibrary.get().read(() -> {
            List<Child> songs = new ArrayList<>();
            if (LocalLibrary.get().database() == null) return songs;
            for (SongRow row : LocalLibrary.get().database().browseDao().songsOfAlbums(Collections.singletonList(album.getId()))) songs.add(LocalMapping.song(row));
            return songs;
        }, songs -> {
            if (songs.isEmpty() || bind == null) return;
            MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, new QueueSource(QueueSource.Type.ALBUM, album.getId(), Objects.toString(album.getName(), "")));
            activity.setBottomSheetInPeek(true);
        }, () -> { });
    }

    /** An artist's songs (as many as Play all queues), shuffled. */
    private void playScope(SearchScope scope, boolean shuffle) {
        viewModel.songsToPlay(new SearchSpec("", SearchType.SONGS, new SearchFilters(), SearchSort.MOST_PLAYED, scope), found -> {
            if (found.isEmpty() || bind == null) return;
            List<Child> queue = new ArrayList<>(found);
            if (shuffle) Collections.shuffle(queue);
            MediaManager.startQueue(mediaBrowserListenableFuture, queue, 0, new QueueSource(QueueSource.Type.ARTIST_SHUFFLE, scope.getIds().get(0), scope.getTitle()));
            activity.setBottomSheetInPeek(true);
        });
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
        int position = bundle.getInt(Constants.ITEM_POSITION);
        if (tracks == null || position >= tracks.size()) return;
        Child song = tracks.get(position);
        viewModel.remember(new RecentItem(RecentItem.Kind.SONG, song.getId(), Objects.toString(song.getTitle(), ""), song.getArtist(), song.getCoverArtId()));
        MediaManager.startQueue(mediaBrowserListenableFuture, tracks, position, QueueSource.tappedSong(song));
        activity.setBottomSheetInPeek(true);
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
            if (playlist != null) PlaylistActions.showMenu(this, playlist, () -> { });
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
        InputMethodManager keyboard = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        keyboard.hideSoftInputFromWindow(bind.searchInput.getWindowToken(), 0);
        bind.searchInput.clearFocus();
    }

    /** One filter that is on, as its chip shows it and as the filters without it. */
    public static final class FilterPart {
        private final int kind;
        private final String value;

        private static final int STARRED = 0, DOWNLOADED = 1, RATED = 2, NEVER_PLAYED = 3, GENRE = 4, YEARS = 5, RELEASE = 6;
        // The year range's ends, for its chip
        private Integer yearFrom, yearTo;

        private FilterPart(int kind, String value) {
            this.kind = kind;
            this.value = value;
        }

        public static List<FilterPart> of(SearchFilters filters) {
            List<FilterPart> parts = new ArrayList<>();
            if (filters.getStarred()) parts.add(new FilterPart(STARRED, ""));
            if (filters.getDownloaded()) parts.add(new FilterPart(DOWNLOADED, ""));
            if (filters.getRatedFourPlus()) parts.add(new FilterPart(RATED, ""));
            if (filters.getNeverPlayed()) parts.add(new FilterPart(NEVER_PLAYED, ""));
            List<String> genres = new ArrayList<>(filters.getGenres());
            Collections.sort(genres, String.CASE_INSENSITIVE_ORDER);
            for (String genre : genres) parts.add(new FilterPart(GENRE, genre));
            if (filters.hasYears()) {
                FilterPart years = new FilterPart(YEARS, "");
                years.yearFrom = filters.getYearFrom();
                years.yearTo = filters.getYearTo();
                parts.add(years);
            }
            List<String> types = new ArrayList<>(filters.getReleaseTypes());
            Collections.sort(types);
            for (String type : types) parts.add(new FilterPart(RELEASE, type));
            return parts;
        }

        public String label(Context context) {
            switch (kind) {
                case STARRED:
                    return context.getString(R.string.search_filter_starred);
                case DOWNLOADED:
                    return context.getString(R.string.search_filter_downloaded);
                case RATED:
                    return context.getString(R.string.search_filter_rated);
                case NEVER_PLAYED:
                    return context.getString(R.string.search_filter_never_played);
                case GENRE:
                    return context.getString(R.string.search_filter_genre, value);
                case YEARS:
                    return SearchLabels.years(context, yearFrom, yearTo);
                default:
                    return SearchLabels.releaseType(context, value);
            }
        }

        public SearchFilters without(SearchFilters filters) {
            Set<String> genres = new HashSet<>(filters.getGenres());
            Set<String> types = new HashSet<>(filters.getReleaseTypes());
            if (kind == GENRE) genres.remove(value);
            if (kind == RELEASE) types.remove(value);
            boolean keepYears = kind != YEARS;
            return new SearchFilters(filters.getStarred() && kind != STARRED, filters.getDownloaded() && kind != DOWNLOADED,
                    filters.getRatedFourPlus() && kind != RATED, filters.getNeverPlayed() && kind != NEVER_PLAYED, genres,
                    keepYears ? filters.getYearFrom() : null, keepYears ? filters.getYearTo() : null, types);
        }
    }
}

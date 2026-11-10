package com.cappielloantonio.tempo.ui.search;

import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.search.Overview;
import com.cappielloantonio.tempo.search.RecentItem;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.adapter.AlbumHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.GenreCatalogueAdapter;
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter;
import com.cappielloantonio.tempo.ui.adapter.SearchRowsAdapter;
import com.cappielloantonio.tempo.ui.adapter.SearchRowsAdapter.Row;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.util.ReleaseLists;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Results;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Status;

import java.util.ArrayList;
import java.util.List;

/**
 * The search page's result list (code health UI-D, out of SearchFragment): for where the search
 * stands (the start page, a hint, results, nothing found) it builds the list's parts, a
 * ConcatAdapter of the page's own rows ({@link SearchRowBinders}) and the result adapters, each
 * section on a panel. One per view of the page: {@link #release()} when the view goes.
 */
@UnstableApi
public final class SearchRenderer {
    /** Recent items on the start page. */
    static final int START_RECENTS = 5;

    private final Fragment page;
    private final RecyclerView list;
    private final SearchViewModel viewModel;
    private final SearchRowBinders rows;
    private final Runnable openFilters;

    private final SongHorizontalAdapter songAdapter;
    private final AlbumHorizontalAdapter albumRowAdapter;
    private final AlbumHorizontalAdapter albumGridAdapter;
    private final ArtistHorizontalAdapter artistAdapter;
    private final PlaylistHorizontalAdapter playlistAdapter;
    private final GenreCatalogueAdapter genreAdapter;
    @Nullable
    private ConcatAdapter concat;

    @Nullable
    private Results shown;
    // The state the list shows (null: nothing yet, or cleared for a search under way)
    @Nullable
    private Status rendered;

    /**
     * Sets up {@code list}: its grid (albums and genres two by two), the panels, the keyboard hidden
     * on a drag ({@code hideKeyboard}) and the next page asked for near the end.
     */
    public SearchRenderer(@NonNull Fragment page, @NonNull RecyclerView list, @NonNull SearchViewModel viewModel, @NonNull ClickCallback clicks,
                          @NonNull SearchRowBinders rows, @NonNull Runnable openFilters, @NonNull Runnable hideKeyboard) {
        this.page = page;
        this.list = list;
        this.viewModel = viewModel;
        this.rows = rows;
        this.openFilters = openFilters;

        songAdapter = new SongHorizontalAdapter(clicks, true, false, null);
        albumRowAdapter = new AlbumHorizontalAdapter(clicks);
        albumGridAdapter = new AlbumHorizontalAdapter(clicks, true);
        artistAdapter = new ArtistHorizontalAdapter(clicks);
        playlistAdapter = new PlaylistHorizontalAdapter(clicks);
        genreAdapter = new GenreCatalogueAdapter(clicks);

        GridLayoutManager layout = new GridLayoutManager(page.requireContext(), 2);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                if (concat == null || position >= concat.getItemCount()) return 2;
                RecyclerView.Adapter<?> adapter = concat.getWrappedAdapterAndPosition(position).first;
                return adapter == albumGridAdapter || adapter == genreAdapter ? 1 : 2;
            }
        });
        list.setLayoutManager(layout);
        // Each section (a header and its rows, or one kind's rows under its summary) on a panel, as
        // Home's sections; the top result and the hint and widen cards are panels of their own
        // (panel consistency, 2026-10-29)
        list.addItemDecoration(new PanelDecoration(page.requireContext(),
                page.getResources().getDimensionPixelSize(R.dimen.spacing_sm), page.getResources().getDimensionPixelSize(R.dimen.spacing_md),
                page.getResources().getDimensionPixelSize(R.dimen.spacing_lg)) {
            @Override
            protected int[] panels(@NonNull RecyclerView parent) {
                return panelsOf(concat);
            }
        });
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard.run();
            }

            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy > 0 && layout.findLastVisibleItemPosition() >= layout.getItemCount() - 12) viewModel.loadMore();
            }
        });
    }

    /** Which panel each row is on (-1: a card of its own): a header opens one, kinds' rows follow it. */
    static int[] panelsOf(@Nullable ConcatAdapter concat) {
        int count = concat != null ? concat.getItemCount() : 0;
        int[] panels = new int[count];
        int panel = -1;
        int current = -1;
        for (int i = 0; i < count; i++) {
            Pair<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>, Integer> at = concat.getWrappedAdapterAndPosition(i);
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

    /** Builds the list for where the search stands. */
    public void render() {
        Status status = viewModel.getStatus().getValue();
        Results results = viewModel.getResults().getValue();
        SearchSpec spec = viewModel.current();
        if (status == null) return;
        if (viewModel.isSound()) {
            renderSound(status, results, spec);
            return;
        }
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
                parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_hint_songs), page.getString(R.string.search_filters), openFilters)));
                break;
            case NOT_SYNCED:
                parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_not_synced), null, null)));
                break;
            case SOUND_UNAVAILABLE:
            case FAILED:
                parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_status_failed), null, null)));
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
     * Search by sound (plan 3, boards 2–5): its start page, the wait with Cancel, AudioMuse away with
     * Try again, or the songs with how many weren't synced yet. Nothing here asks AudioMuse: the
     * buttons go through the view model.
     */
    private void renderSound(Status status, @Nullable Results results, SearchSpec spec) {
        rendered = status;
        shown = status == Status.RESULTS ? results : null;
        List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts = new ArrayList<>();
        switch (status) {
            case SEARCHING:
                parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_sound_searching),
                        page.getString(android.R.string.cancel), viewModel::cancelSound)));
                break;
            case SOUND_UNAVAILABLE:
                parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_sound_unavailable),
                        page.getString(R.string.search_sound_retry), () -> viewModel.searchNow(viewModel.current().getText()))));
                break;
            case FAILED:
                parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_status_failed), null, null)));
                break;
            case NO_RESULTS:
                if (!spec.getFilters().isEmpty()) {
                    parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_no_results_filtered), page.getString(R.string.search_clear_filters),
                            () -> viewModel.setFilters(new SearchFilters()))));
                } else {
                    parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_sound_none), null, null)));
                }
                notInLibrary(parts);
                break;
            case RESULTS:
                if (results == null) break;
                parts.add(SearchRowsAdapter.of(rows.summary(results)));
                notInLibrary(parts);
                setKindItems(results);
                parts.add(songAdapter);
                break;
            default:
                List<String> suggestions = viewModel.getSoundSuggestions().getValue();
                parts.add(SearchRowsAdapter.of(rows.soundStart(suggestions != null ? suggestions : new ArrayList<>())));
                break;
        }
        showParts(parts);
    }

    /** "N songs aren't in your library yet": what the filters couldn't check (§5.4). */
    private void notInLibrary(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts) {
        Integer count = viewModel.getSoundNotInLibrary().getValue();
        if (count == null || count <= 0) return;
        parts.add(SearchRowsAdapter.of(rows.statusRow(page.getResources().getQuantityString(R.plurals.search_sound_not_in_library, count, count), null, null)));
    }

    /** The view goes: the list lets go of the parts, and they of their observers. */
    public void release() {
        if (ReleaseLists.canRecycleRows(page)) list.setAdapter(null);
        release(concat);
        concat = null;
        shown = null;
        rendered = null;
    }

    /**
     * Shows [parts] in a new ConcatAdapter. The old one lets go of its parts first: a ConcatAdapter
     * observes its parts until they are removed, and the result adapters live as long as the page, so
     * every search would otherwise leave one more observer (and ConcatAdapter) on each of them.
     */
    private void showParts(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts) {
        ConcatAdapter old = concat;
        concat = new ConcatAdapter(parts);
        list.setAdapter(concat);
        // Once off the list, so its removals redraw nothing
        release(old);
    }

    private static void release(@Nullable ConcatAdapter adapter) {
        if (adapter == null) return;
        for (RecyclerView.Adapter<? extends RecyclerView.ViewHolder> part : new ArrayList<>(adapter.getAdapters())) adapter.removeAdapter(part);
    }

    private void startPage(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts) {
        List<RecentItem> recents = viewModel.getRecents().getValue();
        List<Row> start = new ArrayList<>();
        if (recents != null && !recents.isEmpty()) {
            start.add(rows.header(page.getString(R.string.search_recent), page.getString(R.string.search_recent_clear), viewModel::forgetAll));
            // The newest few, so Browse stays on the first screen
            for (RecentItem item : recents.subList(0, Math.min(START_RECENTS, recents.size()))) start.add(rows.recent(item));
        }
        start.add(rows.header(page.getString(R.string.search_browse), null, null));
        start.add(rows.browse());
        parts.add(new SearchRowsAdapter(start));
    }

    private void noResults(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts, SearchSpec spec) {
        String words = spec.getText().trim();
        if (!spec.getFilters().isEmpty()) {
            parts.add(SearchRowsAdapter.of(rows.statusRow(page.getString(R.string.search_no_results_filtered), page.getString(R.string.search_clear_filters),
                    () -> viewModel.setFilters(new SearchFilters()))));
        } else {
            parts.add(SearchRowsAdapter.of(rows.statusRow(words.isEmpty() ? page.getString(R.string.search_no_results_filtered)
                    : page.getString(R.string.search_status_no_results, words), null, null)));
        }
        widen(parts, spec);
    }

    /** "All" (board 3): the top result, then each kind found with its See all. */
    private void overview(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts, Overview overview) {
        if (overview.top != null) parts.add(SearchRowsAdapter.of(rows.top(overview.top)));
        if (overview.artists.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(rows.sectionHeader(R.string.search_title_artist, overview.artists.getTotal(), overview.artists.getItems().size(), SearchType.ARTISTS)));
            artistAdapter.setItems(overview.artists.getItems());
            parts.add(artistAdapter);
        }
        if (overview.albums.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(rows.sectionHeader(R.string.search_title_album, overview.albums.getTotal(), overview.albums.getItems().size(), SearchType.ALBUMS)));
            albumRowAdapter.setItems(overview.albums.getItems());
            parts.add(albumRowAdapter);
        }
        if (overview.songs.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(rows.sectionHeader(R.string.search_title_song, overview.songs.getTotal(), overview.songs.getItems().size(), SearchType.SONGS)));
            songAdapter.setItems(overview.songs.getItems());
            parts.add(songAdapter);
        }
        if (overview.playlists.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(rows.sectionHeader(R.string.search_title_playlist, overview.playlists.getTotal(), overview.playlists.getItems().size(), SearchType.PLAYLISTS)));
            playlistAdapter.setItems(overview.playlists.getItems());
            parts.add(playlistAdapter);
        }
        if (overview.genres.getTotal() > 0) {
            parts.add(SearchRowsAdapter.of(rows.sectionHeader(R.string.search_title_genre, overview.genres.getTotal(), overview.genres.getItems().size(), SearchType.GENRES)));
            genreAdapter.setItems(overview.genres.getItems());
            parts.add(genreAdapter);
        }
    }

    /** One kind (board 4): how many and in what order, Shuffle and Play all for songs, then the rows. */
    private void kindList(List<RecyclerView.Adapter<? extends RecyclerView.ViewHolder>> parts, Results results) {
        parts.add(SearchRowsAdapter.of(rows.summary(results)));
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
        parts.add(SearchRowsAdapter.of(rows.widen(spec)));
    }
}

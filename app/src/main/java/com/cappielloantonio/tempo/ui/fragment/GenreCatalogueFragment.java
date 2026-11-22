package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchSort;
import com.cappielloantonio.tempo.search.SearchSpec;
import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import com.cappielloantonio.tempo.util.UIUtil;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentGenreCatalogueBinding;
import com.cappielloantonio.tempo.helper.recyclerview.GridItemDecoration;
import com.cappielloantonio.tempo.library.db.GenreNodeRow;
import com.cappielloantonio.tempo.library.read.GenreTreeRows;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.ui.adapter.GenreCatalogueAdapter;
import com.cappielloantonio.tempo.ui.adapter.GenreTreeAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.GenreCatalogueViewModel;

import java.util.ArrayList;
import java.util.List;

@OptIn(markerClass = UnstableApi.class)
public class GenreCatalogueFragment extends Fragment implements Navigates {
    @NonNull
    @Override
    public Fragment navigatingFrom() {
        return this;
    }

    private FragmentGenreCatalogueBinding bind;
    private GenreCatalogueViewModel genreCatalogueViewModel;

    private GenreCatalogueAdapter genreCatalogueAdapter;
    // Once the library has sound genres, the page is the tree instead of the tiles (owner 2026-11-22, board 4)
    private GenreTreeAdapter genreTreeAdapter;
    private RecyclerView.ItemDecoration gridSpacing;
    private boolean treeShown = false;
    @Nullable
    private List<Genre> latestGenres;
    @Nullable
    private List<GenreNodeRow> latestTree;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {

        bind = FragmentGenreCatalogueBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        genreCatalogueViewModel = new ViewModelProvider(requireActivity()).get(GenreCatalogueViewModel.class);
        genreCatalogueViewModel.loadGenreList();

        init();
        initAppBar();
        initGenreCatalogueView();

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
        treeShown = false;
    }

    private void init() {
        // Genres to filter by are the search's filter sheet now (unified search, board 5)
        bind.filterGenresTextViewClickable.setOnClickListener(v -> SearchFragment.open(this, new SearchSpec("", SearchType.SONGS, new SearchFilters(), SearchSort.BEST_MATCH, null), true));
    }

    private void initAppBar() {
        PageChrome.upBar(this, bind.toolbar);
        PageChrome.menu(this, R.menu.toolbar_menu, item -> {
            if (item.getItemId() != R.id.action_search) return false;
            openSearch();
            return true;
        });

        // The page's name stays in the bar, scrolled or not (2026-10-30)
        PageChrome.title(this, bind.toolbar, R.string.genre_catalogue_title_expanded);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initGenreCatalogueView() {
        bind.genreCatalogueRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        ListPanelDecoration.apply(bind.genreCatalogueRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_lg));
        gridSpacing = GridItemDecoration.even(requireContext(), 2);
        bind.genreCatalogueRecyclerView.addItemDecoration(gridSpacing);
        bind.genreCatalogueRecyclerView.setHasFixedSize(true);

        genreCatalogueAdapter = new GenreCatalogueAdapter(this);
        genreCatalogueAdapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        bind.genreCatalogueRecyclerView.setAdapter(genreCatalogueAdapter);

        genreTreeAdapter = new GenreTreeAdapter(this, key -> {
            genreCatalogueViewModel.toggleGenre(key);
            showGenres();
        });
        genreCatalogueViewModel.getGenreList().observe(getViewLifecycleOwner(), genres -> {
            latestGenres = genres;
            showGenres();
        });
        if (genreCatalogueViewModel.getGenreTree() != null) {
            genreCatalogueViewModel.getGenreTree().observe(getViewLifecycleOwner(), tree -> {
                latestTree = tree;
                showGenres();
            });
        }

        bind.genreCatalogueRecyclerView.setOnTouchListener((v, event) -> {
            UIUtil.hideKeyboard(v);
            return false;
        });

        SortPopup.on(bind.genreListSortImageView, R.menu.sort_genre_popup_menu)
                .order(R.id.menu_genre_sort_name, Constants.GENRE_ORDER_BY_NAME)
                .order(R.id.menu_genre_sort_random, Constants.GENRE_ORDER_BY_RANDOM)
                .onSort(order -> genreCatalogueAdapter.sort(order))
                .attach();
    }

    /** The tiles, or once the library has sound genres and its tree, the tree. */
    private void showGenres() {
        if (bind == null) return;
        if (latestTree != null && !latestTree.isEmpty()) {
            if (!treeShown) showTree();
            List<GenreTreeRows.Row> rows = GenreTreeRows.rows(latestTree, latestGenres != null ? latestGenres : new ArrayList<>(),
                    genreCatalogueViewModel.openGenres());
            genreTreeAdapter.setItems(rows);
            int families = 0;
            for (GenreTreeRows.Row row : rows) if (row.getDepth() == 0) families++;
            UIUtil.showCount(bind.headerCountLabel, R.plurals.list_count_genres, families);
            return;
        }
        genreCatalogueAdapter.setItems(latestGenres);
        UIUtil.showCount(bind.headerCountLabel, R.plurals.list_count_genres, latestGenres != null ? latestGenres.size() : 0);
    }

    /** The page as the tree: one column of rows, families in name order (no sort). */
    private void showTree() {
        treeShown = true;
        bind.genreCatalogueRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.genreCatalogueRecyclerView.removeItemDecoration(gridSpacing);
        bind.genreCatalogueRecyclerView.setHasFixedSize(false);
        bind.genreCatalogueRecyclerView.setAdapter(genreTreeAdapter);
        bind.genreListSortImageView.setVisibility(View.GONE);
    }

    /** The unified search, on this page's kind or inside its list (board 6). */
    private void openSearch() {
        SearchFragment.open(this, null, SearchType.GENRES);
    }

}
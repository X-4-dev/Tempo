package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.search.SearchType;
import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.UIUtil;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.paging.LoadState;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentAlbumCatalogueBinding;
import com.cappielloantonio.tempo.glide.CoverPreloader;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.helper.recyclerview.GridItemDecoration;
import com.cappielloantonio.tempo.ui.adapter.AlbumCataloguePagingAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.AlbumCatalogueViewModel;

@OptIn(markerClass = UnstableApi.class)
public class AlbumCatalogueFragment extends Fragment implements Navigates {
    @NonNull
    @Override
    public Fragment navigatingFrom() {
        return this;
    }

    private static final String TAG = "ArtistCatalogueFragment";

    private FragmentAlbumCatalogueBinding bind;
    private AlbumCatalogueViewModel albumCatalogueViewModel;

    private AlbumCataloguePagingAdapter albumAdapter;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        initData();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {

        bind = FragmentAlbumCatalogueBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        initAppBar();
        initAlbumCatalogueView();
        initProgressLoader();

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private final TopAfterSort topAfterSort = new TopAfterSort();

    private void initData() {
        albumCatalogueViewModel = new ViewModelProvider(requireActivity()).get(AlbumCatalogueViewModel.class);
    }

    private void initAppBar() {
        PageChrome.upBar(this, bind.toolbar);
        PageChrome.menu(this, R.menu.toolbar_menu, item -> {
            if (item.getItemId() != R.id.action_search) return false;
            openSearch();
            return true;
        });

        // The page's name stays in the bar, scrolled or not (2026-10-30)
        PageChrome.title(this, bind.toolbar, R.string.album_catalogue_title_expanded);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initAlbumCatalogueView() {
        bind.albumCatalogueRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        ListPanelDecoration.apply(bind.albumCatalogueRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_lg));
        bind.albumCatalogueRecyclerView.addItemDecoration(GridItemDecoration.even(requireContext(), 2));
        bind.albumCatalogueRecyclerView.setHasFixedSize(true);

        albumAdapter = new AlbumCataloguePagingAdapter(this);
        albumAdapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        bind.albumCatalogueRecyclerView.setAdapter(albumAdapter);
        CoverPreloader.attach(bind.albumCatalogueRecyclerView, R.id.album_catalogue_cover_image_view, CustomGlideRequest.ResourceType.Album, albumAdapter::coverAt);
        albumCatalogueViewModel.getAlbums().observe(getViewLifecycleOwner(), albums -> albumAdapter.submitData(getViewLifecycleOwner().getLifecycle(), albums));
        // The Library's last count: the list itself comes a page at a time
        UIUtil.showCount(bind.headerCountLabel, R.plurals.album_count, Preferences.getSectionRows(LibraryFragment.LAST_ALBUM_COUNT, 0));

        bind.albumCatalogueRecyclerView.setOnTouchListener((v, event) -> {
            UIUtil.hideKeyboard(v);
            return false;
        });

        SortPopup.on(bind.albumListSortImageView, R.menu.sort_album_popup_menu)
                .order(R.id.menu_album_sort_name, Constants.ALBUM_ORDER_BY_NAME)
                .order(R.id.menu_album_sort_artist, Constants.ALBUM_ORDER_BY_ARTIST)
                .order(R.id.menu_album_sort_year, Constants.ALBUM_ORDER_BY_YEAR)
                .order(R.id.menu_album_sort_random, Constants.ALBUM_ORDER_BY_RANDOM)
                .order(R.id.menu_album_sort_recently_added, Constants.ALBUM_ORDER_BY_RECENTLY_ADDED)
                .order(R.id.menu_album_sort_recently_played, Constants.ALBUM_ORDER_BY_RECENTLY_PLAYED)
                .order(R.id.menu_album_sort_most_played, Constants.ALBUM_ORDER_BY_MOST_PLAYED)
                .onChosen(albumCatalogueViewModel::setSortLabel)
                .onSort(order -> {
                    topAfterSort.orderChosen();
                    albumCatalogueViewModel.setSort(order);
                })
                .attach();
        if (albumCatalogueViewModel.getSortLabel() != null) bind.albumListSortImageView.setText(albumCatalogueViewModel.getSortLabel());
    }

    // The spinner shows while the first page of a sort or search loads; pages after it load as the list scrolls
    private void initProgressLoader() {
        albumAdapter.addLoadStateListener(states -> {
            if (bind == null) return null;
            boolean loading = states.getRefresh() instanceof LoadState.Loading;
            bind.albumListProgressLoader.setVisibility(loading ? View.VISIBLE : View.GONE);
            if (topAfterSort.refreshLoading(loading)) bind.albumCatalogueRecyclerView.scrollToPosition(0);
            return null;
        });
    }

    /** The unified search, on this page's kind or inside its list (board 6). */
    private void openSearch() {
        SearchFragment.open(this, null, SearchType.ALBUMS);
    }

}
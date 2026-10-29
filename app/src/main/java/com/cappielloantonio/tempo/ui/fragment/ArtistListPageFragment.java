package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.search.SearchSort;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchFilters;
import java.util.ArrayList;
import com.cappielloantonio.tempo.search.SearchScope;
import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.PopupMenu;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentArtistListPageBinding;
import com.cappielloantonio.tempo.glide.CoverPreloader;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.ArtistHorizontalAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.ArtistListPageViewModel;

import java.util.List;

@UnstableApi
public class ArtistListPageFragment extends Fragment implements ClickCallback {
    private FragmentArtistListPageBinding bind;

    private MainActivity activity;
    private ArtistListPageViewModel artistListPageViewModel;

    private ArtistHorizontalAdapter artistHorizontalAdapter;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentArtistListPageBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        artistListPageViewModel = new ViewModelProvider(requireActivity()).get(ArtistListPageViewModel.class);

        Bundle args = getArguments();
        if (args == null || UIUtil.hasLostArguments(args)) {
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        init(args);
        initAppBar();
        initArtistListView();

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void init(Bundle args) {
        if (args.getString(Constants.ARTIST_STARRED) != null) {
            artistListPageViewModel.title = Constants.ARTIST_STARRED;
            bind.pageTitleLabel.setText(R.string.artist_list_page_starred);
        } else if (args.getString(Constants.ARTIST_DOWNLOADED) != null) {
            artistListPageViewModel.title = Constants.ARTIST_DOWNLOADED;
            bind.pageTitleLabel.setText(R.string.artist_list_page_downloaded);
        }
    }

    private void initAppBar() {
        activity.setSupportActionBar(bind.toolbar);

        if (activity.getSupportActionBar() != null) {
            activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            activity.getSupportActionBar().setDisplayShowHomeEnabled(true);
        }

        bind.toolbar.setNavigationOnClickListener(v -> {
            hideKeyboard(v);
            activity.navController.navigateUp();
        });

        bind.appBarLayout.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> {
            if (bind == null) return;

            if (UIUtil.isHeaderScrolledAway(bind.artistInfoSector, verticalOffset)) {
                bind.toolbar.setTitle(R.string.artist_list_page_title);
            } else {
                bind.toolbar.setTitle(R.string.empty_string);
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initArtistListView() {
        bind.artistListRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        ListPanelDecoration.apply(bind.artistListRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_md));
        bind.artistListRecyclerView.setHasFixedSize(true);

        artistHorizontalAdapter = new ArtistHorizontalAdapter(this);
        bind.artistListRecyclerView.setAdapter(artistHorizontalAdapter);
        CoverPreloader.attach(bind.artistListRecyclerView, R.id.artist_cover_image_view, CustomGlideRequest.ResourceType.Artist, artistHorizontalAdapter::coverAt);
        artistListPageViewModel.getArtistList(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), artists -> {
            artistHorizontalAdapter.setItems(artists);
            setArtistListPageSubtitle(artists);
            setArtistListPageSorter();
        });

        bind.artistListRecyclerView.setOnTouchListener((v, event) -> {
            hideKeyboard(v);
            return false;
        });

        bind.artistListSortImageView.setOnClickListener(view -> showPopupMenu(view, R.menu.sort_horizontal_artist_popup_menu));
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        inflater.inflate(R.menu.toolbar_menu, menu);
    }


    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_search) {
            openSearch();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /** The unified search, on this page's kind or inside its list (board 6). */
    private void openSearch() {
        // The starred and downloaded artists are a filter of all of them, not only of those loaded
        String title = artistListPageViewModel.title;
        if (Constants.ARTIST_STARRED.equals(title) || Constants.ARTIST_DOWNLOADED.equals(title)) {
            SearchFilters filters = Constants.ARTIST_STARRED.equals(title) ? SearchFilters.starredOnly() : SearchFilters.downloadedOnly();
            SearchFragment.open(this, new SearchSpec("", SearchType.ARTISTS, filters, SearchSort.BEST_MATCH, null), false);
            return;
        }
        List<String> ids = new ArrayList<>();
        for (ArtistID3 artist : artistHorizontalAdapter.getItems()) if (artist.getId() != null) ids.add(artist.getId());
        SearchFragment.open(this, SearchScope.artists(getString(R.string.artist_list_page_title), ids), null);
    }

    private void hideKeyboard(View view) {
        InputMethodManager imm = (InputMethodManager) requireActivity().getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private void showPopupMenu(View view, int menuResource) {
        PopupMenu popup = new PopupMenu(requireContext(), view);
        popup.getMenuInflater().inflate(menuResource, popup.getMenu());

        popup.setOnMenuItemClickListener(menuItem -> {
            // The Sort button names the order chosen ("Year", "Most played"), as the See all mock showed
            if (view instanceof android.widget.TextView) ((android.widget.TextView) view).setText(menuItem.getTitle());
            if (menuItem.getItemId() == R.id.menu_horizontal_artist_sort_name) {
                artistHorizontalAdapter.sort(Constants.ARTIST_ORDER_BY_NAME);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_horizontal_artist_sort_most_recently_starred) {
                artistHorizontalAdapter.sort(Constants.ARTIST_ORDER_BY_MOST_RECENTLY_STARRED);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_horizontal_artist_sort_least_recently_starred) {
                artistHorizontalAdapter.sort(Constants.ARTIST_ORDER_BY_LEAST_RECENTLY_STARRED);
                return true;
            }

            return false;
        });

        popup.show();
    }

    private void setArtistListPageSubtitle(List<ArtistID3> artists) {
        switch (artistListPageViewModel.title) {
            case Constants.ARTIST_STARRED:
            case Constants.ARTIST_DOWNLOADED:
                bind.pageSubtitleLabel.setText(getResources().getQuantityString(R.plurals.artist_count, artists.size(), artists.size()));
                break;
        }
    }

    private void setArtistListPageSorter() {
        switch (artistListPageViewModel.title) {
            case Constants.ARTIST_STARRED:
            case Constants.ARTIST_DOWNLOADED:
                bind.artistListSortImageView.setVisibility(View.VISIBLE);
                break;
        }
    }

    @Override
    public void onArtistClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
    }

    @Override
    public void onArtistLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.artistBottomSheetDialog, bundle);
    }
}
package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.search.SearchSort;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchFilters;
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
import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentAlbumListPageBinding;
import com.cappielloantonio.tempo.helper.recyclerview.GridItemDecoration;
import com.cappielloantonio.tempo.glide.CoverPreloader;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.AlbumHorizontalAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.AlbumListPageViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@OptIn(markerClass = UnstableApi.class)
public class AlbumListPageFragment extends Fragment implements ClickCallback {
    private FragmentAlbumListPageBinding bind;

    private MainActivity activity;
    private AlbumListPageViewModel albumListPageViewModel;
    private AlbumHorizontalAdapter albumHorizontalAdapter;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentAlbumListPageBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        albumListPageViewModel = new ViewModelProvider(requireActivity()).get(AlbumListPageViewModel.class);

        Bundle args = getArguments();
        if (args == null || UIUtil.hasLostArguments(args)) {
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        init(args);
        initAppBar();
        initAlbumListView();

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void init(Bundle args) {
        if (args.getString(Constants.ALBUM_RECENTLY_PLAYED) != null) {
            albumListPageViewModel.title = Constants.ALBUM_RECENTLY_PLAYED;
            bind.pageTitleLabel.setText(R.string.album_list_page_recently_played);
        } else if (args.getString(Constants.ALBUM_MOST_PLAYED) != null) {
            albumListPageViewModel.title = Constants.ALBUM_MOST_PLAYED;
            bind.pageTitleLabel.setText(R.string.album_list_page_most_played);
        } else if (args.getString(Constants.ALBUM_RECENTLY_ADDED) != null) {
            albumListPageViewModel.title = Constants.ALBUM_RECENTLY_ADDED;
            bind.pageTitleLabel.setText(R.string.album_list_page_recently_added);
        } else if (args.getString(Constants.ALBUM_STARRED) != null) {
            albumListPageViewModel.title = Constants.ALBUM_STARRED;
            bind.pageTitleLabel.setText(R.string.album_list_page_starred);
        } else if (args.getString(Constants.ALBUM_NEW_RELEASES) != null) {
            albumListPageViewModel.title = Constants.ALBUM_NEW_RELEASES;
            bind.pageTitleLabel.setText(R.string.album_list_page_new_releases);
        } else if (args.getString(Constants.ALBUM_DOWNLOADED) != null) {
            albumListPageViewModel.title = Constants.ALBUM_DOWNLOADED;
            bind.pageTitleLabel.setText(R.string.album_list_page_downloaded);
        } else if (args.getParcelable(Constants.ARTIST_OBJECT) != null) {
            albumListPageViewModel.artist = args.getParcelable(Constants.ARTIST_OBJECT);
            albumListPageViewModel.title = Constants.ALBUM_FROM_ARTIST;
            bind.pageTitleLabel.setText(albumListPageViewModel.artist.getName());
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

            if (UIUtil.isHeaderScrolledAway(bind.albumInfoSector, verticalOffset)) {
                bind.toolbar.setTitle(R.string.album_list_page_title);
            } else {
                bind.toolbar.setTitle(R.string.empty_string);
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initAlbumListView() {
        // A new adapter lists the albums in their own order again, so the Sort button names that order
        sortChosen = false;
        // Albums show as covers in two columns wherever they're listed, as on the Albums page (UI polish, 2026-10-28)
        bind.albumListRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        ListPanelDecoration.apply(bind.albumListRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_lg));
        bind.albumListRecyclerView.addItemDecoration(new GridItemDecoration(2, 20, false));
        bind.albumListRecyclerView.setHasFixedSize(true);

        albumHorizontalAdapter = new AlbumHorizontalAdapter(
                this,
                (albumListPageViewModel.title.equals(Constants.ALBUM_DOWNLOADED) || albumListPageViewModel.title.equals(Constants.ALBUM_FROM_ARTIST)),
                true
        );
        // Defer scroll position restoration until the async album list has loaded; otherwise
        // RecyclerView restores against the empty adapter and drops the position (scrolls to top
        // on back). Matches ArtistCatalogueFragment, which is why Artists already behaves.
        albumHorizontalAdapter.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);

        bind.albumListRecyclerView.setAdapter(albumHorizontalAdapter);
        CoverPreloader.attach(bind.albumListRecyclerView, R.id.album_catalogue_cover_image_view, CustomGlideRequest.ResourceType.Album, albumHorizontalAdapter::coverAt);
        albumListPageViewModel.getAlbumList(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), albums -> {
            albumHorizontalAdapter.setItems(albums);
            setAlbumListPageSubtitle(albums);
            setAlbumListPageSorter();
        });

        bind.albumListRecyclerView.setOnTouchListener((v, event) -> {
            hideKeyboard(v);
            return false;
        });

        bind.albumListSortImageView.setOnClickListener(view -> showPopupMenu(view, rankedOrderName() != 0 ? R.menu.sort_ranked_album_popup_menu : R.menu.sort_horizontal_album_popup_menu));
        bind.albumListShuffleButton.setOnClickListener(view -> shuffleAlbums());
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        inflater.inflate(R.menu.artist_list_menu, menu);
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
        // The starred, downloaded and newest albums are a filter or an order of all of them, not
        // only of the ones loaded so far
        String title = albumListPageViewModel.title;
        if (Constants.ALBUM_STARRED.equals(title)) {
            SearchFragment.open(this, new SearchSpec("", SearchType.ALBUMS, SearchFilters.starredOnly(), SearchSort.BEST_MATCH, null), false);
            return;
        }
        if (Constants.ALBUM_DOWNLOADED.equals(title)) {
            SearchFragment.open(this, new SearchSpec("", SearchType.ALBUMS, SearchFilters.downloadedOnly(), SearchSort.BEST_MATCH, null), false);
            return;
        }
        if (Constants.ALBUM_RECENTLY_ADDED.equals(title)) {
            SearchFragment.open(this, new SearchSpec("", SearchType.ALBUMS, new SearchFilters(), SearchSort.RECENTLY_ADDED, null), false);
            return;
        }
        List<String> ids = new ArrayList<>();
        for (AlbumID3 album : albumHorizontalAdapter.getItems()) if (album.getId() != null) ids.add(album.getId());
        SearchFragment.open(this, SearchScope.albums(bind.pageTitleLabel.getText().toString(), ids), null);
    }

    private void hideKeyboard(View view) {
        InputMethodManager imm = (InputMethodManager) requireActivity().getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private void showPopupMenu(View view, int menuResource) {
        PopupMenu popup = new PopupMenu(requireContext(), view);
        popup.getMenuInflater().inflate(menuResource, popup.getMenu());
        // The ranked lists' own order comes first, named as the page has it
        MenuItem asListed = popup.getMenu().findItem(R.id.menu_ranked_album_sort_ranked);
        if (asListed != null) asListed.setTitle(rankedOrderName());

        popup.setOnMenuItemClickListener(menuItem -> {
            // The Sort button names the order chosen ("Year", "Most played"), as the See all mock showed
            if (view instanceof android.widget.TextView) ((android.widget.TextView) view).setText(menuItem.getTitle());
            sortChosen = true;
            if (menuItem.getItemId() == R.id.menu_ranked_album_sort_ranked) {
                albumHorizontalAdapter.sort(AlbumHorizontalAdapter.ORDER_AS_LISTED);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_horizontal_album_sort_name || menuItem.getItemId() == R.id.menu_ranked_album_sort_name) {
                albumHorizontalAdapter.sort(Constants.ALBUM_ORDER_BY_NAME);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_ranked_album_sort_artist) {
                albumHorizontalAdapter.sort(Constants.ALBUM_ORDER_BY_ARTIST);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_ranked_album_sort_year) {
                albumHorizontalAdapter.sort(Constants.ALBUM_ORDER_BY_YEAR);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_horizontal_album_sort_most_recently_starred) {
                albumHorizontalAdapter.sort(Constants.ALBUM_ORDER_BY_MOST_RECENTLY_STARRED);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_horizontal_album_sort_least_recently_starred) {
                albumHorizontalAdapter.sort(Constants.ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED);
                return true;
            }

            return false;
        });

        popup.show();
    }

    private void setAlbumListPageSubtitle(List<AlbumID3> albums) {
        switch (albumListPageViewModel.title) {
            case Constants.ALBUM_RECENTLY_PLAYED:
            case Constants.ALBUM_MOST_PLAYED:
            case Constants.ALBUM_RECENTLY_ADDED:
            case Constants.ALBUM_NEW_RELEASES:
                bind.pageSubtitleLabel.setText(albums.size() < albumListPageViewModel.maxNumber ?
                        getResources().getQuantityString(R.plurals.album_count, albums.size(), albums.size()) :
                        getResources().getQuantityString(R.plurals.list_count_albums_more, albumListPageViewModel.maxNumber, albumListPageViewModel.maxNumber)
                );
                break;
            case Constants.ALBUM_STARRED:
            case Constants.ALBUM_DOWNLOADED:
            case Constants.ALBUM_FROM_ARTIST:
                bind.pageSubtitleLabel.setText(getResources().getQuantityString(R.plurals.album_count, albums.size(), albums.size()));
                break;
        }
    }

    // Sort on the starred and the ranked lists; a ranked list's button names its own order until another is chosen
    private void setAlbumListPageSorter() {
        boolean ranked = rankedOrderName() != 0;
        bind.albumListSortImageView.setVisibility(ranked || Constants.ALBUM_STARRED.equals(albumListPageViewModel.title) ? View.VISIBLE : View.GONE);
        if (ranked && !sortChosen) bind.albumListSortImageView.setText(rankedOrderName());
    }

    private boolean sortChosen;

    /** The order a ranked list comes in, as its Sort names it; 0 for a list that isn't ranked. */
    private int rankedOrderName() {
        switch (albumListPageViewModel.title) {
            case Constants.ALBUM_RECENTLY_PLAYED:
                return R.string.menu_sort_recently_played;
            case Constants.ALBUM_MOST_PLAYED:
                return R.string.menu_sort_most_played;
            case Constants.ALBUM_RECENTLY_ADDED:
                return R.string.menu_sort_recently_added;
            case Constants.ALBUM_NEW_RELEASES:
                return R.string.album_list_page_new_releases;
            default:
                return 0;
        }
    }

    /** Every song of the albums shown, from the local copy, in random order (UI polish, 2026-10-28). */
    private void shuffleAlbums() {
        List<AlbumID3> albums = new ArrayList<>();
        for (int i = 0; i < albumHorizontalAdapter.getItemCount(); i++) albums.add(albumHorizontalAdapter.getItem(i));
        String name = bind.pageTitleLabel.getText().toString();
        new AlbumRepository().getTracksOfAlbums(albums, songs -> {
            if (bind == null || songs.isEmpty()) return;
            List<Child> shuffled = new ArrayList<>(songs);
            Collections.shuffle(shuffled);
            MediaManager.startQueue(activity.getMediaBrowserListenableFuture(), shuffled, 0, new QueueSource(QueueSource.Type.SONG_LIST, albumListPageViewModel.title, name));
            activity.setBottomSheetInPeek(true);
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
}
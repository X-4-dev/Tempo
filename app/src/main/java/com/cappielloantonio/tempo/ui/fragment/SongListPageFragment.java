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
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentSongListPageBinding;
import com.cappielloantonio.tempo.helper.recyclerview.PaginationScrollListener;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.SongListPageViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

@UnstableApi
public class SongListPageFragment extends Fragment implements ClickCallback {
    private static final String TAG = "SongListPageFragment";

    private FragmentSongListPageBinding bind;
    private MainActivity activity;
    private SongListPageViewModel songListPageViewModel;

    private SongHorizontalAdapter songHorizontalAdapter;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private boolean isLoading = true;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentSongListPageBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        songListPageViewModel = new ViewModelProvider(requireActivity()).get(SongListPageViewModel.class);

        Bundle args = getArguments();
        if (args == null || UIUtil.hasLostArguments(args)) {
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        init(args);
        songListPageViewModel.clearSongList();
        initAppBar();
        initButtons();
        initSongListView();

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        initializeMediaBrowser();
    }

    @Override
    public void onStop() {
        releaseMediaBrowser();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void init(Bundle args) {
        if (args.getString(Constants.MEDIA_RECENTLY_PLAYED) != null) {
            songListPageViewModel.title = Constants.MEDIA_RECENTLY_PLAYED;
            songListPageViewModel.toolbarTitle = getString(R.string.song_list_page_recently_played);
            bind.pageTitleLabel.setText(R.string.song_list_page_recently_played);
        } else if (args.getString(Constants.MEDIA_MOST_PLAYED) != null) {
            songListPageViewModel.title = Constants.MEDIA_MOST_PLAYED;
            songListPageViewModel.toolbarTitle = getString(R.string.song_list_page_most_played);
            bind.pageTitleLabel.setText(R.string.song_list_page_most_played);
        } else if (args.getString(Constants.MEDIA_RECENTLY_ADDED) != null) {
            songListPageViewModel.title = Constants.MEDIA_RECENTLY_ADDED;
            songListPageViewModel.toolbarTitle = getString(R.string.song_list_page_recently_added);
            bind.pageTitleLabel.setText(R.string.song_list_page_recently_added);
        } else if (args.getString(Constants.MEDIA_BY_GENRE) != null) {
            songListPageViewModel.title = Constants.MEDIA_BY_GENRE;
            songListPageViewModel.genre = args.getParcelable(Constants.GENRE_OBJECT);
            songListPageViewModel.toolbarTitle = songListPageViewModel.genre.getGenre();
            bind.pageTitleLabel.setText(songListPageViewModel.genre.getGenre());
        } else if (args.getString(Constants.MEDIA_BY_ARTIST) != null) {
            songListPageViewModel.title = Constants.MEDIA_BY_ARTIST;
            songListPageViewModel.artist = args.getParcelable(Constants.ARTIST_OBJECT);
            songListPageViewModel.toolbarTitle = getString(R.string.song_list_page_top, songListPageViewModel.artist.getName());
            bind.pageTitleLabel.setText(getString(R.string.song_list_page_top, songListPageViewModel.artist.getName()));
        } else if (args.getString(Constants.MEDIA_BY_YEAR) != null) {
            songListPageViewModel.title = Constants.MEDIA_BY_YEAR;
            songListPageViewModel.year = args.getInt("year_object");
            // The decade, "2000s": the page lists 2000 to 2009
            songListPageViewModel.toolbarTitle = getString(R.string.song_list_page_decade, songListPageViewModel.year);
            bind.pageTitleLabel.setText(songListPageViewModel.toolbarTitle);
        } else if (args.getString(Constants.MEDIA_STARRED) != null) {
            songListPageViewModel.title = Constants.MEDIA_STARRED;
            songListPageViewModel.toolbarTitle = getString(R.string.song_list_page_starred);
            bind.pageTitleLabel.setText(R.string.song_list_page_starred);
        } else if (args.getString(Constants.MEDIA_CHRONOLOGY) != null) {
            // Your top songs' See all, for the period Home shows
            songListPageViewModel.title = Constants.MEDIA_CHRONOLOGY;
            songListPageViewModel.chronologyPeriod = args.getInt(Constants.CHRONOLOGY_PERIOD, 0);
            songListPageViewModel.toolbarTitle = getString(R.string.home_title_top_songs);
            bind.pageTitleLabel.setText(R.string.home_title_top_songs);
        } else if (args.getString(Constants.MEDIA_DOWNLOADED) != null) {
            songListPageViewModel.title = Constants.MEDIA_DOWNLOADED;
            songListPageViewModel.toolbarTitle = getString(R.string.song_list_page_downloaded);
            bind.pageTitleLabel.setText(getString(R.string.song_list_page_downloaded));
        } else if (args.getParcelable(Constants.ALBUM_OBJECT) != null) {
            songListPageViewModel.album = args.getParcelable(Constants.ALBUM_OBJECT);
            songListPageViewModel.title = Constants.MEDIA_FROM_ALBUM;
            songListPageViewModel.toolbarTitle = songListPageViewModel.album.getName();
            bind.pageTitleLabel.setText(songListPageViewModel.album.getName());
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
                bind.toolbar.setTitle(songListPageViewModel.toolbarTitle);
            } else {
                bind.toolbar.setTitle(R.string.empty_string);
            }
        });
    }

    private static final int MAX_SHUFFLED = 500;

    private boolean isGenreOrDecade() {
        return Constants.MEDIA_BY_GENRE.equals(songListPageViewModel.title) || Constants.MEDIA_BY_YEAR.equals(songListPageViewModel.title);
    }

    /**
     * As Instant Mix: one of the songs already shown plays at once, and the rest of the page's first
     * page, shuffled, follows it once the page has them all (it shows its first 25 songs, then loads
     * the rest). They are dropped if something else was started meanwhile.
     */
    private void shuffleAsAMix(List<Child> shown) {
        if (shown == null || shown.isEmpty()) return;

        Child first = shown.get(new Random().nextInt(shown.size()));
        MediaManager.startMix(mediaBrowserListenableFuture, first, queueSource());

        // The rest can arrive after the user has left the page, whose browser is released by then:
        // it goes through the activity's, as Home's Instant Mix does
        ListenableFuture<MediaBrowser> lateBrowser = activity.getMediaBrowserListenableFuture();
        songListPageViewModel.whenFirstPageLoaded(all -> {
            List<Child> rest = new ArrayList<>();
            for (Child song : all) {
                if (!song.getId().equals(first.getId())) rest.add(song);
            }
            if (rest.isEmpty()) return;

            Collections.shuffle(rest);
            MediaManager.addToMix(lateBrowser, first.getId(), new ArrayList<>(rest.subList(0, Math.min(MAX_SHUFFLED - 1, rest.size()))));
        });
    }

    private void initButtons() {
        songListPageViewModel.getSongList().observe(getViewLifecycleOwner(), songs -> {
            if (bind != null) {
                setSongListPageSorter();

                bind.songListShuffleImageView.setOnClickListener(v -> {
                    if (isGenreOrDecade()) {
                        shuffleAsAMix(songs);
                    } else {
                        Collections.shuffle(songs);
                        MediaManager.startQueue(mediaBrowserListenableFuture, songs.subList(0, Math.min(MAX_SHUFFLED, songs.size())), 0, queueSource());
                    }
                    activity.setBottomSheetInPeek(true);
                });
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initSongListView() {
        bind.songListRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        ListPanelDecoration.apply(bind.songListRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_md));
        bind.songListRecyclerView.setHasFixedSize(true);

        songHorizontalAdapter = new SongHorizontalAdapter(this, true, false, null);
        bind.songListRecyclerView.setAdapter(songHorizontalAdapter);
        songListPageViewModel.getSongList().observe(getViewLifecycleOwner(), songs -> {
            isLoading = false;
            songHorizontalAdapter.setItems(songs);
            setSongListPageSubtitle(songs);
        });

        // A genre or decade list that failed to load says so, rather than staying blank for ever
        songListPageViewModel.getSongListFailed().observe(getViewLifecycleOwner(), failed -> {
            boolean show = Boolean.TRUE.equals(failed);
            bind.songListErrorTextView.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) bind.pageSubtitleLabel.setText(null);
        });

        bind.songListRecyclerView.addOnScrollListener(new PaginationScrollListener((LinearLayoutManager) bind.songListRecyclerView.getLayoutManager()) {
            @Override
            protected void loadMoreItems() {
                isLoading = true;
                songListPageViewModel.getSongsByPage(getViewLifecycleOwner());
            }

            @Override
            public boolean isLoading() {
                return isLoading;
            }
        });

        bind.songListRecyclerView.setOnTouchListener((v, event) -> {
            hideKeyboard(v);
            return false;
        });

        bind.songListSortImageView.setOnClickListener(view -> showPopupMenu(view, R.menu.sort_song_popup_menu));

        // A genre's or decade's random songs: a long press on the title brings a new batch, from the
        // top. Scrolled once the batch is in: scrolled before, the list kept its place on an old row
        // wherever the new batch put it, and near the end loaded the next page at once.
        if (isGenreOrDecade()) {
            bind.pageTitleLabel.setOnLongClickListener(v -> {
                if (!songListPageViewModel.reloadSongList()) return true;
                songHorizontalAdapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
                    @Override
                    public void onChanged() {
                        toTop();
                    }

                    @Override
                    public void onItemRangeInserted(int positionStart, int itemCount) {
                        toTop();
                    }

                    @Override
                    public void onItemRangeRemoved(int positionStart, int itemCount) {
                        toTop();
                    }

                    @Override
                    public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
                        toTop();
                    }

                    private void toTop() {
                        songHorizontalAdapter.unregisterAdapterDataObserver(this);
                        if (bind != null) bind.songListRecyclerView.scrollToPosition(0);
                    }
                });
                return true;
            });
        }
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
        // A genre, decade or the starred songs load a page at a time: their search looks at all of
        // them by a filter, not only at the songs loaded so far (code review 2026-10-29)
        String title = songListPageViewModel.title;
        if (Constants.MEDIA_BY_GENRE.equals(title) && songListPageViewModel.genre != null && songListPageViewModel.genre.getGenre() != null) {
            openSearchOn(SearchFilters.genre(songListPageViewModel.genre.getGenre()));
        } else if (Constants.MEDIA_BY_YEAR.equals(title)) {
            openSearchOn(SearchFilters.years(songListPageViewModel.year, songListPageViewModel.year + 9));
        } else if (Constants.MEDIA_STARRED.equals(title)) {
            openSearchOn(SearchFilters.starredOnly());
        } else if (Constants.MEDIA_DOWNLOADED.equals(title)) {
            SearchFragment.open(this, SearchScope.downloads(getString(R.string.download_title_section)), SearchType.SONGS);
        } else if (Constants.MEDIA_FROM_ALBUM.equals(title) && songListPageViewModel.album != null && songListPageViewModel.album.getId() != null) {
            String name = songListPageViewModel.album.getName();
            SearchFragment.open(this, SearchScope.album(name != null ? name : "", songListPageViewModel.album.getId()), null);
        } else {
            // A list the server ranks (top songs, recently played…), all of it loaded
            List<String> ids = new ArrayList<>();
            for (Child song : songHorizontalAdapter.getItems()) ids.add(song.getId());
            SearchFragment.open(this, SearchScope.songs(String.valueOf(songListPageViewModel.toolbarTitle), ids), null);
        }
    }

    private void openSearchOn(SearchFilters filters) {
        SearchFragment.open(this, new SearchSpec("", SearchType.SONGS, filters, SearchSort.BEST_MATCH, null), false);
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
            if (menuItem.getItemId() == R.id.menu_song_sort_name) {
                songHorizontalAdapter.sort(Constants.MEDIA_BY_TITLE);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_song_sort_most_recently_starred) {
                songHorizontalAdapter.sort(Constants.MEDIA_MOST_RECENTLY_STARRED);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_song_sort_least_recently_starred) {
                songHorizontalAdapter.sort(Constants.MEDIA_LEAST_RECENTLY_STARRED);
                return true;
            }

            return false;
        });

        popup.show();
    }

    private void setSongListPageSubtitle(List<Child> children) {
        switch (songListPageViewModel.title) {
            case Constants.MEDIA_BY_GENRE:
            case Constants.MEDIA_BY_YEAR:
                // "n+ songs" while scrolling on can add more
                bind.pageSubtitleLabel.setText(songListPageViewModel.hasMorePages() ?
                        getResources().getQuantityString(R.plurals.list_count_songs_more, children.size(), children.size()) :
                        getResources().getQuantityString(R.plurals.list_count_songs, children.size(), children.size())
                );
                break;
            case Constants.MEDIA_BY_ARTIST:
            case Constants.MEDIA_STARRED:
                bind.pageSubtitleLabel.setText(getResources().getQuantityString(R.plurals.list_count_songs, children.size(), children.size()));
                break;
            case Constants.MEDIA_CHRONOLOGY:
                // "Last week · 23 songs"
                bind.pageSubtitleLabel.setText(getString(R.string.top_songs_period_count, getString(chronologyPeriodName(songListPageViewModel.chronologyPeriod)),
                        getResources().getQuantityString(R.plurals.list_count_songs, children.size(), children.size())));
                break;
        }
    }

    private static int chronologyPeriodName(int period) {
        return period == 2 ? R.string.home_title_last_year : period == 1 ? R.string.home_title_last_month : R.string.home_title_last_week;
    }

    private void setSongListPageSorter() {
        switch (songListPageViewModel.title) {
            case Constants.MEDIA_BY_GENRE:
            case Constants.MEDIA_BY_YEAR:
                bind.songListSortImageView.setVisibility(View.GONE);
                break;
            case Constants.MEDIA_BY_ARTIST:
            case Constants.MEDIA_STARRED:
            case Constants.MEDIA_CHRONOLOGY:
                bind.songListSortImageView.setVisibility(View.VISIBLE);
                break;
        }
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseMediaBrowser() {
        MediaManager.release(mediaBrowserListenableFuture);
    }

    // What the page plays from: a genre, an artist's top songs (the artist page's queue), a decade, a list
    private QueueSource queueSource() {
        String title = songListPageViewModel.title;
        String name = songListPageViewModel.toolbarTitle != null ? songListPageViewModel.toolbarTitle : "";
        if (Constants.MEDIA_BY_GENRE.equals(title) && songListPageViewModel.genre != null) {
            String genre = songListPageViewModel.genre.getGenre();
            return new QueueSource(QueueSource.Type.GENRE, genre, genre != null ? genre : name);
        }
        if (Constants.MEDIA_BY_ARTIST.equals(title) && songListPageViewModel.artist != null) {
            return new QueueSource(QueueSource.Type.ARTIST_TOP, songListPageViewModel.artist.getId(), name);
        }
        if (Constants.MEDIA_BY_YEAR.equals(title)) {
            return new QueueSource(QueueSource.Type.SONG_LIST, "decade:" + songListPageViewModel.year, name);
        }
        return new QueueSource(QueueSource.Type.SONG_LIST, title, name);
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        hideKeyboard(requireView());
        MediaManager.startQueue(mediaBrowserListenableFuture, bundle.getParcelableArrayList(Constants.TRACKS_OBJECT), bundle.getInt(Constants.ITEM_POSITION), queueSource());
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }
}
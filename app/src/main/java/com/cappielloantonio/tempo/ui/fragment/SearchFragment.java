package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentSearchBinding;
import com.cappielloantonio.tempo.helper.recyclerview.CustomLinearSnapHelper;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.SearchResult3;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.AlbumAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistAdapter;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.Collections;
import java.util.List;

@UnstableApi
public class SearchFragment extends Fragment implements ClickCallback {
    private static final String TAG = "SearchFragment";

    private FragmentSearchBinding bind;
    private MainActivity activity;
    private SearchViewModel searchViewModel;

    private ArtistAdapter artistAdapter;
    private AlbumAdapter albumAdapter;
    private SongHorizontalAdapter songHorizontalAdapter;
    // Suggestions wait until typing pauses this long, instead of sending a search3 per keystroke.
    private static final long SUGGESTION_DELAY_MS = 300;
    private final Handler suggestionHandler = new Handler(Looper.getMainLooper());
    // Bumped by every change to the text, so a suggestion answer for older text is dropped.
    private int suggestionRequest = 0;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentSearchBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        searchViewModel = new ViewModelProvider(requireActivity()).get(SearchViewModel.class);

        initSearchResultView();
        initSearchView();
        inputFocus();

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        observeSearch();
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
        suggestionHandler.removeCallbacksAndMessages(null);
        searchViewModel.cancelSuggestions();
        bind = null;
    }

    private void initSearchResultView() {
        // Artists
        bind.searchResultArtistRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.searchResultArtistRecyclerView.setHasFixedSize(true);

        artistAdapter = new ArtistAdapter(this, false, false);
        bind.searchResultArtistRecyclerView.setAdapter(artistAdapter);

        CustomLinearSnapHelper artistSnapHelper = new CustomLinearSnapHelper();
        artistSnapHelper.attachToRecyclerView(bind.searchResultArtistRecyclerView);

        // Albums
        bind.searchResultAlbumRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        bind.searchResultAlbumRecyclerView.setHasFixedSize(true);

        albumAdapter = new AlbumAdapter(this);
        bind.searchResultAlbumRecyclerView.setAdapter(albumAdapter);

        CustomLinearSnapHelper albumSnapHelper = new CustomLinearSnapHelper();
        albumSnapHelper.attachToRecyclerView(bind.searchResultAlbumRecyclerView);

        // Songs
        bind.searchResultTracksRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.searchResultTracksRecyclerView.setHasFixedSize(true);

        songHorizontalAdapter = new SongHorizontalAdapter(this, true, false, null);
        bind.searchResultTracksRecyclerView.setAdapter(songHorizontalAdapter);
    }

    private void initSearchView() {
        setRecentSuggestions();

        bind.searchView
                .getEditText()
                .setOnEditorActionListener((textView, actionId, keyEvent) -> {
                    // A hardware Enter calls this for its key down and again for its key up, which
                    // sent every search twice; the keyboard's search key comes without an event
                    if (keyEvent != null && keyEvent.getAction() != KeyEvent.ACTION_DOWN) return true;

                    String query = bind.searchView.getText().toString();

                    if (SearchViewModel.isQueryLongEnough(query)) {
                        search(query);
                        return true;
                    }

                    // Searching did nothing at all for a short query; say why
                    if (!query.trim().isEmpty()) {
                        Toast.makeText(requireContext(), R.string.search_info_minimum_characters, Toast.LENGTH_SHORT).show();
                        return true;
                    }

                    return false;
                });

        bind.searchView
                .getEditText()
                .addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence charSequence, int start, int count, int after) {

                    }

                    @Override
                    public void onTextChanged(CharSequence charSequence, int start, int before, int count) {
                        // The text changed: suggestions on their way for the old text are no use
                        suggestionHandler.removeCallbacksAndMessages(null);
                        searchViewModel.cancelSuggestions();
                        suggestionRequest++;
                        String query = charSequence.toString();
                        if (SearchViewModel.isQueryLongEnough(query)) {
                            suggestionHandler.postDelayed(() -> setSearchSuggestions(query), SUGGESTION_DELAY_MS);
                        } else {
                            setRecentSuggestions();
                        }
                    }

                    @Override
                    public void afterTextChanged(Editable editable) {

                    }
                });
    }

    public void setRecentSuggestions() {
        bind.searchViewSuggestionContainer.removeAllViews();

        for (String suggestion : searchViewModel.getRecentSearchSuggestion()) {
            View view = LayoutInflater.from(bind.searchViewSuggestionContainer.getContext()).inflate(R.layout.item_search_suggestion, bind.searchViewSuggestionContainer, false);

            ImageView leadingImageView = view.findViewById(R.id.search_suggestion_icon);
            TextView titleView = view.findViewById(R.id.search_suggestion_title);
            ImageView tailingImageView = view.findViewById(R.id.search_suggestion_delete_icon);

            leadingImageView.setImageDrawable(getResources().getDrawable(R.drawable.ic_history, null));
            titleView.setText(suggestion);

            view.setOnClickListener(v -> search(suggestion));

            tailingImageView.setOnClickListener(v -> {
                searchViewModel.deleteRecentSearch(suggestion);
                setRecentSuggestions();
            });

            bind.searchViewSuggestionContainer.addView(view);
        }
    }

    public void setSearchSuggestions(String query) {
        int request = suggestionRequest;
        searchViewModel.suggest(query, suggestions -> {
            // Answers can arrive out of order; only the one for the current text is shown.
            if (request != suggestionRequest || bind == null) return;
            bind.searchViewSuggestionContainer.removeAllViews();

            for (String suggestion : suggestions) {
                View view = LayoutInflater.from(bind.searchViewSuggestionContainer.getContext()).inflate(R.layout.item_search_suggestion, bind.searchViewSuggestionContainer, false);

                ImageView leadingImageView = view.findViewById(R.id.search_suggestion_icon);
                TextView titleView = view.findViewById(R.id.search_suggestion_title);
                ImageView tailingImageView = view.findViewById(R.id.search_suggestion_delete_icon);

                leadingImageView.setImageDrawable(getResources().getDrawable(R.drawable.ic_search, null));
                titleView.setText(suggestion);
                tailingImageView.setVisibility(View.GONE);

                view.setOnClickListener(v -> search(suggestion));

                bind.searchViewSuggestionContainer.addView(view);
            }
        });
    }

    public void search(String query) {
        searchViewModel.setQuery(query);
        bind.searchBar.setText(query);
        bind.searchView.hide();
        performSearch(query);
    }

    private void performSearch(String query) {
        searchViewModel.search(query);
        bind.searchResultLayout.setVisibility(View.VISIBLE);
    }

    /**
     * The results page follows the search: a progress bar while it waits, the results, or a line
     * saying there are none or that the search failed. It used to show nothing until results came,
     * and nothing at all when there were none or the request failed.
     */
    private void observeSearch() {
        searchViewModel.getSearchState().observe(getViewLifecycleOwner(), state -> {
            if (bind == null) return;

            bind.searchProgressIndicator.setVisibility(state == SearchViewModel.SearchState.SEARCHING ? View.VISIBLE : View.GONE);
            switch (state) {
                case SEARCHING:
                    showSearchStatus(getString(R.string.search_status_searching));
                    break;
                case NO_RESULTS:
                    showSearchStatus(getString(R.string.search_status_no_results, searchViewModel.getQuery()));
                    break;
                case FAILED:
                    showSearchStatus(getString(R.string.search_status_failed));
                    break;
                case RESULTS:
                    bind.searchStatusTextView.setVisibility(View.GONE);
                    showSearchResult(searchViewModel.getSearchResult().getValue());
                    break;
                case IDLE:
                    bind.searchStatusTextView.setVisibility(View.GONE);
                    break;
            }
        });
    }

    // A status line in place of the results
    private void showSearchStatus(String status) {
        bind.searchStatusTextView.setText(status);
        bind.searchStatusTextView.setVisibility(View.VISIBLE);
        bind.searchArtistSector.setVisibility(View.GONE);
        bind.searchAlbumSector.setVisibility(View.GONE);
        bind.searchSongSector.setVisibility(View.GONE);
    }

    private void showSearchResult(SearchResult3 result) {
        if (result == null) return;

        List<ArtistID3> artists = result.getArtists() != null ? result.getArtists() : Collections.emptyList();
        bind.searchArtistSector.setVisibility(!artists.isEmpty() ? View.VISIBLE : View.GONE);
        artistAdapter.setItems(artists);

        List<AlbumID3> albums = result.getAlbums() != null ? result.getAlbums() : Collections.emptyList();
        bind.searchAlbumSector.setVisibility(!albums.isEmpty() ? View.VISIBLE : View.GONE);
        albumAdapter.setItems(albums);

        List<Child> songs = result.getSongs() != null ? result.getSongs() : Collections.emptyList();
        bind.searchSongSector.setVisibility(!songs.isEmpty() ? View.VISIBLE : View.GONE);
        songHorizontalAdapter.setItems(songs);
    }

    private void inputFocus() {
        bind.searchView.show();
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseMediaBrowser() {
        MediaManager.release(mediaBrowserListenableFuture);
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
        int position = bundle.getInt(Constants.ITEM_POSITION);
        MediaManager.startQueue(mediaBrowserListenableFuture, tracks, position, QueueSource.tappedSong(tracks.get(position)));
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }

    @Override
    public void onAlbumClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.albumPageFragment, bundle);
    }

    @Override
    public void onAlbumLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.albumBottomSheetDialog, bundle);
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

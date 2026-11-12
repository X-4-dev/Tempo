package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.repository.RatingRepository;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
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
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentArtistIndexBinding;
import com.cappielloantonio.tempo.glide.CoverPreloader;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.helper.recyclerview.OutlineFrames;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;
import com.cappielloantonio.tempo.helper.recyclerview.StickyLetterDecoration;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.read.ArtistIndex;
import com.cappielloantonio.tempo.library.read.IndexArtist;
import com.cappielloantonio.tempo.library.read.LocalMapping;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.adapter.ArtistIndexAdapter;
import com.cappielloantonio.tempo.util.ArtistPlay;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.viewmodel.ArtistIndexViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * The artist browser (UI refresh §3b, §3c), replacing the folder view: every album artist A–Z with
 * the fast scroll and sticky letters, and a filter that also finds albums by title.
 */
@UnstableApi
public class ArtistIndexFragment extends Fragment implements ArtistIndexAdapter.Listener {
    private static final String OUTLINE_KEY = "artist_index";
    private static final int OUTLINE_ROWS = 10;

    private FragmentArtistIndexBinding bind;
    private PlayerHost host;
    private ArtistIndexViewModel viewModel;
    private ArtistIndexAdapter adapter;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    // The letter to open at and whether to open typing: used once, on the first view. A view built
    // again on Back keeps its place and leaves the keyboard shut (it reapplied both).
    private String startLetter;
    private boolean focusFilter;
    // The filter the list shows, null before its first results
    private String shownFilter;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        if (savedInstanceState == null && args != null) {
            startLetter = args.getString(Constants.ARTIST_INDEX_LETTER);
            focusFilter = args.getBoolean(Constants.ARTIST_INDEX_FOCUS_FILTER);
        }
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        host = PlayerHost.of(this);

        bind = FragmentArtistIndexBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(ArtistIndexViewModel.class);

        initAppBar();
        initList();
        initFilter(focusFilter);
        focusFilter = false;

        return bind.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        mediaBrowserListenableFuture = PlayerConnection.browser(this);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void initAppBar() {
        PageChrome.upBar(this, bind.toolbar);
        PageChrome.title(this, bind.toolbar, R.string.artist_index_title);
    }

    private void initList() {
        LinearLayoutManager layoutManager = new LinearLayoutManager(requireContext());
        bind.artistIndexRecyclerView.setLayoutManager(layoutManager);
        adapter = new ArtistIndexAdapter(this);
        bind.artistIndexRecyclerView.setAdapter(adapter);
        bind.artistIndexRecyclerView.addItemDecoration(new StickyLetterDecoration(requireContext(), adapter));
        // Each letter's artists on a panel under the letter, and the albums the filter found on one
        // under their header, as Home's sections (panel consistency, 2026-10-29). The letters' own gap
        // keeps the panels apart.
        int panelPadding = getResources().getDimensionPixelSize(R.dimen.spacing_sm);
        bind.artistIndexRecyclerView.addItemDecoration(new PanelDecoration(requireContext(), panelPadding, panelPadding, 0) {
            @Override
            protected int[] panels(@NonNull RecyclerView parent) {
                int[] panels = new int[adapter.getItemCount()];
                int panel = -1;
                String letter = null;
                for (int i = 0; i < panels.length; i++) {
                    String at = adapter.letterAt(i);
                    if (at != null) {
                        if (!at.equals(letter)) panel++;
                        letter = at;
                        panels[i] = panel;
                    } else if (adapter.getItemViewType(i) == ArtistIndexAdapter.HEADER) {
                        panel++;
                        letter = null;
                        panels[i] = -1;
                    } else {
                        panels[i] = panel;
                    }
                }
                return panels;
            }
        });
        CoverPreloader.attach(bind.artistIndexRecyclerView, R.id.artist_index_avatar, CustomGlideRequest.ResourceType.Artist, adapter::coverAt, true);

        bind.fastScrollbar.setRecyclerView(bind.artistIndexRecyclerView);
        bind.fastScrollbar.setViewsToUse(R.layout.layout_fast_scrollbar, R.id.fastscroller_bubble, R.id.fastscroller_handle);

        viewModel.getArtists().observe(getViewLifecycleOwner(), artists -> {
            if (bind == null) return;
            // The count in the filter's hint: the header has no count line (2026-10-30)
            bind.artistIndexFilter.setHint(artists.isEmpty() ? getString(R.string.artist_index_filter_hint)
                    : getResources().getQuantityString(R.plurals.artist_index_filter_hint_count, artists.size(), artists.size()));
        });

        // Outlines of artist rows while the index loads (a few seconds on a big library), instead of
        // an empty page (owner, 2026-10-31)
        OutlineFrames.frame(bind.artistIndexRecyclerView, bind.artistIndexRecyclerView, R.layout.item_artist_index, OUTLINE_KEY, OUTLINE_ROWS);

        viewModel.getResults().observe(getViewLifecycleOwner(), results -> {
            if (bind == null) return;
            // Any answer ends the outlines, even a filter that found nothing or a failed read: those
            // keep the list shown and the outlines for the next opening (the empty line says why)
            OutlineFrames.show(bind.artistIndexRecyclerView, bind.artistIndexRecyclerView, OUTLINE_KEY,
                    Collections.singletonList(results), OUTLINE_ROWS);
            adapter.setItems(results.getArtists(), results.getAlbums());
            showEmpty(results);
            // Rows kept hold the list's place: the filter cleared would leave it at the row it found
            if (shownFilter != null && !Objects.equals(shownFilter, results.getText())) layoutManager.scrollToPosition(0);
            shownFilter = results.getText();

            if (startLetter != null && !results.getArtists().isEmpty()) {
                layoutManager.scrollToPositionWithOffset(ArtistIndex.positionOf(results.getArtists(), startLetter), 0);
                startLetter = null;
            }
        });
    }

    private void showEmpty(ArtistIndexViewModel.Results results) {
        boolean empty = results.getArtists().isEmpty() && results.getAlbums().isEmpty();
        bind.artistIndexEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        bind.fastScrollbar.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (!empty) return;

        String text = results.getText().trim();
        if (results.isFailed()) bind.artistIndexEmpty.setText(R.string.artist_index_load_failed);
        else if (text.isEmpty()) bind.artistIndexEmpty.setText(R.string.artist_index_empty_library);
        else bind.artistIndexEmpty.setText(getString(R.string.artist_index_no_match, text));
    }

    private void initFilter(boolean focus) {
        bind.artistIndexFilter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                viewModel.setFilter(s.toString());
            }
        });

        if (focus) {
            bind.artistIndexFilter.requestFocus();
            InputMethodManager keyboard = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            bind.artistIndexFilter.post(() -> {
                if (bind != null) keyboard.showSoftInput(bind.artistIndexFilter, InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }

    @Override
    public void onArtist(IndexArtist artist) {
        ArtistID3 id3 = new ArtistID3();
        id3.setId(artist.getId());
        id3.setName(artist.getName());
        id3.setCoverArtId(artist.getCoverArt());
        id3.setAlbumCount(artist.getAlbumCount());

        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.ARTIST_OBJECT, id3);
        NavigationUtil.navigate(this, R.id.artistAlbumsFragment, bundle);
    }

    @Override
    public void onArtistPlay(IndexArtist artist) {
        // Not this page in the callback: the reads can outlast it (ArtistPlay holds the browser weakly)
        ArtistPlay.play(host.getMediaBrowserListenableFuture(), artist.getId(), artist.getName(), false,
                MediaActions.later(requireActivity())::showMiniPlayer);
    }

    @Override
    public void onAlbum(AlbumRow album) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.ALBUM_OBJECT, LocalMapping.album(album));
        NavigationUtil.navigate(this, R.id.albumPageFragment, bundle);
    }

    @Override
    public void onAlbumPlay(AlbumRow album) {
        viewModel.albumSongs(album.getId(), songs -> play(songs, album));
    }

    private void play(List<Child> read, AlbumRow album) {
        List<Child> songs = RatingRepository.withMinimum(read);
        if (!isAdded() || bind == null || songs.isEmpty()) return;
        MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, new QueueSource(QueueSource.Type.ALBUM, album.getId(), album.getName() != null ? album.getName() : ""));
        host.showMiniPlayer();
    }
}

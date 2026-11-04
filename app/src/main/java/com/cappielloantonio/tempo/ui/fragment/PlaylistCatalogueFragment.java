package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.search.SearchType;
import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentPlaylistCatalogueBinding;
import com.cappielloantonio.tempo.repository.PlaylistRepository;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.PlaylistCatalogueViewModel;

@UnstableApi
public class PlaylistCatalogueFragment extends Fragment implements Navigates {
    @NonNull
    @Override
    public Fragment navigatingFrom() {
        return this;
    }

    private FragmentPlaylistCatalogueBinding bind;
    private MainActivity activity;
    private PlaylistCatalogueViewModel playlistCatalogueViewModel;

    private PlaylistHorizontalAdapter playlistHorizontalAdapter;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentPlaylistCatalogueBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        playlistCatalogueViewModel = new ViewModelProvider(requireActivity()).get(PlaylistCatalogueViewModel.class);

        Bundle args = getArguments();
        if (args == null || UIUtil.hasLostArguments(args)) {
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        init(args);
        initAppBar();
        initPlaylistCatalogueView();

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void init(Bundle args) {
        if (args.getString(Constants.PLAYLIST_ALL) != null) {
            playlistCatalogueViewModel.setType(Constants.PLAYLIST_ALL);
        } else if (args.getString(Constants.PLAYLIST_DOWNLOADED) != null) {
            playlistCatalogueViewModel.setType(Constants.PLAYLIST_DOWNLOADED);
        }
    }

    private void initAppBar() {
        PageChrome.upBar(this, bind.toolbar);
        PageChrome.menu(this, R.menu.toolbar_menu, item -> {
            if (item.getItemId() != R.id.action_search) return false;
            openSearch();
            return true;
        });

        // The page's name stays in the bar, scrolled or not (2026-10-30)
        PageChrome.title(this, bind.toolbar, R.string.playlist_catalogue_title_expanded);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initPlaylistCatalogueView() {
        bind.playlistCatalogueRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        ListPanelDecoration.apply(bind.playlistCatalogueRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_md));
        bind.playlistCatalogueRecyclerView.setHasFixedSize(true);

        playlistHorizontalAdapter = new PlaylistHorizontalAdapter(this);
        bind.playlistCatalogueRecyclerView.setAdapter(playlistHorizontalAdapter);

        if (getActivity() != null) {
            PlaylistRepository.getPlaylistsChanged().observe(getViewLifecycleOwner(), version -> playlistCatalogueViewModel.onPlaylistsChanged(getViewLifecycleOwner(), version));
            playlistCatalogueViewModel.getPlaylistList(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), playlists -> {
                if (playlists != null) playlistHorizontalAdapter.setItems(playlists);
                if (playlists != null) UIUtil.showCount(bind.headerCountLabel, R.plurals.list_count_playlists, playlists.size());
            });
        }

        bind.playlistCatalogueRecyclerView.setOnTouchListener((v, event) -> {
            UIUtil.hideKeyboard(v);
            return false;
        });

        SortPopup.on(bind.playlistListSortImageView, R.menu.sort_playlist_popup_menu)
                .order(R.id.menu_playlist_sort_name, Constants.PLAYLIST_ORDER_BY_NAME)
                .order(R.id.menu_playlist_sort_random, Constants.PLAYLIST_ORDER_BY_RANDOM)
                .onSort(order -> playlistHorizontalAdapter.sort(order))
                .attach();
    }

    /** The unified search, on this page's kind or inside its list (board 6). */
    private void openSearch() {
        SearchFragment.open(this, null, SearchType.PLAYLISTS);
    }

}
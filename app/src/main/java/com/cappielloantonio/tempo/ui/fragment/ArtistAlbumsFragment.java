package com.cappielloantonio.tempo.ui.fragment;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.GridLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.GridItemDecoration;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentArtistAlbumsBinding;
import com.cappielloantonio.tempo.glide.CoverPreloader;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.ArtistAlbumsAdapter;
import com.cappielloantonio.tempo.util.ArtistPlay;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Initials;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Pastels;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.ArtistAlbumsViewModel;
import com.google.common.util.concurrent.ListenableFuture;


/**
 * An artist's albums (UI refresh §3d), opened from the artist browser: a compact header with Play,
 * Shuffle and a link to the artist page, then the albums as a cover grid, newest first.
 */
@UnstableApi
public class ArtistAlbumsFragment extends Fragment implements ClickCallback {
    private FragmentArtistAlbumsBinding bind;
    private MainActivity activity;
    private ArtistAlbumsViewModel viewModel;
    private ArtistAlbumsAdapter adapter;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private ArtistID3 artist;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentArtistAlbumsBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        viewModel = new ViewModelProvider(this).get(ArtistAlbumsViewModel.class);

        Bundle args = getArguments();
        artist = args != null ? args.getParcelable(Constants.ARTIST_OBJECT) : null;
        if (artist == null || UIUtil.hasLostArguments(args)) {
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        initAppBar();
        initHeader();
        initButtons();
        initAlbums();

        return view;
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
        bind = null;
    }

    private void initAppBar() {
        activity.setSupportActionBar(bind.toolbar);
        if (activity.getSupportActionBar() != null) {
            activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            activity.getSupportActionBar().setDisplayShowHomeEnabled(true);
        }
        bind.toolbar.setNavigationOnClickListener(v -> activity.navController.navigateUp());

        bind.appBarLayout.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> {
            if (bind == null) return;
            UIUtil.setPageTitle(activity, bind.toolbar, UIUtil.isHeaderScrolledAway(bind.artistAlbumsInfoSector, verticalOffset) ? artist.getName() : getString(R.string.empty_string));
        });
    }

    private void initHeader() {
        bind.artistAlbumsName.setText(artist.getName());

        if (artist.getCoverArtId() != null) {
            CustomGlideRequest.Builder
                    .from(requireContext(), artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist)
                    .round()
                    .build()
                    .into(bind.artistAlbumsPhoto);
        } else {
            GradientDrawable oval = new GradientDrawable();
            oval.setShape(GradientDrawable.OVAL);
            oval.setColor(Pastels.background(requireContext(), artist.getName()));
            bind.artistAlbumsInitials.setBackground(oval);
            bind.artistAlbumsInitials.setTextColor(Pastels.ink(requireContext()));
            bind.artistAlbumsInitials.setText(Initials.of(artist.getName()));
            bind.artistAlbumsInitials.setVisibility(View.VISIBLE);
        }
    }

    private void initButtons() {
        bind.artistAlbumsPlayButton.setOnClickListener(v -> play(false));
        bind.artistAlbumsShuffleButton.setOnClickListener(v -> play(true));
        bind.artistAlbumsArtistPageButton.setOnClickListener(v -> {
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
            NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
        });
    }

    private void initAlbums() {
        bind.artistAlbumsRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        ListPanelDecoration.apply(bind.artistAlbumsRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_lg));
        bind.artistAlbumsRecyclerView.addItemDecoration(GridItemDecoration.even(requireContext(), 2));
        adapter = new ArtistAlbumsAdapter(this);
        bind.artistAlbumsRecyclerView.setAdapter(adapter);
        CoverPreloader.attach(bind.artistAlbumsRecyclerView, R.id.album_catalogue_cover_image_view, CustomGlideRequest.ResourceType.Album, adapter::coverAt);

        viewModel.getAlbums(artist.getId()).observe(getViewLifecycleOwner(), albums -> {
            if (bind == null) return;
            adapter.setItems(albums);

            String count = getResources().getQuantityString(R.plurals.album_count, albums.size(), albums.size());
            String years = ArtistAlbumsViewModel.years(albums);
            bind.artistAlbumsSummary.setText(years.isEmpty() ? count : count + " · " + years);
        });
    }

    private void play(boolean shuffle) {
        ArtistPlay.play(mediaBrowserListenableFuture, activity.getMediaBrowserListenableFuture(), artist.getId(), artist.getName(), shuffle, () -> {
            if (isAdded()) activity.setBottomSheetInPeek(true);
        });
    }

    @Override
    public void onAlbumClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.albumPageFragment, bundle);
    }
}

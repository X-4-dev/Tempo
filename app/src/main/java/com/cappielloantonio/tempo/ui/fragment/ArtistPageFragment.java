package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.search.SearchScope;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.RequestBuilder;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentArtistPageBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.helper.recyclerview.CustomLinearSnapHelper;
import com.cappielloantonio.tempo.helper.recyclerview.GridItemDecoration;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.adapter.AlbumCatalogueAdapter;
import com.cappielloantonio.tempo.ui.adapter.ArtistCatalogueAdapter;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.IntentUtil;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.ArtistPageViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.List;

@UnstableApi
public class ArtistPageFragment extends Fragment implements Navigates {
    @NonNull
    @Override
    public Fragment navigatingFrom() {
        return this;
    }

    private static final int BIO_COLLAPSED_LINES = 4;

    private FragmentArtistPageBinding bind;
    private PlayerHost host;
    private ArtistPageViewModel artistPageViewModel;

    private SongHorizontalAdapter songHorizontalAdapter;
    private AlbumCatalogueAdapter albumCatalogueAdapter;
    private ArtistCatalogueAdapter artistCatalogueAdapter;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;
    // Set while the artist's songs are being fetched for a menu action, so taps don't stack up
    private boolean loadingAllSongs;

    private void onMenuCreated(@NonNull Menu menu) {
        searchItem = menu.findItem(R.id.action_search);
        showToolbarIcons(toolbarCollapsed);
    }

    /** Play next, Add to queue or Add to playlist with all of the artist's songs (B9). */
    private boolean onMenuItem(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_search) {
            ArtistID3 artist = artistPageViewModel.getArtist();
            if (artist != null && artist.getId() != null) SearchFragment.open(this, SearchScope.artist(artist.getName() != null ? artist.getName() : "", artist.getId()), null);
            return true;
        }
        if (id != R.id.action_play_next && id != R.id.action_add_to_queue && id != R.id.action_add_to_playlist) {
            return false;
        }
        if (loadingAllSongs || artistPageViewModel.getArtist() == null) return true;

        loadingAllSongs = true;
        Toast.makeText(requireContext(), R.string.artist_bottom_sheet_loading_tracks, Toast.LENGTH_SHORT).show();
        artistPageViewModel.getArtistAllSongs().observe(getViewLifecycleOwner(), songs -> {
            if (!loadingAllSongs) return;
            loadingAllSongs = false;
            if (songs == null || songs.isEmpty()) {
                Toast.makeText(requireContext(), R.string.artist_error_retrieving_tracks, Toast.LENGTH_SHORT).show();
                return;
            }

            if (id == R.id.action_add_to_playlist) {
                PlaylistChooserDialog.open(requireActivity().getSupportFragmentManager(), songs);
            } else {
                MediaManager.enqueue(mediaBrowserListenableFuture, songs, id == R.id.action_play_next);
                host.showMiniPlayer();
            }
        });
        return true;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        host = PlayerHost.of(this);

        bind = FragmentArtistPageBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        artistPageViewModel = new ViewModelProvider(this).get(ArtistPageViewModel.class);

        Bundle args = getArguments();
        if (args == null || args.getParcelable(Constants.ARTIST_OBJECT) == null || UIUtil.hasLostArguments(args)) {
            // Arguments can be missing when the fragment is restored after process death
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        init(view);
        initAppBar();
        initArtistPhoto();
        initArtistInfo();
        initPlayButtons();
        initTopSongsView();
        initAlbumsView();
        initSimilarArtistsView();
        initSoundsLikeArtistsView();

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();

        initializeMediaBrowser();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
        // A fetch still running is dropped with the view; the page coming back starts afresh
        loadingAllSongs = false;
    }

    private void init(View view) {
        artistPageViewModel.setArtist(requireArguments().getParcelable(Constants.ARTIST_OBJECT));

        bind.mostStreamedSongTextViewClickable.setOnClickListener(v -> {
            Bundle bundle = new Bundle();
            bundle.putString(Constants.MEDIA_BY_ARTIST, Constants.MEDIA_BY_ARTIST);
            bundle.putParcelable(Constants.ARTIST_OBJECT, artistPageViewModel.getArtist());
            NavigationUtil.navigate(ArtistPageFragment.this, R.id.action_artistPageFragment_to_songListPageFragment, bundle);
        });

        ToggleButton favoriteToggle = view.findViewById(R.id.button_favorite);
        favoriteToggle.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, artistPageViewModel.getArtist().getId(), artistPageViewModel.getArtist().getStarred() != null));
        favoriteToggle.setOnClickListener(v -> artistPageViewModel.setFavorite(requireContext()));
        // The server's star, once the background refresh answers
        artistPageViewModel.getRefreshedArtist().observe(getViewLifecycleOwner(), refreshed -> {
            if (refreshed != null) favoriteToggle.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, refreshed.getId(), refreshed.getStarred() != null));
        });
    }

    private void initAppBar() {
        PageChrome.upBar(this, bind.animToolbar, false);
        PageChrome.menu(this, R.menu.artist_page_menu, this::onMenuCreated, this::onMenuItem);

        bind.collapsingToolbar.setTitle(artistPageViewModel.getArtist().getName());
        bind.collapsingToolbar.setExpandedTitleColor(getResources().getColor(R.color.white, null));
        // The back and menu buttons sit on dark circles, readable on any photo and on the collapsed bar
        // Once the photo has scrolled away the bar is plain, so are the buttons
        bind.appbar.addOnOffsetChangedListener((appBar, offset) -> {
            if (bind == null) return;
            boolean collapsed = bind.collapsingToolbar.getHeight() + offset <= bind.collapsingToolbar.getScrimVisibleHeightTrigger();
            if (collapsed == toolbarCollapsed) return;
            toolbarCollapsed = collapsed;
            showToolbarIcons(collapsed);
        });
        // A new view starts expanded; the field may still hold the previous view's state
        toolbarCollapsed = false;
        showToolbarIcons(false);
        showAlbumCount(artistPageViewModel.getArtist().getAlbumCount());
    }

    // The artist's cover art id, as every list shows it (the page asked for the artist id, which some
    // servers don't serve as cover art); the id when that fails (Tempus fe60fea9). Asked for at once:
    // it used to wait for getArtistInfo2, which Navidrome answers late (or never) for an artist it
    // hasn't looked up on Last.fm yet, leaving the header grey.
    private void initArtistPhoto() {
        ArtistID3 currentArtist = artistPageViewModel.getArtist();
        String coverArtId = currentArtist.getCoverArtId();
        boolean hasCoverArtId = coverArtId != null && !coverArtId.trim().isEmpty();
        RequestBuilder<Drawable> byId = CustomGlideRequest.Builder
                .from(requireContext(), currentArtist.getId(), CustomGlideRequest.ResourceType.Artist)
                .build();
        RequestBuilder<Drawable> request = hasCoverArtId
                ? CustomGlideRequest.Builder.from(requireContext(), coverArtId, CustomGlideRequest.ResourceType.Artist).build().error(byId)
                : byId;
        request.into(bind.artistBackdropImageView);
    }

    private void initArtistInfo() {
        artistPageViewModel.getArtistInfo(artistPageViewModel.getArtist().getId()).observe(getViewLifecycleOwner(), artistInfo -> {
            if (artistInfo == null) {
                if (bind != null) bind.artistPageBioSector.setVisibility(View.GONE);
            } else {
                String normalizedBio = MediaText.forceReadableString(artistInfo.getBiography());

                if (bind != null)
                    bind.artistPageBioSector.setVisibility(!normalizedBio.trim().isEmpty() ? View.VISIBLE : View.GONE);
                if (bind != null)
                    bind.bioMoreTextViewClickable.setVisibility(artistInfo.getLastFmUrl() != null ? View.VISIBLE : View.GONE);

                if (bind != null) initBioText(normalizedBio);

                // The Last.fm address is optional in getArtistInfo2: Uri.parse threw on a missing one
                if (bind != null) bind.bioMoreTextViewClickable.setOnClickListener(v -> IntentUtil.openUrl(requireContext(), artistInfo.getLastFmUrl()));
            }
        });
    }

    // The bio starts as its first lines; a tap shows the rest and another hides it again. A bio
    // that fits in those lines has nothing to show, so a tap leaves it as it is.
    private void initBioText(String bio) {
        TextView bioTextView = bind.bioTextView;
        bioTextView.setMaxLines(BIO_COLLAPSED_LINES);
        bioTextView.setText(bio);

        bioTextView.setOnClickListener(v -> {
            if (bioTextView.getMaxLines() != BIO_COLLAPSED_LINES) {
                bioTextView.setMaxLines(BIO_COLLAPSED_LINES);
            } else if (isEllipsized(bioTextView)) {
                bioTextView.setMaxLines(Integer.MAX_VALUE);
            }
        });
    }

    private static boolean isEllipsized(TextView textView) {
        Layout layout = textView.getLayout();
        if (layout == null || layout.getLineCount() == 0) return false;
        return layout.getEllipsisCount(layout.getLineCount() - 1) > 0;
    }

    private void initPlayButtons() {
        bind.artistPageShuffleButton.setOnClickListener(v -> {
            // Once per tap, and not tied to the page: the songs still play if the screen turned
            // meanwhile, through the browser of the screen shown then (MediaActions.Later)
            MediaActions.Later later = MediaActions.later(requireActivity());
            QueueSource source = artistSource(QueueSource.Type.ARTIST_SHUFFLE, R.string.queue_name_artist_shuffle);
            LiveDataUtils.observeAnswer(artistPageViewModel.getArtistShuffleList(), read -> {
                List<Child> songs = RatingRepository.withMinimum(read);
                if (!songs.isEmpty()) {
                    later.play(songs, source);
                } else {
                    Toast.makeText(later.app(), R.string.artist_error_retrieving_tracks, Toast.LENGTH_SHORT).show();
                }
            });
        });

        bind.artistPageMixButton.setOnClickListener(v -> {
            // The mix outlives this page (the rest arrives later), so its toast must not touch the page.
            Context appContext = requireContext().getApplicationContext();
            MediaActions.Later later = MediaActions.later(requireActivity());
            MediaManager.startArtistMix(host.getMediaBrowserListenableFuture(), artistPageViewModel.getArtist(),
                    later::showMiniPlayer,
                    () -> Toast.makeText(appContext, R.string.artist_error_retrieving_mix, Toast.LENGTH_SHORT).show(),
                    () -> MediaActions.mixUnavailable(appContext));
        });
    }

    private static final int TOP_SONGS_SHOWN = 5;
    private List<Child> topSongs;

    private void initTopSongsView() {
        bind.mostStreamedSongRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));

        songHorizontalAdapter = new SongHorizontalAdapter(this, true, true, null);
        bind.mostStreamedSongRecyclerView.setAdapter(songHorizontalAdapter);
        artistPageViewModel.getArtistTopSongList().observe(getViewLifecycleOwner(), songs -> {
            // Five on the page, See all for the rest (UI polish, 2026-10-28); a tap still queues all of them
            topSongs = songs;
            if (UIUtil.showSection(bind.artistPageTopSongsSector, songs)) songHorizontalAdapter.setItems(new ArrayList<>(songs.subList(0, Math.min(TOP_SONGS_SHOWN, songs.size()))));
        });
    }

    private boolean toolbarCollapsed;
    private MenuItem searchItem;

    private void showToolbarIcons(boolean collapsed) {
        if (bind == null) return;
        bind.animToolbar.setNavigationIcon(collapsed ? R.drawable.ic_arrow_back : R.drawable.ic_arrow_back_on_photo);
        bind.animToolbar.setOverflowIcon(AppCompatResources.getDrawable(requireContext(), collapsed ? R.drawable.ic_more_vert : R.drawable.ic_more_vert_on_photo));
        // Search came after the circles (unified search), so it gets one too
        if (searchItem != null) searchItem.setIcon(collapsed ? R.drawable.ic_search : R.drawable.ic_search_on_photo);
    }

    // "6 albums" under the name on the photo; nothing while the count is unknown
    private void showAlbumCount(int count) {
        if (bind == null) return;
        bind.artistAlbumCountTextView.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        if (count > 0) bind.artistAlbumCountTextView.setText(getResources().getQuantityString(R.plurals.album_count, count, count));
    }

    private void initAlbumsView() {
        bind.albumsRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        bind.albumsRecyclerView.addItemDecoration(GridItemDecoration.even(requireContext(), 2));
        bind.albumsRecyclerView.setHasFixedSize(true);

        albumCatalogueAdapter = new AlbumCatalogueAdapter(this, false);
        bind.albumsRecyclerView.setAdapter(albumCatalogueAdapter);

        artistPageViewModel.getAlbumList().observe(getViewLifecycleOwner(), albums -> {
            if (UIUtil.showSection(bind.artistPageAlbumsSector, albums)) albumCatalogueAdapter.setItems(albums);
            showAlbumCount(albums != null ? albums.size() : 0);
        });
    }

    private void initSimilarArtistsView() {
        bind.similarArtistsRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        bind.similarArtistsRecyclerView.addItemDecoration(GridItemDecoration.even(requireContext(), 2));
        bind.similarArtistsRecyclerView.setHasFixedSize(true);

        artistCatalogueAdapter = new ArtistCatalogueAdapter(this);
        bind.similarArtistsRecyclerView.setAdapter(artistCatalogueAdapter);

        artistPageViewModel.getArtistInfo(artistPageViewModel.getArtist().getId()).observe(getViewLifecycleOwner(), artist -> {
            if (artist == null) {
                if (bind != null) bind.similarArtistSector.setVisibility(View.GONE);
            } else {
                if (bind != null && artist.getSimilarArtists() != null)
                    bind.similarArtistSector.setVisibility(!artist.getSimilarArtists().isEmpty() ? View.VISIBLE : View.GONE);

                List<ArtistID3> artists = new ArrayList<>();

                if (artist.getSimilarArtists() != null) {
                    artists.addAll(artist.getSimilarArtists());
                }

                artistCatalogueAdapter.setItems(artists);
            }
        });

        CustomLinearSnapHelper similarArtistSnapHelper = new CustomLinearSnapHelper();
        similarArtistSnapHelper.attachToRecyclerView(bind.similarArtistsRecyclerView);
    }

    // AudioMuse's "Sounds like" artists under "More like this", as a grid made the same way (spec
    // 2026-11-09 T7). Its own read and adapter: the two lists are never merged (O5).
    private void initSoundsLikeArtistsView() {
        bind.soundsLikeArtistsRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        bind.soundsLikeArtistsRecyclerView.addItemDecoration(GridItemDecoration.even(requireContext(), 2));
        bind.soundsLikeArtistsRecyclerView.setHasFixedSize(true);

        ArtistCatalogueAdapter soundsLikeAdapter = new ArtistCatalogueAdapter(this);
        bind.soundsLikeArtistsRecyclerView.setAdapter(soundsLikeAdapter);

        artistPageViewModel.getSoundsLikeArtists().observe(getViewLifecycleOwner(), artists -> {
            if (bind != null && UIUtil.showSection(bind.soundsLikeArtistSector, artists)) soundsLikeAdapter.setItems(artists);
        });
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = PlayerConnection.browser(this);
    }

    // The artist's top songs or shuffle, each its own queue, named "<artist>: top songs" / "<artist>: shuffle"
    private QueueSource artistSource(QueueSource.Type type, int nameRes) {
        ArtistID3 artist = artistPageViewModel.getArtist();
        String name = artist != null && artist.getName() != null ? artist.getName() : "";
        return new QueueSource(type, artist != null ? artist.getId() : null, getString(nameRes, name));
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        // The page shows the first few top songs; the queue takes them all, from the one tapped
        List<Child> songs = topSongs != null ? topSongs : bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
        if (songs == null) return;
        // The tapped song whatever its rating, the others through the minimum
        RatingRepository.Tapped tapped = RatingRepository.aroundTapped(songs, bundle.getInt(Constants.ITEM_POSITION));
        MediaManager.startQueue(mediaBrowserListenableFuture, tapped.songs, tapped.position,
                artistSource(QueueSource.Type.ARTIST_TOP, R.string.queue_name_artist_top));
        host.showMiniPlayer();
    }

}
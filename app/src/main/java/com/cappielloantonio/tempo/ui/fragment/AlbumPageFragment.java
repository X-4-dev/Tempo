package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.search.SearchScope;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentAlbumPageBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.util.AlbumYearGenresLine;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.IntentUtil;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.AlbumPageViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@UnstableApi
public class AlbumPageFragment extends Fragment implements ClickCallback {
    private FragmentAlbumPageBinding bind;
    private MainActivity activity;
    private AlbumPageViewModel albumPageViewModel;
    private SongHorizontalAdapter songHorizontalAdapter;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;
    // The artist lookup started by the latest tap on the artist name; only one runs at a time
    private LiveData<ArtistID3> pendingArtist;
    private Observer<ArtistID3> pendingArtistObserver;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        inflater.inflate(R.menu.album_page_menu, menu);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentAlbumPageBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        albumPageViewModel = new ViewModelProvider(requireActivity()).get(AlbumPageViewModel.class);

        Bundle args = getArguments();
        if (args == null || args.getParcelable(Constants.ALBUM_OBJECT) == null || UIUtil.hasLostArguments(args)) {
            // Arguments can be missing when the fragment is restored after process death
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        init(view);
        initAppBar();
        initAlbumInfoTextButton();
        initAlbumNotes();
        initMusicButton();
        initBackCover();
        initSongsView();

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
        removePendingArtistObserver();
        super.onDestroyView();
        bind = null;
    }

    private void removePendingArtistObserver() {
        if (pendingArtist != null && pendingArtistObserver != null) {
            pendingArtist.removeObserver(pendingArtistObserver);
        }
        pendingArtist = null;
        pendingArtistObserver = null;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_search) {
            AlbumID3 album = albumPageViewModel.getAlbum().getValue();
            if (album != null && album.getId() != null) SearchFragment.open(this, SearchScope.album(album.getName() != null ? album.getName() : "", album.getId()), null);
            return true;
        }
        // The songs already loaded: observing here added an observer per tap, which acted again
        // on every later update of the list (Tempus #1137)
        if (item.getItemId() == R.id.action_download_album) {
            List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
            if (songs == null || songs.isEmpty()) return true;
            DownloadUtil.getDownloadTracker(requireContext()).download(MappingUtil.mapDownloads(songs), songs.stream().map(Download::new).collect(Collectors.toList()));
            return true;
        }
        if (item.getItemId() == R.id.action_add_to_playlist) {
            List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
            if (songs == null || songs.isEmpty()) return true;
            Bundle bundle = new Bundle();
            bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(songs));

            PlaylistChooserDialog dialog = new PlaylistChooserDialog();
            dialog.setArguments(bundle);
            dialog.show(requireActivity().getSupportFragmentManager(), null);
            return true;
        }
        if (item.getItemId() == R.id.action_play_next || item.getItemId() == R.id.action_add_to_queue) {
            List<Child> songs = albumPageViewModel.getAlbumSongLiveList().getValue();
            if (songs == null || songs.isEmpty()) return true;
            // Play next goes through MediaManager's play-next path, so it also plays next under shuffle (B3)
            MediaManager.enqueue(mediaBrowserListenableFuture, songs, item.getItemId() == R.id.action_play_next);
            activity.setBottomSheetInPeek(true);
            return true;
        }

        return false;
    }

    private void init(View view) {
        AlbumID3 albumArg = requireArguments().getParcelable(Constants.ALBUM_OBJECT);
        assert albumArg != null;
        albumPageViewModel.setAlbum(getViewLifecycleOwner(), albumArg);
        ToggleButton favoriteToggle = view.findViewById(R.id.button_favorite);
        favoriteToggle.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, albumArg.getId(), albumArg.getStarred() != null));

        favoriteToggle.setOnClickListener(v -> {
            albumPageViewModel.setFavorite();
        });
        albumPageViewModel.getAlbum().observe(getViewLifecycleOwner(), album -> {
            if (album != null) {
                favoriteToggle.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, album.getId(), album.getStarred() != null));
            }
        });
    }

    private void initAppBar() {
        activity.setSupportActionBar(bind.animToolbar);

        if (activity.getSupportActionBar() != null) {
            activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            activity.getSupportActionBar().setDisplayShowHomeEnabled(true);

        }

        albumPageViewModel.getAlbum().observe(getViewLifecycleOwner(), album -> {
            if (bind != null && album != null) {
                bind.albumNameLabel.setText(album.getName());
                bind.albumArtistLabel.setText(album.getArtist());
                // Year and genre share one line ("1959 · Jazz"), either alone when the other is missing
                String yearAndGenres = AlbumYearGenresLine.text(album);
                bind.albumReleaseYearLabel.setText(yearAndGenres);
                bind.albumReleaseYearLabel.setVisibility(yearAndGenres.isEmpty() ? View.GONE : View.VISIBLE);
                // Rounded to the nearest minute, and never "0 minutes" for an album with songs in it
                int songCount = album.getSongCount() != null ? album.getSongCount() : 0;
                int minutes = album.getDuration() != null ? Math.round(album.getDuration() / 60f) : 0;
                if (minutes == 0 && songCount > 0) minutes = 1;
                bind.albumSongCountDurationTextview.setText(getString(R.string.album_page_tracks_count_and_duration,
                        getResources().getQuantityString(R.plurals.list_count_songs, songCount, songCount),
                        getResources().getQuantityString(R.plurals.album_page_minutes, minutes, minutes)));

                // Either date may be missing or empty (Navidrome sends "releaseDate": {}); show what there is
                String releaseDate = album.getReleaseDate() != null ? album.getReleaseDate().getFormattedDate() : null;
                String originalReleaseDate = album.getOriginalReleaseDate() != null ? album.getOriginalReleaseDate().getFormattedDate() : null;

                if (releaseDate == null && originalReleaseDate == null) {
                    bind.albumReleaseYearsTextview.setVisibility(View.GONE);
                } else {
                    bind.albumReleaseYearsTextview.setVisibility(View.VISIBLE);

                    if (releaseDate == null || originalReleaseDate == null || releaseDate.equals(originalReleaseDate)) {
                        bind.albumReleaseYearsTextview.setText(getString(R.string.album_page_release_date_label, releaseDate != null ? releaseDate : originalReleaseDate));
                    } else {
                        bind.albumReleaseYearsTextview.setText(getString(R.string.album_page_release_dates_label, releaseDate, originalReleaseDate));
                    }
                }
            }
        });

        // The header already shows the album's name; the toolbar takes it over only once the header
        // has scrolled out of sight. Nothing at rest, as on the playlist page, rather than the
        // activity's "Tempo" until the first scroll
        UIUtil.setPageTitle(activity, bind.animToolbar, R.string.empty_string);
        bind.appBarLayout.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> {
            if (bind == null) return;

            if ((bind.albumInfoSector.getHeight() + verticalOffset) < (2 * ViewCompat.getMinimumHeight(bind.animToolbar))) {
                UIUtil.setPageTitle(activity, bind.animToolbar, bind.albumNameLabel.getText());
            } else {
                UIUtil.setPageTitle(activity, bind.animToolbar, R.string.empty_string);
            }
        });

        bind.animToolbar.setNavigationOnClickListener(v -> activity.navController.navigateUp());

        Objects.requireNonNull(bind.animToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    private void initAlbumInfoTextButton() {
        // A new tap replaces the lookup in flight, so a double tap navigates once; a failed lookup
        // now answers null, which shows the error instead of doing nothing (Tempus #1156)
        bind.albumArtistLabel.setOnClickListener(v -> {
            removePendingArtistObserver();
            pendingArtist = albumPageViewModel.getArtist();
            pendingArtistObserver = artist -> {
                removePendingArtistObserver();
                if (artist == null) {
                    Toast.makeText(requireContext(), R.string.album_error_retrieving_artist, Toast.LENGTH_SHORT).show();
                    return;
                }

                Bundle bundle = new Bundle();
                bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
                NavigationUtil.navigate(activity.navController, R.id.action_albumPageFragment_to_artistPageFragment, bundle);
            };
            pendingArtist.observe(getViewLifecycleOwner(), pendingArtistObserver);
        });
    }

    private void initAlbumNotes() {
        albumPageViewModel.getAlbumInfo().observe(getViewLifecycleOwner(), albumInfo -> {
            // The About panel only when there is something to say
            String notes = albumInfo != null ? MusicUtil.forceReadableString(albumInfo.getNotes()) : null;
            if (notes != null && !notes.trim().isEmpty()) {
                if (bind != null) bind.albumNotesSector.setVisibility(View.VISIBLE);
                if (bind != null) bind.albumNotesTextview.setText(notes);

                if (bind != null && albumInfo.getLastFmUrl() != null && !albumInfo.getLastFmUrl().isEmpty()) {
                    bind.albumNotesTextview.setOnClickListener(v -> IntentUtil.openUrl(requireContext(), albumInfo.getLastFmUrl()));
                }
            } else {
                if (bind != null) bind.albumNotesSector.setVisibility(View.GONE);
            }
        });
    }

    private void initMusicButton() {
        albumPageViewModel.getAlbumSongLiveList().observe(getViewLifecycleOwner(), songs -> {
            if (bind != null && songs != null && !songs.isEmpty()) {
                bind.albumPagePlayButton.setOnClickListener(v -> {
                    MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, albumSource());
                    activity.setBottomSheetInPeek(true);
                });

                // A shuffled copy: shuffling the list itself left the album out of order for
                // Play, Play next and Add to queue afterwards
                bind.albumPageShuffleButton.setOnClickListener(v -> {
                    List<Child> shuffled = new ArrayList<>(songs);
                    Collections.shuffle(shuffled);
                    MediaManager.startQueue(mediaBrowserListenableFuture, shuffled, 0, albumSource());
                    activity.setBottomSheetInPeek(true);
                });
            }

            if (bind != null && (songs == null || songs.isEmpty())) {
                bind.albumPagePlayButton.setEnabled(false);
                bind.albumPageShuffleButton.setEnabled(false);
            }
        });
    }

    private void initBackCover() {
        albumPageViewModel.getAlbum().observe(getViewLifecycleOwner(), album -> {
            if (bind != null && album != null) {
                CustomGlideRequest.Builder.from(requireContext(), album.getCoverArtId(), CustomGlideRequest.ResourceType.Album).build().into(bind.albumCoverImageView);
            }
        });
    }

    // One list for the page: each album emission (passed in, the local copy, the server's user
    // fields) made a new one and added another songs observer, so every row was built again
    private void initSongsView() {
        bind.songRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.songRecyclerView.setHasFixedSize(true);

        songHorizontalAdapter = new SongHorizontalAdapter(this, false, false, albumPageViewModel.getAlbum().getValue());
        bind.songRecyclerView.setAdapter(songHorizontalAdapter);
        // Each disc on its own panel under its label, as the other pages' sections (UI polish, 2026-10-28)
        bind.songRecyclerView.addItemDecoration(new PanelDecoration(requireContext(),
                getResources().getDimensionPixelSize(R.dimen.spacing_md), getResources().getDimensionPixelSize(R.dimen.spacing_md),
                getResources().getDimensionPixelSize(R.dimen.spacing_lg)) {
            @Override
            protected int[] panels(@NonNull RecyclerView parent) {
                int[] panels = new int[songHorizontalAdapter.getItemCount()];
                int panel = -1;
                for (int i = 0; i < panels.length; i++) {
                    if (songHorizontalAdapter.startsDiscAt(i)) panel++;
                    panels[i] = Math.max(panel, 0);
                }
                return panels;
            }
        });

        albumPageViewModel.getAlbum().observe(getViewLifecycleOwner(), album -> {
            if (album != null) songHorizontalAdapter.setAlbum(album);
        });
        albumPageViewModel.getAlbumSongLiveList().observe(getViewLifecycleOwner(), songs -> songHorizontalAdapter.setItems(songs));
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseMediaBrowser() {
        MediaManager.release(mediaBrowserListenableFuture);
    }

    // The album's queue: a second play of it reuses the queue
    private QueueSource albumSource() {
        AlbumID3 album = albumPageViewModel.getAlbum().getValue();
        return album != null
                ? new QueueSource(QueueSource.Type.ALBUM, album.getId(), album.getName() != null ? album.getName() : "")
                : new QueueSource(QueueSource.Type.MANUAL, null, getString(R.string.queue_name_manual));
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        MediaManager.startQueue(mediaBrowserListenableFuture, bundle.getParcelableArrayList(Constants.TRACKS_OBJECT), bundle.getInt(Constants.ITEM_POSITION), albumSource());
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }
}
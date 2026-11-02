package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.search.SearchScope;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.load.resource.bitmap.GranularRoundedCorners;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentPlaylistPageBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.PlaylistPageViewModel;
import com.google.android.material.elevation.SurfaceColors;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;


@UnstableApi
public class PlaylistPageFragment extends Fragment implements ClickCallback {
    private FragmentPlaylistPageBinding bind;
    private MainActivity activity;
    private PlaylistPageViewModel playlistPageViewModel;

    private SongHorizontalAdapter songHorizontalAdapter;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        inflater.inflate(R.menu.playlist_page_menu, menu);

        // Not when the page is leaving for lost arguments: the view model then has no playlist
        if (playlistPageViewModel != null && playlistPageViewModel.getPlaylist() != null && getView() != null) {
            initMenuOption(menu);
        }
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentPlaylistPageBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        playlistPageViewModel = new ViewModelProvider(requireActivity()).get(PlaylistPageViewModel.class);

        Bundle args = getArguments();
        Playlist playlistArg = args != null ? args.getParcelable(Constants.PLAYLIST_OBJECT) : null;
        if (playlistArg == null || UIUtil.hasLostArguments(args)) {
            UIUtil.navigateUpWhenReady(this, view);
            return view;
        }

        init(playlistArg);
        initAppBar();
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
        super.onDestroyView();
        bind = null;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_search) {
            // The unified search inside this playlist's songs (board 6)
            Playlist playlist = playlistPageViewModel.getPlaylist();
            List<String> ids = new ArrayList<>();
            for (Child song : songHorizontalAdapter.getItems()) ids.add(song.getId());
            SearchFragment.open(this, SearchScope.songs(playlist != null && playlist.getName() != null ? playlist.getName() : "", ids), null);
            return true;
        }
        if (item.getItemId() == R.id.action_download_playlist) {
            playlistPageViewModel.getPlaylistSongLiveList().observe(getViewLifecycleOwner(), songs -> {
                if (songs != null && isVisible() && getActivity() != null) {
                    DownloadUtil.getDownloadTracker(requireContext()).download(
                            MappingUtil.mapDownloads(songs),
                            songs.stream().map(child -> {
                                Download toDownload = new Download(child);
                                toDownload.setPlaylistId(playlistPageViewModel.getPlaylist().getId());
                                toDownload.setPlaylistName(playlistPageViewModel.getPlaylist().getName());
                                return toDownload;
                            }).collect(Collectors.toList())
                    );
                }
            });
            return true;
        } else if (item.getItemId() == R.id.action_smart_rules) {
            SmartPlaylistActions.openRules(this, playlistPageViewModel.getPlaylist().getId());
            return true;
        } else if (item.getItemId() == R.id.action_pin_playlist) {
            playlistPageViewModel.setPinned(true);
            return true;
        } else if (item.getItemId() == R.id.action_unpin_playlist) {
            playlistPageViewModel.setPinned(false);
            return true;
        }

        return false;
    }

    private void init(Playlist playlist) {
        playlistPageViewModel.setPlaylist(playlist);
        // So songsEditable() knows a pinned smart playlist (no read-only flag kept) by the time a song is held
        SmartPlaylistRepository.get().whenIdsKnown(() -> { });
    }

    private void initMenuOption(Menu menu) {
        playlistPageViewModel.isPinned(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), isPinned -> {
            menu.findItem(R.id.action_unpin_playlist).setVisible(isPinned);
            menu.findItem(R.id.action_pin_playlist).setVisible(!isPinned);
        });

        // A Navidrome smart playlist's rules, view-only: Tempo doesn't edit them (spec §10.6)
        Playlist playlist = playlistPageViewModel.getPlaylist();
        MenuItem rules = menu.findItem(R.id.action_smart_rules);
        SmartPlaylistRepository smart = SmartPlaylistRepository.get();
        smart.whenIdsKnown(() -> {
            if (playlist == null || bind == null || !smart.isSmart(playlist)) return;
            rules.setTitle(R.string.smart_menu_view_rules);
            rules.setVisible(true);
        });
    }

    private void initAppBar() {
        activity.setSupportActionBar(bind.animToolbar);

        if (activity.getSupportActionBar() != null) {
            activity.getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            activity.getSupportActionBar().setDisplayShowHomeEnabled(true);
        }

        // The header already shows the playlist's name, as the album page's; the toolbar takes it
        // over only once the header has scrolled out of sight
        UIUtil.setPageTitle(activity, bind.animToolbar, R.string.empty_string);
        bind.appBarLayout.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> {
            if (bind == null) return;

            if ((bind.playlistInfoSector.getHeight() + verticalOffset) < (2 * ViewCompat.getMinimumHeight(bind.animToolbar))) {
                UIUtil.setPageTitle(activity, bind.animToolbar, bind.playlistNameLabel.getText());
            } else {
                UIUtil.setPageTitle(activity, bind.animToolbar, R.string.empty_string);
            }
        });

        bind.playlistNameLabel.setText(playlistPageViewModel.getPlaylist().getName());
        int songCount = playlistPageViewModel.getPlaylist().getSongCount();
        bind.playlistSongCountLabel.setText(getString(R.string.playlist_song_count, getResources().getQuantityString(R.plurals.list_count_songs, songCount, songCount)));
        bind.playlistDurationLabel.setText(getString(R.string.playlist_duration, MusicUtil.getReadableDurationString(playlistPageViewModel.getPlaylist().getDuration(), false)));

        bind.animToolbar.setNavigationOnClickListener(v -> {
            hideKeyboard(v);
            activity.navController.navigateUp();
        });

        Objects.requireNonNull(bind.animToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    private void hideKeyboard(View view) {
        InputMethodManager imm = (InputMethodManager) requireActivity().getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private void initMusicButton() {
        playlistPageViewModel.getPlaylistSongLiveList().observe(getViewLifecycleOwner(), songs -> {
            if (bind == null) return;
            if (songs == null) {
                // Couldn't load: said in place of the empty playlist's line, not loading for good
                bind.playlistPagePlayButton.setEnabled(false);
                bind.playlistPageShuffleButton.setEnabled(false);
                bind.songRecyclerViewPlaceholder.setVisibility(View.GONE);
                bind.emptyPlaylistLabel.setText(R.string.song_list_page_load_error);
                bind.emptyPlaylistLabel.setVisibility(View.VISIBLE);
                return;
            }
            bind.emptyPlaylistLabel.setText(R.string.playlist_page_empty);

            // Buttons stay disabled (and the placeholder visible) until the songs have loaded
            bind.playlistPagePlayButton.setEnabled(!songs.isEmpty());
            bind.playlistPageShuffleButton.setEnabled(!songs.isEmpty());
            bind.songRecyclerViewPlaceholder.setVisibility(View.GONE);
            bind.emptyPlaylistLabel.setVisibility(songs.isEmpty() ? View.VISIBLE : View.GONE);

            bind.playlistPagePlayButton.setOnClickListener(v -> {
                MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, playlistSource());
                activity.setBottomSheetInPeek(true);
            });

            bind.playlistPageShuffleButton.setOnClickListener(v -> {
                // Shuffle a copy so the displayed list keeps its order
                List<Child> shuffled = new ArrayList<>(songs);
                Collections.shuffle(shuffled);
                MediaManager.startQueue(mediaBrowserListenableFuture, shuffled, 0, playlistSource());
                activity.setBottomSheetInPeek(true);
            });
        });
    }

    private void initBackCover() {
        // Observe with the view lifecycle, not the activity. The view model is
        // activity-scoped, so observing its shared LiveData with requireActivity()
        // left one observer per opened playlist registered for the whole session,
        // each retaining this fragment's view tree (the cover ImageViews) — the
        // heap climbed with every playlist opened until OOM. getViewLifecycleOwner()
        // removes the observer at onDestroyView so the view tree can be collected.
        // See issue #696.
        // Once per visit: the songs kept from the last visit show first and the server's follow,
        // and drawing again for those would swap the four covers on screen
        boolean[] drawn = {false};
        // The covers' place is drawn before the songs come (it was blank until then), with the
        // corners their covers get
        float r = CustomGlideRequest.cornerRadius();
        bind.playlistCoverImageViewTopLeft.setImageDrawable(coverPlaceholder(r, 0, 0, 0));
        bind.playlistCoverImageViewTopRight.setImageDrawable(coverPlaceholder(0, r, 0, 0));
        bind.playlistCoverImageViewBottomLeft.setImageDrawable(coverPlaceholder(0, 0, 0, r));
        bind.playlistCoverImageViewBottomRight.setImageDrawable(coverPlaceholder(0, 0, r, 0));
        playlistPageViewModel.getPlaylistSongLiveList().observe(getViewLifecycleOwner(), loaded -> {
            if (bind != null && loaded != null && !loaded.isEmpty() && !drawn[0]) {
                drawn[0] = true;
                // Shuffle a copy: the list is shared with the song list and the Play button
                List<Child> songs = new ArrayList<>(loaded);
                Collections.shuffle(songs);

                // Pic top-left
                CustomGlideRequest.Builder
                        .from(requireContext(), !songs.isEmpty() ? songs.get(0).getCoverArtId() : playlistPageViewModel.getPlaylist().getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                        .build()
                        .transform(new GranularRoundedCorners(CustomGlideRequest.cornerRadius(), 0, 0, 0))
                        .into(bind.playlistCoverImageViewTopLeft);

                // Pic top-right
                CustomGlideRequest.Builder
                        .from(requireContext(), songs.size() > 1 ? songs.get(1).getCoverArtId() : playlistPageViewModel.getPlaylist().getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                        .build()
                        .transform(new GranularRoundedCorners(0, CustomGlideRequest.cornerRadius(), 0, 0))
                        .into(bind.playlistCoverImageViewTopRight);

                // Pic bottom-left
                CustomGlideRequest.Builder
                        .from(requireContext(), songs.size() > 2 ? songs.get(2).getCoverArtId() : playlistPageViewModel.getPlaylist().getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                        .build()
                        .transform(new GranularRoundedCorners(0, 0, 0, CustomGlideRequest.cornerRadius()))
                        .into(bind.playlistCoverImageViewBottomLeft);

                // Pic bottom-right
                CustomGlideRequest.Builder
                        .from(requireContext(), songs.size() > 3 ? songs.get(3).getCoverArtId() : playlistPageViewModel.getPlaylist().getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                        .build()
                        .transform(new GranularRoundedCorners(0, 0, CustomGlideRequest.cornerRadius(), 0))
                        .into(bind.playlistCoverImageViewBottomRight);
            }
        });
    }

    // Corners in GranularRoundedCorners' order: top left, top right, bottom right, bottom left
    private GradientDrawable coverPlaceholder(float topLeft, float topRight, float bottomRight, float bottomLeft) {
        GradientDrawable placeholder = new GradientDrawable();
        placeholder.setColor(SurfaceColors.SURFACE_5.getColor(requireContext()));
        placeholder.setCornerRadii(new float[]{topLeft, topLeft, topRight, topRight, bottomRight, bottomRight, bottomLeft, bottomLeft});
        return placeholder;
    }

    private void initSongsView() {
        bind.songRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        ListPanelDecoration.apply(bind.songRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_md));
        bind.songRecyclerView.setHasFixedSize(true);

        songHorizontalAdapter = new SongHorizontalAdapter(this, true, false, null);
        bind.songRecyclerView.setAdapter(songHorizontalAdapter);

        playlistPageViewModel.getPlaylistSongLiveList().observe(getViewLifecycleOwner(), songs -> {
            songHorizontalAdapter.setItems(songs);
            // From the songs themselves, so a removal (B8) updates the count and duration too
            if (songs != null && bind != null) {
                long seconds = 0;
                for (Child song : songs) seconds += song.getDuration() != null ? song.getDuration() : 0;
                bind.playlistSongCountLabel.setText(getString(R.string.playlist_song_count, getResources().getQuantityString(R.plurals.list_count_songs, songs.size(), songs.size())));
                bind.playlistDurationLabel.setText(getString(R.string.playlist_duration, MusicUtil.getReadableDurationString(seconds, false)));
            }
        });
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseMediaBrowser() {
        MediaManager.release(mediaBrowserListenableFuture);
    }

    // The playlist's queue: a second play of it reuses the queue
    private QueueSource playlistSource() {
        Playlist playlist = playlistPageViewModel.getPlaylist();
        return playlist != null
                ? new QueueSource(QueueSource.Type.PLAYLIST, playlist.getId(), playlist.getName() != null ? playlist.getName() : "")
                : new QueueSource(QueueSource.Type.MANUAL, null, getString(R.string.queue_name_manual));
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        MediaManager.startQueue(mediaBrowserListenableFuture, bundle.getParcelableArrayList(Constants.TRACKS_OBJECT), bundle.getInt(Constants.ITEM_POSITION), playlistSource());
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        // Lets the song sheet offer "Remove from playlist" (B8); not for offline (downloaded) playlists,
        // nor for smart or read-only ones, whose songs the user can't change
        if (!requireArguments().getBoolean("is_offline", false) && playlistPageViewModel.getPlaylist() != null && playlistPageViewModel.songsEditable()) {
            int index = playlistPageViewModel.indexInPlaylist(bundle.getParcelable(Constants.TRACK_OBJECT));
            if (index >= 0) {
                bundle.putString(Constants.PLAYLIST_ID, playlistPageViewModel.getPlaylist().getId());
                bundle.putInt(Constants.PLAYLIST_INDEX, index);
            }
        }
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }
}

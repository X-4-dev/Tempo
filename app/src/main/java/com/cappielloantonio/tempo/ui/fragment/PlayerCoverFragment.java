package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.transition.Fade;
import android.transition.Transition;
import android.transition.TransitionManager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;

import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.databinding.InnerFragmentPlayerCoverBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.sonic.SonicAnswer;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.ui.view.CoverSwipeLayout;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.CoverSwipe;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.PlayerBottomSheetViewModel;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.google.android.material.snackbar.Snackbar;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@UnstableApi
public class PlayerCoverFragment extends Fragment {
    private PlayerBottomSheetViewModel playerBottomSheetViewModel;
    private InnerFragmentPlayerCoverBinding bind;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        bind = InnerFragmentPlayerCoverBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        playerBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(PlayerBottomSheetViewModel.class);

        initOverlay();
        initInnerButton();
        initShadowTint();

        return view;
    }

    /** The cover's soft shadow takes the cover's colour (UI refresh §4). */
    private void initShadowTint() {
        new ViewModelProvider(requireActivity()).get(PlayerTintViewModel.class).getColors().observe(getViewLifecycleOwner(), colors -> {
            if (bind == null || colors == null) return;
            bind.nowPlayingSongCoverSwipeLayout.setOutlineSpotShadowColor(colors.getButton());
            bind.nowPlayingSongCoverSwipeLayout.setOutlineAmbientShadowColor(colors.getButton());
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        initializeBrowser();
        bindMediaController();
        toggleOverlayVisibility(false);
    }

    @Override
    public void onStop() {
        bind.nowPlayingSongCoverSwipeLayout.setCallback(null);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // #777: drop the pending tap-button-hide runnable (postDelayed 10s) so its
        // queued main-thread message can't retain this destroyed fragment.
        handler.removeCallbacksAndMessages(null);
        bind = null;
    }

    private void initTapButtonHideTransition() {
        bind.nowPlayingTapButton.setVisibility(View.VISIBLE);

        handler.removeCallbacksAndMessages(null);

        final Runnable runnable = () -> {
            if (bind != null) bind.nowPlayingTapButton.setVisibility(View.GONE);
        };

        handler.postDelayed(runnable, 10000);
    }

    private void initOverlay() {
        bind.nowPlayingSongCoverSwipeLayout.setOnClickListener(view -> toggleOverlayVisibility(true));
        bind.nowPlayingSongCoverButtonGroup.setOnClickListener(view -> toggleOverlayVisibility(false));
        bind.nowPlayingTapButton.setOnClickListener(view -> toggleOverlayVisibility(true));
    }

    private void toggleOverlayVisibility(boolean isVisible) {
        Transition transition = new Fade();
        transition.setDuration(200);
        transition.addTarget(bind.nowPlayingSongCoverButtonGroup);

        TransitionManager.beginDelayedTransition(bind.getRoot(), transition);
        bind.nowPlayingSongCoverButtonGroup.setVisibility(isVisible ? View.VISIBLE : View.GONE);
        bind.nowPlayingTapButton.setVisibility(isVisible ? View.GONE : View.VISIBLE);

        bind.innerButtonBottomRight.setVisibility(Preferences.isSyncronizationEnabled() ? View.VISIBLE : View.GONE);
        bind.innerButtonBottomRightAlternative.setVisibility(Preferences.isSyncronizationEnabled() ? View.GONE : View.VISIBLE);

        if (!isVisible) initTapButtonHideTransition();
    }

    private void initInnerButton() {
        playerBottomSheetViewModel.getLiveMedia().observe(getViewLifecycleOwner(), song -> {
            if (song != null && bind != null) {
                bind.innerButtonTopLeft.setOnClickListener(view -> {
                    DownloadUtil.getDownloadTracker(requireContext()).download(
                            MappingUtil.mapDownload(song),
                            new Download(song)
                    );
                });

                bind.innerButtonTopRight.setOnClickListener(view -> {
                            Bundle bundle = new Bundle();
                            bundle.putParcelableArrayList(Constants.TRACKS_OBJECT, new ArrayList<>(Collections.singletonList(song)));

                            PlaylistChooserDialog dialog = new PlaylistChooserDialog();
                            dialog.setArguments(bundle);
                            dialog.show(requireActivity().getSupportFragmentManager(), null);
                        }
                );

                // AudioMuse's answer isn't tied to this view, so a rotation or closing the player
                // meanwhile doesn't drop it; it goes through the browser of the screen shown then
                // (MediaActions.Later, which doesn't keep this one alive). No answer: said, nothing added
                bind.innerButtonBottomLeft.setOnClickListener(view -> {
                    MediaActions.Later later = MediaActions.later(requireActivity());
                    Context app = later.app();
                    playerBottomSheetViewModel.instantMix(song, new SonicAnswer() {
                        @Override
                        public void onSongs(@NonNull List<Child> media) {
                            List<Child> songs = RatingRepository.withMinimum(media);
                            if (songs.isEmpty()) {
                                Toast.makeText(app, R.string.song_bottom_sheet_instant_mix_empty, Toast.LENGTH_SHORT).show();
                            } else {
                                MediaManager.enqueue(later.browser(), songs, true);
                            }
                        }

                        @Override
                        public void onUnavailable() {
                            MediaActions.mixUnavailable(app);
                        }
                    });
                });

                bind.innerButtonBottomRight.setOnClickListener(view -> {
                    // Said once the server answers: "saved" showed at once, offline or refused alike (NET-4)
                    playerBottomSheetViewModel.savePlayQueue(saved -> {
                        View page = getView();
                        if (page == null) return;
                        Snackbar.make(page, saved ? R.string.player_queue_save_queue_success : R.string.player_queue_save_queue_failed, Snackbar.LENGTH_LONG).show();
                    });
                });

                bind.innerButtonBottomRightAlternative.setOnClickListener(view -> {
                    if (getActivity() != null) {
                        PlayerBottomSheetFragment playerBottomSheetFragment = (PlayerBottomSheetFragment) requireActivity().getSupportFragmentManager().findFragmentByTag("PlayerBottomSheet");
                        if (playerBottomSheetFragment != null) {
                            playerBottomSheetFragment.goToLyricsPage();
                        }
                    }
                });
            }
        });
    }

    private void initializeBrowser() {
        mediaBrowserListenableFuture = PlayerConnection.browser(this);
    }

    private void bindMediaController() {
        PlayerConnection.listen(this, mediaBrowserListenableFuture, this::setMediaBrowserListener);
    }

    private Player.Listener setMediaBrowserListener(MediaBrowser mediaBrowser) {
        setCover(mediaBrowser.getMediaMetadata());
        initCoverSwipe(mediaBrowser);

        // Taken off the shared browser when this stops (PlayerConnection)
        return new Player.Listener() {
            @Override
            public void onMediaMetadataChanged(@NonNull MediaMetadata mediaMetadata) {
                setCover(mediaMetadata);
                toggleOverlayVisibility(false);
            }
        };
    }

    // Swiping the cover sideways moves through the queue (Tempus #454). The player's own next and
    // previous are used, so a swipe goes where the next and previous buttons would, shuffle and
    // repeat included; a one-track queue has nowhere to go.
    private void initCoverSwipe(MediaBrowser mediaBrowser) {
        if (bind == null) return;

        bind.nowPlayingSongCoverSwipeLayout.setCallback(new CoverSwipeLayout.Callback() {
            @Override
            public boolean hasTrack(int direction) {
                return trackIndex(mediaBrowser, direction) != C.INDEX_UNSET;
            }

            @Override
            public void loadCover(int direction, @NonNull ImageView cover) {
                int index = trackIndex(mediaBrowser, direction);
                if (index == C.INDEX_UNSET || getContext() == null) return;
                loadCoverInto(mediaBrowser.getMediaItemAt(index).mediaMetadata, cover);
            }

            @Override
            public void onSwiped(int direction) {
                int index = trackIndex(mediaBrowser, direction);
                if (index != C.INDEX_UNSET) mediaBrowser.seekToDefaultPosition(index);
            }
        });
    }

    // The lyrics page's swipe uses this too
    static int trackIndex(MediaBrowser mediaBrowser, int direction) {
        if (!mediaBrowser.isConnected()) return C.INDEX_UNSET;
        if (direction == CoverSwipe.NEXT) return mediaBrowser.getNextMediaItemIndex();
        if (direction == CoverSwipe.PREVIOUS) return mediaBrowser.getPreviousMediaItemIndex();
        return C.INDEX_UNSET;
    }

    private void setCover(MediaMetadata mediaMetadata) {
        if (bind == null) return;
        loadCoverInto(mediaMetadata, bind.nowPlayingSongCoverSwipeLayout.getCurrentCover());
    }

    private void loadCoverInto(MediaMetadata mediaMetadata, ImageView cover) {
        CustomGlideRequest.Builder
                .from(requireContext(), mediaMetadata.extras != null ? mediaMetadata.extras.getString("coverArtId") : null, CustomGlideRequest.ResourceType.Song)
                .build()
                .into(cover);
    }
}
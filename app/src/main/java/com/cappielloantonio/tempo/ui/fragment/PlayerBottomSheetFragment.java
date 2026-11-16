package com.cappielloantonio.tempo.ui.fragment;

import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.VisibleForTesting;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.session.MediaBrowser;
import androidx.viewpager2.widget.ViewPager2;

import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.databinding.FragmentPlayerBottomSheetBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.fragment.pager.PlayerControllerVerticalPager;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.ProgressTicker;
import com.cappielloantonio.tempo.viewmodel.PlayerBottomSheetViewModel;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.elevation.SurfaceColors;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.Objects;
import java.util.stream.IntStream;

@OptIn(markerClass = UnstableApi.class)
public class PlayerBottomSheetFragment extends Fragment {
    private FragmentPlayerBottomSheetBinding bind;

    private PlayerBottomSheetViewModel playerBottomSheetViewModel;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    // The header's seek bar follows the player while it plays and the sheet is started (UI-C1)
    private final ProgressTicker progressTicker = new ProgressTicker(new Handler(Looper.getMainLooper()), 1000, this::tickProgress);
    // The connected browser the ticker reads, until onStop releases it
    private MediaBrowser connectedBrowser;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        bind = FragmentPlayerBottomSheetBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        playerBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(PlayerBottomSheetViewModel.class);

        customizeBottomSheetBackground();
        customizeBottomSheetAction();
        initViewPager();
        setHeaderBookmarksButton();

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();

        initializeMediaBrowser();
        bindMediaController();
    }

    @Override
    public void onStop() {
        // No ticks while the app is in the background
        progressTicker.stop();
        connectedBrowser = null;
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // #777: no tick may keep this destroyed fragment (and through it MainActivity and its
        // covers) alive
        progressTicker.stop();
        bind = null;
    }

    private void customizeBottomSheetBackground() {
        bind.playerHeaderLayout.getRoot().setBackgroundColor(SurfaceColors.getColorForElevation(requireContext(), 8));
    }

    private void customizeBottomSheetAction() {
        bind.playerHeaderLayout.getRoot().setOnClickListener(view -> PlayerHost.of(this).expandBottomSheet());
        hideHeaderIfOpen();
    }

    /**
     * A view made while the sheet is open (the player replaced): the sheet's slide skipped the header
     * while there was none (FRAG-8), so it starts hidden here, as the slide leaves it when open.
     */
    private void hideHeaderIfOpen() {
        PlayerHost host = PlayerHost.from(getActivity());
        if (host == null) return;
        ViewGroup.LayoutParams params = host.playerSheet().getLayoutParams();
        if (!(params instanceof CoordinatorLayout.LayoutParams)
                || !(((CoordinatorLayout.LayoutParams) params).getBehavior() instanceof BottomSheetBehavior)) return;
        if (BottomSheetBehavior.from(host.playerSheet()).getState() != BottomSheetBehavior.STATE_EXPANDED) return;
        bind.playerHeaderLayout.getRoot().setAlpha(0f);
        bind.playerHeaderLayout.getRoot().setVisibility(View.GONE);
    }

    private void initViewPager() {
        ViewPager2 viewPager = bind.playerBodyLayout.playerBodyBottomSheetViewPager;
        viewPager.setOrientation(ViewPager2.ORIENTATION_VERTICAL);

        // The full player is built just after the first frame instead of in it. It starts collapsed
        // behind the mini player, and building it took about as long as the whole Home page,
        // delaying the app's first frame. A page change asked for before then is kept by the pager.
        OneShotPreDrawListener.add(viewPager, () -> viewPager.post(() -> {
            // Only on the pager it was asked for: a view built since has a pager of its own.
            if (bind != null && bind.playerBodyLayout.playerBodyBottomSheetViewPager == viewPager) {
                viewPager.setAdapter(new PlayerControllerVerticalPager(this));
            }
        }));
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = PlayerConnection.browser(this);
    }

    private void bindMediaController() {
        PlayerConnection.listen(this, mediaBrowserListenableFuture, this::setMediaControllerListener);
    }

    private Player.Listener setMediaControllerListener(MediaBrowser mediaBrowser) {
        connectedBrowser = mediaBrowser;
        setMetadata(mediaBrowser.getMediaMetadata());
        setContentDuration(mediaBrowser.getContentDuration());
        setPlayingState(mediaBrowser.isPlaying());
        setHeaderMediaController();
        setHeaderNextButtonState(mediaBrowser.hasNextMediaItem());

        // Taken off the shared browser when this stops (PlayerConnection)
        return new Player.Listener() {
            @Override
            public void onMediaMetadataChanged(@NonNull MediaMetadata mediaMetadata) {
                setMetadata(mediaMetadata);
                setContentDuration(mediaBrowser.getContentDuration());
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                setPlayingState(isPlaying);
            }

            @Override
            public void onEvents(Player player, Player.Events events) {
                setHeaderNextButtonState(mediaBrowser.hasNextMediaItem());
                // The length is often unknown when the song changes (a stream not opened yet) and
                // comes with a later event: read only at the change, the bar kept a wrong end
                setContentDuration(mediaBrowser.getContentDuration());
            }
        };
    }

    private void setMetadata(MediaMetadata mediaMetadata) {
        if (mediaMetadata.extras != null) {
            playerBottomSheetViewModel.setLiveMedia(mediaMetadata.extras.getString("type"), mediaMetadata.extras.getString("id"));
            playerBottomSheetViewModel.setLiveAlbum(mediaMetadata.extras.getString("type"), mediaMetadata.extras.getString("albumId"));
            playerBottomSheetViewModel.setLiveArtist(mediaMetadata.extras.getString("type"), mediaMetadata.extras.getString("artistId"));

            bind.playerHeaderLayout.playerHeaderMediaTitleLabel.setText(mediaMetadata.extras.getString("title"));
            bind.playerHeaderLayout.playerHeaderMediaArtistLabel.setText(MediaText.getArtistLine(mediaMetadata));

            CustomGlideRequest.Builder
                    .from(requireContext(), mediaMetadata.extras.getString("coverArtId"), CustomGlideRequest.ResourceType.Song)
                    .build()
                    .into(bind.playerHeaderLayout.playerHeaderMediaCoverImage);

            // The full player's colours follow the cover (UI refresh §4)
            boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            new ViewModelProvider(requireActivity()).get(PlayerTintViewModel.class).onCover(mediaMetadata.extras.getString("coverArtId"), night);

            bind.playerHeaderLayout.playerHeaderMediaTitleLabel.setVisibility(mediaMetadata.extras.getString("title") != null && !Objects.equals(mediaMetadata.extras.getString("title"), "") ? View.VISIBLE : View.GONE);
            bind.playerHeaderLayout.playerHeaderMediaArtistLabel.setVisibility(
                    mediaMetadata.extras.getString("artist") != null && !Objects.equals(mediaMetadata.extras.getString("artist"), "")
                            ? View.VISIBLE
                            : View.GONE);
        }
    }

    private void setContentDuration(long duration) {
        if (bind == null) return;
        int max = seekBarMax(duration);
        if (bind.playerHeaderLayout.playerHeaderSeekBar.getMax() != max) bind.playerHeaderLayout.playerHeaderSeekBar.setMax(max);
    }

    /** The header bar's end in seconds; 0 while the length is unknown (C.TIME_UNSET, a huge negative number). */
    @VisibleForTesting
    static int seekBarMax(long durationMs) {
        if (durationMs <= 0) return 0;
        return (int) Math.min(durationMs / 1000, Integer.MAX_VALUE);
    }

    private void setProgress(MediaBrowser mediaBrowser) {
        if (bind != null)
            bind.playerHeaderLayout.playerHeaderSeekBar.setProgress((int) (mediaBrowser.getCurrentPosition() / 1000), true);
    }

    private void setPlayingState(boolean isPlaying) {
        bind.playerHeaderLayout.playerHeaderButton.setChecked(isPlaying);
        progressTicker.playing(isPlaying);
    }

    private void setHeaderMediaController() {
        bind.playerHeaderLayout.playerHeaderButton.setOnClickListener(view -> playPause(connectedBrowser));
        bind.playerHeaderLayout.playerHeaderNextMediaButton.setOnClickListener(view -> next(connectedBrowser));
    }

    // Straight to the player, as the full player's buttons (PlayerControlView) do. They pressed those
    // buttons, which exist only once the full player is built after the first frame (initViewPager):
    // a tap just after a cold start found none and crashed (v1 review FRAG-8)
    @VisibleForTesting
    static void playPause(@Nullable Player player) {
        if (player != null) Util.handlePlayPauseButtonAction(player);
    }

    @VisibleForTesting
    static void next(@Nullable Player player) {
        if (player != null && player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)) player.seekToNext();
    }

    private void setHeaderNextButtonState(boolean isEnabled) {
        bind.playerHeaderLayout.playerHeaderNextMediaButton.setEnabled(isEnabled);
        bind.playerHeaderLayout.playerHeaderNextMediaButton.setAlpha(isEnabled ? (float) 1.0 : (float) 0.3);
    }

    /** The mini player, or null while this has no view (FRAG-8: e.g. just after the player is replaced at logout). */
    @Nullable
    public View getPlayerHeader() {
        View view = getView();
        return view == null ? null : view.findViewById(R.id.player_header_layout);
    }

    public void goBackToFirstPage() {
        if (getContext() == null || !isAdded() || getView() == null) return;
        bind.playerBodyLayout.playerBodyBottomSheetViewPager.setCurrentItem(0, false);
        goToControllerPage();
    }

    public void goToControllerPage() {
        if (getContext() == null || !isAdded() || getView() == null) return;
        PlayerControllerVerticalPager playerControllerVerticalPager = (PlayerControllerVerticalPager) bind.playerBodyLayout.playerBodyBottomSheetViewPager.getAdapter();
        if (playerControllerVerticalPager != null) {
            PlayerControllerFragment playerControllerFragment = (PlayerControllerFragment) playerControllerVerticalPager.getRegisteredFragment(0);
            if (playerControllerFragment != null) {
                playerControllerFragment.goToControllerPage();
            }
        }
    }

    public void goToLyricsPage() {
        if (getContext() == null || !isAdded() || getView() == null) return;
        PlayerControllerVerticalPager playerControllerVerticalPager = (PlayerControllerVerticalPager) bind.playerBodyLayout.playerBodyBottomSheetViewPager.getAdapter();
        if (playerControllerVerticalPager != null) {
            PlayerControllerFragment playerControllerFragment = (PlayerControllerFragment) playerControllerVerticalPager.getRegisteredFragment(0);
            if (playerControllerFragment != null) {
                playerControllerFragment.goToLyricsPage();
            }
        }
    }

    public void goToQueuePage() {
        if (getContext() == null || !isAdded() || getView() == null) return;
        bind.playerBodyLayout.playerBodyBottomSheetViewPager.setCurrentItem(1, true);
    }

    public void setPlayerControllerVerticalPagerDraggableState(Boolean isDraggable) {
        ViewPager2 playerControllerVerticalPager = (ViewPager2) bind.playerBodyLayout.playerBodyBottomSheetViewPager;
        playerControllerVerticalPager.setUserInputEnabled(isDraggable);
    }

    private void tickProgress() {
        if (connectedBrowser != null) setProgress(connectedBrowser);
    }

    private void setHeaderBookmarksButton() {
        if (Preferences.isSyncronizationEnabled()) {
            LiveDataUtils.observeAnswer(playerBottomSheetViewModel.getPlayQueue(), playQueue -> {
                if (bind == null) return;

                if (playQueue != null && playQueue.getEntries() != null && !playQueue.getEntries().isEmpty()) {
                    int index = IntStream.range(0, playQueue.getEntries().size()).filter(ix -> playQueue.getEntries().get(ix).getId().equals(playQueue.getCurrent())).findFirst().orElse(-1);

                    if (index != -1) {
                        bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setVisibility(View.VISIBLE);
                        bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setOnClickListener(v -> {
                            MediaManager.startQueue(mediaBrowserListenableFuture, playQueue.getEntries(), index, new QueueSource(QueueSource.Type.SERVER, "server", getString(R.string.queue_name_server)));
                            bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setVisibility(View.GONE);
                        });
                    }
                } else {
                    bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setVisibility(View.GONE);
                    bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setOnClickListener(null);
                }
            });

            bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setOnLongClickListener(v -> {
                bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setVisibility(View.GONE);
                return true;
            });

            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (bind != null)
                    bind.playerHeaderLayout.playerHeaderBookmarkMediaButton.setVisibility(View.GONE);
            }, Preferences.getSyncCountdownTimer() * 1000L);
        }
    }
}

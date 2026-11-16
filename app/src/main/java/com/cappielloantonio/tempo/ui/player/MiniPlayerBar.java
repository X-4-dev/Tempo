package com.cappielloantonio.tempo.ui.player;

import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.VisibleForTesting;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;

import com.cappielloantonio.tempo.databinding.PlayerHeaderBottomSheetBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.util.ProgressTicker;

/**
 * One mini player bar ({@code player_header_bottom_sheet.xml}): the song, play/pause, next and the
 * progress line, driven by the player. The sheet's header and the queue page each have one. Only
 * the bar: what the app does when the song changes (live ids, cover tint) stays with the sheet.
 */
@OptIn(markerClass = UnstableApi.class)
public final class MiniPlayerBar {
    private final PlayerHeaderBottomSheetBinding bind;

    // The seek bar follows the player while it plays and the bar's screen is started (UI-C1)
    private final ProgressTicker progressTicker = new ProgressTicker(new Handler(Looper.getMainLooper()), 1000, this::tickProgress);
    // The connected player the ticker and buttons use, until stop() drops it
    @Nullable
    private Player player;

    public MiniPlayerBar(@NonNull PlayerHeaderBottomSheetBinding bind) {
        this.bind = bind;
    }

    /** Fills the bar from {@code player} and wires its buttons; the listener returned keeps it current. */
    @NonNull
    public Player.Listener connect(@NonNull Player player) {
        this.player = player;
        setMetadata(player.getMediaMetadata());
        setContentDuration(player.getContentDuration());
        setPlayingState(player.isPlaying());
        setNextButtonState(player.hasNextMediaItem());
        // Where the song is now: paused, no tick comes to show it
        tickProgress();
        bind.playerHeaderButton.setOnClickListener(view -> playPause(this.player));
        bind.playerHeaderNextMediaButton.setOnClickListener(view -> next(this.player));

        return new Player.Listener() {
            @Override
            public void onMediaMetadataChanged(@NonNull MediaMetadata mediaMetadata) {
                setMetadata(mediaMetadata);
                setContentDuration(player.getContentDuration());
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                setPlayingState(isPlaying);
            }

            @Override
            public void onEvents(@NonNull Player p, @NonNull Player.Events events) {
                setNextButtonState(player.hasNextMediaItem());
                // The length is often unknown when the song changes (a stream not opened yet) and
                // comes with a later event: read only at the change, the bar kept a wrong end
                setContentDuration(player.getContentDuration());
                // A song change or seek while paused moves the line, and no tick comes to show it
                tickProgress();
            }
        };
    }

    /**
     * No more ticks and no player: from the screen's onStop, and its onDestroyView (#777: no tick
     * may keep a destroyed screen, and through it MainActivity and its covers, alive).
     */
    public void stop() {
        progressTicker.stop();
        player = null;
    }

    private void setMetadata(MediaMetadata mediaMetadata) {
        if (mediaMetadata.extras == null) return;
        String title = mediaMetadata.extras.getString("title");
        String artist = mediaMetadata.extras.getString("artist");

        bind.playerHeaderMediaTitleLabel.setText(title);
        bind.playerHeaderMediaArtistLabel.setText(MediaText.getArtistLine(mediaMetadata));

        CustomGlideRequest.Builder
                .from(bind.getRoot().getContext(), mediaMetadata.extras.getString("coverArtId"), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(bind.playerHeaderMediaCoverImage);

        bind.playerHeaderMediaTitleLabel.setVisibility(title != null && !title.isEmpty() ? View.VISIBLE : View.GONE);
        bind.playerHeaderMediaArtistLabel.setVisibility(artist != null && !artist.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void setContentDuration(long duration) {
        int max = seekBarMax(duration);
        if (bind.playerHeaderSeekBar.getMax() != max) bind.playerHeaderSeekBar.setMax(max);
    }

    /** The bar's end in seconds; 0 while the length is unknown (C.TIME_UNSET, a huge negative number). */
    @VisibleForTesting
    public static int seekBarMax(long durationMs) {
        if (durationMs <= 0) return 0;
        return (int) Math.min(durationMs / 1000, Integer.MAX_VALUE);
    }

    private void setPlayingState(boolean isPlaying) {
        bind.playerHeaderButton.setChecked(isPlaying);
        progressTicker.playing(isPlaying);
    }

    private void setNextButtonState(boolean isEnabled) {
        bind.playerHeaderNextMediaButton.setEnabled(isEnabled);
        bind.playerHeaderNextMediaButton.setAlpha(isEnabled ? 1.0f : 0.3f);
    }

    private void tickProgress() {
        Player current = player;
        if (current != null) bind.playerHeaderSeekBar.setProgress((int) (current.getCurrentPosition() / 1000), true);
    }

    // Straight to the player, as the full player's buttons (PlayerControlView) do. They pressed those
    // buttons, which exist only once the full player is built after the first frame: a tap just
    // after a cold start found none and crashed (v1 review FRAG-8)
    @VisibleForTesting
    public static void playPause(@Nullable Player player) {
        if (player != null) Util.handlePlayPauseButtonAction(player);
    }

    @VisibleForTesting
    public static void next(@Nullable Player player) {
        if (player != null && player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)) player.seekToNext();
    }
}

package com.cappielloantonio.tempo.ui.player;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.DefaultTimeBar;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.adapter.PlayerSongQueueAdapter;

import java.util.function.Consumer;

/**
 * Paints the player's pages in the cover's colours (UI refresh §4): the controller, the lyrics over
 * it, the queue, and the system bars while the player is open. The mini-player is left as it is.
 */
@OptIn(markerClass = UnstableApi.class)
public final class PlayerTintApplier {
    private static final long CROSSFADE_MS = 300;

    private static final int[] INK_TEXT = {R.id.player_media_title_label};
    private static final int[] SECONDARY_TEXT = {
            R.id.player_artist_name_label, R.id.player_album_name_label, R.id.player_album_year_genres_label, R.id.player_media_info_line,
            R.id.exo_position, R.id.exo_duration,
            R.id.player_sleep_timer_label, R.id.player_lyrics_label, R.id.player_queue_label,
    };
    private static final int[] INK_ICONS = {
            R.id.exo_shuffle, R.id.exo_prev, R.id.exo_rew, R.id.exo_ffwd, R.id.exo_next, R.id.exo_repeat_toggle,
            R.id.player_sleep_timer_button, R.id.player_open_lyrics_button, R.id.player_open_queue_button,
    };
    // Toggle buttons draw their icon as a background
    private static final int[] INK_TOGGLES = {R.id.button_favorite};

    private PlayerTintApplier() {
    }

    /** The page's wash: a vertical gradient from {@code top} to {@code bottom}. */
    public static void background(View root, PlayerColors c) {
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{c.getTop(), c.getBottom()}));
    }

    public static void controller(View root, PlayerColors c) {
        background(root, c);

        for (int id : INK_TEXT) text(root, id, c.getInk());
        for (int id : SECONDARY_TEXT) text(root, id, c.getInkSecondary());
        for (int id : INK_ICONS) {
            View view = root.findViewById(id);
            if (view instanceof ImageView) ImageViewCompat.setImageTintList((ImageView) view, ColorStateList.valueOf(c.getInk()));
        }
        for (int id : INK_TOGGLES) {
            View view = root.findViewById(id);
            if (view != null) view.setBackgroundTintList(ColorStateList.valueOf(c.getInk()));
        }

        // The wash shows through the bottom row
        View quickActions = root.findViewById(R.id.player_quick_action_view);
        if (quickActions != null) quickActions.setBackgroundColor(Color.TRANSPARENT);

        // Speed and track info at the top take the cover's button colour too, not the app's accent
        text(root, R.id.player_playback_speed_button, c.getButton());
        View info = root.findViewById(R.id.player_info_track);
        if (info instanceof ImageView) ImageViewCompat.setImageTintList((ImageView) info, ColorStateList.valueOf(c.getButton()));

        View play = root.findViewById(R.id.exo_play_pause);
        if (play instanceof ImageView) {
            // Media3's icon is a filled disc with the symbol cut out: the disc takes the button
            // colour and the wash shows through the symbol, so no background of its own
            ImageViewCompat.setImageTintList((ImageView) play, ColorStateList.valueOf(c.getButton()));
        }

        View progress = root.findViewById(R.id.exo_progress);
        if (progress instanceof DefaultTimeBar) {
            DefaultTimeBar bar = (DefaultTimeBar) progress;
            bar.setPlayedColor(c.getInk());
            bar.setScrubberColor(c.getInk());
            bar.setBufferedColor(c.getTrack());
            bar.setUnplayedColor(ColorUtils.setAlphaComponent(c.getTrack(), 0x80));
        }
    }

    /** The lyrics sit in the controller's pager, over its wash, so they take only the text colours. */
    public static void lyrics(View root, PlayerColors c) {
        root.setBackground(null);
        text(root, R.id.now_playing_song_lyrics_text_view, c.getInk());
        text(root, R.id.title_empty_description_label, c.getInkSecondary());
    }

    public static void queue(RecyclerView list, PlayerColors c) {
        if (list.getAdapter() instanceof PlayerSongQueueAdapter) ((PlayerSongQueueAdapter) list.getAdapter()).setColors(c);
    }

    /**
     * The queue page's mini player sits at the wash's bottom end: it takes that end, the ink for
     * the song and its buttons, and the track for the progress line's empty part.
     */
    public static void miniPlayer(View bar, PlayerColors c) {
        bar.setBackgroundColor(c.getBottom());
        text(bar, R.id.player_header_media_title_label, c.getInk());
        text(bar, R.id.player_header_media_artist_label, c.getInkSecondary());
        ColorStateList ink = ColorStateList.valueOf(c.getInk());
        bar.findViewById(R.id.player_header_button).setBackgroundTintList(ink);
        bar.findViewById(R.id.player_header_next_media_button).setBackgroundTintList(ink);
        SeekBar seek = bar.findViewById(R.id.player_header_seek_bar);
        seek.setBackgroundColor(c.getBottom());
        seek.setProgressTintList(ink);
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(c.getTrack()));
    }

    /**
     * The status and navigation bars take the wash's ends while the player is open, and the window
     * behind it the wash: in landscape the camera cutout shows the window beside the player.
     */
    public static void systemBars(Window window, PlayerColors c, boolean dark) {
        window.setBackgroundDrawable(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{c.getTop(), c.getBottom()}));
        window.setStatusBarColor(c.getTop());
        window.setNavigationBarColor(c.getBottom());
        WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(window, window.getDecorView());
        bars.setAppearanceLightStatusBars(!dark);
        bars.setAppearanceLightNavigationBars(!dark);
    }

    /** A short crossfade from one song's colours to the next. */
    public static ValueAnimator animate(PlayerColors from, PlayerColors to, Consumer<PlayerColors> apply) {
        ArgbEvaluator argb = new ArgbEvaluator();
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(CROSSFADE_MS);
        animator.addUpdateListener(animation -> {
            float f = (float) animation.getAnimatedValue();
            apply.accept(new PlayerColors(
                    (int) argb.evaluate(f, from.getTop(), to.getTop()),
                    (int) argb.evaluate(f, from.getBottom(), to.getBottom()),
                    (int) argb.evaluate(f, from.getInk(), to.getInk()),
                    (int) argb.evaluate(f, from.getInkSecondary(), to.getInkSecondary()),
                    (int) argb.evaluate(f, from.getTrack(), to.getTrack()),
                    (int) argb.evaluate(f, from.getButton(), to.getButton()),
                    (int) argb.evaluate(f, from.getOnButton(), to.getOnButton())));
        });
        animator.start();
        return animator;
    }

    private static void text(View root, int id, int color) {
        View view = root.findViewById(id);
        if (view instanceof TextView) ((TextView) view).setTextColor(color);
    }
}
